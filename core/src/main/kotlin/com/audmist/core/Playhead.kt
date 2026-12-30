package com.audmist.core

private const val MAX_AHEAD_NANOS = 100_000_000L
private const val NANOS = 1_000_000_000L

/**
 * Where to draw the playhead right now. The player reports only a few times a
 * second; between reports the position is carried forward by the clock, so the
 * line glides. Ask it once per screen frame, from one thread.
 */
class Playhead(
    private val sampleRate: Int,
    private val totalFrames: Long,
    /**
     * Extra delay the phone does not report, as with some Bluetooth headphones,
     * set by the user. Holds the line back while playing.
     */
    private val delayFrames: () -> Long = { 0 },
) {
    private var state = PlaybackState()
    private var shown = 0L
    private var began = 0L // where this run of playing started

    fun update(next: PlaybackState) {
        // Anything but moving on is shown exactly as reported
        val carryingOn = next.status == PlaybackStatus.PLAYING && state.status == PlaybackStatus.PLAYING &&
            next.loop == state.loop
        if (!carryingOn) shown = next.position
        if (next.status == PlaybackStatus.PLAYING && state.status != PlaybackStatus.PLAYING) began = next.position
        state = next
    }

    fun frameAt(nanos: Long): Long {
        if (state.status != PlaybackStatus.PLAYING) return state.position
        // Never far ahead of the last report: a stalled player must not seem to run
        val elapsed = (nanos - state.reportedAt).coerceIn(0, MAX_AHEAD_NANOS)
        var frame = (state.position + elapsed * sampleRate / NANOS - delayFrames()).coerceAtLeast(0)
        // The delay must not pull the line behind where playing began
        if (state.position >= began) frame = frame.coerceAtLeast(began)
        val loop = state.loop?.takeIf { state.position < it.end }
        if (loop != null && frame >= loop.end) {
            frame = loop.start + (frame - loop.end) % loop.length
        }
        frame = frame.coerceAtMost(totalFrames)

        // A report slightly behind the estimate must not make the line shake
        val back = shown - frame
        // In a short loop even a small step back can be the next time round
        val shake = minOf(sampleRate / 4L, loop?.let { it.length / 2 } ?: Long.MAX_VALUE)
        if (back <= 0 || back > shake) shown = frame
        return shown
    }
}

/**
 * Keeps the playhead on screen the way Audacity does, a page at a time: the view
 * stays still until the line nears the right edge or is out of sight.
 */
fun Viewport.following(frame: Long, width: Float): Viewport {
    val x = xOf(frame)
    if (x >= 0 && x <= width * 0.9f) return this
    return copy(start = (frame - width * 0.1 * framesPerPixel).coerceAtLeast(0.0))
}
