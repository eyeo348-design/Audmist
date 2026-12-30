package com.audmist.audio

import android.media.AudioAttributes
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import com.audmist.core.AppError
import com.audmist.core.AppLog
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioOutput
import com.audmist.core.Outcome
import com.audmist.core.outcomeOf
import java.io.IOException
import android.media.AudioFormat as AndroidFormat

/** Plays through the phone's current output: speaker, headphones or Bluetooth. */
fun openAudioOutput(format: AudioFormat): Outcome<AudioOutput> = outcomeOf { TrackOutput(format) }

private const val WAIT_MS = 10L
private const val STUCK_MS = 2_000L

private class TrackOutput(override val format: AudioFormat) : AudioOutput {
    private val channelMask =
        if (format.channels == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO

    private val track: AudioTrack
    private val interleaved = FloatArray(8192 * format.channels)
    private var writtenFrames = 0L

    @Volatile
    private var stopped = false

    @Volatile
    private var paused = false
    private var released = false // guarded by this

    init {
        val minimum = AudioTrack.getMinBufferSize(format.sampleRate, channelMask, AndroidFormat.ENCODING_PCM_FLOAT)
        if (minimum <= 0) throw IOException("No output for $format")
        // At least 100 ms: a small margin against gaps on a slow phone
        val bytes = maxOf(minimum * 2, format.sampleRate / 10 * format.channels * Float.SIZE_BYTES)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AndroidFormat.Builder()
                    .setEncoding(AndroidFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(format.sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bytes)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IOException("The audio output could not be opened")
        }
        track.play()
    }

    private val stamp = AudioTimestamp()
    private var stampsAfter = 0L // older timestamps are from before a pause
    private var latency = 0L // handed to Android but not yet out of the speaker
    private var reported = 0L

    /**
     * What is coming out of the speaker now, so that the playhead matches the
     * ear. Android says when a frame reaches the output; its plain counter runs
     * ahead by the latency and only fills in until the first timestamp.
     */
    override val playedFrames: Long
        get() = synchronized(this) {
            if (released || paused) return reported
            // The counter is 32 bits without a sign
            val head = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
            val now = System.nanoTime()
            if (track.getTimestamp(stamp) && stamp.nanoTime >= stampsAfter) {
                val heard = stamp.framePosition + (now - stamp.nanoTime) * format.sampleRate / 1_000_000_000
                latency = (head - heard).coerceIn(0L, format.sampleRate.toLong())
            }
            reported = maxOf(reported, head - latency)
            reported
        }

    private var feeder: Thread? = null

    override fun write(buffer: AudioBuffer): Outcome<Unit> {
        // Whoever feeds the speaker goes before everything else in the app:
        // on a slow phone a decoding beside it would otherwise cause gaps
        if (feeder !== Thread.currentThread()) {
            feeder = Thread.currentThread()
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        }
        require(buffer.format == format) { "Buffer format differs from output format" }
        require(buffer.frames * format.channels <= interleaved.size) { "Block too large" }
        buffer.writeInterleaved(interleaved)
        val result = send(interleaved, buffer.frames * format.channels)
        if (result == null) writtenFrames += buffer.frames
        return result ?: Outcome.Success(Unit)
    }

    private fun send(samples: FloatArray, count: Int): Outcome.Failure? {
        var sent = 0
        while (sent < count && !stopped) {
            val result = track.write(samples, sent, count - sent, AudioTrack.WRITE_BLOCKING)
            if (result < 0) return Outcome.Failure(AppError.Io(IOException("AudioTrack error $result")))
            sent += result
            // A paused track takes nothing more once it is full
            if (result == 0) Thread.sleep(WAIT_MS)
        }
        return null
    }

    override fun finish() {
        // A track starts only once its buffer has filled, so a very short sound
        // would never be heard: push it through with silence
        val silence = FloatArray(track.bufferSizeInFrames * format.channels)
        if (send(silence, silence.size) != null) return

        // The silence above has pushed the end through the latency
        var last = -1L
        var stuck = 0L
        while (!stopped && playedFrames < writtenFrames && stuck < STUCK_MS) {
            Thread.sleep(WAIT_MS)
            val now = playedFrames
            stuck = if (now == last && !paused) stuck + WAIT_MS else 0
            last = now
        }
    }

    @Synchronized
    override fun pause() {
        playedFrames // remembered while paused
        paused = true
        if (!released) track.pause()
    }

    @Synchronized
    override fun resume() {
        stampsAfter = System.nanoTime()
        paused = false
        if (!released && !stopped) track.play()
    }

    @Synchronized
    override fun stop() {
        stopped = true
        if (!released) {
            track.pause()
            track.flush()
        }
    }

    @Synchronized
    override fun close() {
        if (released) return
        // Each underrun is a gap that could be heard; one at the very end is normal
        val seconds = writtenFrames / format.sampleRate
        // Seeking makes many short outputs: they would push everything else out of the log
        if (seconds >= 5) {
            AppLog.i(
                "Output",
                "Closed $format after $seconds s, buffer ${track.bufferSizeInFrames}, ${track.underrunCount} underruns",
            )
        }
        stop()
        released = true
        track.release()
    }
}
