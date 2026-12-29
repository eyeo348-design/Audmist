package com.audmist.audio

import com.audmist.core.AudioFormat
import com.audmist.core.MemoryAudioSource
import com.audmist.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

class PeakExtractionTest {
    @Test
    fun readsTheWholeSourceWithChannelsApart() {
        // Left stays at 0.25, right is silent except for its very last sample
        val interleaved = FloatArray(80_000) { if (it % 2 == 0) 0.25f else 0f }
        interleaved[79_999] = -0.5f
        val source = MemoryAudioSource(AudioFormat(48000, 2), interleaved)
        var progress = 0f

        val peaks = (extractPeaks(source, onProgress = { progress = it }) as Outcome.Success).value

        assertEquals(40_000L, peaks.totalFrames)
        assertEquals(0.25f, peaks.columns(0, 0, 40_000, 1).max[0], 0f)
        assertEquals(-0.5f, peaks.columns(1, 0, 40_000, 1).min[0], 0f)
        assertEquals(1f, progress, 0f)
    }
}
