package com.audmist.core

/*
 * The edits of the timeline. Each returns a new project and leaves this one and
 * the audio untouched: a cut only changes which parts of the sources are listed.
 *
 * An edit with nothing to do returns the project as it was.
 * Run them through History with [edit] to make them undoable.
 */

/** An edit as an undoable command. [label] is shown to the user. */
fun edit(
    label: String,
    mergeKey: String? = null,
    focus: FrameRange? = null,
    change: Project.() -> Project,
): Command<Project> =
    object : Command<Project> {
        override val label = label
        override val focus = focus
        override val mergeKey = mergeKey
        override fun apply(state: Project) = state.change()
    }

/** Copied audio: clips placed from the start of the copied stretch, silence included. */
data class Clipboard(
    val length: Long,
    val clips: List<Clip>,
    /** What the clips read from, so that pasting works where a source is not yet listed. */
    val sources: List<Source> = emptyList(),
)

/** Cuts the clip under [frame] in two. */
fun Project.split(trackId: Long, frame: Long): Project {
    val track = requireTrack(trackId)
    val clip = track.clips.firstOrNull { frame > it.position && frame < it.end } ?: return this
    val left = clip.piece(FrameRange(clip.position, frame), clip.id)
    val right = clip.piece(FrameRange(frame, clip.end), nextId)
    return replaceClips(trackId, track.clips.flatMap { if (it.id == clip.id) listOf(left, right) else listOf(it) }, nextId + 1)
}

/**
 * Removes [range] from the given tracks. With [ripple] what follows moves back
 * to close the gap; without it the gap stays silent. Markers follow only when
 * every track is rippled, so that they keep pointing at the same audio.
 */
fun Project.delete(range: FrameRange, trackIds: Set<Long>, ripple: Boolean = false): Project {
    if (range.isEmpty) return this
    var next = nextId
    val changed = tracks.map { track ->
        if (track.id !in trackIds) return@map track
        val clips = track.clips.flatMap { clip ->
            if (clip.end <= range.start) return@flatMap listOf(clip)
            if (clip.position >= range.end) {
                return@flatMap listOf(if (ripple) clip.copy(position = clip.position - range.length) else clip)
            }
            val pieces = mutableListOf<Clip>()
            if (clip.position < range.start) pieces += clip.piece(FrameRange(clip.position, range.start), clip.id)
            if (clip.end > range.end) {
                val id = if (pieces.isEmpty()) clip.id else next++
                val tail = clip.piece(FrameRange(range.end, clip.end), id)
                pieces += if (ripple) tail.copy(position = range.start) else tail
            }
            pieces
        }
        track.copy(clips = clips)
    }
    val moveMarkers = ripple && tracks.all { it.id in trackIds }
    val moved = if (!moveMarkers) {
        markers
    } else {
        fun shifted(frame: Long) = when {
            frame <= range.start -> frame
            frame >= range.end -> frame - range.length
            else -> range.start
        }
        markers.map { it.copy(range = FrameRange(shifted(it.range.start), shifted(it.range.end))) }
    }
    return copy(tracks = changed, markers = moved, nextId = next)
}

/** Keeps only [range] on the given tracks, where it is. */
fun Project.trimTo(range: FrameRange, trackIds: Set<Long>): Project {
    if (range.isEmpty) return this
    val end = maxOf(length, range.end)
    return delete(FrameRange(range.end, end), trackIds).delete(FrameRange(0, range.start), trackIds)
}

/** Mutes [range] of the given tracks: nothing moves and the length stays. */
fun Project.silence(range: FrameRange, trackIds: Set<Long>): Project {
    fun Clip.inside() = position < range.end && end > range.start
    if (range.isEmpty) return this
    // Nothing audible there: no step to undo
    if (tracks.none { track -> track.id in trackIds && track.clips.any { it.inside() && !it.isSilent } }) return this
    var result = this
    for (id in trackIds) result = result.split(id, range.start).split(id, range.end)
    return result.copy(
        tracks = result.tracks.map { track ->
            if (track.id !in trackIds) return@map track
            track.copy(clips = track.clips.map { if (it.inside()) it.copy(isSilent = true) else it })
        },
    )
}

/**
 * Joins clips that together are one unbroken stretch of their source, so the
 * list stays short and only real cuts are left in it.
 */
fun Project.healed(): Project {
    fun Clip.continuedBy(next: Clip) = end == next.position && sourceId == next.sourceId &&
        range.end == next.range.start && gainDb == next.gainDb && isSilent == next.isSilent &&
        fadeOut == 0L && next.fadeIn == 0L && extras == next.extras &&
        next.ramps == ramps.map { it.movedBy(-range.length) }
    return copy(
        tracks = tracks.map { track ->
            val joined = mutableListOf<Clip>()
            for (clip in track.clips) {
                val last = joined.lastOrNull()
                if (last != null && last.continuedBy(clip)) {
                    joined[joined.lastIndex] =
                        last.copy(range = FrameRange(last.range.start, clip.range.end), fadeOut = clip.fadeOut)
                } else {
                    joined += clip
                }
            }
            track.copy(clips = joined)
        },
    )
}

/**
 * Makes [range] of the given tracks louder, or quieter with a negative [decibels],
 * on top of what it already had and within the limits of a clip.
 */
fun Project.gain(range: FrameRange, trackIds: Set<Long>, decibels: Float): Project {
    fun Clip.inside() = position < range.end && end > range.start
    fun Clip.changed() = (gainDb + decibels).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    if (range.isEmpty) return this
    // Nothing would change: no step to undo
    if (tracks.none { track -> track.id in trackIds && track.clips.any { it.inside() && it.changed() != it.gainDb } }) return this
    var result = this
    for (id in trackIds) result = result.split(id, range.start).split(id, range.end)
    return result.copy(
        tracks = result.tracks.map { track ->
            if (track.id !in trackIds) return@map track
            track.copy(clips = track.clips.map { if (it.inside()) it.copy(gainDb = it.changed()) else it })
        },
    )
}

/**
 * Fades [range] of the given tracks in, or out when not [isIn], as one straight
 * line however many clips lie in it.
 */
fun Project.fade(range: FrameRange, trackIds: Set<Long>, isIn: Boolean): Project {
    fun Clip.inside() = position < range.end && end > range.start
    if (range.isEmpty) return this
    if (tracks.none { track -> track.id in trackIds && track.clips.any { it.inside() } }) return this
    var result = this
    for (id in trackIds) result = result.split(id, range.start).split(id, range.end)
    return result.copy(
        tracks = result.tracks.map { track ->
            if (track.id !in trackIds) return@map track
            track.copy(
                clips = track.clips.map {
                    if (!it.inside()) return@map it
                    it.copy(ramps = it.ramps + Ramp(range.start - it.position, range.end - it.position, isIn))
                },
            )
        },
    )
}

fun Project.copyOf(trackId: Long, range: FrameRange): Clipboard {
    val clips = requireTrack(trackId).clips.mapNotNull { clip ->
        val start = maxOf(clip.position, range.start)
        val end = minOf(clip.end, range.end)
        if (start >= end) return@mapNotNull null
        clip.piece(FrameRange(start, end), clip.id).copy(position = start - range.start)
    }
    return Clipboard(range.length, clips, sources.filter { source -> clips.any { it.sourceId == source.id } })
}

/**
 * Puts [clipboard] at [at]. With [insert] what follows moves forward to make
 * room; without it whatever was there is replaced.
 */
fun Project.paste(trackId: Long, at: Long, clipboard: Clipboard, insert: Boolean = true): Project {
    if (clipboard.length == 0L) return this
    // Sources are matched by their file: an id can be given again after an undo
    var project = this
    val ids = clipboard.sources.associate { source ->
        if (project.sources.none { it.file == source.file }) {
            project = project.addSource(source.file, source.name, source.sampleRate, source.channels, source.frames)
        }
        source.id to project.sources.first { it.file == source.file }.id
    }
    return project.place(trackId, at, clipboard.length, clipboard.clips.map { it.copy(sourceId = ids[it.sourceId] ?: it.sourceId) }, insert)
}

private fun Project.place(trackId: Long, at: Long, length: Long, clips: List<Clip>, insert: Boolean): Project {
    val cleared = if (insert) {
        split(trackId, at)
    } else {
        delete(FrameRange(at, at + length), setOf(trackId))
    }
    var next = cleared.nextId
    val existing = cleared.requireTrack(trackId).clips.map {
        if (insert && it.position >= at) it.copy(position = it.position + length) else it
    }
    val pasted = clips.map { it.copy(id = next++, position = at + it.position) }
    val result = cleared.replaceClips(trackId, (existing + pasted).sortedBy { it.position }, next)
    // Markers stay on their audio, as long as every track moved
    if (!insert || tracks.any { it.id != trackId }) return result
    fun moved(marker: Marker): Marker {
        val (start, end) = marker.range.start to marker.range.end
        val newStart = if (start >= at) start + length else start
        val newEnd = if (end > at || start >= at) end + length else end
        return marker.copy(range = FrameRange(newStart, newEnd))
    }
    return result.copy(markers = result.markers.map(::moved))
}

/** Puts [clipboard] in the place of [range]: what follows moves to fit its length. */
fun Project.pasteOver(trackId: Long, range: FrameRange, clipboard: Clipboard): Project {
    if (clipboard.length == 0L) return this
    return delete(range, setOf(trackId), ripple = true).paste(trackId, range.start, clipboard)
}

/** Repeats [range] right after itself. */
fun Project.duplicate(trackId: Long, range: FrameRange): Project =
    paste(trackId, range.end, copyOf(trackId, range))

/** Refused if the clip would overlap another. */
fun Project.moveClip(clipId: Long, toTrackId: Long, position: Long): Project {
    val clip = requireClip(clipId).second.copy(position = position)
    requireTrack(toTrackId)
    return copy(
        tracks = tracks.map { track ->
            val others = track.clips.filter { it.id != clipId }
            if (track.id == toTrackId) {
                track.copy(clips = (others + clip).sortedBy { it.position })
            } else {
                track.copy(clips = others)
            }
        },
    )
}

/**
 * Drags the left edge of a clip to [frame]. The audio stays in place on the
 * timeline. Stops at the previous clip and at the ends of the source.
 */
fun Project.trimStart(clipId: Long, frame: Long): Project {
    val (track, clip) = requireClip(clipId)
    val previousEnd = track.clips.lastOrNull { it.position < clip.position }?.end ?: 0
    val lowest = maxOf(previousEnd, clip.position - clip.range.start)
    val start = frame.coerceIn(lowest, clip.end - 1)
    val length = clip.end - start
    val fadeIn = minOf(clip.fadeIn, length)
    return changeClip(
        clip.copy(
            range = FrameRange(clip.range.end - length, clip.range.end),
            position = start,
            fadeIn = fadeIn,
            fadeOut = minOf(clip.fadeOut, length - fadeIn),
        ),
    )
}

/** Like [trimStart] for the right edge. */
fun Project.trimEnd(clipId: Long, frame: Long): Project {
    val (track, clip) = requireClip(clipId)
    val source = requireNotNull(source(clip.sourceId))
    val nextStart = track.clips.firstOrNull { it.position > clip.position }?.position ?: Long.MAX_VALUE
    val highest = minOf(nextStart, clip.position + source.lengthAt(sampleRate) - clip.range.start)
    val length = frame.coerceIn(clip.position + 1, highest) - clip.position
    val fadeOut = minOf(clip.fadeOut, length)
    return changeClip(
        clip.copy(
            range = FrameRange(clip.range.start, clip.range.start + length),
            fadeIn = minOf(clip.fadeIn, length - fadeOut),
            fadeOut = fadeOut,
        ),
    )
}

/** The part of a clip within [keep] of the timeline. A fade survives only at its own edge. */
private fun Clip.piece(keep: FrameRange, id: Long): Clip {
    val fadeIn = if (keep.start == position) minOf(fadeIn, keep.length) else 0
    return copy(
        id = id,
        range = FrameRange(range.start + keep.start - position, range.start + keep.end - position),
        position = keep.start,
        fadeIn = fadeIn,
        ramps = ramps.map { it.movedBy(position - keep.start) }.filter { it.start < keep.length && it.end > 0 },
        fadeOut = if (keep.end == end) minOf(fadeOut, keep.length - fadeIn) else 0,
    )
}

private fun Project.requireTrack(id: Long): Track = requireNotNull(track(id)) { "No such track" }

private fun Project.requireClip(id: Long): Pair<Track, Clip> {
    for (track in tracks) {
        val clip = track.clips.firstOrNull { it.id == id }
        if (clip != null) return track to clip
    }
    throw IllegalArgumentException("No such clip")
}

private fun Project.replaceClips(trackId: Long, clips: List<Clip>, newNextId: Long): Project =
    copy(tracks = tracks.map { if (it.id == trackId) it.copy(clips = clips) else it }, nextId = newNextId)

private fun Project.changeClip(changed: Clip): Project =
    copy(tracks = tracks.map { track -> track.copy(clips = track.clips.map { if (it.id == changed.id) changed else it }) })
