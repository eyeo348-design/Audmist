package com.audmist.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {
    private val format = AudioFormat(48000, 1)

    /** Keeps what it is given, and "hears" it at once. */
    private inner class FakeOutput : AudioOutput {
        override val format = this@PlaybackTest.format
        val heard = mutableListOf<Float>()
        var finished = false
        var failure: AppError? = null
        override val playedFrames get() = heard.size.toLong()

        override fun write(buffer: AudioBuffer): Outcome<Unit> {
            failure?.let { return Outcome.Failure(it) }
            for (i in 0 until buffer.frames) heard += buffer.channel(0)[i]
            return Outcome.Success(Unit)
        }

        override fun finish() {
            finished = true
        }

        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() = Unit
        override fun close() = Unit
    }

    private val samples = FloatArray(5000) { it / 5000f }
    private val source = MemoryAudioSource(format, samples)

    @Test
    fun playsEverythingInOrderFromTheAskedPosition() {
        val output = FakeOutput()
        val positions = mutableListOf<Long>()

        play(source, output, from = 100) { position, _ -> positions += position }

        assertArrayEquals(samples.copyOfRange(100, 5000), output.heard.toFloatArray(), 0f)
        assertTrue(output.finished)
        assertEquals(5000L, positions.last())
        assertEquals(positions.sorted(), positions)
    }

    @Test
    fun reportsTheLevelOfEachBlock() {
        val peaks = mutableListOf<Float>()

        play(source, FakeOutput()) { _, peak -> peaks += peak }

        assertEquals(2047 / 5000f, peaks.first(), 1e-6f)
    }

    @Test
    fun stoppingLeavesTheRestUnplayed() {
        val output = FakeOutput()

        play(source, output, isStopped = { output.heard.isNotEmpty() })

        assertEquals(2048, output.heard.size)
        assertEquals(false, output.finished)
    }

    @Test
    fun positionFollowsTheLoop() {
        val loop = FrameRange(100, 300)
        assertEquals(299L, positionAfter(299, 0, loop, 1000))
        assertEquals(100L, positionAfter(300, 0, loop, 1000))
        assertEquals(150L, positionAfter(550, 0, loop, 1000))
        // Started past the loop: straight on to the end
        assertEquals(1000L, positionAfter(900, 500, loop, 1000))
    }

    @Test
    fun audioReadForAnOldRequestIsDropped() {
        var stopped = false
        // The seek lands while the read is under way
        val slow = object : AudioSource by source {
            override fun read(startFrame: Long, buffer: AudioBuffer) =
                source.read(startFrame, buffer).also { stopped = true }
        }
        val output = FakeOutput()

        play(slow, output, isStopped = { stopped })

        assertTrue(output.heard.isEmpty())
    }

    /** Counts the reads, to see how far ahead the player goes. */
    private class Counting(private val inner: AudioSource) : AudioSource by inner {
        @Volatile var reads = 0
        override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
            reads++
            return inner.read(startFrame, buffer)
        }
    }

    @Test
    fun readsOnlyALittleAheadAndLeavesNoThread() {
        val long = Counting(MemoryAudioSource(format, FloatArray(1_000_000)))
        var stopped = false

        // A speaker that takes nothing for a while: reading must wait for it
        val output = object : AudioOutput by FakeOutput() {
            override fun write(buffer: AudioBuffer): Outcome<Unit> {
                Thread.sleep(200)
                stopped = true
                return Outcome.Success(Unit)
            }
        }
        play(long, output, isStopped = { stopped })

        // Eight blocks ahead, plus one refilled after the block that was written
        assertTrue("${long.reads} reads", long.reads in 1..9)
        assertTrue(Thread.getAllStackTraces().keys.none { it.name == "read-ahead" && it.isAlive })
    }

    @Test
    fun errorsAreReturned() {
        val output = FakeOutput().apply { failure = AppError.Io() }

        assertEquals(Outcome.Failure(output.failure!!), play(source, output))
    }
}
