package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.TextView
import com.audmist.core.extractPeaks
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

    fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK) return
        button.isEnabled = false
        result.text = "جاري فك الترميز..."
        thread(name = "decode-test") {
            val message = decode(uri)
            AppLog.i("DecodeTest", message)
            activity.runOnUiThread {
                result.text = message
                button.isEnabled = true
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
        if (extractPeaks(source) !is Outcome.Success) return "فشل استخراج القمم"
        return "استخراج القمم: ${(System.currentTimeMillis() - started) / 1000.0} ث"
    }

    private fun decode(uri: Uri): String {
        val wav = File(activity.cacheDir, "decode-test.wav")
        val started = System.currentTimeMillis()
        return outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
            .flatMap { file -> file.use { openAudio(it, wav) } }
            .fold(
                onSuccess = { audio ->
                    val how = if (audio.wasDecoded) "فك ترميز" else "قراءة مباشرة"
                    audio.source.use {
                        val length = Timebase(it.format.sampleRate).format(it.totalFrames)
                        val took = (System.currentTimeMillis() - started) / 1000.0
                        "${it.format.sampleRate} Hz، قنوات: ${it.format.channels}\n" +
                            "المدة: $length (${it.totalFrames} عينة)\n$how: $took ث\n" +
                            timeResampling(it) + "\n" + timePeaks(it) +
                            if (audio.isIncomplete) "\nتنبيه: الملف شكله ناقص، اتفتح الجزء السليم بس." else ""
                    }
                },
                onFailure = { it.userMessage() },
            )
            .also { wav.delete() }
    }
}
