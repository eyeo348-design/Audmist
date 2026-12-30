package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.audmist.core.extractPeaks
import com.audmist.audio.ImportedAudio
import com.audmist.audio.openAudio
import com.audmist.core.resampledTo
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.PROJECT_SAMPLE_RATE
import com.audmist.core.Timebase
import com.audmist.core.AppLog
import com.audmist.core.fold
import com.audmist.ui.userMessage
import com.audmist.core.outcomeOf
import com.audmist.core.flatMap
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.concurrent.thread

private const val PICK_AUDIO = 1

/** Temporary tool for debug builds: opens a picked audio or video file and shows the result. */
class DecodeTest(private val activity: Activity) {
    val result = TextView(activity).apply { setPadding(24, 8, 24, 8) }
    val button = Button(activity).apply {
        text = "اختبار فك الترميز"
        setOnClickListener {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                // Video is allowed too: only its sound is decoded
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg", "video/mp4"))
            activity.startActivityForResult(pick, PICK_AUDIO)
        }
    }

    val formatsButton = Button(activity).apply {
        text = "اختبار كل الصيغ"
        setOnClickListener {
            isEnabled = false
            result.text = "جاري الاختبار..."
            thread(name = "format-check") {
                val message = checkAllFormats(activity.applicationContext)
                activity.runOnUiThread {
                    result.text = message
                    isEnabled = true
                }
            }
        }
    }

    private val cancelled = AtomicBoolean()
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val cancelButton = Button(activity).apply {
        text = "إلغاء"
        setOnClickListener { cancelled.set(true) }
    }

    /** Shown only while a file is being decoded. */
    val progress = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(bar)
        addView(cancelButton)
    }

    /** A screen that is gone must not keep a decoding running. */
    fun close() {
        cancelled.set(true)
    }

    fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK) return
        button.isEnabled = false
        formatsButton.isEnabled = false
        cancelled.set(false)
        bar.progress = 0
        progress.visibility = View.VISIBLE
        // A sleeping screen slows the phone down and spoils the measurement
        progress.keepScreenOn = true
        result.text = "جاري فك الترميز..."
        thread(name = "decode-test") {
            val message = try {
                decode(uri)
            } catch (e: CancellationException) {
                "اتلغى."
            }
            AppLog.i("DecodeTest", message)
            activity.runOnUiThread {
                result.text = message
                progress.visibility = View.GONE
                button.isEnabled = true
                formatsButton.isEnabled = true
            }
        }
    }

    /** Converts the first minute, to see how fast this phone does it. */
    private fun timeResampling(source: AudioSource): String {
        val rate = source.format.sampleRate
        if (rate == PROJECT_SAMPLE_RATE) return "التحويل لـ $PROJECT_SAMPLE_RATE: مش محتاج"
        val started = System.currentTimeMillis()
        // Not closed here: it shares the source, which the caller closes
        val converted = source.resampledTo(PROJECT_SAMPLE_RATE)
        val block = AudioBuffer(converted.format, 4096)
        val end = minOf(converted.totalFrames, 60L * PROJECT_SAMPLE_RATE)
        var position = 0L
        while (position < end) {
            if (cancelled.get()) throw CancellationException()
            val read = converted.read(position, block)
            if (read !is Outcome.Success) return "فشل التحويل"
            position += read.value
        }
        val took = (System.currentTimeMillis() - started) / 1000.0
        val seconds = position / PROJECT_SAMPLE_RATE
        return "تحويل $seconds ث لـ $PROJECT_SAMPLE_RATE: $took ث"
    }

    private fun timePeaks(source: AudioSource): String {
        val started = System.currentTimeMillis()
        if (extractPeaks(source, cancelled::get) !is Outcome.Success) return "فشل استخراج القمم"
        return "استخراج القمم: ${(System.currentTimeMillis() - started) / 1000.0} ث"
    }

    /** Called for every decoded block, so the screen is only updated now and then. */
    private fun progressReporter(started: Long): (Float) -> Unit {
        var shown = 0L
        return report@{ done ->
            val now = System.currentTimeMillis()
            if (now - shown < 250) return@report
            shown = now
            val percent = (done * 100).toInt()
            // Too early for a fair guess before a few percent
            val left = if (done > 0.05f) "، باقي ${((now - started) * (1 - done) / done / 1000).toInt()} ث" else ""
            activity.runOnUiThread {
                bar.progress = percent
                result.text = "جاري فك الترميز... $percent%$left"
            }
        }
    }

    private fun decodeReport(audio: ImportedAudio, seconds: Double, took: Double): String {
        val timings = audio.timings ?: return "قراءة مباشرة: $took ث"
        val speed = if (took > 0) (seconds / took * 10).toInt() / 10.0 else 0.0
        return "فك ترميز: $took ث (أسرع من التشغيل $speed مرة)\n" +
            "القراءة (مع الفك في نفس الوقت) ${timings.readMillis / 1000.0} ث، " +
            "كتابة ${timings.writeMillis / 1000.0} ث"
    }

    private fun decode(uri: Uri): String {
        val wav = File(activity.cacheDir, "decode-test.wav")
        val started = System.currentTimeMillis()
        return try {
            outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
                .flatMap { file ->
                    file.use { openAudio(it, wav, cancelled::get, progressReporter(started)) }
                }
                .fold(
                    onSuccess = { audio ->
                        val took = (System.currentTimeMillis() - started) / 1000.0
                        audio.source.use {
                            val length = Timebase(it.format.sampleRate).format(it.totalFrames)
                            val seconds = it.totalFrames.toDouble() / it.format.sampleRate
                            "${it.format.sampleRate} Hz، قنوات: ${it.format.channels}\n" +
                                "المدة: $length\n" + decodeReport(audio, seconds, took) + "\n" +
                                timeResampling(it) + "\n" + timePeaks(it) +
                                if (audio.isIncomplete) "\nتنبيه: الملف شكله ناقص، اتفتح الجزء السليم بس." else ""
                        }
                    },
                    onFailure = { it.userMessage() },
                )
        } finally {
            wav.delete()
        }
    }
}
