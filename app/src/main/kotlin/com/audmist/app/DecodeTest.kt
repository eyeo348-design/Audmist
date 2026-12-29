package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.TextView
import com.audmist.audio.openAudio
import com.audmist.core.AppLog
import com.audmist.core.fold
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

    private fun decode(uri: Uri): String {
        val wav = File(activity.cacheDir, "decode-test.wav")
        val started = System.currentTimeMillis()
        return outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
            .flatMap { file -> file.use { openAudio(it, wav) } }
            .fold(
                onSuccess = { audio ->
                    val how = if (audio.wasDecoded) "فك ترميز" else "قراءة مباشرة"
                    audio.source.use {
                        val seconds = it.format.framesToMillis(it.totalFrames) / 1000.0
                        val took = (System.currentTimeMillis() - started) / 1000.0
                        "${it.format.sampleRate} Hz، قنوات: ${it.format.channels}\n" +
                            "المدة: $seconds ث\n$how: $took ث"
                    }
                },
                onFailure = { "فشل: ${it.javaClass.simpleName}" },
            )
            .also { wav.delete() }
    }
}
