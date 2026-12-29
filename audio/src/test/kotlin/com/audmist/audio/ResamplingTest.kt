package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioSource
import com.audmist.core.MemoryAudioSource
import com.audmist.core.Outcome
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ResamplingTest {
    private fun tone(rate: Int, hertz: Double, frames: Int) =
        FloatArray(frames) { (0.5 * sin(2 * PI * hertz * it / rate)).toFloat() }

    private fun source(rate: Int, samples: FloatArray, channels: Int = 1) =
        MemoryAudioSource(AudioFormat(rate, channels), samples)

    private fun AudioSource.readAll(blockSize: Int, channel: Int = 0): FloatArray {
        val buffer = AudioBuffer(format, blockSize)
        val all = FloatArray(totalFrames.toInt())
        var position = 0
        while (position < all.size) {
            val read = (read(position.toLong(), buffer) as Outcome.Success).value
            buffer.channel(channel).copyInto(all, position, 0, read)
            position += read
        }
        return all
    }

    /** Compares away from both ends, where the filter has no neighbours. */
    private fun assertClose(expected: FloatArray, actual: FloatArray) {
        for (i in 200 until expected.size - 200) assertEquals("frame $i", expected[i], actual[i], 0.001f)
    }

    @Test
    fun sameRateIsUntouched() {
        val original = source(48000, FloatArray(10))
        assertSame(original, original.resampledTo(48000))
    }

    @Test
    fun durationIsKept() {
        val oneSecond = source(44100, FloatArray(44100))
        assertEquals(48000L, oneSecond.resampledTo(48000).totalFrames)
        assertEquals(22050L, oneSecond.resampledTo(22050).totalFrames)
    }

    @Test
    fun toneSurvivesUpAndDownSampling() {
        for ((from, to) in listOf(44100 to 48000, 48000 to 44100, 8000 to 48000, 96000 to 48000)) {
            val result = source(from, tone(from, 1000.0, from / 4)).resampledTo(to).readAll(1024)
            assertClose(tone(to, 1000.0, result.size), result)
        }
    }

    @Test
    fun frequenciesTooHighForTheNewRateAreRemoved() {
        val result = source(96000, tone(96000, 30000.0, 24000)).resampledTo(48000).readAll(1024)
        assertClose(FloatArray(result.size), result)
    }

    @Test
    fun blockSizeDoesNotChangeTheResult() {
        val samples = tone(44100, 3000.0, 4000)
        val whole = source(44100, samples).resampledTo(48000).readAll(8000)
        val pieces = source(44100, samples).resampledTo(48000).readAll(37)
        assertArrayEquals(whole, pieces, 0f)
    }

    @Test
    fun stereoChannelsStayApart() {
        val left = tone(44100, 500.0, 4000)
        val both = FloatArray(8000) { if (it % 2 == 0) left[it / 2] else 0f }
        val resampled = source(44100, both, channels = 2).resampledTo(48000)

        assertClose(tone(48000, 500.0, resampled.totalFrames.toInt()), resampled.readAll(512, 0))
        assertClose(FloatArray(resampled.totalFrames.toInt()), resampled.readAll(512, 1))
    }
}
