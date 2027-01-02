package com.audmist.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.audmist.audio.createRecording
import com.audmist.audio.microphoneRates
import com.audmist.audio.phoneRate
import com.audmist.audio.openMicrophone
import com.audmist.core.AppLog
import com.audmist.core.CLIP_LEVEL
import com.audmist.core.GOOD_INPUT_BOTTOM_DB
import com.audmist.core.InputAdvisor
import com.audmist.core.InputLevel
import com.audmist.core.RecordSink
import com.audmist.core.Samples
import com.audmist.core.AudioFormat
import com.audmist.core.BitDepth
import com.audmist.core.LITTLE_TIME_LEFT_SECONDS
import com.audmist.core.durationText
import com.audmist.core.longestRecording
import com.audmist.core.recordingBytes
import com.audmist.core.sizeText
import com.audmist.core.bytesPerSecond
import com.audmist.core.Outcome
import com.audmist.core.RecordResult
import com.audmist.core.Recorder
import com.audmist.core.Timebase
import com.audmist.core.flatMap
import com.audmist.core.fold
import com.audmist.core.map
import com.audmist.core.recordableSeconds
import com.audmist.ui.LevelMeterView
import com.audmist.ui.Palette
import com.audmist.ui.Type
import com.audmist.ui.userMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private const val METER_MILLIS = 50L

/** Where the sound goes while the microphone is only being tried. */
private object Discarded : RecordSink {
    override fun write(samples: FloatArray, count: Int) {}
    override fun sync() {}
    override fun finish() {}
    override fun close() {}
}

/** Temporary tool for debug builds, until recording has its screen: records and hands the file to the editor. */
class RecordTest(private val activity: Activity, private val player: PlayTest) {
    private val folder = File(activity.filesDir, "recordings")

    private var recorder: Recorder? = null
    private var recording = BitDepth.FLOAT32
    private var worker: Thread? = null

    /** The one just made, or found from before. */
    private var last: File? = null
    /** Where [last] was paused, while the app has not been closed since. */
    private var lastPauses: List<Long> = emptyList()

    val button = Button(activity).apply {
        text = "تسجيل صوت"
        setOnClickListener { record() }
    }

    private val status = TextView(activity).apply {
        textSize = Type.HEADLINE
        gravity = Gravity.CENTER_HORIZONTAL
        fontFeatureSettings = "tnum"
    }
    private val note = TextView(activity).apply {
        textSize = Type.BODY
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(24, 8, 24, 8)
    }
    private val meter = LevelMeterView(activity, scale = true)
    private val advice = TextView(activity).apply {
        textSize = Type.TITLE
        typeface = Type.STRONG
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val advisor = InputAdvisor()

    /** While recording: how big the file is by now, and how long there is room for. */
    private val estimate = TextView(activity).apply {
        textSize = Type.BODY
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(24, 0, 24, 8)
    }
    private var estimatedAt = 0L

    /** Listening without keeping anything, as "Start Monitoring" of Audacity. */
    private var monitor: Recorder? = null
    private var monitorThread: Thread? = null

    /** What the permission is being asked for. */
    private var afterPermission: () -> Unit = {}

    val monitorButton = Button(activity).apply {
        text = "اختبر الميكروفون"
        setOnClickListener { if (monitor == null) want { startMonitor() } else stopMonitor() }
    }
    private val processed = CheckBox(activity).apply {
        text = "خلّي الموبايل يعالج الصوت (كتم الضوضاء بتاعه)"
        textSize = Type.BODY
    }
    /** What the next recording is to be; kept for the times after. */
    private val choices = activity.getSharedPreferences("recording", Context.MODE_PRIVATE)
    private val rates = microphoneRates().ifEmpty { listOf(48_000) }
    private var rate = choices.getInt("rate", phoneRate(activity) ?: 48_000).takeIf { it in rates } ?: rates.last()
    private var depth = BitDepth.entries.firstOrNull { it.name == choices.getString("depth", null) } ?: BitDepth.FLOAT32
    private var channels = choices.getInt("channels", 1).coerceIn(1, 2)
    private val channelsButton = button("") { chooseChannels() }
    private val rateButton = button("") { chooseRate() }
    private val depthButton = button("") { chooseDepth() }
    private val size = TextView(activity).apply {
        textSize = Type.CAPTION
        setTextColor(Palette.TEXT_DIM)
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(24, 4, 24, 12)
    }

    private val pause = button("إيقاف مؤقت") { togglePause() }
    private val stop = button("إنهاء وحفظ") { recorder?.stop() }
    private val open = button("افتحه في المحرر") { last?.let { player.openFile(Uri.fromFile(it), lastPauses) } }
    private val delete = button("امسح التسجيل") { delete() }
    private val permission: MicPermission by lazy { MicPermission(activity) { afterPermission() } }
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        for (view in listOf(status, estimate, meter, advice, note, permission.view, pause, stop, open, delete, channelsButton, rateButton, depthButton, size, processed)) addView(view)
    }

    private val tick = object : Runnable {
        override fun run() {
            val current = recorder
            val listened = current ?: monitor ?: return
            showLevel(listened)
            if (current != null) {
                show(current)
                showEstimate(current)
            }
            panel.postDelayed(this, METER_MILLIS)
        }
    }

    init {
        show(recording = false)
        showChoices()
        // Also one that the app was killed in the middle of
        val found = folder.listFiles()?.maxByOrNull { it.lastModified() }
        if (found != null) {
            last = found
            panel.visibility = View.VISIBLE
            note.text = "آخر تسجيل: ${found.nameWithoutExtension}"
            show(recording = false)
        }
    }

    private fun button(label: String, action: () -> Unit) = Button(activity).apply {
        text = label
        setOnClickListener { action() }
    }

    /** Which of the buttons there are. */
    internal fun show(recording: Boolean) {
        button.isEnabled = !recording
        processed.isEnabled = !recording
        channelsButton.isEnabled = !recording
        rateButton.isEnabled = !recording
        depthButton.isEnabled = !recording
        for (view in listOf(status, estimate, pause, stop)) view.visibility = if (recording) View.VISIBLE else View.GONE
        for (view in listOf(meter, advice)) view.visibility = if (recording || monitor != null) View.VISIBLE else View.GONE
        monitorButton.isEnabled = !recording
        size.visibility = if (recording) View.GONE else View.VISIBLE
        for (view in listOf(open, delete)) view.visibility = if (!recording && last != null) View.VISIBLE else View.GONE
    }

    private fun show(current: Recorder) {
        status.text = Timebase(current.format.sampleRate).format(current.frames)
        status.setTextColor(if (current.paused) Palette.TEXT_DIM else Palette.REMOVES)
        // A stopped clock blinks, as on a recorder: not to be taken for a running one
        status.alpha = if (current.paused && SystemClock.elapsedRealtime() / 600 % 2 == 1L) 0.3f else 1f
        note.text = when {
            current.silent -> "مفيش أي صوت داخل: ممكن مكالمة أو تطبيق تاني، أو الميكروفون مقفول من الإعدادات السريعة"
            current.paused -> "متوقف مؤقتًا — مفيش حاجة بتتسجل" +
                if (current.pauseCount == 0) "" else " · وقفة ${current.pauseCount}"
            current.clipped -> "الصوت تشبّع: ابعد الموبايل شوية"
            else -> "بيسجل… متخرجش من التطبيق"
        } + "\n${kind(current)}" +
            (if (current.format.sampleRate == rate) "" else "\nالميكروفون ما قبلش \u2066$rate Hz\u2069") +
            (if (current.format.channels == channels) "" else "\nالموبايل ما قبلش Stereo، فبيسجل Mono")
    }

    private fun showLevel(from: Recorder) {
        val peaks = from.takePeaks()
        // Clipping of the input is a little under the top of the meter's scale
        meter.show(FloatArray(peaks.size) { if (peaks[it] >= CLIP_LEVEL) 1f else peaks[it] })
        val level = advisor.feed(peaks.maxOrNull() ?: 0f, SystemClock.elapsedRealtime())
        advice.text = when (level) {
            InputLevel.TOO_LOW -> "واطي جدًا — قرّب الموبايل"
            InputLevel.LOW -> "واطي شوية — قرّب أكتر"
            InputLevel.GOOD -> "المستوى مناسب ✓"
            InputLevel.HOT -> "عالي — ابعد شوية"
            InputLevel.CLIPPING -> "تشبّع! ابعد الموبايل"
        }
        advice.setTextColor(
            when (level) {
                InputLevel.GOOD -> Palette.MARKER
                InputLevel.HOT, InputLevel.CLIPPING -> Palette.REMOVES
                else -> Palette.ACCENT
            },
        )
    }

    private fun showEstimate(current: Recorder) {
        // Asking the disk once a second is enough
        val now = SystemClock.elapsedRealtime()
        if (now - estimatedAt < 1_000) return
        estimatedAt = now
        val written = recordingBytes(current.frames, current.format, recording)
        val left = recordableSeconds(folder.usableSpace, current.format, recording, written)
        estimate.text = "الملف ${sizeText(written)} · فاضل ${durationText(left)}" +
            if (left < LITTLE_TIME_LEFT_SECONDS) "\nالمساحة قربت تخلص" else ""
        estimate.setTextColor(if (left < LITTLE_TIME_LEFT_SECONDS) Palette.REMOVES else Palette.TEXT_DIM)
    }

    private fun showChoices() {
        channelsButton.text = "القنوات: \u2066${named(channels)}\u2069 ▾"
        rateButton.text = "معدل العينات: \u2066$rate Hz\u2069 ▾"
        depthButton.text = "دقة العينة: \u2066${depth.label}\u2069 ▾"
        val format = AudioFormat(rate, channels)
        val second = bytesPerSecond(format, depth)
        val free = activity.filesDir.usableSpace
        val left = recordableSeconds(free, format, depth)
        size.text = "الدقيقة ≈ ${sizeText(second * 60)} · 10 دقايق ≈ ${sizeText(second * 600)} · الساعة ≈ ${sizeText(second * 3600)}\n" +
            "الفاضي ${sizeText(free)} — يكفي تسجيل ${durationText(left)}"
        size.setTextColor(if (left < LITTLE_TIME_LEFT_SECONDS) Palette.REMOVES else Palette.TEXT_DIM)
    }

    private fun named(channels: Int) = if (channels == 2) "Stereo" else "Mono"

    private fun chooseChannels() = choose(
        "القنوات",
        listOf("Mono — قناة واحدة، الأنسب للكلام", "Stereo — يمين وشمال، ضعف الحجم"),
        channels - 1,
    ) {
        channels = it + 1
        choices.edit().putInt("channels", channels).apply()
    }

    private fun chooseRate() = choose("معدل العينات", rates.map { "\u2066$it Hz\u2069 — ${use(it)}" }, rates.indexOf(rate)) {
        rate = rates[it]
        choices.edit().putInt("rate", rate).apply()
    }

    private fun use(rate: Int) = when (rate) {
        16_000 -> "كلام وبس، أصغر ملف"
        22_050 -> "كلام أوضح، ملف صغير"
        44_100 -> "أغاني وMP3"
        48_000 -> "فيديو، وده المعتاد"
        else -> "غالبًا من غير فرق على الموبايل"
    }

    private fun chooseDepth() = choose(
        "دقة العينة",
        listOf("16-bit — أصغر ملف، كفاية للنشر", "24-bit — دقة أعلى للمونتاج", "32-bit float — الأنسب للتعديل"),
        depth.ordinal,
    ) {
        depth = BitDepth.entries[it]
        choices.edit().putString("depth", depth.name).apply()
    }

    private fun choose(title: String, items: List<String>, current: Int, picked: (Int) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), current) { dialog, which ->
                picked(which)
                showChoices()
                dialog.dismiss()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun record() = want { start() }

    private fun want(then: () -> Unit) {
        panel.visibility = View.VISIBLE
        afterPermission = then
        permission.want()
    }

    private fun startMonitor() {
        if (recorder != null || monitor != null) return
        player.hush()
        openMicrophone(activity, processed.isChecked, rate, channels).fold(
            onSuccess = { input ->
                val made = Recorder(input, Discarded) { Long.MAX_VALUE }
                monitor = made
                monitorThread = thread(name = "monitor") {
                    val result = made.run()
                    activity.runOnUiThread {
                        // It ended by itself: the microphone failed
                        if (monitor !== made) return@runOnUiThread
                        stopMonitor()
                        result.failure?.let { note.text = "الاختبار وقف: ${it.userMessage()}" }
                    }
                }
                startMeter()
                monitorButton.text = "أوقف الاختبار"
                note.text = "بيسمع بس ومش بيسجل. اتكلم زي ما هتسجل، وخلّي القمة فوق الخط الأخضر"
                show(recording = false)
                panel.post(tick)
            },
            onFailure = { note.text = "الميكروفون ما اتفتحش: ${it.userMessage()}" },
        )
    }

    private fun stopMonitor() {
        val current = monitor ?: return
        monitor = null
        current.stop()
        // The microphone is free again before anything else opens it
        monitorThread?.join(500)
        monitorThread = null
        monitorButton.text = "اختبر الميكروفون"
        note.text = ""
        show(recording = false)
    }

    private fun startMeter() {
        panel.removeCallbacks(tick)
        meter.reset()
        advisor.reset()
        advice.text = ""
    }

    fun onPermission(requestCode: Int, results: IntArray) = permission.onResult(requestCode, results)

    fun onResume() = permission.onResume()

    private fun start() {
        if (recorder != null) return
        stopMonitor()
        player.hush()
        folder.mkdirs()
        val name = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())
        val file = File(folder, "تسجيل $name.wav")
        if (recordableSeconds(folder.usableSpace, AudioFormat(rate, channels), depth) == 0L) {
            note.text = "مفيش مساحة كفاية للتسجيل: فضّي شوية من الموبايل"
            return
        }
        val opened = openMicrophone(activity, processed.isChecked, rate, channels).flatMap { input ->
            val sink = createRecording(file, input.format, depth)
            if (sink is Outcome.Failure) input.close()
            sink.map { Recorder(input, it, { folder.usableSpace }, longestRecording(input.format, depth)) }
        }
        opened.fold(
            onSuccess = { made ->
                recorder = made
                recording = depth
                startMeter()
                estimate.text = ""
                estimatedAt = 0
                pause.text = "إيقاف مؤقت"
                show(recording = true)
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                worker = thread(name = "record") {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
                    val result = made.run()
                    activity.runOnUiThread { ended(file, made, result) }
                }
                panel.post(tick)
            },
            onFailure = {
                AppLog.e("Record", "Could not start", it.cause)
                note.text = "الميكروفون ما اتفتحش: ${it.userMessage()}"
            },
        )
    }

    /** As Audacity heads a track: rate, channel and sample format of the file. */
    private fun kind(current: Recorder) = "\u2066${current.format.sampleRate} Hz · ${named(current.format.channels)} · ${recording.label}\u2069"

    private fun togglePause() {
        val current = recorder ?: return
        current.paused = !current.paused
        pause.text = if (current.paused) "كمّل التسجيل" else "إيقاف مؤقت"
    }

    private fun ended(file: File, current: Recorder, result: RecordResult) {
        val frames = result.frames
        val failure = result.failure
        recorder = null
        worker = null
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (frames == 0L) {
            file.delete()
        } else {
            last = file
            lastPauses = result.pauses
        }
        status.alpha = 1f
        show(recording = false)
        showChoices()
        val length = Timebase(current.format.sampleRate).format(frames)
        val saved = if (frames == 0L) {
            "مفيش حاجة اتسجلت"
        } else {
            "اتحفظ $length · ${sizeText(file.length())}" +
                if (result.reachedLimit) "\nوقف لأن ملف WAV الواحد آخره 4 جيجا: ابدأ تسجيل جديد" else ""
        }
        val how = if (frames == 0L) "" else "\n${kind(current)}" +
            if (recording == BitDepth.PCM16 || (current.isFloat && current.finerThan16Bit)) "" else "\nالميكروفون نفسه بيدّي دقة 16-bit على الموبايل ده"
        val twice = frames > 0 && current.format.channels == 2 && !current.channelsDiffer
        val sides = if (twice) "\nالناحيتين طلعوا نفس الصوت: Mono يكفي ويوفّر نص المساحة" else ""
        val loudest = if (current.highest > 0f) {
            "\nأعلى قمة: \u2066%.1f dB\u2069".format(Locale.US, Samples.toDecibels(current.highest))
        } else {
            ""
        }
        val quiet = if (frames > 0 && Samples.toDecibels(current.highest) < GOOD_INPUT_BOTTOM_DB) {
            "\nالصوت واطي: في المحرر دوس «جاهز» ← «أعلى صوت»"
        } else {
            ""
        }
        note.text = (if (failure == null) saved else "$saved — وقف لوحده: ${failure.userMessage()}") + loudest + quiet + how + sides +
            if (result.pauses.isEmpty()) "" else "\nوقفات: ${result.pauses.size} — هتلاقيها علامات في المحرر"
        failure?.let { AppLog.e("Record", "Ended early", it.cause) }
        AppLog.i("Record", "Recorded $frames frames")
    }

    private fun delete() {
        last?.delete()
        last = null
        show(recording = false)
        showChoices()
        note.text = "اتمسح"
    }

    /** Recording behind other apps needs a service of its own, not made yet: leaving saves it. */
    fun onStop() {
        stopMonitor()
        recorder?.stop()
    }

    fun close() {
        stopMonitor()
        recorder?.stop()
        // A moment for the file to be closed whole
        worker?.join(500)
    }
}
