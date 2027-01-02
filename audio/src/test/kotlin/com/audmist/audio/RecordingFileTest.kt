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
        sink.write(FloatArray(100) { 0.5f }, 100)
        sink.sync()
        // As a killed app would leave it
        assertEquals(200, dataSize(file))
        assertEquals(244L, file.length())
        sink.write(floatArrayOf(-1f, 1f), 2)
        sink.finish()
        sink.close()
        assertEquals(204, dataSize(file))
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16384.toShort(), data.getShort(44))
        assertEquals(Short.MIN_VALUE, data.getShort(244))
        assertEquals(Short.MAX_VALUE, data.getShort(246))
        file.delete()
    }
}
