package com.audmist.core

import java.io.Closeable
import java.util.concurrent.Executors

enum class PlaybackStatus { STOPPED, PLAYING, PAUSED }

data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.STOPPED,
    /** Where playback is, or where it would start. */
    val position: Long = 0,
    /** When [position] was true, on the clock of System.nanoTime. */
    val reportedAt: Long = 0,
    /** Loudest sample just sent to the output. */
    val peak: Float = 0f,
    val loop: FrameRange? = null,
    /** Why it stopped, when something went wrong. */
    val error: AppError? = null,
)

/**
 * The transport of one sound: play, pause, stop, seek and loop. It owns the
 * source and reads it from its own thread, one playback after another.
 *
 * Like a tape in Audacity, stopping goes back to where playing started, so the
 * same spot can be heard again. Stopping once more goes to the very start. Call from any thread. [onChange] comes from any
 * thread too and must only pass the state on, without blocking.
 */
class PlaybackController(
    private val source: AudioSource,
    private val openOutput: (AudioFormat) -> Outcome<AudioOutput>,
    private val onChange: (PlaybackState) -> Unit = {},
) : Closeable {
    private class Session(val from: Long, val loop: FrameRange?) {
        @Volatile var stopped = false
        var output: AudioOutput? = null // guarded by the controller
    }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "playback") }
    private var session: Session? = null
    private var anchor = 0L
    private var closed = false

    var state = PlaybackState()
        @Synchronized get
        private set

    @Synchronized
    fun play() {
        if (closed || state.status == PlaybackStatus.PLAYING) return
        val current = session
        if (current != null) {
            current.output?.resume()
            publish(state.copy(status = PlaybackStatus.PLAYING))
            return
        }
        val loop = state.loop
        var from = state.position
        if (loop != null && from !in loop) from = loop.start
        if (from >= source.totalFrames) from = 0
        anchor = from
        start(from)
    }

    @Synchronized
    fun pause() {
        if (state.status != PlaybackStatus.PLAYING) return
        var position = state.position
        val current = session
        current?.output?.let {
            it.pause()
            position = heardPosition()
        }
        publish(state.copy(status = PlaybackStatus.PAUSED, position = position, peak = 0f))
    }

    @Synchronized
    fun stop() {
        if (state.status == PlaybackStatus.STOPPED) anchor = 0
        end()
        publish(state.copy(status = PlaybackStatus.STOPPED, position = anchor, peak = 0f))
    }

    /** Forwards, or backwards when negative. */
    @Synchronized
    fun skip(frames: Long) = seek(state.position + frames)

    /**
     * Steps back a little while paused, so that nothing is missed after an
     * interruption. Stop still returns to where playing started, and a loop is
     * not left.
     */
    @Synchronized
    fun rewind(frames: Long) {
        if (closed || state.status != PlaybackStatus.PAUSED) return
        val position = state.position
        val first = state.loop?.takeIf { position in it }?.start ?: 0
        val target = (position - frames).coerceAtLeast(first)
        end()
        publish(state.copy(position = target))
    }

    /** Playing carries on from the new place; paused or stopped just moves there. */
    @Synchronized
    fun seek(frame: Long) {
        if (closed) return
        // Not past what has been decoded
        val target = frame.coerceIn(0, source.readyFrames)
        anchor = target
        val wasPlaying = state.status == PlaybackStatus.PLAYING
        end()
        if (wasPlaying) start(target) else publish(state.copy(position = target))
    }

    /**
     * Repeats [range], or plays straight through when null. While playing, the
     * sound carries on from where it is, or jumps to the start of the range when
     * it is outside it.
     */
    @Synchronized
    fun setLoop(range: FrameRange?) {
        if (closed) return
        val loop = range?.clampedTo(source.totalFrames)?.takeUnless { it.isEmpty }
        if (loop == state.loop) return
        val status = state.status
        // Asked before the old playback is gone
        var position = if (status == PlaybackStatus.PLAYING) heardPosition() else state.position
        end()
        // The running playback was built around the old loop
        if (status == PlaybackStatus.PLAYING) {
            if (loop != null && position !in loop) position = loop.start
            publish(state.copy(loop = loop, position = position))
            start(position)
        } else {
            publish(state.copy(loop = loop))
        }
    }

    /** To the sample: the last report is up to a block old. */
    private fun heardPosition(): Long {
        val current = session
        val output = current?.output ?: return state.position
        return positionAfter(output.playedFrames, current.from, current.loop, source.totalFrames)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        end()
        closed = true
        // After the last playback has let go of it
        worker.execute { source.close() }
        worker.shutdown()
    }

    private fun end() {
        val current = session ?: return
        current.stopped = true
        current.output?.stop()
        session = null
    }

    private fun start(from: Long) {
        val loop = state.loop
        val current = Session(from, loop)
        session = current
        publish(state.copy(status = PlaybackStatus.PLAYING, position = from, error = null))
        worker.execute { run(current) }
    }

    private fun run(current: Session) {
        if (current.stopped) return
        val result = outcomeOf { openOutput(source.format) }.flatMap { it }.flatMap { output ->
            output.use {
                attach(current, it)
                outcomeOf {
                    play(source, it, current.from, current.loop, { current.stopped }) { position, peak ->
                        progress(current, position, peak)
                    }
                }.flatMap { played -> played }
            }
        }
        finished(current, (result as? Outcome.Failure)?.error)
    }

    @Synchronized
    private fun attach(current: Session, output: AudioOutput) {
        current.output = output
        if (current.stopped) output.stop() else if (state.status == PlaybackStatus.PAUSED) output.pause()
    }

    @Synchronized
    private fun progress(current: Session, position: Long, peak: Float) {
        // A replaced playback must not move the new one
        if (session !== current || state.status != PlaybackStatus.PLAYING) return
        publish(state.copy(position = position, peak = peak))
    }

    @Synchronized
    private fun finished(current: Session, error: AppError?) {
        // The output is closed by now: forget it before anyone resumes it
        current.output = null
        if (session !== current) return
        session = null
        publish(state.copy(status = PlaybackStatus.STOPPED, position = anchor, peak = 0f, error = error))
    }

    private fun publish(next: PlaybackState) {
        state = next.copy(reportedAt = System.nanoTime())
        onChange(state)
    }
}
