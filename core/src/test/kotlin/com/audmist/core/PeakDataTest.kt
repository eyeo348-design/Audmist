package com.audmist.core

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeakDataTest {
    private val mono = AudioFormat(48000, 1)

    private fun peaks(samples: FloatArray, blockSize: Int = 1000): PeakData {
        val builder = PeakData.Builder(1, samples.size.toLong())
        val block = AudioBuffer(mono, blockSize)
        var position = 0
        while (position < samples.size) {
            val count = minOf(blockSize, samples.size - position)
            samples.copyInto(block.channel(0), 0, position, position + count)
            block.frames = count
            builder.add(block)
            position += count
        }
        return builder.build()
    }

    @Test
    fun keepsMinimumMaximumAndLoudness() {
        val samples = FloatArray(512) { if (it % 2 == 0) 0.5f else -0.5f }
        samples[300] = 0.75f

        val columns = peaks(samples).columns(0, 0, 512, 2)

        assertEquals(0.5f, columns.max[0], 0f)
        assertEquals(-0.5f, columns.min[0], 0f)
        assertEquals(0.5f, columns.rms[0], 1e-6f)
        assertEquals(0.75f, columns.max[1], 0f)
    }

    @Test
    fun zoomingOutGivesTheSameAnswerAsTheSamples() {
        // Long enough to use the coarse level, and ending with a partial bucket
        val samples = FloatArray(200_001) { 0.25f }
        samples[70_000] = -0.9f
        samples[200_000] = 0.8f

        val column = peaks(samples).columns(0, 0, samples.size.toLong(), 1)

        assertEquals(-0.9f, column.min[0], 0f)
        assertEquals(0.8f, column.max[0], 0f)
        val expected = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size).toFloat()
        assertEquals(expected, column.rms[0], 1e-5f)
    }

    @Test
    fun columnsPastTheEndAreSilent() {
        val columns = peaks(FloatArray(256) { 0.5f }).columns(0, 0, 512, 2)

        assertEquals(0.5f, columns.max[0], 0f)
        assertEquals(0f, columns.max[1], 0f)
    }

    @Test
    fun fullScaleIsMarked() {
        val samples = FloatArray(512)
        samples[0] = Samples.fromInt16(Short.MAX_VALUE)
        val columns = peaks(samples).columns(0, 0, 512, 2)

        assertTrue(columns.isClipped(0))
        assertFalse(columns.isClipped(1))
    }

    @Test
    fun emptySoundHasSilentColumns() {
        assertEquals(0f, peaks(FloatArray(0)).columns(0, 0, 100, 4).max[3], 0f)
    }
}
