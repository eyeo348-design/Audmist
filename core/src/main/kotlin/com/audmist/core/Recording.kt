package com.audmist.core

import kotlin.math.abs

/** Where recorded sound comes from: the microphone, or a stand-in for tests. */
interface RecordInput : AutoCloseable {
    val format: AudioFormat

    /** Whether the system hands out float samples; false when they are 16-bit ones widened. */
    val isFloat: Boolean

    fun start()

    /** The system has the microphone for something else, as a call. Asked between reads. */
    val interrupted: Boolean get() = false

    /** The way the sound takes, once started; null when not told. */
    val route: InputRoute? get() = null

    /** Fills [target] with interleaved samples and waits for them. Negative means the input failed. */
    fun read(target: FloatArray): Int
}

/** Where recorded sound goes. */
interface RecordSink : AutoCloseable {
    fun write(samples: FloatArray, count: Int)

    /** Makes what was written so far a whole file, should the app be killed. */
    fun sync()

    fun finish()
}

/**
 * How a recording ended. What was recorded is kept also after a [failure].
 * [pauses] are the frames where a pause joins what came before it to what came after.
 */
data class RecordResult(
    val frames: Long,
    val failure: AppError? = null,
    val pauses: List<Long> = emptyList(),
    /** Stopped because one file takes no more. */
    val reachedLimit: Boolean = false,
)

/** A 16-bit input never reaches 1.0: this near the top it has clipped. */
const val CLIP_LEVEL = 0.999f

private const val LEAST_FREE_BYTES = 50L * 1024 * 1024
private const val SILENT_AFTER_SECONDS = 2

/** How each sample of a recording is written. Float rounds nothing and is the usual one. */
enum class BitDepth(val bytes: Int, val label: String) {
    PCM16(2, "16-bit"),
    PCM24(3, "24-bit"),
    FLOAT32(4, "32-bit float"),
}

/** The rates offered for a recording; a phone may refuse some. */
val RECORD_RATES = listOf(16_000, 22_050, 44_100, 48_000, 96_000)

fun bytesPerSecond(format: AudioFormat, depth: BitDepth): Long =
    format.sampleRate.toLong() * format.channels * depth.bytes

/** A WAV file counts its bytes in 32 bits: this is kept a little under that end. */
const val LONGEST_RECORDING_BYTES = 4_000_000_000L

/** Under this much time left, it is said in the colour of a warning. */
const val LITTLE_TIME_LEFT_SECONDS = 300L

private const val WAV_HEADER_BYTES = 44

/** The size of the file holding [frames]. */
fun recordingBytes(frames: Long, format: AudioFormat, depth: BitDepth): Long =
    WAV_HEADER_BYTES + frames * format.channels * depth.bytes

/** The most frames one file takes. */
fun longestRecording(format: AudioFormat, depth: BitDepth): Long =
    LONGEST_RECORDING_BYTES / (format.channels * depth.bytes)

/**
 * How long can still be recorded, into a file that already has [written] bytes:
 * until the phone is nearly full, or the file is as long as a WAV can be.
 */
fun recordableSeconds(freeBytes: Long, format: AudioFormat, depth: BitDepth, written: Long = 0): Long =
    minOf(freeBytes - LEAST_FREE_BYTES, LONGEST_RECORDING_BYTES - written).coerceAtLeast(0) /
        bytesPerSecond(format, depth)

/** A size as a person says it. Rounded up: better told more than it takes. */
fun sizeText(bytes: Long): String = when {
    bytes < 1_000_000 -> "أقل من 1 ميجا"
    bytes < 1_000_000_000 -> "${(bytes + 999_999) / 1_000_000} ميجا"
    else -> "${(bytes + 99_999_999) / 100_000_000 / 10.0} جيجا"
}

/** A length of time in its two largest parts. Rounded down: never promises more. */
fun durationText(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours > 0 -> "$hours ساعة" + if (minutes > 0) " و$minutes دقيقة" else ""
        minutes > 0 -> "$minutes دقيقة"
        else -> "$seconds ثانية"
    }
}

/**
 * Moves sound from [input] to [sink] until told to stop. [run] belongs on a
 * thread of its own; the rest may be called from any other.
 *
 * While paused the input is still read and thrown away, so that resuming does
 * not start with sound from before. The block going into a pause fades out and
 * the one coming out of it fades in (20 ms each): a hard join would click.
 */
class Recorder(
    private val input: RecordInput,
    private val sink: RecordSink,
    private val maxFrames: Long = Long.MAX_VALUE,
    // Last, so that it can trail the call
    private val freeBytes: () -> Long,
) {
    val format = input.format

    val isFloat = input.isFloat

    /**
     * Some sample fell between two steps of 16-bit. A phone may hand out floats
     * that hold no more than its 16-bit would; this tells which it was.
     */
    @Volatile
    var finerThan16Bit = false
        private set

    @Volatile
    var paused = false

    /** Told of each join as it is made, on the recording thread. */
    var onJoin: (Long) -> Unit = {}

    @Volatile
    private var stopping = false

    @Volatile
    var frames = 0L
        private set

    /** The input is taken away: held as by a pause, until it is given back. */
    @Volatile
    var interrupted = false
        private set

    /** How many times that has happened. */
    @Volatile
    var interruptions = 0
        private set

    /** Another microphone took over while recording: at which frame, and which. */
    var routeChange: Pair<Long, MicKind>? = null
        @Synchronized get
        private set

    /** How many joins a pause has made so far. */
    @Volatile
    var pauseCount = 0
        private set

    /** Nothing but zeros for a while: the system or another app holds the microphone. */
    @Volatile
    var silent = false
        private set

    @Volatile
    var clipped = false
        private set

    /**
     * Left and right were not the same at some point. A phone with one
     * microphone may accept stereo and hand the same sound to both.
     */
    @Volatile
    var channelsDiffer = false
        private set

    /** The loudest sample written to the file. */
    @Volatile
    var highest = 0f
        private set

    private val peaks = FloatArray(format.channels)

    /** The loudest of each channel since this was last asked, for the meter. */
    fun takePeaks(): FloatArray = synchronized(peaks) { peaks.copyOf().also { peaks.fill(0f) } }

    fun stop() {
        stopping = true
    }

    /** Records until [stop] or a failure, then closes both ends. */
    fun run(): RecordResult {
        // 20 ms: the meter moves smoothly and a stop is obeyed at once
        val block = FloatArray(format.sampleRate / 50 * format.channels)
        var failure: AppError? = null
        var unsynced = 0
        var zeros = 0L
        var held = false
        var full = false
        val pauses = ArrayList<Long>()
        try {
            input.start()
            var first: MicKind? = null
            while (!stopping) {
                val count = input.read(block)
                if (count < 0) {
                    failure = AppError.Io(java.io.IOException("Microphone error $count"))
                    break
                }
                val kind = input.route?.kind
                if (first == null) {
                    first = kind
                } else if (kind != null && kind != first && routeChange == null) {
                    routeChange = frames to kind
                }
                var loud = 0f
                synchronized(peaks) {
                    for (i in 0 until count) {
                        val level = abs(block[i])
                        val channel = i % format.channels
                        if (level > peaks[channel]) peaks[channel] = level
                        if (level > loud) loud = level
                    }
                }
                val read = count / format.channels
                zeros = if (loud == 0f) zeros + read else 0
                silent = zeros >= SILENT_AFTER_SECONDS * format.sampleRate
                if (count == 0) continue
                if (frames + read > maxFrames) {
                    full = true
                    break
                }
                val away = input.interrupted
                if (away && !interrupted) interruptions++
                interrupted = away
                val pausing = paused || away
                if (pausing && held) continue
                if (loud >= CLIP_LEVEL) clipped = true
                if (loud > highest) highest = loud
                if (format.channels == 2 && !channelsDiffer) {
                    channelsDiffer = (0 until count - 1 step 2).any { block[it] != block[it + 1] }
                }
                if (!finerThan16Bit) finerThan16Bit = (0 until count).any { block[it] * 32768f % 1f != 0f }
                var joins = false
                if (pausing) {
                    held = true
                    // Nothing before it: there is nothing to join
                    if (frames == 0L) continue
                    fade(block, count, rising = false)
                    joins = true
                } else if (held) {
                    held = false
                    if (frames > 0) fade(block, count, rising = true)
                }
                sink.write(block, count)
                frames += read
                unsynced += read
                if (joins) {
                    pauses += frames
                    pauseCount = pauses.size
                }
                // A pause may be long, and the app killed during it: all of it is on the disk
                if (joins || unsynced >= format.sampleRate) {
                    unsynced = 0
                    sink.sync()
                    if (joins) onJoin(frames)
                    if (freeBytes() < LEAST_FREE_BYTES) {
                        failure = AppError.NoSpaceLeft()
                        break
                    }
                }
            }
        } catch (e: Exception) {
            failure = e.toAppError()
        }
        try {
            sink.finish()
        } catch (e: Exception) {
            if (failure == null) failure = e.toAppError()
        }
        try {
            input.close()
            sink.close()
        } catch (e: Exception) {
            AppLog.e("Record", "Closing failed", e)
        }
        // A pause that nothing followed joins nothing
        return RecordResult(frames, failure, pauses.filter { it < frames }, full)
    }

    private fun fade(block: FloatArray, count: Int, rising: Boolean) {
        val length = count / format.channels
        for (i in 0 until count) {
            val at = i / format.channels
            block[i] *= (if (rising) at else length - 1 - at).toFloat() / maxOf(length - 1, 1)
        }
    }
}
