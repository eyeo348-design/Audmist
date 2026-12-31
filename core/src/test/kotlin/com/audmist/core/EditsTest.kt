package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EditsTest {
    // Ids: source 1, track 2, clip 3 holding the whole 1000 frames from the start
    private val project = Project("test")
        .addSource("media/1.wav", "a", PROJECT_SAMPLE_RATE, 1, 1000)
        .addTrack("one")
        .addClip(2, 1, 0)
    private val all = setOf(2L)

    /** Each clip as "position:from-to" of the source. */
    private fun Project.layout(track: Long = 2): List<String> =
        track(track)!!.clips.map { "${it.position}:${it.range.start}-${it.range.end}" }

    @Test
    fun splitKeepsTheSameAudioInPlace() {
        val result = project.split(2, 300)

        assertEquals(listOf("0:0-300", "300:300-1000"), result.layout())
        assertSame(project, project.split(2, 0))
        assertSame(project, project.split(2, 1000))
    }

    @Test
    fun deleteLeavesAGapOrClosesIt() {
        val range = FrameRange(200, 500)

        assertEquals(listOf("0:0-200", "500:500-1000"), project.delete(range, all).layout())
        assertEquals(listOf("0:0-200", "200:500-1000"), project.delete(range, all, ripple = true).layout())
        assertEquals(emptyList<String>(), project.delete(FrameRange(0, 2000), all).layout())
    }

    @Test
    fun rippleAcrossAllTracksMovesMarkers() {
        val marked = project.addMarker(FrameRange(100), "a").addMarker(FrameRange(300, 700), "b")
            .addMarker(FrameRange(900), "c")

        val result = marked.delete(FrameRange(200, 500), all, ripple = true)

        assertEquals(listOf(FrameRange(100), FrameRange(200, 400), FrameRange(600)), result.markers.map { it.range })
    }

    @Test
    fun trimKeepsOnlyTheSelection() {
        assertEquals(listOf("200:200-500"), project.trimTo(FrameRange(200, 500), all).layout())
    }

    @Test
    fun pasteInsertsOrReplaces() {
        val copied = project.copyOf(2, FrameRange(0, 100))

        assertEquals(
            listOf("0:0-500", "500:0-100", "600:500-1000"),
            project.paste(2, 500, copied).layout(),
        )
        assertEquals(
            listOf("0:0-500", "500:0-100", "600:600-1000"),
            project.paste(2, 500, copied, insert = false).layout(),
        )
    }

    @Test
    fun duplicateRepeatsTheSelection() {
        assertEquals(
            listOf("0:0-200", "200:100-200", "300:200-1000"),
            project.duplicate(2, FrameRange(100, 200)).layout(),
        )
    }

    @Test
    fun movingOntoAnotherClipIsRefused() {
        val two = project.split(2, 500).addTrack("two") // clips 3 and 4, track 5

        assertEquals(listOf("0:500-1000"), two.moveClip(4, 5, 0).layout(5))
        assertThrows(IllegalArgumentException::class.java) { two.moveClip(4, 2, 100) }
    }

    @Test
    fun draggedEdgesStopAtNeighboursAndSourceEnds() {
        val two = project.split(2, 500) // clips 3 and 4

        assertEquals("500:500-1000", two.trimStart(4, 0).layout()[1])
        assertEquals("0:0-500", two.trimEnd(3, 900).layout()[0])
        assertEquals("700:700-1000", two.trimStart(4, 700).layout()[1])
        assertEquals("500:500-1000", two.trimStart(4, 700).trimStart(4, 0).layout()[1])
        assertEquals("0:0-1000", project.trimEnd(3, 5000).layout()[0])
    }

    @Test
    fun fadesStayOnTheirOwnEdge() {
        val faded = project.updateTrack(2) { track ->
            track.copy(clips = track.clips.map { it.copy(fadeIn = 100, fadeOut = 100) })
        }

        val (left, right) = faded.split(2, 500).track(2)!!.clips

        assertEquals(100L to 0L, left.fadeIn to left.fadeOut)
        assertEquals(0L to 100L, right.fadeIn to right.fadeOut)
    }

    @Test
    fun historyRemembersWhereEachEditWas() {
        val history = History(project)
        val track = project.tracks[0].id
        val range = FrameRange(10, 20)
        history.execute(edit("x", focus = range) { delete(range, setOf(track), ripple = true) })

        assertEquals(range, history.undoFocus)
        history.undo()
        assertEquals(null, history.undoFocus)
        assertEquals(range, history.redoFocus)
    }

    @Test
    fun editsUndoThroughHistory() {
        val history = History(project)

        history.execute(edit("cut") { delete(FrameRange(100, 200), all, ripple = true) })
        history.execute(edit("split") { split(2, 50) })

        assertEquals(3, history.state.track(2)!!.clips.size)
        history.undo()
        assertEquals(project, history.undo())
    }
}
