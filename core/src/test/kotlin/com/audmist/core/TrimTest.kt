package com.audmist.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TrimTest {
    private val format = AudioFormat(48000, 1)

    // Each sample says where it came from
    private val samples = FloatArray(4096) { it / 8192f }
    private val original = MemoryAudioSource(format, samples)

    private val project = Project("p")
        .addSource("media/a", "a", 48000, 1, 4096)
        .addTrack("t")
        .let { it.addClip(it.tracks[0].id, it.sources[0].id, 0) }

    private fun cropped(start: Long, end: Long): List<Clip> =
        project.cropTo(FrameRange(start, end), setOf(project.tracks[0].id)).tracks[0].clips

    private fun read(source: AudioSource, from: Long, count: Int): FloatArray {
        val buffer = AudioBuffer(format, count)
        source.read(from, buffer)
        return buffer.channel(0).copyOf(buffer.frames)
    }

    @Test
    fun whatIsKeptMovesToTheStart() {
        val trimmed = ClipsSource(original, cropped(1000, 3000))

        assertEquals(2000L, trimmed.totalFrames)
        assertArrayEquals(samples.copyOfRange(1000, 1004), read(trimmed, 0, 4), 0f)
        assertArrayEquals(samples.copyOfRange(2998, 3000), read(trimmed, 1998, 10), 0f)
    }

    @Test
    fun trimmingAgainKeepsPartOfThePart() {
        val once = project.cropTo(FrameRange(1000, 3000), setOf(project.tracks[0].id))
        val twice = once.cropTo(FrameRange(500, 600), setOf(project.tracks[0].id))

        val source = ClipsSource(original, twice.tracks[0].clips)

        assertArrayEquals(samples.copyOfRange(1500, 1600), read(source, 0, 200), 0f)
    }

    @Test
    fun gapsBetweenClipsAreSilent() {
        val clip = cropped(1000, 1002)[0]
        val source = ClipsSource(original, listOf(clip.copy(position = 2), clip.copy(id = 99, position = 6)))

        val expected = floatArrayOf(0f, 0f, samples[1000], samples[1001], 0f, 0f, samples[1000], samples[1001])
        assertArrayEquals(expected, read(source, 0, 20), 0f)
    }

    @Test
    fun deletingTheMiddleJoinsTheTwoSides() {
        val whole = cropped(0, 10)
        val clips = listOf(
            whole[0].copy(range = FrameRange(0, 3)),
            whole[0].copy(id = 99, position = 3, range = FrameRange(7, 10)),
        )
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val cut = added.delete(FrameRange(3, 7), setOf(added.tracks[0].id), ripple = true)
        val source = ClipsSource(original, cut.tracks[0].clips)

        assertEquals(original.totalFrames - 4, source.totalFrames)
        val expected = read(ClipsSource(original, clips), 0, 6)
        assertArrayEquals(expected, read(source, 0, 6), 0f)
    }

    @Test
    fun silenceKeepsTheLengthEvenAtTheEnd() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val tracks = setOf(added.tracks[0].id)
        val end = original.totalFrames
        val muted = added.silence(FrameRange(end - 4, end), tracks)
        val source = ClipsSource(original, muted.tracks[0].clips)

        assertEquals(end, source.totalFrames)
        assertArrayEquals(FloatArray(4), read(source, end - 4, 4), 0f)
        assertEquals(muted, muted.silence(FrameRange(end - 3, end), tracks))

        val saved = ProjectJson.write(muted)
        val loaded = (ProjectJson.read(saved) as Outcome.Success).value
        assertEquals(muted.tracks, loaded.project.tracks)
        assertEquals(emptyList<String>(), loaded.missingFeatures)
        assertEquals(saved, ProjectJson.write(loaded.project))
    }

    @Test
    fun copiedAudioIsHeardWhereItIsPasted() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val track = added.tracks[0].id
        val copied = added.copyOf(track, FrameRange(10, 14))
        fun heard(edit: Project, from: Long, count: Int) =
            read(ClipsSource(original, edit.tracks[0].clips), from, count)

        val inserted = added.paste(track, 100, copied)
        assertEquals(original.totalFrames + 4, ClipsSource(original, inserted.tracks[0].clips).totalFrames)
        assertArrayEquals(heard(added, 10, 4), heard(inserted, 100, 4), 0f)
        assertArrayEquals(heard(added, 100, 4), heard(inserted, 104, 4), 0f)

        val over = added.pasteOver(track, FrameRange(100, 110), copied)
        assertEquals(original.totalFrames - 6, ClipsSource(original, over.tracks[0].clips).totalFrames)
        assertArrayEquals(heard(added, 10, 4), heard(over, 100, 4), 0f)
        assertArrayEquals(heard(added, 110, 4), heard(over, 104, 4), 0f)
    }

    @Test
    fun anotherSoundIsHeardWhereItIsInserted() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val track = added.tracks[0].id
        // The other sound is the same one from frame 200: enough to tell them apart
        val other = ClipsSource(original, cropped(200, 208))
        val entry = Source(0, "media/b", "b", original.format.sampleRate, original.format.channels, 8)
        val clipboard = Clipboard(8, listOf(Clip(0, 0, FrameRange(0, 8), 0)), listOf(entry))

        val edited = added.paste(track, 100, clipboard)
        val file = edited.sources.associate { it.id to it.file }
        val source = ClipsSource(original.format, edited.tracks[0].clips) {
            if (file[it.sourceId] == "media/b") other else original
        }

        assertEquals(2, edited.sources.size)
        assertEquals(original.totalFrames + 8, source.totalFrames)
        assertArrayEquals(read(other, 0, 8), read(source, 100, 8), 0f)
        assertArrayEquals(read(original, 100, 4), read(source, 108, 4), 0f)
        // Pasted again, the source is not listed twice
        assertEquals(2, edited.paste(track, 0, clipboard).sources.size)
    }

    @Test
    fun onlyRealCutsStayInTheList() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val track = added.tracks[0].id

        val split = added.split(track, 50).split(track, 100)
        assertEquals(added.tracks[0].clips, split.healed().tracks[0].clips)

        val cut = split.delete(FrameRange(50, 100), setOf(track), ripple = true).healed()
        assertEquals(listOf(0L, 50L), cut.tracks[0].clips.map { it.position })
    }

    @Test
    fun gainChangesOnlyTheSelection() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val tracks = setOf(added.tracks[0].id)
        val louder = added.gain(FrameRange(100, 104), tracks, 6f)
        val source = ClipsSource(original, louder.tracks[0].clips)

        val factor = Samples.fromDecibels(6f)
        val expected = read(original, 100, 4).map { it * factor }.toFloatArray()
        assertArrayEquals(expected, read(source, 100, 4), 1e-6f)
        assertArrayEquals(read(original, 96, 4), read(source, 96, 4), 0f)
        assertArrayEquals(read(original, 104, 4), read(source, 104, 4), 0f)
        // Never past the limit of a clip, and nothing to undo once there
        val most = added.gain(FrameRange(0, 10), tracks, 100f)
        assertEquals(MAX_GAIN_DB, most.tracks[0].clips[0].gainDb, 0f)
        assertEquals(most, most.gain(FrameRange(0, 10), tracks, 1f))

        val loaded = (ProjectJson.read(ProjectJson.write(louder)) as Outcome.Success).value
        assertEquals(louder.tracks, loaded.project.tracks)
        assertEquals(emptyList<String>(), loaded.missingFeatures)
    }

    @Test
    fun aFadeStaysOneStraightLineThroughCuts() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
        val track = added.tracks[0].id
        val range = FrameRange(100, 200)
        fun heard(edit: Project) = read(ClipsSource(original, edit.tracks[0].clips), 90, 120)

        val whole = added.fade(range, setOf(track), isIn = true)
        val cutFirst = added.split(track, 130).fade(range, setOf(track), isIn = true)
        val cutAfter = whole.split(track, 130).split(track, 170)

        assertEquals(0f, heard(whole)[10], 0.02f)
        assertArrayEquals(read(original, 90, 10), heard(whole).copyOfRange(0, 10), 0f)
        assertArrayEquals(read(original, 200, 10), heard(whole).copyOfRange(110, 120), 0f)
        assertEquals(read(original, 150, 1)[0] * 0.505f, heard(whole)[60], 1e-5f)
        assertArrayEquals(heard(whole), heard(cutFirst), 1e-6f)
        assertArrayEquals(heard(whole), heard(cutAfter), 1e-6f)
        assertEquals(whole.tracks[0].clips, cutAfter.healed().tracks[0].clips)

        val loaded = (ProjectJson.read(ProjectJson.write(whole)) as Outcome.Success).value
        assertEquals(whole.tracks, loaded.project.tracks)
        assertEquals(emptyList<String>(), loaded.missingFeatures)
    }

    @Test
    fun markersStayOnTheirAudio() {
        val project = Project("p", original.format.sampleRate)
            .addSource("media/a", "a", original.format.sampleRate, original.format.channels, original.totalFrames)
            .addTrack("1")
        val added = project.addClip(project.tracks[0].id, project.sources[0].id, 0)
            .addMarker(FrameRange(10, 10), "early")
            .addMarker(FrameRange(100, 200), "part")
        val track = added.tracks[0].id
        fun places(edit: Project) = edit.markers.map { it.name to (it.range.start to it.range.end) }

        val pasted = added.paste(track, 50, added.copyOf(track, FrameRange(0, 30)))
        assertEquals(listOf("early" to (10L to 10L), "part" to (130L to 230L)), places(pasted))

        val cropped = added.cropTo(FrameRange(150, 400), setOf(track))
        assertEquals(listOf("part" to (0L to 50L)), places(cropped))

        val id = added.markers[0].id
        assertEquals("new", added.renameMarker(id, "new").markers[0].name)
    }

    @Test
    fun closingTheEditLeavesTheOriginalOpen() {
        ClipsSource(original, cropped(0, 10)).close()
        original.borrowed().close()

        assertEquals(4, read(original, 0, 4).size)
    }

    @Test
    fun theSummaryFollowsWithoutReadingAgain() {
        val summary = (extractPeaks(original) as Outcome.Success).value

        for ((start, end) in listOf(512L to 2048L, 700L to 3001L)) {
            val clips = cropped(start, end)
            val arranged = summary.arranged(clips)
            val exact = (extractPeaks(ClipsSource(original, clips)) as Outcome.Success).value
            val a = arranged.columns(0, 0, end - start, 3)
            val b = exact.columns(0, 0, end - start, 3)

            assertEquals(end - start, arranged.totalFrames)
            // Off by no more than the frames of one entry
            val within = if (start % 256 == 0L) 0f else 257 / 8192f
            assertArrayEquals(b.min, a.min, within)
            assertArrayEquals(b.max, a.max, within)
        }
    }
}
