package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.Outcome
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class LongWavTest {
    /** Past 2 GB, where a position held in an Int would go wrong. */
    @Test
    fun readsAnywhereInAHugeFile() {
        val data = 0xF000_0000L // over five hours of 16-bit stereo at 48 kHz
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt((data + 36).toInt()).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(2).putInt(48_000).putInt(192_000).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(data.toInt())
        val file = File.createTempFile("long", ".wav").apply { deleteOnExit() }
        val frames = data / 4
        val marked = listOf(0L, frames / 3, 600_000_000L, frames - 1)
        RandomAccessFile(file, "rw").use { out ->
            out.write(header.array())
            // The gaps take no room on the disk
            out.setLength(44 + data)
            marked.forEach {
                out.seek(44 + it * 4)
                out.write(byteArrayOf(0, 0x40, 0, 0xC0.toByte()))
            }
        }

        val source = (openWav(file) as Outcome.Success).value
        source.use {
            assertEquals(frames, it.totalFrames)
            val buffer = AudioBuffer(it.format, 16)
            for (frame in marked.reversed()) {
                it.read(frame, buffer)
                assertEquals("left at $frame", 0.5f, buffer.channel(0)[0], 0f)
                assertEquals("right at $frame", -0.5f, buffer.channel(1)[0], 0f)
            }
        }
        file.delete()
    }
}
