package com.audmist.audio.codec

import com.audmist.core.AudioFormat
import com.audmist.core.BitDepth
import com.audmist.core.RecordSink
import com.audmist.core.Samples
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * A recording as a WAV file. In float the samples go to the disk as they came.
 * In 16 or 24-bit a sample that falls between two steps is rounded, with the
 * dither of Audacity in 16-bit; one that is already on a step is left alone.
 */
internal class WavRecording(file: File, format: AudioFormat, private val depth: BitDepth) : RecordSink {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val writer = PcmWavWriter(
        out.channel, format.sampleRate, format.channels,
        isFloat = depth == BitDepth.FLOAT32, bytesPerSample = depth.bytes,
    )
    private val noise = Random.Default
    private var bytes = ByteBuffer.allocate(0)

    override fun write(samples: FloatArray, count: Int) {
        val size = count * depth.bytes
        if (bytes.capacity() < size) bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        bytes.clear()
        for (i in 0 until count) {
            val sample = samples[i]
            when (depth) {
                BitDepth.FLOAT32 -> bytes.putFloat(sample)
                BitDepth.PCM16 -> bytes.putShort(Samples.toInt16(sample, noise.takeIf { sample * 32768f % 1f != 0f }))
                BitDepth.PCM24 -> {
                    val value = Samples.toInt24(sample)
                    bytes.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
                }
            }
        }
        bytes.flip()
        writer.write(bytes)
    }

    private var syncs = 0

    override fun sync() {
        writer.sync()
        // Every few seconds all the way to the storage, for when the phone itself dies
        if (++syncs % 5 == 0) out.channel.force(false)
    }

    override fun finish() = writer.finish()

    override fun close() = out.close()
}
