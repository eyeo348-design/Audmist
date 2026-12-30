package com.audmist.audio

import com.audmist.audio.codec.PcmWavWriter
import com.audmist.audio.codec.Playable
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class GrowingWavTest {
    private fun block(frames: Int, value: Short): ByteBuffer {
        val pcm = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { pcm.putShort(value) }
        pcm.flip()
        return pcm
    }

    @Test
    fun aFileCanBeReadWhileItIsBeingWritten() {
        val file = File.createTempFile("growing", ".wav").apply { deleteOnExit() }
        var handed: AudioSource? = null
        val playable = Playable { handed = it }

        FileOutputStream(file).channel.use { channel ->
            val writer = PcmWavWriter(channel, 8000, 1, false)
            // Still waiting in the writer: nothing to hand out
            writer.write(block(8000, 16384))
            playable.written(file, writer, 8000, 1_000_000)
            assertEquals(null, handed)

            writer.write(block(200_000, 16384))
            playable.written(file, writer, 8000, 1_000_000)
            val source = handed!!
            assertEquals(1_000_000L, source.totalFrames)
            val first = source.readyFrames

            writer.write(block(300_000, -16384))
            playable.written(file, writer, 8000, 1_000_000)
            assert(source.readyFrames > first)

            writer.finish()
            playable.finish(writer.frames)
            playable.stop()
        }

        handed!!.use {
            assertEquals(508_000L, it.totalFrames)
            assertEquals(508_000L, it.readyFrames)
            val buffer = AudioBuffer(it.format, 16)
            it.read(507_999, buffer)
            assertEquals(1, buffer.frames)
            assertEquals(-0.5f, buffer.channel(0)[0], 0f)
        }
    }
}
