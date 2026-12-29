package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectTest {
    // Ids: source 1, track 2. One second of 44100 audio is 48000 project frames
    private val empty = Project("test")
        .addSource("content://song", "song", 44100, 2, 44100)
        .addTrack("voice")

    @Test
    fun wholeSourceBecomesAClipAtTheProjectRate() {
        val project = empty.addClip(trackId = 2, sourceId = 1, position = 1000)

        assertEquals(49_000L, project.length)
        assertEquals(3L, project.track(2)!!.clipAt(1000)!!.id)
        assertNull(project.track(2)!!.clipAt(49_000))
        assertEquals(4L, project.nextId)
    }

    @Test
    fun clipsStayInOrderAndNeverOverlap() {
        val project = empty.addClip(2, 1, 96_000).addClip(2, 1, 0)

        assertEquals(listOf(0L, 96_000L), project.track(2)!!.clips.map { it.position })
        assertThrows(IllegalArgumentException::class.java) { project.addClip(2, 1, 40_000) }
        // Touching is not overlapping
        project.addClip(2, 1, 48_000)
    }

    @Test
    fun brokenProjectsCannotBeBuilt() {
        assertThrows(IllegalArgumentException::class.java) { empty.addClip(99, 1, 0) }
        assertThrows(IllegalArgumentException::class.java) { empty.addClip(2, 99, 0) }
        assertThrows(IllegalArgumentException::class.java) {
            empty.updateTrack(2) { it.withClip(Clip(1, 1, FrameRange(0, 10), 0)) } // id in use
        }
        assertThrows(IllegalArgumentException::class.java) {
            empty.copy(sources = emptyList()).copy().addClip(2, 1, 0)
        }
        assertThrows(IllegalArgumentException::class.java) { Clip(9, 1, FrameRange(0, 10), 0, fadeIn = 6, fadeOut = 5) }
        assertThrows(IllegalArgumentException::class.java) { Track(9, "x", pan = Float.NaN) }
    }

    @Test
    fun soloAndMuteDecideWhatIsHeard() {
        var project = empty.addTrack("music").addTrack("effects") // ids 3 and 4
        assertEquals(3, project.audibleTracks.size)

        project = project.updateTrack(3) { it.copy(isSolo = true) }
        assertEquals(listOf(3L), project.audibleTracks.map { it.id })

        project = project.updateTrack(3) { it.copy(isMuted = true) }
        assertTrue(project.audibleTracks.isEmpty())
    }

    @Test
    fun markersAreKeptInOrder() {
        val project = empty.addMarker(FrameRange(500), "chorus").addMarker(FrameRange(100, 200), "intro")

        assertEquals(listOf("intro", "chorus"), project.markers.map { it.name })
        assertEquals(listOf("chorus"), project.removeMarker(4).markers.map { it.name })
    }

    @Test
    fun editsCanBeUndone() {
        val history = History(empty)
        val addClip = object : Command<Project> {
            override val label = "add clip"
            override fun apply(state: Project) = state.addClip(2, 1, 0)
        }

        history.execute(addClip)
        // The same clip again would overlap: refused, and nothing changes
        assertTrue(history.execute(addClip) is Outcome.Failure)

        assertEquals(48_000L, history.state.length)
        assertEquals(empty, history.undo())
    }
}
