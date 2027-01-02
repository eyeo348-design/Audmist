package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingTest {
    private val format = AudioFormat(1_000, 1)

    /** Hands out [levels] one block at a time, then stops the recorder. */
    private class Script(override val format: AudioFormat, val levels: List<Float?>) : RecordInput {
        override val isFloat = true
        lateinit var recorder: Recorder
        var onBlock: (Int) -> Unit = {}
        private var next = 0
        var closed = false
        override var interrupted = false
        override var route: InputRoute? = null
        /** Added to the right channel of a stereo input. */
        var right = 0f

        override fun start() {}

        override fun read(target: FloatArray): Int {
            onBlock(next)
            if (next >= levels.size) {
                recorder.stop()
                return 0
            }
            val level = levels[next++] ?: return -3
            target.fill(level)
            if (format.channels == 2) for (i in 1 until target.size step 2) target[i] = level + right
            return target.size
        }

        override fun close() {
            closed = true
        }
    }

    private class Kept : RecordSink {
        var samples = 0
        val all = ArrayList<Float>()
        var syncs = 0
        var finished = false
        override fun write(samples: FloatArray, count: Int) {
            this.samples += count
            all += samples.take(count)
        }

        override fun sync() {
            syncs++
        }

        override fun finish() {
            finished = true
        }

        override fun close() {}
    }

    private fun record(levels: List<Float?>, free: Long = Long.MAX_VALUE, onBlock: (Recorder, Int) -> Unit = { _, _ -> }): Triple<Recorder, Kept, RecordResult> {
        val input = Script(format, levels)
        val sink = Kept()
        val recorder = Recorder(input, sink) { free }
        input.recorder = recorder
        input.onBlock = { onBlock(recorder, it) }
        val result = recorder.run()
        assertTrue(sink.finished && input.closed)
        return Triple(recorder, sink, result)
    }

    @Test
    fun keepsEverythingAndSyncsEachSecond() {
        // Blocks of 20 frames at this rate: 120 of them are 2.4 seconds
        val (_, sink, result) = record(List(120) { 0.5f })
        assertEquals(2_400L, result.frames)
        assertEquals(2_400, sink.samples)
        assertEquals(2, sink.syncs)
        assertEquals(null, result.failure)
    }

    @Test
    fun aPauseLeavesItsTimeOut() {
        val (recorder, sink, result) = record(List(10) { 0.5f }) { recorder, block -> recorder.paused = block in 3..5 }
        // The block that goes into the pause is kept, to fade out on
        assertEquals(160L, result.frames)
        assertEquals(listOf(80L), result.pauses)
        assertEquals(1, recorder.pauseCount)
        // Down to nothing and up from nothing around the join
        assertEquals(0.5f, sink.all[60])
        assertEquals(0f, sink.all[79])
        assertEquals(0f, sink.all[80])
        assertEquals(0.5f, sink.all[99])
    }

    @Test
    fun aPauseAtAnEndJoinsNothing() {
        val first = record(List(5) { 0.5f }) { recorder, block -> recorder.paused = block < 2 }.third
        assertEquals(60L, first.frames)
        assertTrue(first.pauses.isEmpty())
        val last = record(List(5) { 0.5f }) { recorder, block -> recorder.paused = block >= 3 }.third
        assertEquals(80L, last.frames)
        assertTrue(last.pauses.isEmpty())
    }

    @Test
    fun aFailingMicrophoneKeepsWhatWasRecorded() {
        val (_, sink, result) = record(listOf(0.5f, 0.5f, null, 0.5f))
        assertEquals(40, sink.samples)
        assertTrue(result.failure is AppError.Io)
    }

    @Test
    fun aFullPhoneStopsIt() {
        val (_, _, result) = record(List(200) { 0.5f }, free = 1)
        assertEquals(1_000L, result.frames)
        assertTrue(result.failure is AppError.NoSpaceLeft)
    }

    @Test
    fun tellsRealFloatFromWidened16Bit() {
        assertTrue(!record(listOf(0.5f, -1f / 32768f)).first.finerThan16Bit)
        assertTrue(record(listOf(0.5f, 0.1f)).first.finerThan16Bit)
    }

    @Test
    fun saysHowLongThereIsRoomFor() {
        val mono = AudioFormat(48_000, 1)
        assertEquals(0L, recordableSeconds(1_000, mono, BitDepth.FLOAT32))
        val free = 50L * 1024 * 1024 + 19_200_000
        assertEquals(100L, recordableSeconds(free, mono, BitDepth.FLOAT32))
        assertEquals(200L, recordableSeconds(free, mono, BitDepth.PCM16))
        assertEquals(144_000L, bytesPerSecond(mono, BitDepth.PCM24))
    }

    @Test
    fun tellsRealStereoFromOneSoundTwice() {
        fun stereo(right: Float): Recorder {
            val input = Script(AudioFormat(1_000, 2), listOf(0.5f))
            input.right = right
            val recorder = Recorder(input, Kept()) { Long.MAX_VALUE }
            input.recorder = recorder
            assertEquals(20L, recorder.run().frames)
            return recorder
        }
        assertTrue(!stereo(0f).channelsDiffer)
        assertTrue(stereo(0.1f).channelsDiffer)
    }

    @Test
    fun stopsBeforeAFileIsTooLong() {
        val input = Script(format, List(10) { 0.5f })
        val recorder = Recorder(input, Kept(), maxFrames = 50) { Long.MAX_VALUE }
        input.recorder = recorder
        val result = recorder.run()
        assertEquals(40L, result.frames)
        assertTrue(result.reachedLimit)
    }

    @Test
    fun aRoomyPhoneStillEndsWhereAWavDoes() {
        val loud = AudioFormat(96_000, 2)
        assertEquals(5_208L, recordableSeconds(Long.MAX_VALUE, loud, BitDepth.FLOAT32))
        assertEquals(1L, recordableSeconds(Long.MAX_VALUE, loud, BitDepth.FLOAT32, LONGEST_RECORDING_BYTES - 768_000))
        assertEquals(500_000_000L, longestRecording(loud, BitDepth.FLOAT32))
    }

    @Test
    fun saysSizesAndTimes() {
        assertEquals(192_044L, recordingBytes(48_000, AudioFormat(48_000, 1), BitDepth.FLOAT32))
        assertEquals("أقل من 1 ميجا", sizeText(999_999))
        assertEquals("12 ميجا", sizeText(11_520_000))
        assertEquals("3.2 جيجا", sizeText(3_150_000_000))
        assertEquals("45 ثانية", durationText(45))
        assertEquals("5 دقيقة", durationText(359))
        assertEquals("4 ساعة و50 دقيقة", durationText(4 * 3600 + 50 * 60 + 59))
        assertEquals("2 ساعة", durationText(7200))
    }

    @Test
    fun noticesSilenceAndClipping() {
        val (recorder, _, _) = record(listOf(1f) + List(110) { 0f })
        assertTrue(recorder.silent && recorder.clipped)
        assertEquals(1f, recorder.takePeaks()[0])
        assertEquals(0f, recorder.takePeaks()[0])
    }

    @Test
    fun aTakenMicrophoneIsWaitedFor() {
        val levels = listOf<Float?>(0.5f, 0f, 0f, 0.5f)
        val input = Script(format, levels)
        val sink = Kept()
        val recorder = Recorder(input, sink) { Long.MAX_VALUE }
        input.recorder = recorder
        input.onBlock = { input.interrupted = it == 1 || it == 2 }
        val result = recorder.run()
        // Of the silence only the block that fades into the join is kept
        assertEquals(3 * 20L, result.frames)
        assertEquals(listOf(2 * 20L), result.pauses)
        assertEquals(1, recorder.interruptions)
    }

    @Test
    fun noticesAnotherMicrophoneTakingOver() {
        val input = Script(format, listOf<Float?>(0.5f, 0.5f, 0.5f))
        val recorder = Recorder(input, Kept()) { Long.MAX_VALUE }
        input.recorder = recorder
        input.onBlock = { input.route = InputRoute(if (it < 2) MicKind.PHONE else MicKind.WIRED) }
        recorder.run()
        assertEquals(2 * 20L to MicKind.WIRED, recorder.routeChange)
    }
}
