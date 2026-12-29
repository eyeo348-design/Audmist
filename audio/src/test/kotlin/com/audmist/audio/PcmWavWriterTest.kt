package com.audmist.audio

import com.audmist.audio.codec.PcmWavWriter
import com.audmist.core.AudioBuffer
import com.audmist.core.Outcome
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmWavWriterTest {
    private fun pcm(vararg samples: Short): ByteBuffer {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buffer.putShort(it) }
        buffer.flip()
        return buffer
    }

    @Test
    fun writtenFileCanBeReadBack() {
        val file = File.createTempFile("decoded", ".wav").apply { deleteOnExit() }
        FileOutputStream(file).channel.use { channel ->
            val writer = PcmWavWriter(channel, 44_100, 2, isFloat = false)
            writer.write(pcm(16384, -16384))
            writer.write(pcm(8192, -8192))
            writer.finish()
        }
        (openWav(file) as Outcome.Success).value.use { source ->
            assertEquals(2L, source.totalFrames)
            assertEquals(44_100, source.format.sampleRate)
            val buffer = AudioBuffer(source.format, 4)
            source.read(0, buffer)
            assertEquals(0.25f, buffer.channel(0)[1], 0f)
            assertEquals(-0.5f, buffer.channel(1)[0], 0f)
        }
    }

    @Test
    fun largeAndSmallBlocksStayInOrder() {
        val file = File.createTempFile("blocks", ".wav").apply { deleteOnExit() }
        val sizes = listOf(100, 200_000, 5, 90_000, 70_000)
        var next = 0
        FileOutputStream(file).channel.use { channel ->
            val writer = PcmWavWriter(channel, 8000, 1, isFloat = false)
            for (size in sizes) writer.write(pcm(*ShortArray(size) { (next++ % 30_000).toShort() }))
            writer.finish()
        }
        (openWav(file) as Outcome.Success).value.use { source ->
            assertEquals(sizes.sum().toLong(), source.totalFrames)
            val buffer = AudioBuffer(source.format, sizes.sum())
            source.read(0, buffer)
            for (i in 0 until buffer.frames) {
                assertEquals((i % 30_000) / 32768f, buffer.channel(0)[i], 0f)
            }
        }
    }
}
