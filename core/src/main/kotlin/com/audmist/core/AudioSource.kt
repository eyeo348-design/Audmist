package com.audmist.core

import java.io.Closeable

/**
 * Audio that can be read piece by piece from any position. Playback, the
 * waveform and export all read through this, so long files never sit in memory.
 *
 * Implementations are not thread-safe: give each reader its own source.
 * Never call [read] on the UI thread.
 */
interface AudioSource : Closeable {
    val format: AudioFormat

    /** Length in frames. An estimate while the sound is still being decoded. */
    val totalFrames: Long

    /**
     * How far it can be read now. Less than [totalFrames] only while the sound
     * is still being decoded; readers wait for the rest.
     */
    val readyFrames: Long get() = totalFrames

    /**
     * Fills [buffer] from [startFrame] and sets [AudioBuffer.frames].
     * Returns the number of frames read: less than the capacity near the end,
     * 0 at or past the end. After a failure the buffer holds no frames.
     * [buffer] must have the same [format].
     */
    fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int>
}

/** A source backed by memory, for short sounds and tests. */
class MemoryAudioSource(
    override val format: AudioFormat,
    private val interleaved: FloatArray,
) : AudioSource {
    init {
        require(interleaved.size % format.channels == 0) { "Incomplete last frame" }
    }

    override val totalFrames: Long = (interleaved.size / format.channels).toLong()

    private var closed = false

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        buffer.frames = 0
        return outcomeOf {
            check(!closed) { "Source is closed" }
            require(startFrame >= 0) { "Negative position: $startFrame" }
            require(buffer.format == format) { "Buffer format differs from source format" }

            val count = (totalFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
            buffer.frames = count
            val offset = startFrame.coerceAtMost(totalFrames).toInt() * format.channels
            for (c in 0 until format.channels) {
                val target = buffer.channel(c)
                for (i in 0 until count) target[i] = interleaved[offset + i * format.channels + c]
            }
            count
        }
    }

    override fun close() {
        closed = true
    }
}
