package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSourceTest {
    private val format = AudioFormat(44_100, 2)
    // 5 frames: left = 0..4, right = -0..-4
    private val source = MemoryAudioSource(format, FloatArray(10) { if (it % 2 == 0) (it / 2).toFloat() else -(it / 2).toFloat() })

    @Test
    fun readsFromAnyPositionAndStopsAtTheEnd() {
        val buffer = AudioBuffer(format, capacity = 2)
        assertEquals(Outcome.Success(2), source.read(2, buffer))
        assertEquals(3f, buffer.channel(0)[1], 0f)
        assertEquals(-3f, buffer.channel(1)[1], 0f)

        assertEquals(Outcome.Success(1), source.read(4, buffer))
        assertEquals(Outcome.Success(0), source.read(100, buffer))
        assertEquals(0, buffer.frames)
    }

    @Test
    fun wrongUseReturnsAFailureAndAnEmptyBuffer() {
        val mono = AudioBuffer(AudioFormat(44_100, 1), capacity = 2)
        assertTrue(source.read(0, mono) is Outcome.Failure)
        assertEquals(0, mono.frames)

        source.close()
        assertTrue(source.read(0, AudioBuffer(format, 2)) is Outcome.Failure)
    }
}
