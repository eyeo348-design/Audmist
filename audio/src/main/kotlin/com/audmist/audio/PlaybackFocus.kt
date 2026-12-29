package com.audmist.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.audmist.core.AppLog

/**
 * Shares the speaker with the rest of the phone. A call or a voice message
 * pauses playback and it comes back afterwards; another player taking over
 * pauses it for good. Short notification sounds only lower the volume, which
 * Android does by itself. Use from the main thread.
 */
class PlaybackFocus(
    context: Context,
    private val pause: () -> Unit,
    private val resume: () -> Unit,
) {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var held = false

    /** True while paused by something that will give the speaker back. */
    var isInterrupted = false
        private set

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener { change -> changed(change) }
        .build()

    /** Call when playing starts. False when the phone says no, as during a call. */
    fun acquire(): Boolean {
        if (held && !isInterrupted) return true
        held = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        isInterrupted = false
        return held
    }

    fun release() {
        isInterrupted = false
        if (held) manager.abandonAudioFocusRequest(request)
        held = false
    }

    private fun changed(change: Int) {
        AppLog.i("Focus", "Audio focus changed: $change")
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                isInterrupted = true
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                release()
                pause()
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (isInterrupted) {
                isInterrupted = false
                resume()
            }
        }
    }
}
