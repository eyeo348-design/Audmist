package com.audmist.audio.codec

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.audmist.audio.DecodeTimings
import com.audmist.core.AppError
import com.audmist.core.AppLog
import com.audmist.core.Outcome
import com.audmist.core.toAppError
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

private const val WAIT_US = 2_000L
private const val STALL_MS = 10_000L

private class DecodeException(val error: AppError) : Exception()

private fun unsupported(cause: Throwable? = null): Nothing =
    throw DecodeException(AppError.UnsupportedFormat(cause))

/** [declaredUs] is the length the file claims to have, 0 when it does not say. */
internal class Decoded(val declaredUs: Long, val timings: DecodeTimings)

/** Decodes the first audio track of a compressed file into a WAV file. */
internal object MediaCodecDecoder {
    fun decode(
        input: FileDescriptor,
        destination: File,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
        playable: Playable? = null,
    ): Outcome<Decoded> {
        val temp = File(destination.path + ".tmp")
        val started = System.nanoTime()
        return try {
            var declaredUs = 0L
            var readNanos = 0L
            var writeNanos = 0L
            val extractor = MediaExtractor()
            try {
                try {
                    extractor.setDataSource(input)
                } catch (e: Exception) {
                    // Damaged files make this throw all sorts of things
                    unsupported(e)
                }
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: unsupported()
                extractor.selectTrack(track)
                decodeTrack(extractor, extractor.getTrackFormat(track), temp, isCancelled, onProgress, playable)
                    .let { (duration, read, write) ->
                        declaredUs = duration
                        readNanos = read
                        writeNanos = write
                    }
            } finally {
                extractor.release()
            }
            if (!temp.renameTo(destination)) throw IOException("Could not rename ${temp.name}")
            val totalNanos = System.nanoTime() - started
            val timings = DecodeTimings(readNanos / 1_000_000, writeNanos / 1_000_000, totalNanos / 1_000_000)
            Outcome.Success(Decoded(declaredUs, timings))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Decoder", "Decoding failed", e)
            Outcome.Failure(e.asDecodeError())
        } finally {
            // An open file stays readable after this
            temp.delete()
            playable?.stop()
        }
    }

    private fun Exception.asDecodeError(): AppError = when {
        this is DecodeException -> error
        this is MediaCodec.CodecException -> AppError.CorruptedData(this)
        // How Android's extractor and codecs react to broken data
        this is IllegalStateException || this is IllegalArgumentException -> AppError.CorruptedData(this)
        this is IOException && message?.contains("ENOSPC") == true -> AppError.NoSpaceLeft(this)
        else -> toAppError()
    }

    private fun decodeTrack(
        extractor: MediaExtractor,
        format: MediaFormat,
        output: File,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
        playable: Playable?,
    ): Triple<Long, Long, Long> { // declared length, time reading, time writing
        var writeNanos = 0L
        val mime = format.getString(MediaFormat.KEY_MIME) ?: unsupported()
        val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }
        AppLog.i("Decoder", "Decoding $mime")
        checkSpace(format, duration, output)
        val codec = try {
            MediaCodec.createDecoderByType(mime)
        } catch (e: Exception) {
            unsupported(e)
        }
        var reader: SampleReader? = null
        try {
            // Not playing in real time: let the codec run as fast as it can
            format.setInteger(MediaFormat.KEY_PRIORITY, 1)
            codec.configure(format, null, null, 0)
            codec.start()
            val maxSampleSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else {
                0
            }
            val samples = SampleReader(extractor, maxSampleSize).also { reader = it }
            FileOutputStream(output).channel.use { channel ->
                var writer: PcmWavWriter? = null
                var layout: Triple<Int, Int, Boolean>? = null // rate, channels, float
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var lastActivity = System.currentTimeMillis()

                var outputDone = false
                var waitUs = 0L

                // Keep the codec busy: fill every free input and drain every ready
                // output, and sleep only when there was nothing at all to do
                while (!outputDone) {
                    if (isCancelled()) throw CancellationException("Decoding cancelled")
                    var worked = false

                    while (!inputDone) {
                        val sample = samples.peek() ?: break
                        sample.error?.let { throw it }
                        val index = codec.dequeueInputBuffer(0)
                        if (index < 0) break
                        if (sample.size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val buffer = codec.getInputBuffer(index) ?: error("No input buffer")
                            sample.data.position(0)
                            sample.data.limit(sample.size)
                            buffer.clear()
                            buffer.put(sample.data)
                            codec.queueInputBuffer(index, 0, sample.size, sample.timeUs, 0)
                        }
                        sample.data.clear()
                        samples.recycle(sample)
                        worked = true
                    }

                    var index = codec.dequeueOutputBuffer(info, waitUs)
                    while (index != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        worked = true
                        if (index >= 0) {
                            if (info.size > 0) {
                                val target = writer ?: run {
                                    val found = layoutOf(codec.outputFormat)
                                    layout = found
                                    PcmWavWriter(channel, found.first, found.second, found.third)
                                        .also { writer = it }
                                }
                                val buffer = codec.getOutputBuffer(index) ?: error("No output buffer")
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                val writeStarted = System.nanoTime()
                                target.write(buffer)
                                writeNanos += System.nanoTime() - writeStarted
                                layout?.let { (rate, _, _) ->
                                    playable?.written(output, target, rate, duration * rate / 1_000_000)
                                }
                                if (duration > 0) {
                                    onProgress((info.presentationTimeUs.toFloat() / duration).coerceIn(0f, 1f))
                                }
                            }
                            codec.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                                break
                            }
                        } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            // The layout may not change once audio has been written
                            if (layout != null && layout != layoutOf(codec.outputFormat)) unsupported()
                        }
                        index = codec.dequeueOutputBuffer(info, 0)
                    }

                    if (worked) {
                        waitUs = 0L
                        lastActivity = System.currentTimeMillis()
                    } else {
                        waitUs = WAIT_US
                        if (System.currentTimeMillis() - lastActivity > STALL_MS) {
                            throw DecodeException(AppError.CorruptedData())
                        }
                    }
                }
                val finishStarted = System.nanoTime()
                val written = writer ?: throw DecodeException(AppError.CorruptedData())
                written.finish()
                playable?.finish(written.frames)
                writeNanos += System.nanoTime() - finishStarted
            }
        } finally {
            // Stopped first: the extractor is released after this returns
            reader?.close()
            codec.release()
        }
        return Triple(duration, reader?.readNanos ?: 0L, writeNanos)
    }

    /** Fails at once, not after minutes of decoding, when the result cannot fit. */
    private fun checkSpace(format: MediaFormat, durationUs: Long, output: File) {
        if (durationUs <= 0 || !format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ||
            !format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
        ) return
        val frames = durationUs / 1_000_000.0 * format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        // 16-bit, which is what decoders produce unless asked otherwise
        val needed = (frames * format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) * 2).toLong()
        val folder = output.absoluteFile.parentFile ?: return
        if (folder.usableSpace < needed) throw DecodeException(AppError.NoSpaceLeft())
    }

    private fun layoutOf(format: MediaFormat): Triple<Int, Int, Boolean> {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val isFloat = encoding == AudioFormat.ENCODING_PCM_FLOAT
        if (!isFloat && encoding != AudioFormat.ENCODING_PCM_16BIT) unsupported()
        if (channels !in 1..2 || rate !in 1..384_000) unsupported()
        return Triple(rate, channels, isFloat)
    }
}
