package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class RecordingListTest {
    private val all = listOf(
        SavedRecording("Beta", modified = 2, bytes = 10, millis = 5_000),
        SavedRecording("alpha", modified = 3, bytes = 30, millis = null),
        SavedRecording("gamma", modified = 1, bytes = 20, millis = 9_000),
    )

    private fun names(order: RecordingOrder, query: String = "") = arranged(all, order, query).map { it.name }

    @Test
    fun ordersAndSearches() {
        assertEquals(listOf("alpha", "Beta", "gamma"), names(RecordingOrder.NEWEST))
        assertEquals(listOf("gamma", "Beta", "alpha"), names(RecordingOrder.OLDEST))
        assertEquals(listOf("gamma", "Beta", "alpha"), names(RecordingOrder.LONGEST))
        assertEquals(listOf("alpha", "gamma", "Beta"), names(RecordingOrder.LARGEST))
        assertEquals(listOf("alpha", "Beta", "gamma"), names(RecordingOrder.NAME))
        assertEquals(listOf("Beta"), names(RecordingOrder.NEWEST, " BET "))
    }

    @Test
    fun searchesTheMemoToo() {
        val noted = SavedRecording("1", modified = 1, bytes = 1, millis = 1, memo = "محاضرة الفيزياء")
        assertEquals(listOf(noted), arranged(listOf(noted), RecordingOrder.NEWEST, "فيزياء"))
    }

    @Test
    fun namesThatAFileCanCarry() {
        assertEquals("درس 1", cleanName("  ../درس\n 1?  "))
        assertNull(cleanName(" /.. "))
        assertEquals(80, cleanName("a".repeat(200))!!.length)
    }

    @Test
    fun saysTodayAndYesterday() {
        val day = 86_400_000L
        val now = 10 * day + 3_600_000
        assertEquals("النهارده 00:30", dayText(10 * day + 1_800_000, now, ZoneOffset.UTC))
        assertEquals("امبارح 23:00", dayText(10 * day - 3_600_000, now, ZoneOffset.UTC))
        assertEquals("\u20661970-01-09\u2069 00:00", dayText(8 * day, now, ZoneOffset.UTC))
    }
}
