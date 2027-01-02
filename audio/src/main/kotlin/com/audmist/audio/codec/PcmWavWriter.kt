package com.audmist.audio.codec

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

private const val HEADER_SIZE = 44
private const val MAX_DATA = 0xFFFF_FFFFL - HEADER_SIZE
private const val BUFFER_SIZE = 256 * 1024

/**
 * Streams decoded PCM (16-bit or Float32, little-endian) into a WAV file.
 * Sizes stay 0 until [finish], which marks the file as unfinished.
 */
internal class PcmWavWriter(
    private val channel: FileChannel,
    private val sampleRate: Int,
    private val channels: Int,
    private val isFloat: Boolean,
    private val bytesPerSample: Int = if (isFloat) 4 else 2,
) {
    private var dataSize = 0L
    private var onDisk = 0L
    private val frameSize = channels * bytesPerSample

    /** Frames handed over so far, and those a reader of the file can see. */
    val frames get() = dataSize / frameSize
    val readableFrames get() = onDisk / frameSize

    // Decoders hand out tiny blocks: collect them and write to disk in large ones
    private val pending = ByteBuffer.allocateDirect(BUFFER_SIZE)

    init {
        writeHeader()
    }

    fun write(pcm: ByteBuffer) {
        if (dataSize + pcm.remaining() > MAX_DATA) throw IOException("Audio is too long for WAV")
        dataSize += pcm.remaining()
        if (pcm.remaining() > pending.remaining()) flush()
        if (pcm.remaining() > pending.capacity()) {
            while (pcm.hasRemaining()) onDisk += channel.write(pcm)
        } else {
            pending.put(pcm)
        }
    }

    fun finish() {
        flush()
        channel.position(0)
        writeHeader()
    }

    /** Writes the sizes of what there is, so that an unfinished file still opens. */
    fun sync() {
        flush()
        val end = channel.position()
        channel.position(0)
        writeHeader()
        channel.position(end)
    }

    private fun flush() {
        pending.flip()
        while (pending.hasRemaining()) onDisk += channel.write(pending)
        pending.clear()
    }

    private fun writeHeader() {
        val blockAlign = channels * bytesPerSample
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(if (dataSize == 0L) 0 else (dataSize + HEADER_SIZE - 8).toInt())
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort((if (isFloat) 3 else 1).toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * blockAlign)
        header.putShort(blockAlign.toShort())
        header.putShort((bytesPerSample * 8).toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize.toInt())
        header.flip()
        while (header.hasRemaining()) channel.write(header)
    }
}
