package com.audmist.core

/*
 * Before and after, as the bypass button of a studio: the same arrangement with
 * and without what was done to the sound. Only the processing is taken off. Cuts,
 * moves and pastes stay, so both versions have the same length and the same
 * moment is heard in each.
 */

/** In a clip's extras: silence that was put between the sound, not sound that was muted. */
const val INSERTED_SILENCE_KEY = "inserted"

/** The clip with its own sound: no gain, no fades, and no longer muted. */
fun Clip.unprocessed(): Clip = copy(
    gainDb = 0f,
    fadeIn = 0,
    fadeOut = 0,
    ramps = emptyList(),
    isSilent = isSilent && INSERTED_SILENCE_KEY in extras,
)

/** Whether there is anything to hear the difference of. */
fun List<Clip>.isProcessed(): Boolean = any { it.unprocessed() != it }

/**
 * Two sounds of one shape, of which [useOther] picks the one that is read, while
 * it plays. The player keeps its place and its loop.
 */
class SwitchSource(private val main: AudioSource, private val other: AudioSource) : AudioSource {
    @Volatile
    var useOther = false

    override val format: AudioFormat get() = main.format
    override val totalFrames: Long get() = main.totalFrames
    override val readyFrames: Long get() = main.readyFrames

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> =
        (if (useOther) other else main).read(startFrame, buffer)

    override fun close() {
        main.close()
        other.close()
    }
}
