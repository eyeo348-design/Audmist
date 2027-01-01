package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareTest {
    private val plain = Clip(1, 1, FrameRange(0, 100), 0)

    @Test
    fun onlyTheProcessingIsTakenOff() {
        val worked = plain.copy(position = 40, gainDb = -6f, fadeIn = 10, isSilent = true, ramps = listOf(Ramp(0, 50, true)))

        assertEquals(plain.copy(position = 40), worked.unprocessed())
    }

    @Test
    fun insertedSilenceStaysSilentAndACutAloneIsNothingToCompare() {
        val gap = plain.copy(isSilent = true, extras = mapOf(INSERTED_SILENCE_KEY to "true"))

        assertTrue(gap.unprocessed().isSilent)
        assertFalse(listOf(gap, plain.copy(position = 100, range = FrameRange(50, 90))).isProcessed())
        assertTrue(listOf(plain.copy(isSilent = true)).isProcessed())
    }

    @Test
    fun theSwitchChangesWhatIsReadNotWhere() {
        val format = AudioFormat(48_000, 1)
        val both = SwitchSource(MemoryAudioSource(format, FloatArray(4) { 0.5f }), MemoryAudioSource(format, FloatArray(4) { 1f }))
        val buffer = AudioBuffer(format, 4)

        both.read(0, buffer)
        assertEquals(0.5f, buffer.channel(0)[0], 0f)
        both.useOther = true
        both.read(0, buffer)
        assertEquals(1f, buffer.channel(0)[0], 0f)
    }
}
