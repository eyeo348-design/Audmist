package com.audmist.core

/**
 * What a track sounds like: its clips in their places, silence between them.
 * [sourceOf] gives the sound a clip reads, already in [format]. Nothing is copied or written, so an edit of hours of audio is
 * instant. Closing it leaves the sources
 * open: whoever opened them closes them, after every edit is gone.
 */
class ClipsSource(
    override val format: AudioFormat,
    private val clips: List<Clip>,
    private val sourceOf: (Clip) -> AudioSource,
) : AudioSource {
    /** For clips that all read the same sound. */
    constructor(original: AudioSource, clips: List<Clip>) : this(original.format, clips, { original })

    override val totalFrames: Long = clips.lastOrNull()?.end ?: 0

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        if (startFrame < 0) return Outcome.Failure(AppError.Unexpected(IllegalArgumentException("Before the start")))
        val count = (totalFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
        buffer.frames = count
        val channels = format.channels
        for (c in 0 until channels) buffer.channel(c).fill(0f, 0, count)

        var piece: AudioBuffer? = null
        for (clip in clips) {
            if (clip.isSilent) continue
            val from = maxOf(clip.position, startFrame)
            val to = minOf(clip.end, startFrame + count)
            if (from >= to) continue
            val length = (to - from).toInt()
            val part = piece?.takeIf { it.capacity >= length } ?: AudioBuffer(format, length).also { piece = it }
            var done = 0
            while (done < length) {
                part.frames = length - done
                val result = sourceOf(clip).read(clip.range.start + from - clip.position + done, part)
                if (result is Outcome.Failure) return result
                if (part.frames == 0) return Outcome.Failure(AppError.CorruptedData())
                val got = minOf(part.frames, length - done)
                val at = (from - startFrame).toInt() + done
                val factor = Samples.fromDecibels(clip.gainDb)
                for (c in 0 until channels) {
                    val heard = part.channel(c)
                    if (factor != 1f) for (i in 0 until got) heard[i] *= factor
                    if (clip.isFaded) {
                        val first = from + done - clip.position
                        for (i in 0 until got) heard[i] *= clip.fadeAt(first + i)
                    }
                    heard.copyInto(buffer.channel(c), at, 0, got)
                }
                done += got
            }
        }
        return Outcome.Success(count)
    }

    override fun close() = Unit
}

/** For something that borrows a source: closing the borrowed one does nothing. */
fun AudioSource.borrowed(): AudioSource = object : AudioSource by this {
    override fun close() = Unit
}

/**
 * Keeps only [range] of the given tracks and moves it to the start, as the Trim
 * of BandLab. ([trimTo] leaves it where it was.)
 */
fun Project.cropTo(range: FrameRange, trackIds: Set<Long>): Project {
    if (range.isEmpty) return this
    val trimmed = trimTo(range, trackIds)
    return if (range.start == 0L) trimmed else trimmed.delete(FrameRange(0, range.start), trackIds, ripple = true)
}
