package com.audmist.core

import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test

class GrowingSourceTest {
    private val format = AudioFormat(48000, 1)

    /** Like a file being decoded: [growth] says how much has arrived. */
    private inner class Growing(val growth: Growth) : AudioSource {
        override val format = this@GrowingSourceTest.format
        override val totalFrames get() = growth.total
        override val readyFrames get() = growth.ready

        override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
            val count = (readyFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
            for (i in 0 until count) buffer.channel(0)[i] = 0.5f
            buffer.frames = count
            return Outcome.Success(count)
        }

        override fun close() = Unit
    }

    private class Speaker(override val format: AudioFormat) : AudioOutput {
        var frames = 0L
        override val playedFrames get() = frames

        override fun write(buffer: AudioBuffer): Outcome<Unit> {
            frames += buffer.frames
            return Outcome.Success(Unit)
        }

        override fun finish() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() = Unit
        override fun close() = Unit
    }

    /** Arrives in pieces from another thread, then ends at [length]. */
    private fun decode(growth: Growth, length: Long) = thread {
        var at = 0L
        while (at < length) {
            Thread.sleep(5)
            at = minOf(at + 7_000, length)
            growth.reached(at)
        }
        growth.finish(length)
    }

    @Test
    fun playingWaitsForTheRest() {
        for (length in listOf(100_000L, 90_000L)) { // exactly the claim, and shorter
            val growth = Growth(100_000)
            val speaker = Speaker(format)
            val decoding = decode(growth, length)

            val result = play(Growing(growth), speaker)

            decoding.join()
            assertEquals(Outcome.Success(Unit), result)
            assertEquals(length, speaker.frames)
        }
    }

    @Test
    fun theSummaryWaitsForTheRest() {
        for (length in listOf(100_000L, 90_000L)) {
            val growth = Growth(100_000)
            val decoding = decode(growth, length)

            val result = extractPeaks(Growing(growth))

            decoding.join()
            val peaks = (result as Outcome.Success).value
            // A shorter sound loses at most the last part of 256 frames
            assertEquals(if (length == 100_000L) length else length / 256 * 256, peaks.totalFrames)
        }
    }

    @Test
    fun seekingStopsWhereTheDecodingIs() {
        val growth = Growth(100_000)
        growth.reached(30_000)
        val controller = PlaybackController(Growing(growth), { Outcome.Success(Speaker(format)) })

        controller.seek(80_000)
        assertEquals(30_000L, controller.state.position)

        growth.stop()
        assertEquals(30_000L, growth.total)
        controller.close()
    }
}
