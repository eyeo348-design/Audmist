package com.audmist.audio.codec

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.AudioSource
import com.audmist.core.Growth
import com.audmist.core.Outcome
import com.audmist.core.Samples
import com.audmist.core.toAppError
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

private const val TAG_PCM = 1
private const val TAG_FLOAT = 3
private const val TAG_EXTENSIBLE = 0xFFFE
private const val UNKNOWN_SIZE = 0xFFFF_FFFFL

private class WavException(val error: AppError) : Exception()

private fun corrupted(): Nothing = throw WavException(AppError.CorruptedData())
private fun unsupported(): Nothing = throw WavException(AppError.UnsupportedFormat())

private class WavInfo(
    val format: AudioFormat,
    val isFloat: Boolean,
    val bytesPerSample: Int,
    val dataStart: Long,
    val frames: Long,
)

/** Reads PCM 8/16/24/32 and Float32 WAV files piece by piece. */
internal class WavSource private constructor(
    private val channel: FileChannel,
    private val info: WavInfo,
    /** Set while the file is still being written. */
    private val growth: Growth?,
) : AudioSource {
    override val format = info.format
    override val totalFrames get() = growth?.total ?: info.frames
    override val readyFrames get() = growth?.ready ?: info.frames

    private val frameSize = info.bytesPerSample * info.format.channels
    private var bytes = littleEndian(0)

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> {
        buffer.frames = 0
        return try {
            require(startFrame >= 0) { "Negative position: $startFrame" }
            require(buffer.format == format) { "Buffer format differs from source format" }

            val count = (readyFrames - startFrame).coerceIn(0L, buffer.capacity.toLong()).toInt()
            if (count > 0) {
                val size = count * frameSize
                if (bytes.capacity() < size) bytes = littleEndian(size)
                bytes.clear()
                bytes.limit(size)
                channel.readFully(bytes, info.dataStart + startFrame * frameSize)
                bytes.flip()
                buffer.frames = count
                for (i in 0 until count) {
                    for (c in 0 until format.channels) buffer.channel(c)[i] = nextSample()
                }
            }
            Outcome.Success(count)
        } catch (e: Exception) {
            buffer.frames = 0
            Outcome.Failure(e.toAppError())
        }
    }

    private fun nextSample(): Float = when {
        info.isFloat -> bytes.float.let { if (it.isFinite()) it else 0f }
        info.bytesPerSample == 1 -> Samples.fromUnsigned8(bytes.get().toInt() and 0xFF)
        info.bytesPerSample == 2 -> Samples.fromInt16(bytes.short)
        info.bytesPerSample == 3 -> {
            val low = bytes.get().toInt() and 0xFF
            val middle = bytes.get().toInt() and 0xFF
            val high = bytes.get().toInt() // keeps the sign
            Samples.fromInt24((high shl 16) or (middle shl 8) or low)
        }
        else -> Samples.fromInt32(bytes.int)
    }

    override fun close() = channel.close()

    companion object {
        /** On failure the channel is closed. */
        fun open(channel: FileChannel, growth: Growth? = null): Outcome<AudioSource> = try {
            Outcome.Success(WavSource(channel, parse(channel), growth))
        } catch (e: Exception) {
            runCatching { channel.close() }
            Outcome.Failure(if (e is WavException) e.error else e.toAppError())
        }

        private fun parse(channel: FileChannel): WavInfo {
            val fileSize = channel.size()
            if (fileSize < 12) corrupted()
            val riff = channel.block(0, 12)
            val container = riff.id()
            val riffSize = riff.int.toLong() and UNKNOWN_SIZE
            if (container == "RF64") unsupported()
            if (container != "RIFF" || riff.id() != "WAVE") unsupported()

            var fmt: ByteBuffer? = null
            var position = 12L
            while (position + 8 <= fileSize) {
                val header = channel.block(position, 8)
                val name = header.id()
                val size = header.int.toLong() and UNKNOWN_SIZE
                val start = position + 8
                if (name == "fmt ") {
                    if (size < 16 || start + size > fileSize) corrupted()
                    fmt = channel.block(start, minOf(size, 40L).toInt())
                } else if (name == "data") {
                    val available = fileSize - start
                    // A recording that was cut off has a wrong or empty size:
                    // keep everything that reached the file
                    val unfinished = size == UNKNOWN_SIZE || (size == 0L && riffSize == 0L)
                    val length = if (unfinished) available else minOf(size, available)
                    return describe(fmt ?: corrupted(), start, length)
                }
                position = start + size + (size and 1) // chunks are padded to even sizes
            }
            corrupted()
        }

        private fun describe(fmt: ByteBuffer, dataStart: Long, dataLength: Long): WavInfo {
            var tag = fmt.short.toInt() and 0xFFFF
            val channels = fmt.short.toInt() and 0xFFFF
            val sampleRate = fmt.int
            fmt.int // bytes per second
            val blockAlign = fmt.short.toInt() and 0xFFFF
            val bits = fmt.short.toInt() and 0xFFFF
            if (tag == TAG_EXTENSIBLE) {
                if (fmt.limit() < 40) corrupted()
                tag = fmt.getShort(24).toInt() and 0xFFFF // start of the sub-format GUID
            }

            val supported = (tag == TAG_PCM && bits in setOf(8, 16, 24, 32)) ||
                (tag == TAG_FLOAT && bits == 32)
            if (!supported || channels !in 1..2 || sampleRate !in 1..384_000) unsupported()
            if (blockAlign != channels * bits / 8) corrupted()

            return WavInfo(
                format = AudioFormat(sampleRate, channels),
                isFloat = tag == TAG_FLOAT,
                bytesPerSample = bits / 8,
                dataStart = dataStart,
                frames = dataLength / blockAlign,
            )
        }

        private fun littleEndian(size: Int): ByteBuffer =
            ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

        private fun FileChannel.block(position: Long, size: Int): ByteBuffer {
            val buffer = littleEndian(size)
            readFully(buffer, position)
            buffer.flip()
            return buffer
        }

        private fun ByteBuffer.id(): String = String(CharArray(4) { (get().toInt() and 0xFF).toChar() })

        private fun FileChannel.readFully(target: ByteBuffer, position: Long) {
            var offset = position
            while (target.hasRemaining()) {
                val read = read(target, offset)
                if (read < 0) throw IOException("Unexpected end of file")
                offset += read
            }
        }
    }
}
