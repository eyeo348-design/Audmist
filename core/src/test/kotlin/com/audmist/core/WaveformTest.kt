package com.audmist.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WaveformTest {
    private val format = AudioFormat(48000, 1)

    @Test
    fun theGridMovesByWholeColumns() {
        val grid = ColumnGrid(Viewport(1000.0, 100.0), 10)
        assertEquals(1000L, grid.startFrame)
        assertEquals(2200L, grid.endFrame)
        assertEquals(grid, ColumnGrid(Viewport(1099.0, 100.0), 10))
    }

    @Test
    fun columnsFromSamplesAreExact() {
        val buffer = AudioBuffer(format, 4)
        buffer.frames = 4
        floatArrayOf(0.5f, -0.5f, 0.25f, 1f).copyInto(buffer.channel(0))
        val window = SampleWindow(100, buffer)

        val columns = window.columns(0, ColumnGrid(Viewport(100.0, 2.0), 1))

        assertArrayEquals(floatArrayOf(-0.5f, 0.25f, 0f), columns.min, 0f)
        assertArrayEquals(floatArrayOf(0.5f, 1f, 0f), columns.max, 0f)
        assertEquals(0.5f, columns.rms[0], 0f)
    }

    @Test
    fun aPartialSummaryCoversWhatWasRead() {
        val source = MemoryAudioSource(format, FloatArray(100_000) { 0.5f })
        val seen = mutableListOf<PeakData>()

        val whole = extractPeaks(source, partialEveryNanos = 0, onPartial = { seen += it })

        val first = seen.first()
        assertEquals(16_384L, first.totalFrames)
        val columns = first.columns(0, 0, 32_768, 2)
        assertEquals(0.5f, columns.max[0], 0f)
        assertEquals(0f, columns.max[1], 0f)
        // Parts end on whole buckets of 256 frames; the result has the rest
        assertEquals(99_840L, seen.last().totalFrames)
        assertEquals(100_000L, (whole as Outcome.Success).value.totalFrames)
    }
}
