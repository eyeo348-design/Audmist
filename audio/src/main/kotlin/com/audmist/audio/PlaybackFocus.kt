package com.audmist.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.audmist.core.AppLog
import com.audmist.core.FocusKeeper

/**
 * Asks Android for the speaker; [FocusKeeper] holds the rules. A call or a
 * voice message pauses playback and it comes back afterwards; another player
 * taking over pauses it for good. Short notification sounds only lower the
 * volume, which Android does by itself. Use from the main thread.
 */
class PlaybackFocus(
    context: Context,
    pause: () -> Unit,
    resume: () -> Unit,
) {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener { change -> changed(change) }
        .build()

    private val keeper = FocusKeeper(
        request = { manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED },
        abandon = { manager.abandonAudioFocusRequest(request) },
        pause = pause,
        resume = resume,
    )

    val isInterrupted: Boolean get() = keeper.isInterrupted

    fun acquire(): Boolean = keeper.acquire()

    fun release() = keeper.release()

    private fun changed(change: Int) {
        AppLog.i("Focus", "Audio focus changed: $change")
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> keeper.lost(forGood = false)
            AudioManager.AUDIOFOCUS_LOSS -> keeper.lost(forGood = true)
            AudioManager.AUDIOFOCUS_GAIN -> keeper.regained()
        }
    }
}
