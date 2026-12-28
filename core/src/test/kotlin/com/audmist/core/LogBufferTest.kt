package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBufferTest {
    @Test
    fun dropsTheOldestWhenFull() {
        val log = LogBuffer(capacity = 3)
        (1..5).forEach { log.add(LogLevel.INFO, "t", "$it") }
        assertEquals(listOf("3", "4", "5"), log.snapshot().map { it.message })
    }

    @Test
    fun keepsTheStackTrace() {
        val log = LogBuffer(clock = { 42L })
        log.add(LogLevel.ERROR, "t", "boom", IllegalStateException("bad state"))
        val entry = log.snapshot().single()
        assertEquals(42L, entry.timeMillis)
        assertTrue(entry.stackTrace!!.contains("bad state"))
    }

    @Test
    fun clearEmptiesTheBuffer() {
        val log = LogBuffer()
        log.add(LogLevel.DEBUG, "t", "x")
        log.clear()
        assertTrue(log.snapshot().isEmpty())
    }
}
