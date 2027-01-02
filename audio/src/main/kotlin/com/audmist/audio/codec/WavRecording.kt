package com.audmist.audio.codec

import com.audmist.core.AudioFormat
import com.audmist.core.RECORDING_BYTES_PER_SAMPLE
import com.audmist.core.RecordSink
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A recording as a Float32 WAV file: the samples go to the disk as they came, none rounded or clipped. */
internal class WavRecording(file: File, format: AudioFormat) : RecordSink {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val writer = PcmWavWriter(out.channel, format.sampleRate, format.channels, isFloat = true)
    private var bytes = ByteBuffer.allocate(0)

    override fun write(samples: FloatArray, count: Int) {
        val size = count * RECORDING_BYTES_PER_SAMPLE
        if (bytes.capacity() < size) bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        bytes.clear()
        for (i in 0 until count) bytes.putFloat(samples[i])
        bytes.flip()
        writer.write(bytes)
    }

    override fun sync() = writer.sync()

    override fun finish() = writer.finish()

    override fun close() = out.close()
}
