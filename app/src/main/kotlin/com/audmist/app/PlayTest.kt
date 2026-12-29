package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.audmist.audio.openAudio
import com.audmist.audio.openAudioOutput
import com.audmist.core.AppLog
import com.audmist.core.AudioOutput
import com.audmist.core.Samples
import com.audmist.core.Timebase
import com.audmist.core.flatMap
import com.audmist.core.fold
import com.audmist.core.outcomeOf
import com.audmist.core.play
import com.audmist.ui.userMessage
import java.io.File
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException

private const val PICK_FOR_PLAY = 2
private const val METER_FLOOR_DB = -48f

/** Temporary tool for debug builds: plays a picked file. */
class PlayTest(private val activity: Activity) {
    /** One playback, so that stopping one never touches the next. */
    private class Session {
        @Volatile var stopped = false
        @Volatile var paused = false
        var output: AudioOutput? = null // guarded by the session

        @Synchronized
        fun stop() {
            stopped = true
            output?.stop()
        }

        @Synchronized
        fun setPause(value: Boolean) {
            paused = value
            if (value) output?.pause() else output?.resume()
        }

        @Synchronized
        fun attach(value: AudioOutput) {
            output = value
            if (stopped) value.stop() else if (paused) value.pause()
        }
    }

    private var session: Session? = null

    val button = Button(activity).apply {
        text = "تشغيل ملف"
        setOnClickListener {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg", "video/mp4"))
            activity.startActivityForResult(pick, PICK_FOR_PLAY)
        }
    }

    private val time = TextView(activity).apply { setPadding(24, 8, 24, 8) }
    private val meter = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val pauseButton = Button(activity).apply {
        setOnClickListener {
            val current = session ?: return@setOnClickListener
            current.setPause(!current.paused)
            text = if (current.paused) "استئناف" else "إيقاف مؤقت"
        }
    }
    private val stopButton = Button(activity).apply {
        text = "إيقاف"
        setOnClickListener { stop() }
    }

    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(time)
        addView(meter)
        addView(LinearLayout(activity).apply {
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(pauseButton, half)
            addView(stopButton, half)
        })
    }

    fun stop() {
        session?.stop()
    }

    fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != PICK_FOR_PLAY || resultCode != Activity.RESULT_OK) return
        stop()
        val current = Session().also { session = it }
        pauseButton.text = "إيقاف مؤقت"
        panel.visibility = View.VISIBLE
        panel.keepScreenOn = true
        time.text = "جاري التجهيز..."
        meter.progress = 0
        thread(name = "playback") {
            val message = try {
                playFile(uri, current)
            } catch (e: CancellationException) {
                null
            }
            activity.runOnUiThread {
                // A newer playback owns the screen
                if (session !== current) return@runOnUiThread
                panel.keepScreenOn = false
                meter.progress = 0
                if (message == null) panel.visibility = View.GONE else time.text = message
            }
        }
    }

    /** Returns what to leave on screen, or null to hide the player. */
    private fun playFile(uri: Uri, current: Session): String? {
        // Its own file: an older playback may still be closing
        val wav = File.createTempFile("play", ".wav", activity.cacheDir)
        return try {
            outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
                .flatMap { file -> file.use { openAudio(it, wav, { current.stopped }) } }
                .flatMap { audio ->
                    audio.source.use { source ->
                        openAudioOutput(source.format).flatMap { output ->
                            output.use {
                                current.attach(it)
                                val timebase = Timebase(source.format.sampleRate)
                                val total = timebase.format(source.totalFrames)
                                play(source, it, isStopped = { current.stopped }) { position, peak ->
                                    show(current, "${timebase.format(position)} / $total", peak)
                                }
                            }
                        }
                    }
                }
                .fold(
                    onSuccess = { null },
                    onFailure = {
                        AppLog.e("PlayTest", "Playback failed", it.cause)
                        it.userMessage()
                    },
                )
        } finally {
            wav.delete()
        }
    }

    private fun show(current: Session, position: String, peak: Float) {
        val decibels = Samples.toDecibels(peak).coerceIn(METER_FLOOR_DB, 0f)
        activity.runOnUiThread {
            if (session !== current || current.stopped) return@runOnUiThread
            time.text = position
            meter.progress = ((1 - decibels / METER_FLOOR_DB) * 100).toInt()
        }
    }
}
