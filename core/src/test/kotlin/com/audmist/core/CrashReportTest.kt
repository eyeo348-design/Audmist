package com.audmist.core

import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {
    private val error = RuntimeException("outer", IllegalStateException("root cause"))

    @Test
    fun containsHeaderThreadAndCause() {
        val report = crashReport("v1", "main", error, emptyList())
        assertTrue(report.startsWith("v1"))
        assertTrue(report.contains("Thread: main"))
        assertTrue(report.contains("root cause"))
    }

    @Test
    fun longReportIsTrimmed() {
        val report = crashReport("x".repeat(500), "main", error, emptyList(), maxChars = 200)
        assertTrue(report.contains("(trimmed)"))
        assertTrue(report.length < 300)
    }
}
