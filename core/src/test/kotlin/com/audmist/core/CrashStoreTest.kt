package com.audmist.core

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class CrashStoreTest {
    private val directory = Files.createTempDirectory("crashes").toFile()

    @Test
    fun savedReportCanBeReadByANewStore() {
        CrashStore(directory).save("boom")
        assertEquals("boom", CrashStore(directory).all().single().readText())
    }

    @Test
    fun keepsOnlyTheNewestReports() {
        var time = 0L
        val store = CrashStore(directory, keep = 2, clock = { ++time })
        (1..4).forEach { store.save("$it") }
        assertEquals(listOf("4", "3"), store.all().map { it.readText() })
    }
}
