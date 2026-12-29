package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioSource
import com.audmist.core.MemoryAudioSource
import com.audmist.core.Outcome
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ChannelConversionTest {
    private fun mono(vararg samples: Float) = MemoryAudioSource(AudioFormat(8000, 1), samples)

    /** Ordered as L R L R ... */
    private fun stereo(vararg samples: Float) = MemoryAudioSource(AudioFormat(8000, 2), samples)

    private fun AudioSource.read(start: Long = 0, capacity: Int = 8): List<FloatArray> {
        val buffer = AudioBuffer(format, capacity)
        val count = (read(start, buffer) as Outcome.Success).value
        assertEquals(count, buffer.frames)
        return List(format.channels) { buffer.channel(it).copyOf(count) }
    }

    @Test
    fun sameChannelCountIsUntouched() {
        val source = mono(0f)
        assertSame(source, source.withChannels(1))
    }

    @Test
    fun monoIsHeardOnBothSides() {
        val (left, right) = mono(0.25f, -1f).withChannels(2).read()

        assertArrayEquals(floatArrayOf(0.25f, -1f), left, 0f)
        assertArrayEquals(floatArrayOf(0.25f, -1f), right, 0f)
    }

    @Test
    fun stereoIsAveragedOrOneSideKept() {
        val source = stereo(1f, 0f, -0.5f, -0.25f)

        assertArrayEquals(floatArrayOf(0.5f, -0.375f), source.withChannels(1).read()[0], 0f)
        assertArrayEquals(floatArrayOf(1f, -0.5f), source.withChannels(1, MonoMix.LEFT).read()[0], 0f)
        assertArrayEquals(floatArrayOf(0f, -0.25f), source.withChannels(1, MonoMix.RIGHT).read()[0], 0f)
    }

    @Test
    fun positionAndLengthAreKept() {
        val converted = mono(0.1f, 0.2f, 0.3f).withChannels(2)

        assertEquals(3L, converted.totalFrames)
        assertArrayEquals(floatArrayOf(0.2f), converted.read(start = 1, capacity = 1)[0], 0f)
        assertArrayEquals(floatArrayOf(), converted.read(start = 3)[0], 0f)
    }
}
