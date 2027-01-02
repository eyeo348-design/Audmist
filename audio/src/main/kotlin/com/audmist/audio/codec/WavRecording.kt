package com.audmist.audio.codec

import com.audmist.core.AudioFormat
import com.audmist.core.RecordSink
import com.audmist.core.Samples
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A recording as a 16-bit WAV file: as much as a phone's microphone gives, at half the size of float. */
internal class WavRecording(file: File, format: AudioFormat) : RecordSink {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val writer = PcmWavWriter(out.channel, format.sampleRate, format.channels, isFloat = false)
    private var bytes = ByteBuffer.allocate(0)

    override fun write(samples: FloatArray, count: Int) {
        if (bytes.capacity() < count * 2) bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.clear()
        for (i in 0 until count) bytes.putShort(Samples.toInt16(samples[i]))
        bytes.flip()
        writer.write(bytes)
    }

    override fun sync() = writer.sync()

    override fun finish() = writer.finish()

    override fun close() = out.close()
}
