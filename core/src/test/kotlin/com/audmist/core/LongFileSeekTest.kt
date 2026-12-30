package com.audmist.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LongFileSeekTest {
    private val format = AudioFormat(48_000, 1)

    /** Three hours that take no memory. Each sample tells where it is. */
    private inner class LongSource : AudioSource {
        override val format = this@LongFileSeekTest.format
        override val totalFrames = 48_000L * 3 * 3600

        override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
            val count = (totalFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
            buffer.frames = count
            for (i in 0 until count) buffer.channel(0)[i] = sampleAt(startFrame + i)
            return Outcome.Success(count)
        }

        override fun close() = Unit
    }

    // Exact in a Float, and no two nearby positions are alike
    private fun sampleAt(frame: Long) = (frame % 65_521) / 65_536f

    private inner class Speaker(private val started: (Float) -> Unit) : AudioOutput {
        override val format = this@LongFileSeekTest.format
        @Volatile private var written = 0L
        override val playedFrames get() = written

        override fun write(buffer: AudioBuffer): Outcome<Unit> {
            if (written == 0L) started(buffer.channel(0)[0])
            written += buffer.frames
            Thread.sleep(1)
            return Outcome.Success(Unit)
        }

        override fun finish() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() = Unit
        override fun close() = Unit
    }

    @Test
    fun everySeekInALongFileLandsOnItsSample() {
        val first = java.util.concurrent.atomic.AtomicReference(-1f)
        val controller = PlaybackController(LongSource(), { Outcome.Success(Speaker { first.set(it) }) })
        val random = Random(1)
        controller.play()

        repeat(30) {
            // Far enough from the end to keep playing
            val target = random.nextLong(48_000L * 3 * 3600 - 48_000 * 60)
            assertNotNull("No sound from $target", controller.seekAndWait(target, 48_000))
            assertEquals(sampleAt(target), first.get(), 0f)
        }

        // A finger sliding about, then letting go
        repeat(500) { controller.seek(random.nextLong(48_000L * 3600)) }
        assertNotNull(controller.seekAndWait(48_000L * 7200, 48_000))
        assertEquals(sampleAt(48_000L * 7200), first.get(), 0f)
        controller.close()
    }
}
