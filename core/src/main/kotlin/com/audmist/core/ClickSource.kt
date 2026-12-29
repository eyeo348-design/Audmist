package com.audmist.core

import kotlin.math.PI
import kotlin.math.sin

/**
 * A short beep at the start of every second, made as it is read. Used to check
 * that what is shown and what is heard happen together.
 */
class ClickSource(seconds: Int = 60, private val sampleRate: Int = PROJECT_SAMPLE_RATE) : AudioSource {
    override val format = AudioFormat(sampleRate, 1)
    override val totalFrames = seconds.toLong() * sampleRate
    private val beep = sampleRate / 50L // 20 ms

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        buffer.frames = 0
        return outcomeOf {
            require(startFrame >= 0 && buffer.format == format) { "Bad read request" }
            val count = (totalFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
            val target = buffer.channel(0)
            for (i in 0 until count) {
                val into = (startFrame + i) % sampleRate
                target[i] = if (into < beep) (0.6 * sin(2 * PI * 1000 * into / sampleRate)).toFloat() else 0f
            }
            buffer.frames = count
            count
        }
    }

    override fun close() = Unit
}
