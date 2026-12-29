package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectJsonTest {
    private fun error(text: String): AppError = (ProjectJson.read(text) as Outcome.Failure).error

    private val minimal = """{"format":"audmist-project","version":1,"name":"p","sampleRate":48000,"nextId":1}"""

    @Test
    fun everythingSurvivesARoundTrip() {
        val project = Project("حلقة \"1\"\n")
            .addSource("media/1.mp3", "أغنية.mp3", 44100, 2, 44100)
            .addTrack("صوتي")
            .addClip(2, 1, 1000)
            .addMarker(FrameRange(10, 20), "مقدمة")
            .updateTrack(2) { track ->
                track.copy(
                    gainDb = -3.3f, pan = 0.1f, isMuted = true, isSolo = true, color = 4,
                    clips = track.clips.map { it.copy(gainDb = 1.7f, fadeIn = 5, fadeOut = 7) },
                )
            }

        assertEquals(Outcome.Success(project), ProjectJson.read(ProjectJson.write(project)))
    }

    @Test
    fun optionalFieldsHaveDefaultsAndUnknownOnesAreIgnored() {
        assertEquals(Outcome.Success(Project("p")), ProjectJson.read(minimal))
        val extended = minimal.dropLast(1) +
            ""","future":{"a":[1]},"nextId":3,"tracks":[{"id":2,"name":"t"}]}"""

        val project = (ProjectJson.read(extended) as Outcome.Success).value

        assertEquals(Track(2, "t"), project.tracks.single())
    }

    @Test
    fun otherFilesAndNewerVersionsAreToldApart() {
        assertTrue(error("""{"name":"something else"}""") is AppError.UnsupportedFormat)
        assertTrue(error(minimal.replace("\"version\":1", "\"version\":2")) is AppError.NewerVersion)
        assertTrue(error(minimal.replace("\"version\":1", "\"version\":0")) is AppError.CorruptedData)
    }

    @Test
    fun brokenFilesNeverThrow() {
        val good = ProjectJson.write(Project("p").addSource("media/1.wav", "a", 48000, 1, 10).addTrack("t").addClip(2, 1, 0))
        // Cut off at every length, as after a dead battery
        for (length in 0 until good.length - 1) {
            assertTrue("cut at $length", ProjectJson.read(good.take(length)) is Outcome.Failure)
        }
        for (bad in listOf("[]", "null", minimal.replace("48000", "\"x\""), good.replace("\"source\": 1", "\"source\": 9"))) {
            assertTrue(bad, ProjectJson.read(bad) is Outcome.Failure)
        }
    }

    @Test
    fun filesOutsideTheProjectAreRefused() {
        val good = ProjectJson.write(Project("p").addSource("media/1.wav", "a", 48000, 1, 10))

        for (path in listOf("/sdcard/a.wav", "media/../../a", "media/..", "media/a/b", "a.wav")) {
            assertTrue(path, error(good.replace("media/1.wav", path)) is AppError.CorruptedData)
        }
    }
}
