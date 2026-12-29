package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PlayheadTest {
    private val millis = 1_000_000L
    private val playhead = Playhead(sampleRate = 1000, totalFrames = 10_000)

    private fun playing(position: Long, at: Long, loop: FrameRange? = null) =
        PlaybackState(PlaybackStatus.PLAYING, position, reportedAt = at * millis, loop = loop)

    @Test
    fun glidesBetweenReportsButNotTooFar() {
        playhead.update(playing(500, at = 0))

        assertEquals(516L, playhead.frameAt(16 * millis))
        assertEquals(533L, playhead.frameAt(33 * millis))
        assertEquals(600L, playhead.frameAt(5000 * millis))
    }

    @Test
    fun lateReportDoesNotShakeTheLineButASeekMovesIt() {
        playhead.update(playing(500, at = 0))
        playhead.frameAt(40 * millis)

        playhead.update(playing(530, at = 40))
        assertEquals(540L, playhead.frameAt(40 * millis))

        playhead.update(playing(100, at = 50))
        assertEquals(100L, playhead.frameAt(50 * millis))
    }

    @Test
    fun pausingShowsTheExactPosition() {
        playhead.update(playing(500, at = 0))
        playhead.frameAt(80 * millis)

        playhead.update(PlaybackState(PlaybackStatus.PAUSED, 520))

        assertEquals(520L, playhead.frameAt(900 * millis))
    }

    @Test
    fun wrapsWithTheLoopAndStopsAtTheEnd() {
        playhead.update(playing(1990, at = 0, loop = FrameRange(1000, 2000)))
        assertEquals(1040L, playhead.frameAt(50 * millis))

        playhead.update(playing(9990, at = 100))
        assertEquals(10_000L, playhead.frameAt(200 * millis))
    }

    @Test
    fun userDelayHoldsTheLineBackOnlyWhilePlaying() {
        val late = Playhead(1000, 10_000) { 200 }
        late.update(playing(500, at = 0))
        assertEquals(350L, late.frameAt(50 * millis))

        late.update(PlaybackState(PlaybackStatus.PAUSED, 520))
        assertEquals(520L, late.frameAt(60 * millis))
    }

    @Test
    fun clicksFallOnWholeSeconds() {
        val source = ClickSource(seconds = 2, sampleRate = 1000)
        val buffer = AudioBuffer(source.format, 2000)
        source.read(0, buffer)

        val loud = (0 until 2000).filter { kotlin.math.abs(buffer.channel(0)[it]) > 0.1f }

        assertEquals(true, loud.isNotEmpty() && loud.all { it % 1000 < 20 })
    }

    @Test
    fun viewFollowsOnlyWhenTheLineLeaves() {
        val view = Viewport(start = 0.0, framesPerPixel = 10.0)

        assertSame(view, view.following(8000, width = 1000f))
        assertEquals(8600.0, view.following(9600, width = 1000f).start, 0.0)
        assertEquals(0.0, Viewport(5000.0, 10.0).following(200, 1000f).start, 0.0)
    }
}
