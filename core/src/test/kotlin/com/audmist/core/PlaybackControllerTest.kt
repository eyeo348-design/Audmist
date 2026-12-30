package com.audmist.core

import java.util.Collections
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackControllerTest {
    private val format = AudioFormat(48000, 1)

    /** Takes one block for every permit, so a test decides how far playback gets. */
    private inner class SteppedOutput : AudioOutput {
        override val format = this@PlaybackControllerTest.format
        val heard = mutableListOf<Float>()
        @Volatile private var stopped = false
        @Volatile var closed = false
        /** Frames written but not yet out of the speaker. */
        @Volatile var latency = 0
        override val playedFrames get() = (heard.size - latency).coerceAtLeast(0).toLong()

        override fun write(buffer: AudioBuffer): Outcome<Unit> {
            while (!stopped) {
                if (permits.tryAcquire(5, TimeUnit.MILLISECONDS)) {
                    for (i in 0 until buffer.frames) heard += buffer.channel(0)[i]
                    break
                }
            }
            return Outcome.Success(Unit)
        }

        override fun finish() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() {
            stopped = true
        }

        override fun close() {
            closed = true
        }
    }

    private val permits = Semaphore(0)
    private val outputs = Collections.synchronizedList(mutableListOf<SteppedOutput>())

    // Each sample holds its own position
    private val source = MemoryAudioSource(format, FloatArray(10_000) { it.toFloat() })
    private val controller = PlaybackController(source, { Outcome.Success(SteppedOutput().also { outputs += it }) })

    @After
    fun close() = controller.close()

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) {
            assertTrue("Timed out: $what", System.currentTimeMillis() < deadline)
            Thread.sleep(2)
        }
    }

    private fun step(position: Long) {
        permits.release()
        await("position $position") { controller.state.position == position }
    }

    @Test
    fun playsToTheEndAndReturnsToTheStart() {
        controller.play()
        permits.release(100)

        await("end") { controller.state.status == PlaybackStatus.STOPPED }

        assertEquals(0L, controller.state.position)
        assertEquals(10_000, outputs.single().heard.size)
        await("closed") { outputs.single().closed }
    }

    @Test
    fun pauseKeepsThePlaceAndStopGoesBack() {
        controller.seek(1000)
        controller.play()
        step(3048)

        controller.pause()
        assertEquals(PlaybackStatus.PAUSED, controller.state.status)
        assertEquals(3048L, controller.state.position)

        controller.play()
        step(5096)
        controller.stop()

        assertEquals(PlaybackStatus.STOPPED, controller.state.status)
        assertEquals(1000L, controller.state.position)
        assertEquals(1, outputs.size)
    }

    @Test
    fun stoppingTwiceGoesToTheStart() {
        controller.seek(4000)
        controller.stop()
        assertEquals(0L, controller.state.position)
    }

    @Test
    fun skippingStaysInsideTheSound() {
        controller.skip(3000)
        controller.skip(-1000)
        assertEquals(2000L, controller.state.position)

        controller.skip(-5000)
        assertEquals(0L, controller.state.position)
        controller.skip(50_000)
        assertEquals(10_000L, controller.state.position)
    }

    @Test
    fun playbackStartsOnExactlyTheAskedSample() {
        for ((index, frame) in listOf(1L, 2047L, 2048L, 4999L, 9999L).withIndex()) {
            controller.seek(frame)
            controller.play()
            permits.release(10)
            await("end") { controller.state.status == PlaybackStatus.STOPPED }

            assertEquals(frame.toFloat(), outputs[index].heard.first(), 0f)
            assertEquals(10_000 - frame.toInt(), outputs[index].heard.size)
        }
    }

    @Test
    fun pauseReportsTheSampleBeingHeard() {
        controller.play()
        step(2048)
        outputs.single().latency = 301

        controller.pause()

        assertEquals(1747L, controller.state.position)
    }

    @Test
    fun manyQuickSeeksOnlyPlayTheLast() {
        // The first output is slow to open, so the seeks pile up behind it
        val opened = Semaphore(0)
        val opening = Semaphore(0)
        val busy = PlaybackController(source, {
            opening.release()
            opened.acquire()
            Outcome.Success(SteppedOutput().also { outputs += it })
        })
        busy.play()
        // Seek only once the first output is really being opened
        assertTrue(opening.tryAcquire(5, TimeUnit.SECONDS))
        for (frame in 1L..100L) busy.seek(frame * 50)

        opened.release(200)
        permits.release(100)
        await("end") { busy.state.status == PlaybackStatus.STOPPED }

        // The one that was opening, and the last request: nothing in between
        assertEquals(2, outputs.size)
        assertTrue(outputs[0].heard.isEmpty())
        assertEquals(5000f, outputs[1].heard.first(), 0f)
        busy.close()
    }

    @Test
    fun seekingWhilePlayingCarriesOnFromThere() {
        controller.play()
        step(2048)

        controller.seek(6000)
        await("new output") { outputs.size == 2 }
        step(8048)

        assertEquals(6000f, outputs[1].heard.first(), 0f)
        assertEquals(PlaybackStatus.PLAYING, controller.state.status)
    }

    @Test
    fun loopGoesRoundTheRange() {
        controller.setLoop(FrameRange(100, 3100))
        controller.play()

        step(2148)
        step(100)
        step(2148)

        val heard = outputs.single().heard
        assertEquals(100f, heard.first(), 0f)
        assertEquals(3099f, heard[2999], 0f)
        assertEquals(100f, heard[3000], 0f)
    }

    @Test
    fun loopingASelectionAroundThePlaceDoesNotJump() {
        controller.play()
        step(2048)
        outputs.single().latency = 48

        controller.setLoop(FrameRange(1000, 5000))
        await("new output") { outputs.size == 2 }
        permits.release()
        await("block") { outputs[1].heard.isNotEmpty() }

        assertEquals(2000f, outputs[1].heard.first(), 0f)
    }

    @Test
    fun loopingASelectionElsewhereJumpsToItsStart() {
        controller.play()
        step(2048)

        controller.setLoop(FrameRange(6000, 9000))
        await("new output") { outputs.size == 2 }
        permits.release()
        await("block") { outputs[1].heard.isNotEmpty() }

        assertEquals(6000f, outputs[1].heard.first(), 0f)
    }

    @Test
    fun selectingWhilePausedStaysPaused() {
        controller.seek(500)
        controller.setLoop(FrameRange(6000, 9000))
        assertEquals(500L, controller.state.position)
        assertEquals(PlaybackStatus.STOPPED, controller.state.status)

        controller.play()
        assertEquals(6000L, controller.state.position)
    }

    @Test
    fun rewindingAfterAnInterruptionKeepsTheStartAndTheLoop() {
        controller.setLoop(FrameRange(1000, 9000))
        controller.seek(2000)
        controller.play()
        step(4048)
        controller.pause()

        controller.rewind(500)
        assertEquals(3548L, controller.state.position)
        controller.rewind(5000)
        assertEquals(1000L, controller.state.position)

        controller.stop()
        assertEquals(2000L, controller.state.position)
    }

    @Test
    fun failureToOpenIsReported() {
        val broken = PlaybackController(source, { Outcome.Failure(AppError.Io()) })

        broken.play()
        await("error") { broken.state.error != null }

        assertEquals(PlaybackStatus.STOPPED, broken.state.status)
    }
}
