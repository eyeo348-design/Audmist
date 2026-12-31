package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionTest {
    private fun selection(start: Long, end: Long = start) = Selection(FrameRange(start, end))

    @Test
    fun oneEdgeAloneReachesTheEndOfTheSound() {
        assertEquals(selection(300, 1000), Selection().startingAt(300, 1000))
        assertEquals(selection(0, 300), Selection().endingAt(300, 1000))
    }

    @Test
    fun movingAnEdgeKeepsTheOther() {
        assertEquals(selection(300, 800), selection(200, 800).startingAt(300, 1000))
        assertEquals(selection(200, 500), selection(200, 800).endingAt(500, 1000))
    }

    @Test
    fun anEdgePastTheOtherStartsAgain() {
        assertEquals(selection(600, 1000), selection(200, 400).startingAt(600, 1000))
        assertEquals(selection(0, 100), selection(200, 400).endingAt(100, 1000))
    }

    @Test
    fun noTracksNamedMeansAll() {
        var project = Project("p").addTrack("a").addTrack("b")
        val ids = project.tracks.map { it.id }

        assertEquals(ids.toSet(), Selection().tracksIn(project))
        assertEquals(setOf(ids[1]), Selection(trackIds = setOf(ids[1], 999)).tracksIn(project))
    }

    @Test
    fun thePreviousSelectionComesBack() {
        val seen = mutableListOf<Selection>()
        val model = SelectionModel { seen += it }
        assertFalse(model.restore())

        model.set(selection(1, 10))
        model.clear()
        assertTrue(model.current.isEmpty)
        assertTrue(model.restore())
        assertEquals(selection(1, 10), model.current)
        assertEquals(3, seen.size)

        model.reset()
        assertFalse(model.restore())
    }

    @Test
    fun edgesSnapToWhereTheWaveCrossesZero() {
        // Down through zero between 99 and 100, and up again between 199 and 200
        val samples = FloatArray(300) { if (it in 100 until 200) -0.5f else 0.5f }
        samples[199] = -0.1f
        val source = MemoryAudioSource(AudioFormat(48000, 1), samples)

        assertEquals(100L, source.nearestZeroCrossing(120, 50)) // both sides alike: the later
        assertEquals(199L, source.nearestZeroCrossing(180, 50))
        assertEquals(150L, source.nearestZeroCrossing(150, 10))
        assertEquals(FrameRange(100, 199), source.cleanRange(FrameRange(120, 180), 50))
        // Both ends would land on the same crossing: left alone
        assertEquals(FrameRange(98, 102), source.cleanRange(FrameRange(98, 102), 50))
        assertEquals(0L, source.nearestZeroCrossing(0, 50))
        assertEquals(300L, source.nearestZeroCrossing(300, 50))
    }
}
