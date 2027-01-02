package com.audmist.audio

import com.audmist.core.AudioFormat
import com.audmist.core.Outcome
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepairTest {
    @Test
    fun getsBackWhatTheHeaderDoesNotTellOf() {
        val file = File.createTempFile("cut", ".wav")
        val sink = (createRecording(file, AudioFormat(48_000, 1)) as Outcome.Success).value
        sink.write(FloatArray(10) { 0.5f }, 10)
        sink.finish()
        sink.close()
        // A whole file is left as it is
        assertFalse(repairRecording(file))
        // More sound reached the disk, and half a sample, before the end
        RandomAccessFile(file, "rw").use {
            it.seek(it.length())
            it.write(ByteArray(4 * 5 + 2))
        }
        assertTrue(repairRecording(file))
        val header = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(60, header.getInt(40))
        assertEquals(96, header.getInt(4))
        file.delete()
    }

    @Test
    fun leavesOtherFilesAlone() {
        val file = File.createTempFile("other", ".wav")
        file.writeText("not a wav file at all, but long enough to be read as a header")
        val before = file.readText()
        assertFalse(repairRecording(file))
        assertEquals(before, file.readText())
        file.delete()
    }
}
