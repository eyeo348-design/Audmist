package com.audmist.core

import com.audmist.core.Signals.click
import com.audmist.core.Signals.mono
import com.audmist.core.Signals.readChannel
import com.audmist.core.Signals.rms
import com.audmist.core.Signals.sine
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The audio core used as a chain, the way playback and export will use it. */
class AudioPipelineTest {
    /** A source that always fails, and remembers being closed. */
    private class BrokenSource(channels: Int = 2) : AudioSource {
        override val format = AudioFormat(44100, channels)
        override val totalFrames = 1000L
        val error = AppError.Io()
        var closed = false

        override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
            buffer.frames = 0
            return Outcome.Failure(error)
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun resamplingDoesNotMoveAudioInTime() {
        for ((from, to) in listOf(44100 to 48000, 48000 to 44100, 8000 to 48000)) {
            // A tenth of a second in, at both rates
            val result = mono(from, click(from / 2, from / 10)).resampledTo(to).readChannel()

            val loudest = result.indices.maxByOrNull { result[it] }
            assertEquals("$from to $to", to / 10, loudest)
        }
    }

    @Test
    fun resamplingKeepsTheLevelAcrossTheAudibleRange() {
        for (hertz in listOf(50.0, 1000.0, 10_000.0, 16_000.0)) {
            val result = mono(44100, sine(44100, hertz, 44100)).resampledTo(48000).readChannel()

            val change = Samples.toDecibels(rms(result, 500) / (0.5f / kotlin.math.sqrt(2f)))
            assertEquals("$hertz Hz", 0f, change, 0.1f)
        }
    }

    @Test
    fun resamplingThereAndBackReturnsTheSameAudio() {
        // 8820 frames convert to a whole number at both rates, so none is added
        val original = sine(44100, 440.0, 8820, 0.4)
        val extra = sine(44100, 7000.0, 8820, 0.3)
        for (i in original.indices) original[i] += extra[i]

        val back = mono(44100, original).resampledTo(48000).resampledTo(44100).readChannel()

        assertEquals(original.size, back.size)
        for (i in 200 until original.size - 200) assertEquals(original[i], back[i], 0.002f)
    }

    @Test
    fun stereoFileToMonoProjectWaveform() {
        val left = sine(44100, 1000.0, 44100, 0.8)
        val both = FloatArray(88200) { if (it % 2 == 0) left[it / 2] else 0f }
        val source = MemoryAudioSource(AudioFormat(44100, 2), both)

        val chain = source.withChannels(1).resampledTo(48000)
        val peaks = (extractPeaks(chain) as Outcome.Success).value

        assertEquals(48000L, peaks.totalFrames)
        val column = peaks.columns(0, 4800, 43200, 1)
        assertEquals(0.4f, column.max[0], 0.002f)
        assertEquals(-0.4f, column.min[0], 0.002f)
        assertEquals(0.4f / kotlin.math.sqrt(2f), column.rms[0], 0.002f)
    }

    @Test
    fun errorsAndCloseTravelThroughTheChain() {
        val broken = BrokenSource()
        val chain = broken.withChannels(1).resampledTo(48000)

        val result = chain.read(0, AudioBuffer(chain.format, 64))

        assertEquals(Outcome.Failure(broken.error), result)
        assertEquals(Outcome.Failure(broken.error), extractPeaks(chain))
        chain.close()
        assertTrue(broken.closed)
    }

    @Test
    fun badRequestsFail() {
        val chain = mono(44100, FloatArray(100)).withChannels(2).resampledTo(48000)

        assertTrue(chain.read(-1, AudioBuffer(chain.format, 8)) is Outcome.Failure)
        assertTrue(chain.read(0, AudioBuffer(AudioFormat(48000, 1), 8)) is Outcome.Failure)
    }

    @Test
    fun peakExtractionCanBeCancelled() {
        assertThrows(CancellationException::class.java) {
            extractPeaks(mono(48000, FloatArray(100_000)), isCancelled = { true })
        }
    }

    @Test
    fun fileShorterThanItClaimsIsReportedNotLooped() {
        val truncated = object : AudioSource by mono(48000, FloatArray(100)) {
            override val totalFrames = 500L
            override val readyFrames = 500L // fully there, just not as long as it says
        }

        val result = extractPeaks(truncated)

        assertTrue((result as Outcome.Failure).error is AppError.CorruptedData)
    }
}
