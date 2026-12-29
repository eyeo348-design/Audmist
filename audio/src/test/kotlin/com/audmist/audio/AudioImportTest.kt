package com.audmist.audio

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioFormat
import com.audmist.core.MemoryAudioSource
import com.audmist.core.Outcome
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioImportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun channelOf(bytes: ByteArray) =
        FileInputStream(folder.newFile().apply { writeBytes(bytes) }).channel

    /** A mono 16-bit WAV holding one half-scale sample. */
    private fun wav(blockAlign: Int = 2): ByteArray =
        ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(38).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(16000)
            putShort(blockAlign.toShort()).putShort(16)
            put("data".toByteArray()).putInt(2).putShort(16384)
        }.array()

    @Test
    fun wavIsReadWithoutDecoding() {
        val result = readDirectlyOrDecode(channelOf(wav())) {
            fail("must not decode")
            throw AssertionError()
        }

        val audio = (result as Outcome.Success).value
        assertFalse(audio.wasDecoded)
        audio.source.use {
            val buffer = AudioBuffer(it.format, 4)
            it.read(0, buffer)
            assertEquals(0.5f, buffer.channel(0)[0], 0f)
        }
    }

    @Test
    fun otherFormatsAreDecoded() {
        val decoded = MemoryAudioSource(AudioFormat(48000, 1), floatArrayOf(0f))

        val result = readDirectlyOrDecode(channelOf("OggS, not a wav file".toByteArray())) {
            Outcome.Success(decoded)
        }

        val audio = (result as Outcome.Success).value
        assertTrue(audio.wasDecoded)
        assertEquals(decoded, audio.source)
    }

    @Test
    fun damagedWavIsReportedAndNotDecoded() {
        val result = readDirectlyOrDecode(channelOf(wav(blockAlign = 7))) {
            fail("must not decode")
            throw AssertionError()
        }

        assertTrue((result as Outcome.Failure).error is AppError.CorruptedData)
    }
}
