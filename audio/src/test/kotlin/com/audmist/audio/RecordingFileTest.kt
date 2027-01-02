package com.audmist.audio

import com.audmist.core.AudioFormat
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
}
