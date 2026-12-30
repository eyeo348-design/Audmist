package com.audmist.core

import java.io.ByteArrayOutputStream
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeakCacheTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val format = AudioFormat(48000, 2)

    // Long enough to use all three levels, ending with a part of one
    private val frames = 300_001

    private fun peaks(): PeakData {
        val samples = FloatArray(frames * 2) { sin(it * 0.0007f) * ((it / 9000) % 7) / 7f }
        return (extractPeaks(MemoryAudioSource(format, samples)) as Outcome.Success).value
    }

    private fun assertSame(expected: PeakData, actual: PeakData, within: Float) {
        assertEquals(expected.totalFrames, actual.totalFrames)
        for (c in 0 until 2) {
            for (count in listOf(1, 7, 100, 1000)) {
                val a = expected.columns(c, 0, frames.toLong(), count)
                val b = actual.columns(c, 0, frames.toLong(), count)
                assertArrayEquals(a.min, b.min, within)
                assertArrayEquals(a.max, b.max, within)
                assertArrayEquals(a.rms, b.rms, within)
            }
        }
    }

    @Test
    fun aSavedSummaryComesBackTheSame() {
        val cache = PeakCache(temp.newFolder("peaks"))
        val peaks = peaks()

        cache.save("a", peaks)

        assertSame(peaks, cache.load("a")!!, within = 1f / 16_000)
        assertNull(cache.load("b"))
    }

    @Test
    fun aDamagedEntryIsIgnored() {
        val bytes = ByteArrayOutputStream().also { peaks().writeTo(it) }.toByteArray()

        fun read(data: ByteArray) = PeakData.read(data.inputStream(), data.size.toLong())
        assertNotNull(read(bytes))
        assertNull(read(bytes.copyOf(bytes.size - 1)))
        assertNull(read(bytes.copyOf(3)))
        assertNull(read(bytes.copyOf().also { it[0] = 0 }))
        assertNull(read(bytes.copyOf().also { it[8] = 127 })) // an absurd length
    }

    @Test
    fun theOldestAreDroppedFirst() {
        val folder = temp.newFolder("peaks")
        val peaks = peaks()
        val size = ByteArrayOutputStream().also { peaks.writeTo(it) }.size()
        val cache = PeakCache(folder, maxBytes = size * 2L)

        cache.save("old", peaks)
        folder.resolve("old.peaks").setLastModified(1_000_000)
        cache.save("new", peaks)
        folder.resolve("new.peaks").setLastModified(2_000_000)
        cache.save("newest", peaks)

        assertEquals(listOf("new.peaks", "newest.peaks"), folder.list()!!.sorted())
    }
}
