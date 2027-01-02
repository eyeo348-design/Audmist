package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class InputLevelTest {
    private fun at(decibels: Float) = InputAdvisor().feed(Samples.fromDecibels(decibels), 0)

    @Test
    fun namesEachRange() {
        assertEquals(InputLevel.TOO_LOW, InputAdvisor().feed(0f, 0))
        assertEquals(InputLevel.LOW, at(-24f))
        assertEquals(InputLevel.GOOD, at(-10f))
        assertEquals(InputLevel.HOT, at(-1f))
        assertEquals(InputLevel.CLIPPING, InputAdvisor().feed(1f, 0))
    }

    @Test
    fun aPauseBetweenWordsIsNotALowLevel() {
        val advisor = InputAdvisor()
        advisor.feed(0.3f, 0)
        assertEquals(InputLevel.GOOD, advisor.feed(0f, 2_000))
        assertEquals(InputLevel.TOO_LOW, advisor.feed(0f, 3_500))
    }
}
