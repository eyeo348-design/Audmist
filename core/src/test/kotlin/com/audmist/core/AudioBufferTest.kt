package com.audmist.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioBufferTest {
    private val stereo = AudioFormat(48_000, 2)

    @Test
    fun interleavedRoundTripKeepsChannelsApart() {
        val input = floatArrayOf(0.1f, -0.1f, 0.2f, -0.2f)
        val buffer = AudioBuffer(stereo, capacity = 8)
        buffer.readInterleaved(input)

        assertEquals(2, buffer.frames)
        assertEquals(0.2f, buffer.channel(0)[1], 0f)
        assertEquals(-0.2f, buffer.channel(1)[1], 0f)

        val output = FloatArray(4)
        buffer.writeInterleaved(output)
        assertArrayEquals(input, output, 0f)
    }

    @Test
    fun peakIgnoresFramesThatAreNotValid() {
        val buffer = AudioBuffer(stereo, capacity = 4)
        buffer.channel(0)[0] = -0.5f
        buffer.channel(0)[3] = 0.9f
        buffer.frames = 1
        assertEquals(0.5f, buffer.peak(0), 0f)
    }

    @Test
    fun timeIsConvertedByFrames() {
        assertEquals(1500L, stereo.framesToMillis(72_000))
        assertEquals(72_000L, stereo.millisToFrames(1500))
    }

    @Test
    fun invalidValuesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { AudioFormat(48_000, 6) }
        assertThrows(IllegalArgumentException::class.java) { AudioBuffer(stereo, 4).frames = 5 }
    }
}
