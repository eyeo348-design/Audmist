package com.audmist.audio

import com.audmist.core.AppError
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WavFilesTest {
    private fun ByteArrayOutputStream.text(value: String) = write(value.toByteArray(Charsets.US_ASCII))

    private fun ByteArrayOutputStream.number(value: Long, bytes: Int) {
        for (i in 0 until bytes) write((value shr (8 * i)).toInt() and 0xFF)
    }

    private fun wav(
        tag: Int,
        bits: Int,
        channels: Int,
        samples: List<Long>,
        dataSize: Long? = null,
        extensible: Boolean = false,
    ): File {
        val out = ByteArrayOutputStream()
        val bytes = bits / 8
        out.text("RIFF")
        out.number(if (dataSize == 0L) 0 else 1000, 4)
        out.text("WAVE")
        // An odd-sized unknown chunk, followed by its padding byte
        out.text("JUNK")
        out.number(3, 4)
        out.number(0, 4)
        out.text("fmt ")
        out.number(if (extensible) 40 else 16, 4)
        out.number(if (extensible) 0xFFFE else tag.toLong(), 2)
        out.number(channels.toLong(), 2)
        out.number(8000, 4)
        out.number(8000L * channels * bytes, 4)
        out.number(channels.toLong() * bytes, 2)
        out.number(bits.toLong(), 2)
        if (extensible) {
            out.number(22, 2)
            out.number(bits.toLong(), 2)
            out.number(0, 4)
            out.number(tag.toLong(), 2)
            repeat(14) { out.write(0) }
        }
        out.text("data")
        out.number(dataSize ?: (samples.size.toLong() * bytes), 4)
        samples.forEach { out.number(it, bytes) }
        return File.createTempFile("test", ".wav").apply {
            deleteOnExit()
            writeBytes(out.toByteArray())
        }
    }

    private fun open(file: File): AudioSource = (openWav(file) as Outcome.Success).value

    private fun firstChannel(source: AudioSource): FloatArray = source.use {
        val buffer = AudioBuffer(it.format, 16)
        it.read(0, buffer)
        buffer.channel(0).copyOf(buffer.frames)
    }

    private fun errorOf(file: File): AppError = (openWav(file) as Outcome.Failure).error

    @Test
    fun readsEveryBitDepth() {
        val expected = floatArrayOf(-1f, 0f, 0.5f)
        assertArrayEquals(expected, firstChannel(open(wav(1, 8, 1, listOf(0, 128, 192)))), 0f)
        assertArrayEquals(expected, firstChannel(open(wav(1, 16, 1, listOf(-32768, 0, 16384)))), 0f)
        assertArrayEquals(expected, firstChannel(open(wav(1, 24, 1, listOf(-8_388_608, 0, 4_194_304)))), 0f)
        assertArrayEquals(expected, firstChannel(open(wav(1, 32, 1, listOf(-2_147_483_648, 0, 1_073_741_824)))), 0f)
        val floats = expected.map { it.toRawBits().toLong() }
        assertArrayEquals(expected, firstChannel(open(wav(3, 32, 1, floats))), 0f)
    }

    @Test
    fun readsStereoFromAnyPosition() {
        open(wav(1, 16, 2, listOf(100, -100, 200, -200, 300, -300), extensible = true)).use { source ->
            assertEquals(3L, source.totalFrames)
            assertEquals(8000, source.format.sampleRate)
            val buffer = AudioBuffer(source.format, 8)
            assertEquals(Outcome.Success(2), source.read(1, buffer))
            assertEquals(200 / 32768f, buffer.channel(0)[0], 0f)
            assertEquals(-300 / 32768f, buffer.channel(1)[1], 0f)
        }
    }

    @Test
    fun keepsWhatReachedACutOffRecording() {
        val samples = listOf<Long>(1, 2, 3)
        for (size in listOf(0L, 0xFFFF_FFFFL, 500L)) {
            open(wav(1, 16, 1, samples, dataSize = size)).use { assertEquals(3L, it.totalFrames) }
        }
    }

    @Test
    fun badFilesGiveClearErrors() {
        assertTrue(errorOf(wav(6, 8, 1, listOf(0))) is AppError.UnsupportedFormat)
        assertTrue(errorOf(wav(1, 16, 6, List(6) { 0L })) is AppError.UnsupportedFormat)

        val garbage = File.createTempFile("bad", ".wav").apply { deleteOnExit() }
        garbage.writeText("this is not audio at all")
        assertTrue(errorOf(garbage) is AppError.UnsupportedFormat)
        garbage.writeText("RIFF")
        assertTrue(errorOf(garbage) is AppError.CorruptedData)
        assertTrue(errorOf(File("missing.wav")) is AppError.FileNotFound)
    }
}
