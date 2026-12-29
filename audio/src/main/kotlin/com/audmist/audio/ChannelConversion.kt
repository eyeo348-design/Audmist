package com.audmist.audio

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioSource
import com.audmist.core.Outcome

/** How a stereo source becomes mono. */
enum class MonoMix {
    /** Both sides at half level, so the result never clips. */
    AVERAGE,

    /** One side only, for recordings where the voice reached a single microphone. */
    LEFT,
    RIGHT,
}

/**
 * This source heard as mono (1) or stereo (2), converted as it is read, so the
 * original stays untouched. Mono becomes the same sound on both sides.
 * [mix] is only used when going from stereo to mono.
 *
 * Returns the source itself when it already has [channels]. Closing the result
 * closes this source.
 */
fun AudioSource.withChannels(channels: Int, mix: MonoMix = MonoMix.AVERAGE): AudioSource =
    if (channels == format.channels) this else RemixedSource(this, channels, mix)

private class RemixedSource(
    private val source: AudioSource,
    channels: Int,
    private val mix: MonoMix,
) : AudioSource {
    override val format = AudioFormat(source.format.sampleRate, channels)
    override val totalFrames get() = source.totalFrames

    private var input: AudioBuffer? = null

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        buffer.frames = 0
        if (buffer.format != format) {
            return Outcome.Failure(
                AppError.Unexpected(IllegalArgumentException("Buffer format differs from source format")),
            )
        }
        // Must match the caller's capacity, so that no more than that is read
        val block = input?.takeIf { it.capacity == buffer.capacity }
            ?: AudioBuffer(source.format, buffer.capacity).also { input = it }

        val result = source.read(startFrame, block)
        if (result is Outcome.Failure) return result

        val count = block.frames
        if (format.channels == 2) {
            val mono = block.channel(0)
            mono.copyInto(buffer.channel(0), 0, 0, count)
            mono.copyInto(buffer.channel(1), 0, 0, count)
        } else {
            val left = block.channel(0)
            val right = block.channel(1)
            val target = buffer.channel(0)
            when (mix) {
                MonoMix.AVERAGE -> for (i in 0 until count) target[i] = (left[i] + right[i]) * 0.5f
                MonoMix.LEFT -> left.copyInto(target, 0, 0, count)
                MonoMix.RIGHT -> right.copyInto(target, 0, 0, count)
            }
        }
        buffer.frames = count
        return Outcome.Success(count)
    }

    override fun close() = source.close()
}
