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
}
