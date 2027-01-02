package com.audmist.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.audmist.audio.createRecording
import com.audmist.audio.openMicrophone
import com.audmist.core.AppError
import com.audmist.core.AppLog
import com.audmist.core.Outcome
import com.audmist.core.Recorder
import com.audmist.core.Timebase
import com.audmist.core.flatMap
import com.audmist.core.fold
import com.audmist.core.map
import com.audmist.ui.LevelMeterView
import com.audmist.ui.Palette
import com.audmist.ui.Type
import com.audmist.ui.userMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private const val ASK_TO_RECORD = 10
private const val METER_MILLIS = 50L

/** Temporary tool for debug builds, until recording has its screen: records and hands the file to the editor. */
class RecordTest(private val activity: Activity, private val player: PlayTest) {
    private val folder = File(activity.filesDir, "recordings")

    private var recorder: Recorder? = null
    private var worker: Thread? = null

    /** The one just made, or found from before. */
    private var last: File? = null

    val button = Button(activity).apply {
        text = "تسجيل صوت"
        setOnClickListener { record() }
    }

    private val status = TextView(activity).apply {
        textSize = Type.HEADLINE
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        fontFeatureSettings = "tnum"
    }
    private val note = TextView(activity).apply {
        textSize = Type.BODY
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        setPadding(24, 8, 24, 8)
    }
    private val meter = LevelMeterView(activity)
    private val processed = CheckBox(activity).apply {
        text = "خلّي الموبايل يعالج الصوت (كتم الضوضاء بتاعه)"
        textSize = Type.BODY
    }
    private val pause = button("إيقاف مؤقت") { togglePause() }
    private val stop = button("إنهاء وحفظ") { recorder?.stop() }
    private val open = button("افتحه في المحرر") { last?.let { player.openFile(Uri.fromFile(it)) } }
    private val delete = button("امسح التسجيل") { delete() }
    private val settings = button("إعدادات التطبيق") {
        activity.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
        )
    }

    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        for (view in listOf(status, meter, note, pause, stop, open, delete, settings, processed)) addView(view)
    }

    private val tick = object : Runnable {
        override fun run() {
            val current = recorder ?: return
            show(current)
            panel.postDelayed(this, METER_MILLIS)
        }
    }

    init {
        show(recording = false)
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
        for (view in listOf(status, meter, pause, stop)) view.visibility = if (recording) View.VISIBLE else View.GONE
        for (view in listOf(open, delete)) view.visibility = if (!recording && last != null) View.VISIBLE else View.GONE
        settings.visibility = View.GONE
    }

    private fun show(current: Recorder) {
        status.text = Timebase(current.format.sampleRate).format(current.frames)
        status.setTextColor(if (current.paused) Palette.TEXT_DIM else Palette.REMOVES)
        val peaks = current.takePeaks()
        // Clipping of the input is a little under the top of the meter's scale
        meter.show(FloatArray(peaks.size) { if (peaks[it] >= com.audmist.core.CLIP_LEVEL) 1f else peaks[it] })
        note.text = when {
            current.silent -> "مفيش أي صوت داخل: ممكن مكالمة أو تطبيق تاني ماسك الميكروفون"
            current.paused -> "متوقف مؤقتًا"
            current.clipped -> "الصوت تشبّع: ابعد الموبايل شوية"
            else -> "بيسجل… متخرجش من التطبيق"
        }
    }

    private fun record() {
        panel.visibility = View.VISIBLE
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_TO_RECORD)
            return
        }
        start()
    }

    fun onPermission(requestCode: Int, results: IntArray) {
        if (requestCode != ASK_TO_RECORD) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            start()
            return
        }
        note.text = "من غير إذن الميكروفون مفيش تسجيل"
        // Android stops asking after a refusal or two: only the settings are left
        if (!activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            settings.visibility = View.VISIBLE
        }
    }

    private fun start() {
        if (recorder != null) return
        player.hush()
        folder.mkdirs()
        val name = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())
        val file = File(folder, "تسجيل $name.wav")
        val opened = openMicrophone(activity, processed.isChecked).flatMap { input ->
            val sink = createRecording(file, input.format)
            if (sink is Outcome.Failure) input.close()
            sink.map { Recorder(input, it) { folder.usableSpace } }
        }
        opened.fold(
            onSuccess = { made ->
                recorder = made
                meter.reset()
                pause.text = "إيقاف مؤقت"
                show(recording = true)
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                worker = thread(name = "record") {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
                    val result = made.run()
                    activity.runOnUiThread { ended(file, made, result.frames, result.failure) }
                }
                panel.post(tick)
            },
            onFailure = {
                AppLog.e("Record", "Could not start", it.cause)
                note.text = "الميكروفون ما اتفتحش: ${it.userMessage()}"
            },
        )
    }

    private fun togglePause() {
        val current = recorder ?: return
        current.paused = !current.paused
        pause.text = if (current.paused) "كمّل التسجيل" else "إيقاف مؤقت"
    }

    private fun ended(file: File, current: Recorder, frames: Long, failure: AppError?) {
        recorder = null
        worker = null
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (frames == 0L) file.delete() else last = file
        show(recording = false)
        val length = Timebase(current.format.sampleRate).format(frames)
        val saved = if (frames == 0L) "مفيش حاجة اتسجلت" else "اتحفظ $length"
        note.text = if (failure == null) saved else "$saved — وقف لوحده: ${failure.userMessage()}"
        failure?.let { AppLog.e("Record", "Ended early", it.cause) }
        AppLog.i("Record", "Recorded $frames frames")
    }

    private fun delete() {
        last?.delete()
        last = null
        show(recording = false)
        note.text = "اتمسح"
    }

    /** Recording behind other apps needs a service of its own, not made yet: leaving saves it. */
    fun onStop() {
        recorder?.stop()
    }

    fun close() {
        recorder?.stop()
        // A moment for the file to be closed whole
        worker?.join(500)
    }
}
