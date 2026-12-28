package com.audmist.core

import org.junit.Assert.assertTrue
import org.junit.Test

class LogFormatTest {
    @Test
    fun includesLevelTagMessageAndStackTrace() {
        val text = LogEntry(0L, LogLevel.ERROR, "Decoder", "failed", "trace-line").format()
        assertTrue(text.endsWith("ERROR [Decoder] failed\ntrace-line"))
    }
}
