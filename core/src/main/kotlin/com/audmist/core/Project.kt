package com.audmist.core

/*
 * A description of the edit. It holds no audio, so copies are cheap and undo can
 * simply keep old versions (see History). Originals are never written to.
 *
 * Every position and length on the timeline is in frames at the project's rate,
 * including positions inside a source: that is, the source heard through
 * resampledTo(project rate).
 *
 * The rules in the init blocks make a broken project impossible to build, so an
 * edit that would create one fails and changes nothing.
 */

private val MEDIA_FILE = Regex("media/[^/\\\\]+")

/*
 * [extras] holds what a newer version of the app wrote and this one does not
 * understand, as JSON text by field name. It is carried along and saved back,
 * so opening a project in an older version never destroys anything.
 */

const val MIN_GAIN_DB = -60f
const val MAX_GAIN_DB = 12f

/** An original file, only ever read. */
data class Source(
    val id: Long,
    /** Where it is inside the project folder, like "media/1.mp3". */
    val file: String,
    val name: String,
    val sampleRate: Int,
    val channels: Int,
    /** At the file's own rate. */
    val frames: Long,
    val extras: Map<String, String> = emptyMap(),
) {
    init {
        AudioFormat(sampleRate, channels) // rejects unsupported values
        require(frames >= 0) { "Negative length" }
        // A shared project must not be able to point outside its own folder
        require(MEDIA_FILE.matches(file) && file != "media/..") { "Bad media path: $file" }
    }

    fun lengthAt(projectRate: Int): Long = Timebase(sampleRate).lengthIn(Timebase(projectRate), frames)
}

/**
 * A straight fade from silence to full level, or the other way when not
 * [isIn]. [start] and [end] count from the start of the clip and may lie
 * outside it: a fade cut in two keeps its shape on both pieces.
 */
data class Ramp(val start: Long, val end: Long, val isIn: Boolean) {
    init {
        require(end > start) { "Empty fade" }
    }

    fun levelAt(frame: Long): Float {
        val done = ((frame - start + 0.5f) / (end - start)).coerceIn(0f, 1f)
        return if (isIn) done else 1f - done
    }

    fun movedBy(frames: Long) = Ramp(start + frames, end + frames, isIn)
}

/** A piece of a source placed on a track. */
data class Clip(
    val id: Long,
    val sourceId: Long,
    /** Which part of the source is heard. */
    val range: FrameRange,
    /** Where it starts on the timeline. */
    val position: Long,
    val gainDb: Float = 0f,
    val fadeIn: Long = 0,
    val fadeOut: Long = 0,
    /** Keeps its place and length but nothing is heard. */
    val isSilent: Boolean = false,
    /** Fades over any stretch, on top of the two at the edges. */
    val ramps: List<Ramp> = emptyList(),
    val extras: Map<String, String> = emptyMap(),
) {
    init {
        require(!range.isEmpty) { "Empty clip" }
        require(position >= 0) { "Clip before the start" }
        require(gainDb in MIN_GAIN_DB..MAX_GAIN_DB) { "Gain out of range: $gainDb" }
        require(fadeIn >= 0 && fadeOut >= 0 && fadeIn + fadeOut <= range.length) { "Fades longer than the clip" }
    }

    val end: Long get() = position + range.length

    /** How much of the sound the fades let through, [frame] counted from the start of the clip. */
    fun fadeAt(frame: Long): Float {
        var level = 1f
        if (frame < fadeIn) level *= Ramp(0, fadeIn, true).levelAt(frame)
        if (fadeOut > 0 && frame >= range.length - fadeOut) {
            level *= Ramp(range.length - fadeOut, range.length, false).levelAt(frame)
        }
        for (ramp in ramps) level *= ramp.levelAt(frame)
        return level
    }

    val isFaded: Boolean get() = fadeIn > 0 || fadeOut > 0 || ramps.isNotEmpty()
    val timeline: FrameRange get() = FrameRange(position, end)
}

data class Track(
    val id: Long,
    val name: String,
    /** Kept in order of position. Clips of one track never overlap. */
    val clips: List<Clip> = emptyList(),
    val gainDb: Float = 0f,
    /** -1 is left, 1 is right. */
    val pan: Float = 0f,
    val isMuted: Boolean = false,
    val isSolo: Boolean = false,
    /** An index into the interface's palette. */
    val color: Int = 0,
    val extras: Map<String, String> = emptyMap(),
) {
    init {
        require(gainDb in MIN_GAIN_DB..MAX_GAIN_DB) { "Gain out of range: $gainDb" }
        require(pan in -1f..1f) { "Pan out of range: $pan" }
        require(clips.zipWithNext().all { (first, next) -> first.end <= next.position }) {
            "Clips overlap or are out of order"
        }
    }

    val length: Long get() = clips.lastOrNull()?.end ?: 0

    fun clipAt(frame: Long): Clip? = clips.firstOrNull { frame in it.timeline }

    fun withClip(clip: Clip): Track = copy(clips = (clips + clip).sortedBy { it.position })
}

/** A named point, or a named stretch when the range is not empty. */
data class Marker(
    val id: Long,
    val range: FrameRange,
    val name: String = "",
    val extras: Map<String, String> = emptyMap(),
)

data class Project(
    val name: String,
    val sampleRate: Int = PROJECT_SAMPLE_RATE,
    val sources: List<Source> = emptyList(),
    val tracks: List<Track> = emptyList(),
    /** Kept in order of start. */
    val markers: List<Marker> = emptyList(),
    /** Ids are never reused, so that nothing can point at the wrong thing. */
    val nextId: Long = 1,
    val extras: Map<String, String> = emptyMap(),
) {
    init {
        require(sampleRate in 1..384_000) { "Unsupported sample rate: $sampleRate" }
        val clips = tracks.flatMap { it.clips }
        val ids = sources.map { it.id } + tracks.map { it.id } + clips.map { it.id } + markers.map { it.id }
        require(ids.size == ids.toSet().size) { "Duplicate id" }
        require(ids.all { it < nextId }) { "An id is not below nextId" }
        val lengths = sources.associate { it.id to it.lengthAt(sampleRate) }
        for (clip in clips) {
            val length = requireNotNull(lengths[clip.sourceId]) { "Clip without a source" }
            require(clip.range.end <= length) { "Clip reaches past its source" }
        }
        require(markers.zipWithNext().all { (first, next) -> first.range.start <= next.range.start }) {
            "Markers are out of order"
        }
    }

    /** Where the last clip ends. */
    val length: Long get() = tracks.maxOfOrNull { it.length } ?: 0

    /** What is heard: with any track soloed only those, and never a muted one. */
    val audibleTracks: List<Track>
        get() {
            val anySolo = tracks.any { it.isSolo }
            return tracks.filter { !it.isMuted && (!anySolo || it.isSolo) }
        }

    fun source(id: Long): Source? = sources.firstOrNull { it.id == id }
    fun track(id: Long): Track? = tracks.firstOrNull { it.id == id }

    fun addSource(file: String, name: String, sampleRate: Int, channels: Int, frames: Long): Project =
        copy(sources = sources + Source(nextId, file, name, sampleRate, channels, frames), nextId = nextId + 1)

    fun addTrack(name: String): Project =
        copy(tracks = tracks + Track(nextId, name, color = tracks.size), nextId = nextId + 1)

    /** Places a whole source on a track. */
    fun addClip(trackId: Long, sourceId: Long, position: Long): Project {
        val source = requireNotNull(source(sourceId)) { "No such source" }
        val clip = Clip(nextId, sourceId, FrameRange(0, source.lengthAt(sampleRate)), position)
        val track = requireNotNull(track(trackId)) { "No such track" }
        // One copy: the new id and nextId must change together to stay valid
        return copy(tracks = tracks.map { if (it.id == trackId) track.withClip(clip) else it }, nextId = nextId + 1)
    }

    fun updateTrack(id: Long, change: (Track) -> Track): Project {
        require(track(id) != null) { "No such track" }
        return copy(tracks = tracks.map { if (it.id == id) change(it) else it })
    }

    fun removeTrack(id: Long): Project = copy(tracks = tracks.filter { it.id != id })

    fun addMarker(range: FrameRange, name: String = ""): Project = copy(
        markers = (markers + Marker(nextId, range, name)).sortedBy { it.range.start },
        nextId = nextId + 1,
    )

    fun renameMarker(id: Long, name: String): Project =
        copy(markers = markers.map { if (it.id == id) it.copy(name = name) else it })

    fun removeMarker(id: Long): Project = copy(markers = markers.filter { it.id != id })
}
