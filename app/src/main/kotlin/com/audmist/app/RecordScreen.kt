package com.audmist.app

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import com.audmist.ui.RecordWaveView
import android.window.OnBackInvokedDispatcher
import android.window.OnBackInvokedCallback
import android.widget.Space
import android.widget.ScrollView
import android.widget.FrameLayout
import android.view.ViewGroup
import android.util.TypedValue
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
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
import com.audmist.audio.repairRecording
import com.audmist.audio.recordingHeader
import com.audmist.audio.openMicrophone
import com.audmist.core.AppLog
import com.audmist.core.CLIP_LEVEL
import com.audmist.core.GOOD_INPUT_BOTTOM_DB
import com.audmist.core.InputAdvisor
import com.audmist.core.InputLevel
import com.audmist.core.RecordSink
import com.audmist.core.RecordInput
import com.audmist.core.lowQuality
import com.audmist.core.routeNotes
import com.audmist.core.outcomeOf
import com.audmist.core.Samples
import com.audmist.core.AudioFormat
import com.audmist.core.BehindSink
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
private const val MONITORING = "بيسمع بس ومش بيسجل. اتكلم زي ما هتسجل، وخلّي القمة فوق الخط الأخضر"
private const val ASK_TO_NOTIFY = 11
/** The header of a WAV file and nothing after it. */
private const val EMPTY_RECORDING_BYTES = 44L

/** Where the sound goes while the microphone is only being tried. */
private object Discarded : RecordSink {
    override fun write(samples: FloatArray, count: Int) {}
    override fun sync() {}
    override fun finish() {}
    override fun close() {}
}

/**
 * The recording screen, as simple as a voice recorder: the time large, the sound
 * scrolling under it, and one big button. What is set once is behind one sheet.
 * Upright the buttons are at the foot; on its side in a column under the right thumb.
 */
class RecordScreen(private val activity: Activity, private val player: PlayTest) {
    private val files = RecordingFiles(activity)
    private val folder = files.folder

    /** Opens the list of all recordings. */
    var showLibrary: () -> Unit = {}

    private val recorder get() = RecordingSession.take?.recorder
    private var recording = BitDepth.FLOAT32
    private var interruptionsSeen = 0

    /** The one just made, or found from before. */
    private var last: File? = null

    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    /** The way in, on the home page. */
    val button = Button(activity).apply {
        text = "تسجيل صوت"
        setOnClickListener { open() }
    }

    private val status = TextView(activity).apply {
        gravity = Gravity.CENTER
        fontFeatureSettings = "tnum"
        textDirection = View.TEXT_DIRECTION_LTR
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(Type.SMALLEST, Type.CLOCK.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private val wave = RecordWaveView(activity)
    private var marked = 0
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

    private var listening: RecordInput? = null

    /** What the permission is being asked for. */
    private var afterPermission: () -> Unit = {}

    private val monitorButton = sideButton("اختبر", TransportIcon.Sign.MIC) {
        if (monitor == null) want { startMonitor() } else stopMonitor()
    }
    private val processed = CheckBox(activity).apply {
        text = "خلّي الموبايل يعالج الصوت (كتم الضوضاء بتاعه)"
        textSize = Type.BODY
    }
    private val askAfter = CheckBox(activity).apply {
        text = "اسأل عن الاسم والمذكرة بعد التسجيل"
        textSize = Type.BODY
    }
    private val openAfter = CheckBox(activity).apply {
        text = "افتح التسجيل في المحرر أول ما يخلص"
        textSize = Type.BODY
    }
    private val phoneMic = CheckBox(activity).apply {
        text = "سجّل من مايك الموبايل حتى لو فيه سماعة"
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

    private val pause = sideButton("إيقاف مؤقت", TransportIcon.Sign.PAUSE) { togglePause() }

    /** The one big button: starts, and then ends and saves. */
    private val main = Button(activity).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Palette.CLIPPED)
        }
        setOnClickListener { if (recorder == null) record() else RecordingSession.stop() }
    }
    private val openInEditor = button("افتحه في المحرر") { edit() }
    private val delete = button("امسح التسجيل") { askToDelete() }
    private val permission: MicPermission by lazy { MicPermission(activity) { afterPermission() } }
    private val quality = button("") { showSettings() }
    private val settingsButton = iconButton("إعدادات التسجيل", TransportIcon.Sign.SETTINGS) { showSettings() }

    private val libraryButton = iconButton("تسجيلاتي", TransportIcon.Sign.LIST) { showLibrary() }

    private val settings = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        for (view in listOf(channelsButton, rateButton, depthButton, size, phoneMic, processed, askAfter, openAfter)) addView(view)
    }

    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), dp(8))
        val full = LinearLayout.LayoutParams.MATCH_PARENT
        addView(quality, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        addView(status, LinearLayout.LayoutParams(full, dp(64)))
        addView(estimate)
        addView(wave, LinearLayout.LayoutParams(full, dp(88)))
        addView(meter)
        addView(advice)
        addView(note)
        addView(permission.view)
        addView(openInEditor)
        addView(delete)
    }
    private val scroll = ScrollView(activity).apply {
        isFillViewport = true
        addView(content)
    }
    private val controls = LinearLayout(activity).apply {
        setBackgroundColor(Palette.DEEP)
        gravity = Gravity.CENTER
    }
    private val body = LinearLayout(activity).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        isBaselineAligned = false
    }

    /** The whole screen, over the home page. */
    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setBackgroundColor(Palette.BACKGROUND)
        // Nothing under it is touched
        isClickable = true
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.SURFACE)
            addView(iconButton("رجوع", TransportIcon.Sign.BACK) { back() }, LinearLayout.LayoutParams(dp(52), dp(48)))
            addView(TextView(activity).apply {
                text = "تسجيل"
                textSize = Type.TITLE
                typeface = Type.STRONG
                setPadding(dp(8), 0, dp(8), 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(libraryButton, LinearLayout.LayoutParams(dp(52), dp(48)))
            addView(settingsButton, LinearLayout.LayoutParams(dp(52), dp(48)))
        })
        addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private var backCallback: Any? = null

    /** Again after the phone was turned. */
    fun arrange() {
        val sideways = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val full = LinearLayout.LayoutParams.MATCH_PARENT
        body.removeAllViews()
        controls.removeAllViews()
        body.orientation = if (sideways) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        controls.orientation = if (sideways) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        // The floating LOG button of debug builds sits in the bottom right corner
        controls.setPadding(0, dp(8), 0, dp(if (sideways) 40 else 8))
        // The big one stays in the middle, with as much room on the other side
        val room = Space(activity)
        val side = LinearLayout.LayoutParams(dp(88), LinearLayout.LayoutParams.WRAP_CONTENT)
        val big = LinearLayout.LayoutParams(dp(if (sideways) 64 else 80), dp(if (sideways) 64 else 80)).apply {
            setMargins(dp(8), dp(4), dp(8), dp(4))
        }
        (monitorButton.parent as? ViewGroup)?.removeView(monitorButton)
        (pause.parent as? ViewGroup)?.removeView(pause)
        val first = FrameLayout(activity).apply {
            addView(monitorButton)
            addView(pause)
        }
        controls.addView(first, side)
        controls.addView(main, big)
        if (!sideways) controls.addView(room, LinearLayout.LayoutParams(dp(88), 1))
        if (sideways) {
            body.addView(scroll, LinearLayout.LayoutParams(0, full, 1f))
            body.addView(controls, LinearLayout.LayoutParams(dp(112), full))
        } else {
            body.addView(scroll, LinearLayout.LayoutParams(full, 0, 1f))
            body.addView(controls, LinearLayout.LayoutParams(full, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    val isShown get() = view.visibility == View.VISIBLE

    fun open() {
        view.visibility = View.VISIBLE
        arrange()
        showChoices()
        refresh(recorder != null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { back() }
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        }
    }

    fun hide() {
        stopMonitor()
        view.visibility = View.GONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as OnBackInvokedCallback?)?.let { activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
    }

    /** False when this screen is not the one shown. */
    fun back(): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (recorder == null) {
            hide()
        } else {
            // A stray swipe must not end a recording
            AlertDialog.Builder(activity)
                .setTitle("التسجيل لسه شغال")
                .setPositiveButton("إنهاء وحفظ") { _, _ -> RecordingSession.stop() }
                .setNegativeButton("كمّل التسجيل", null)
                .show()
        }
        return true
    }

    private fun showSettings() {
        (settings.parent as? ViewGroup)?.removeView(settings)
        showChoices()
        AlertDialog.Builder(activity)
            .setTitle("إعدادات التسجيل")
            .setView(ScrollView(activity).apply { addView(settings) })
            .setPositiveButton("تمام", null)
            .show()
    }

    private val tick = object : Runnable {
        override fun run() {
            val current = recorder
            val listened = current ?: monitor ?: return
            showLevel(listened)
            if (current == null) showWay()
            if (current != null) {
                show(current)
                showEstimate(current)
            }
            if (current != null && current.pauseCount > marked) {
                marked = current.pauseCount
                wave.mark()
            }
            view.postDelayed(this, METER_MILLIS)
        }
    }

    private val onEnded: (RecordingSession.Ended) -> Unit = {
        ended(it)
        if (it.result.frames > 0) {
            // One that ended by a failure stays here, where it is said why
            val whole = it.result.failure == null && !it.result.reachedLimit
            askName(it.take.file) { if (whole && choices.getBoolean("openAfter", true)) edit() }
        }
    }

    /** The last one in the editor; leaving it comes back here, ready for another. */
    private fun edit() {
        val file = last?.takeIf { it.exists() } ?: return
        hide()
        player.openFile(Uri.fromFile(file), files.marks(file)) { open() }
    }

    /** As a voice recorder asks once it has stopped; leaving it keeps the name it has. */
    private fun askName(file: File, then: () -> Unit) {
        if (!file.exists()) return
        if (!choices.getBoolean("askName", true)) return then()
        askDetails(activity, files, file, "احفظ التسجيل", "تخطّي", done = { now ->
            last = now
            refresh(recording = false)
            note.text = "اتحفظ باسم: ${now.nameWithoutExtension}"
        }, closed = then)
    }

    init {
        RecordingSession.listener = onEnded
        val active = RecordingSession.take
        // Whole or not, what was left behind: never the one still being written
        val cut = ArrayList<File>()
        for (file in folder.listFiles().orEmpty().filter { it != active?.file }) {
            val mended = repairRecording(file)
            if (!mended && files.journal.read(file.name) == null) continue
            if (file.length() > EMPTY_RECORDING_BYTES) {
                cut += file
            } else {
                // Killed before any sound got to it
                files.delete(file)
            }
        }
        val found = folder.listFiles().orEmpty().filter { it != active?.file }.maxByOrNull { it.lastModified() }
        if (found != null) {
            last = found
            note.text = "آخر تسجيل: ${found.nameWithoutExtension}" +
                if (found in cut) "\nكان اتقطع قبل ما يتقفل، واسترجعنا اللي فيه" else ""
        }
        if (cut.isNotEmpty()) view.post { offer(cut.sortedByDescending { it.lastModified() }) }
        showChoices()
        askAfter.isChecked = choices.getBoolean("askName", true)
        askAfter.setOnCheckedChangeListener { _, on -> choices.edit().putBoolean("askName", on).apply() }
        openAfter.isChecked = choices.getBoolean("openAfter", true)
        openAfter.setOnCheckedChangeListener { _, on -> choices.edit().putBoolean("openAfter", on).apply() }
        phoneMic.isChecked = choices.getBoolean("phoneMic", false)
        phoneMic.setOnCheckedChangeListener { _, on -> choices.edit().putBoolean("phoneMic", on).apply() }
        refresh(recording = false)
        if (active != null) {
            // The screen was thrown away and made again while recording went on
            recording = active.depth
            follow(active.recorder)
            label(pause, if (active.recorder.paused) "كمّل" else "إيقاف مؤقت", if (active.recorder.paused) TransportIcon.Sign.PLAY else TransportIcon.Sign.PAUSE)
            open()
        } else {
            RecordingSession.ended?.takeIf { it.take.file.exists() }?.let { ended(it) }
        }
    }

    /** Shows [current] as it goes. */
    private fun follow(current: Recorder) {
        startMeter()
        marked = current.pauseCount
        interruptionsSeen = current.interruptions
        estimate.text = ""
        estimatedAt = 0
        refresh(recording = true)
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view.post(tick)
    }

    /**
     * What was got back, one at a time, newest first, as the recovery window of
     * Audacity. One that is not decided about is offered again next time.
     */
    private fun offer(cut: List<File>) {
        val file = cut.firstOrNull() ?: return
        val rest = cut.drop(1)
        val marks = files.marks(file)
        val length = recordingHeader(file)
            ?.let { "المدة ${Timebase(it.format.sampleRate).format(it.frames)} · " }.orEmpty()
        fun decided() = files.settle(file)
        AlertDialog.Builder(activity)
            .setTitle("تسجيل اتقطع ورجّعناه")
            .setMessage(
                "${file.nameWithoutExtension}\n$length${sizeText(file.length())}" +
                    (if (marks.isEmpty()) "" else "\nوقفات: ${marks.size}") +
                    if (rest.isEmpty()) "" else "\nوبعده كمان: ${rest.size}",
            )
            .setPositiveButton("افتحه في المحرر") { _, _ ->
                decided()
                hide()
                player.openFile(Uri.fromFile(file), marks)
            }
            .setNeutralButton("خليه") { _, _ ->
                decided()
                offer(rest)
            }
            .setNegativeButton("امسحه") { _, _ ->
                AlertDialog.Builder(activity)
                    .setTitle("تمسحه نهائي؟")
                    .setMessage(file.nameWithoutExtension)
                    .setPositiveButton("امسح") { _, _ ->
                        if (file == last) delete() else files.delete(file)
                        offer(rest)
                    }
                    .setNegativeButton("رجوع") { _, _ -> offer(cut) }
                    .setCancelable(false)
                    .show()
            }
            .show()
            .setCanceledOnTouchOutside(false)
    }

    private fun button(label: String, action: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun iconButton(label: String, sign: TransportIcon.Sign, action: () -> Unit) = Button(activity).apply {
        contentDescription = label
        tooltipText = label
        foreground = TransportIcon(sign, Palette.TEXT, resources.displayMetrics.density)
        background = null
        setOnClickListener { action() }
    }

    /** A sign over its name, beside the big button. */
    private fun sideButton(label: String, sign: TransportIcon.Sign, action: () -> Unit) = Button(activity).apply {
        textSize = Type.CAPTION
        isAllCaps = false
        background = null
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
        label(this, label, sign)
        setOnClickListener { action() }
    }

    private fun label(button: Button, text: String, sign: TransportIcon.Sign) {
        button.text = text
        button.setCompoundDrawablesWithIntrinsicBounds(
            null, TransportIcon(sign, Palette.TEXT, activity.resources.displayMetrics.density), null, null,
        )
    }

    /** What there is on the screen, idle or recording. */
    internal fun refresh(recording: Boolean) {
        button.isEnabled = !recording
        processed.isEnabled = !recording
        phoneMic.isEnabled = !recording
        channelsButton.isEnabled = !recording
        rateButton.isEnabled = !recording
        depthButton.isEnabled = !recording
        for (view in listOf(meter, advice)) view.visibility = if (recording || monitor != null) View.VISIBLE else View.GONE
        monitorButton.visibility = if (recording) View.GONE else View.VISIBLE
        pause.visibility = if (recording) View.VISIBLE else View.GONE
        settingsButton.isEnabled = !recording
        settingsButton.alpha = if (recording) 0.4f else 1f
        quality.isEnabled = !recording
        libraryButton.isEnabled = !recording
        libraryButton.alpha = settingsButton.alpha
        main.contentDescription = if (recording) "إنهاء وحفظ" else "ابدأ التسجيل"
        main.foreground = TransportIcon(
            if (recording) TransportIcon.Sign.STOP else TransportIcon.Sign.RECORD, Palette.TEXT, density * 1.5f,
        )
        if (!recording) {
            status.text = "00:00.000"
            status.setTextColor(Palette.TEXT_DIM)
            status.alpha = 1f
            showRoom()
        }
        for (view in listOf(openInEditor, delete)) view.visibility = if (!recording && last != null) View.VISIBLE else View.GONE
    }

    private fun show(current: Recorder) {
        val held = current.paused || current.interrupted
        status.text = Timebase(current.format.sampleRate).format(current.frames)
        status.setTextColor(if (held) Palette.TEXT_DIM else Palette.REMOVES)
        // The notification pauses too: the button follows the recorder
        val word = if (current.paused) "كمّل" else "إيقاف مؤقت"
        if (pause.text.toString() != word) {
            label(pause, word, if (current.paused) TransportIcon.Sign.PLAY else TransportIcon.Sign.PAUSE)
        }
        // A stopped clock blinks, as on a recorder: not to be taken for a running one
        status.alpha = if (held && SystemClock.elapsedRealtime() / 600 % 2 == 1L) 0.3f else 1f
        note.text = when {
            current.interrupted -> "الميكروفون مشغول (مكالمة أو تطبيق تاني)\nالتسجيل مستني وهيكمّل لوحده"
            current.silent -> "مفيش أي صوت داخل: ممكن مكالمة أو تطبيق تاني، أو الميكروفون مقفول من الإعدادات السريعة"
            current.paused -> "متوقف مؤقتًا — مفيش حاجة بتتسجل" +
                if (current.pauseCount == 0) "" else " · وقفة ${current.pauseCount}"
            current.clipped -> "الصوت تشبّع: ابعد الموبايل شوية"
            RecordingSession.protected -> "بيسجل… تقدر تقفل الشاشة أو تخرج من التطبيق" +
                if (current.interruptions == 0) "" else "\nاتقطع ${current.interruptions} مرة ورجع: مكانها علامة في المحرر"
            else -> "بيسجل… متخرجش من التطبيق"
        } + "\n${kind(current)}" + way(current) +
            (if (current.format.sampleRate == rate) "" else "\nالميكروفون ما قبلش \u2066$rate Hz\u2069") +
            (if (current.format.channels == channels) "" else "\nالموبايل ما قبلش Stereo، فبيسجل Mono")
    }

    private fun way(current: Recorder): String {
        val route = RecordingSession.take?.input?.route ?: return ""
        val changed = current.routeChange?.let { "\n⚠ المايك اتغيّر وانت بتسجل" }.orEmpty()
        val lines = routeNotes(route, processed.isChecked) + lowQuality(rate, current.format.sampleRate, route).map { "⚠ $it" }
        return "\n" + lines.joinToString("\n") + changed
    }

    /** Before a recording: how much there is room for. */
    private fun showRoom() {
        val format = AudioFormat(rate, channels)
        val free = activity.filesDir.usableSpace
        val left = recordableSeconds(free, format, depth)
        estimate.text = "الفاضي ${sizeText(free)} — يكفي تسجيل ${durationText(left)}"
        estimate.setTextColor(if (left < LITTLE_TIME_LEFT_SECONDS) Palette.REMOVES else Palette.TEXT_DIM)
    }

    private fun showLevel(from: Recorder) {
        val peaks = from.takePeaks()
        if (!from.paused && !from.interrupted) wave.add(peaks.maxOrNull() ?: 0f)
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
        val disk = RecordingSession.take?.disk
        val waiting = disk?.waitingFrames ?: 0
        // What would still be there if the app were killed this moment
        val secured = Timebase(current.format.sampleRate).format(disk?.securedFrames ?: 0).substringBeforeLast('.')
        estimate.text = "الملف ${sizeText(written)} · فاضل ${durationText(left)}\nمتأمّن على الموبايل لحد \u2066$secured\u2069" +
            (if (waiting > 2L * current.format.sampleRate) "\nالتخزين بطيء — الصوت مستني في الذاكرة" else "") +
            if (left < LITTLE_TIME_LEFT_SECONDS) "\nالمساحة قربت تخلص" else ""
        estimate.setTextColor(if (left < LITTLE_TIME_LEFT_SECONDS) Palette.REMOVES else Palette.TEXT_DIM)
    }

    private fun showChoices() {
        channelsButton.text = "القنوات: \u2066${named(channels)}\u2069 ▾"
        rateButton.text = "معدل العينات: \u2066$rate Hz\u2069 ▾"
        depthButton.text = "دقة العينة: \u2066${depth.label}\u2069 ▾"
        val second = bytesPerSecond(AudioFormat(rate, channels), depth)
        size.text = "الدقيقة ≈ ${sizeText(second * 60)} · 10 دقايق ≈ ${sizeText(second * 600)} · الساعة ≈ ${sizeText(second * 3600)}"
        quality.text = "\u2066$rate Hz · ${named(channels)} · ${depth.label}\u2069 ▾"
        if (recorder == null) showRoom()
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
        afterPermission = then
        permission.want()
    }

    private fun startMonitor() {
        if (recorder != null || monitor != null) return
        player.hush()
        openMicrophone(activity, processed.isChecked, rate, channels, phoneMic.isChecked).fold(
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
                label(monitorButton, "أوقف", TransportIcon.Sign.STOP)
                listening = input
                note.text = MONITORING
                refresh(recording = false)
                view.post(tick)
            },
            onFailure = { note.text = "الميكروفون ما اتفتحش: ${it.userMessage()}" },
        )
    }

    /** While trying the microphone: which one it is, and whether it falls short. */
    private fun showWay() {
        val input = listening ?: return
        val route = input.route ?: return
        val lines = routeNotes(route, processed.isChecked) + lowQuality(rate, input.format.sampleRate, route).map { "⚠ $it" }
        note.text = MONITORING + "\n" + lines.joinToString("\n")
    }

    private fun stopMonitor() {
        val current = monitor ?: return
        monitor = null
        listening = null
        current.stop()
        // The microphone is free again before anything else opens it
        monitorThread?.join(500)
        monitorThread = null
        label(monitorButton, "اختبر", TransportIcon.Sign.MIC)
        note.text = ""
        refresh(recording = false)
    }

    private fun startMeter() {
        view.removeCallbacks(tick)
        wave.reset()
        marked = 0
        meter.reset()
        advisor.reset()
        advice.text = ""
    }

    fun onPermission(requestCode: Int, results: IntArray) = permission.onResult(requestCode, results)

    fun onResume() = permission.onResume()

    private fun start(agreed: Boolean = false) {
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
        val listened = openMicrophone(activity, processed.isChecked, rate, channels, phoneMic.isChecked).flatMap { input ->
            // Which microphone it is, is only told once it runs
            val probed = outcomeOf {
                input.start()
                input.read(FloatArray(input.format.sampleRate / 50 * input.format.channels))
            }
            if (probed is Outcome.Failure) input.close()
            probed.map { input }
        }
        if (listened is Outcome.Success && !agreed) {
            val input = listened.value
            val worse = lowQuality(rate, input.format.sampleRate, input.route)
            if (worse.isNotEmpty()) {
                input.close()
                askToAccept(worse)
                return
            }
        }
        val opened = listened.flatMap { input ->
            val sink = createRecording(file, input.format, depth)
            if (sink is Outcome.Failure) input.close()
            sink.map { plain ->
                val behind = BehindSink(plain, input.format.channels)
                val made = Recorder(input, behind, longestRecording(input.format, depth)) { folder.usableSpace }
                RecordingSession.Take(file, made, behind, depth, input)
            }
        }
        opened.fold(
            onSuccess = { take ->
                recording = depth
                RecordingSession.start(activity, take)
                label(pause, "إيقاف مؤقت", TransportIcon.Sign.PAUSE)
                follow(take.recorder)
                askToNotify()
            },
            onFailure = {
                AppLog.e("Record", "Could not start", it.cause)
                note.text = "الميكروفون ما اتفتحش: ${it.userMessage()}"
            },
        )
    }

    /** Nothing is recorded worse than asked for without a yes. */
    private fun askToAccept(worse: List<String>) {
        AlertDialog.Builder(activity)
            .setTitle("الجودة هتبقى أقل من اللي اخترته")
            .setMessage(worse.joinToString("\n"))
            .setPositiveButton("سجّل برضه") { _, _ -> start(agreed = true) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    /** Without it the recording goes on, but its notification is not seen. Asked once. */
    private fun askToNotify() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (choices.getBoolean("askedToNotify", false)) return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        choices.edit().putBoolean("askedToNotify", true).apply()
        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK_TO_NOTIFY)
    }

    /** As Audacity heads a track: rate, channel and sample format of the file. */
    private fun kind(current: Recorder) = "\u2066${current.format.sampleRate} Hz · ${named(current.format.channels)} · ${recording.label}\u2069"

    private fun togglePause() {
        RecordingSession.togglePause()
        recorder?.let { show(it) }
    }

    private fun ended(done: RecordingSession.Ended) {
        val current = done.take.recorder
        val file = done.take.file
        val result = done.result
        val frames = result.frames
        val failure = result.failure
        recording = done.take.depth
        view.removeCallbacks(tick)
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (frames > 0) last = file
        status.alpha = 1f
        refresh(recording = false)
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
        val changed = current.routeChange?.let { (at, kind) ->
            "\n⚠ المايك اتغيّر عند \u2066${Timebase(current.format.sampleRate).format(at)}\u2069 وبقى ${kind.label}"
        }.orEmpty()
        note.text = (if (failure == null) saved else "$saved — وقف لوحده: ${failure.userMessage()}") + loudest + quiet + how + sides + changed +
            if (result.pauses.isEmpty()) "" else "\nوقفات: ${result.pauses.size} — هتلاقيها علامات في المحرر"
    }

    private fun askToDelete() {
        AlertDialog.Builder(activity)
            .setTitle("تمسح التسجيل؟")
            .setMessage(last?.nameWithoutExtension)
            .setPositiveButton("امسح") { _, _ -> delete() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun delete() {
        last?.let { files.delete(it) }
        last = null
        refresh(recording = false)
        showChoices()
        note.text = "اتمسح"
    }

    /** The list may have renamed or deleted what is shown here. */
    fun reload() {
        if (recorder != null) return
        last = files.all().firstOrNull()
        note.text = last?.let { "آخر تسجيل: ${it.nameWithoutExtension}" }.orEmpty()
        refresh(recording = false)
        showChoices()
    }

    fun onStart() {
        val current = recorder ?: return
        view.removeCallbacks(tick)
        view.post(tick)
        show(current)
    }

    fun onStop() {
        stopMonitor()
        // Nothing to draw for, unseen. Without the service leaving ends it, and saves
        view.removeCallbacks(tick)
        if (!RecordingSession.protected) RecordingSession.stop()
    }

    /** The screen goes; a protected recording does not. */
    fun close() {
        stopMonitor()
        view.removeCallbacks(tick)
        if (RecordingSession.listener === onEnded) RecordingSession.listener = null
        if (!RecordingSession.protected) {
            val worker = RecordingSession.take?.worker
            RecordingSession.stop()
            // A moment for the file to be closed whole
            worker?.join(500)
        }
    }
}
