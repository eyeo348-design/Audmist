package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusKeeperTest {
    private val done = mutableListOf<String>()
    private var allowed = true
    private val keeper = FocusKeeper(
        request = { done += "request"; allowed },
        abandon = { done += "abandon" },
        pause = { done += "pause" },
        resume = { done += "resume" },
    )

    @Test
    fun aShortInterruptionPausesAndComesBack() {
        keeper.acquire()
        keeper.lost(forGood = false)
        assertTrue(keeper.isInterrupted)
        keeper.regained()

        assertEquals(listOf("request", "pause", "resume"), done)
    }

    @Test
    fun anotherPlayerTakingOverStopsForGood() {
        keeper.acquire()
        keeper.lost(forGood = true)
        keeper.regained()

        assertEquals(listOf("request", "abandon", "pause"), done)
    }

    @Test
    fun releasingDuringAnInterruptionCancelsTheReturn() {
        keeper.acquire()
        keeper.lost(forGood = false)
        keeper.release()
        keeper.regained()

        assertEquals(listOf("request", "pause", "abandon"), done)
    }

    @Test
    fun refusedDuringACall() {
        allowed = false
        assertFalse(keeper.acquire())
        keeper.release()

        assertEquals(listOf("request"), done)
    }

    @Test
    fun askedOnlyOnceWhileHeld() {
        keeper.acquire()
        keeper.acquire()

        assertEquals(listOf("request"), done)
    }
}
