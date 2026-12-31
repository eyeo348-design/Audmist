package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.ClipsSource
import com.audmist.core.FrameRange
import com.audmist.core.Outcome
import com.audmist.core.Project
import com.audmist.core.copyOf
import com.audmist.core.cropTo
import com.audmist.core.delete
import com.audmist.core.paste
import com.audmist.core.silence
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OriginalUntouchedTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** A mono 16-bit WAV of [count] different samples. */
    private fun wav(count: Int): ByteArray =
        ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(count * 2)
            repeat(count) { putShort((it * 7).toShort()) }
        }.array()

    @Test
    fun everyEditAndAllTheListeningLeaveEveryByte() {
        val file = folder.newFile().apply { writeBytes(wav(4000)) }
        val bytes = file.readBytes()
        val modified = file.lastModified()
        val digest = FileInputStream(file).use { contentDigest(it) }

        val opened = readDirectlyOrDecode(RandomAccessFile(file, "r").channel) {
            fail("must not decode")
            throw AssertionError()
        }
        (opened as Outcome.Success).value.source.use { original ->
            val start = Project("p", 8000).addSource("media/a", "a", 8000, 1, original.totalFrames).addTrack("1")
            var project = start.addClip(start.tracks[0].id, start.sources[0].id, 0)
            val track = project.tracks[0].id
            val tracks = setOf(track)
            val copied = project.copyOf(track, FrameRange(100, 600))
            project = project.cropTo(FrameRange(50, 3500), tracks)
                .delete(FrameRange(200, 400), tracks, ripple = true)
                .silence(FrameRange(500, 900), tracks)
                .paste(track, 1000, copied)

            val heard = ClipsSource(original, project.tracks[0].clips)
            val buffer = AudioBuffer(heard.format, 512)
            var frame = 0L
            while (frame < heard.totalFrames) {
                assertEquals(true, heard.read(frame, buffer) is Outcome.Success)
                frame += buffer.frames
            }
            heard.close()
        }

        assertEquals(digest, FileInputStream(file).use { contentDigest(it) })
        assertEquals(modified, file.lastModified())
        assertEquals(bytes.toList(), file.readBytes().toList())

        // And the digest does notice a single changed sample
        RandomAccessFile(file, "rw").use { it.seek(100); it.write(it.read() xor 1) }
        assertNotEquals(digest, FileInputStream(file).use { contentDigest(it) })
    }
}
