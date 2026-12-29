package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.TextView
import com.audmist.audio.decodeToWav
import com.audmist.core.AppLog
import com.audmist.core.fold
import com.audmist.core.outcomeOf
import com.audmist.core.flatMap
import java.io.File
import kotlin.concurrent.thread

private const val PICK_MP3 = 1

/** Temporary tool for debug builds: decodes a picked MP3 and shows the result. */
class Mp3Test(private val activity: Activity) {
    val result = TextView(activity).apply { setPadding(24, 8, 24, 8) }
    val button = Button(activity).apply {
        text = "اختبار MP3"
        setOnClickListener {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/mpeg")
            activity.startActivityForResult(pick, PICK_MP3)
        }
    }

    fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != PICK_MP3 || resultCode != Activity.RESULT_OK) return
        button.isEnabled = false
        result.text = "جاري فك الترميز..."
        thread(name = "mp3-test") {
            val message = decode(uri)
            AppLog.i("Mp3Test", message)
            activity.runOnUiThread {
                result.text = message
                button.isEnabled = true
            }
        }
    }

    private fun decode(uri: Uri): String {
        val wav = File(activity.cacheDir, "mp3-test.wav")
        val started = System.currentTimeMillis()
        return outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
            .flatMap { file -> file.use { decodeToWav(it.fileDescriptor, wav) } }
            .fold(
                onSuccess = { source ->
                    source.use {
                        val seconds = it.format.framesToMillis(it.totalFrames) / 1000.0
                        val took = (System.currentTimeMillis() - started) / 1000.0
                        "${it.format.sampleRate} Hz، قنوات: ${it.format.channels}\n" +
                            "المدة: $seconds ث\nزمن فك الترميز: $took ث"
                    }
                },
                onFailure = { "فشل: ${it.javaClass.simpleName}" },
            )
            .also { wav.delete() }
    }
}
