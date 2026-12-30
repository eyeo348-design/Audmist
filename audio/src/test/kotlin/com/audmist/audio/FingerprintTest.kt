package com.audmist.audio

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FingerprintTest {
    @Test
    fun aFileIsKnownByItsContent() {
        val file = File.createTempFile("print", ".bin").apply {
            deleteOnExit()
            writeBytes(ByteArray(200_000) { it.toByte() })
        }
        fun key(modified: Long = 1) = RandomAccessFile(file, "r").use { fingerprint(it.channel, modified) }
        val first = key()

        assertEquals(first, key())
        assertNotEquals(first, key(modified = 2))
        RandomAccessFile(file, "rw").use {
            it.seek(199_999)
            it.write(99)
        }
        assertNotEquals(first, key())
    }
}
