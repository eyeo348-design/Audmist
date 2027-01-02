package com.audmist.audio

import com.audmist.core.AudioFormat
import com.audmist.core.BitDepth
import com.audmist.core.Outcome
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingFileTest {
    private fun dataSize(file: File) =
        ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(40)

    @Test
    fun isAWholeFileAfterEachSyncAndAtTheEnd() {
        val file = File.createTempFile("rec", ".wav")
        val sink = (createRecording(file, AudioFormat(48_000, 1)) as Outcome.Success).value
        sink.write(FloatArray(100) { 0.1f }, 100)
        sink.sync()
        // As a killed app would leave it
        assertEquals(400, dataSize(file))
        assertEquals(444L, file.length())
        // Finer than 16-bit, and over the top: both are kept as they are
        sink.write(floatArrayOf(1e-7f, 1.5f), 2)
        sink.finish()
        sink.close()
        assertEquals(408, dataSize(file))
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        // 3 is the WAV number for float
        assertEquals(3.toShort(), data.getShort(20))
        assertEquals(32.toShort(), data.getShort(34))
        assertEquals(0.1f, data.getFloat(44))
        assertEquals(1e-7f, data.getFloat(444))
        assertEquals(1.5f, data.getFloat(448))
        file.delete()
    }

    private fun written(depth: BitDepth, vararg samples: Float): ByteBuffer {
        val file = File.createTempFile("rec", ".wav")
        val sink = (createRecording(file, AudioFormat(44_100, 1), depth) as Outcome.Success).value
        sink.write(samples, samples.size)
        sink.finish()
        sink.close()
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        file.delete()
        // 1 is the WAV number for whole numbers
        assertEquals(1.toShort(), data.getShort(20))
        assertEquals((depth.bytes * 8).toShort(), data.getShort(34))
        assertEquals(samples.size * depth.bytes, data.getInt(40))
        return data
    }

    @Test
    fun writes16And24Bit() {
        val short = written(BitDepth.PCM16, 0.5f, -1f, 2f)
        assertEquals(16384.toShort(), short.getShort(44))
        assertEquals(Short.MIN_VALUE, short.getShort(46))
        assertEquals(Short.MAX_VALUE, short.getShort(48))
        val long = written(BitDepth.PCM24, -0.5f)
        // -4194304, the low byte first
        assertEquals(listOf(0, 0, 0xC0), (44..46).map { long.get(it).toInt() and 0xFF })
    }
}
