package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimebaseTest {
    private val cd = Timebase(44100)
    private val project = Timebase()

    @Test
    fun formatsWithoutRoundingUp() {
        assertEquals("00:00.000", project.format(0))
        assertEquals("00:00.999", project.format(47_999))
        assertEquals("02:03.456", project.format(project.framesAt(123.456)))
        assertEquals("1:00:00.000", project.format(3600L * 48000))
    }

    @Test
    fun typedTimesAreShownBackAsTyped() {
        for (timebase in listOf(cd, project, Timebase(8000))) {
            for (text in listOf("00:00.001", "00:00.999", "02:03.457", "1:02:03.004")) {
                assertEquals(text, timebase.format(timebase.parse(text)!!))
            }
        }
        assertEquals(project.framesAt(12.5), project.parse(" 12.5 "))
        assertEquals(null, project.parse("1:2:3:4"))
        assertEquals(null, project.parse("abc"))
    }

    @Test
    fun convertsBetweenRatesExactly() {
        val tenHours = 36_000L * 44100
        assertEquals(36_000L * 48000, cd.positionIn(project, tenHours))
        assertEquals(1L, cd.positionIn(project, 1))
        assertEquals(2L, cd.lengthIn(project, 1))
        assertEquals(48000L, cd.lengthIn(project, 44100))
    }

    @Test
    fun rangeIncludesStartButNotEnd() {
        val range = FrameRange.between(20, 10)

        assertEquals(10L, range.length)
        assertTrue(10 in range)
        assertFalse(20 in range)
        assertEquals(FrameRange(10, 15), range.clampedTo(15))
        assertTrue(FrameRange(5).isEmpty)
    }

    @Test
    fun zoomKeepsTheAudioUnderTheFinger() {
        val view = Viewport(start = 10_000.0, framesPerPixel = 100.0)
        val zoomed = view.zoomedAt(300f, 4f, 0.1..1000.0)

        assertEquals(25.0, zoomed.framesPerPixel, 0.0)
        assertEquals(view.frameAt(300f), zoomed.frameAt(300f))
        assertEquals(300f, zoomed.xOf(40_000), 0.01f)
    }

    @Test
    fun smallScrollsAddUpAndStopAtTheStart() {
        var view = Viewport(start = 0.0, framesPerPixel = 0.1)
        repeat(100) { view = view.scrolledBy(1f) }

        assertEquals(10L, view.frameAt(0f))
        assertEquals(0L, view.scrolledBy(-1000f).frameAt(0f))
    }
}
