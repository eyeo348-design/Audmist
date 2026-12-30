package com.audmist.core

import com.audmist.core.OutputKind.BLUETOOTH
import com.audmist.core.OutputKind.SPEAKER
import com.audmist.core.OutputKind.WIRED
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputKindTest {
    @Test
    fun headphonesComeBeforeTheSpeaker() {
        assertEquals(SPEAKER, musicOutput(emptyList()))
        assertEquals(WIRED, musicOutput(listOf(SPEAKER, WIRED)))
        assertEquals(BLUETOOTH, musicOutput(listOf(BLUETOOTH, SPEAKER, WIRED)))
    }
}
