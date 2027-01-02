package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class InputRouteTest {
    private fun count(asked: Int, got: Int, route: InputRoute?) = lowQuality(asked, got, route).size

    @Test
    fun saysWhatWouldBeWorseThanAsked() {
        assertEquals(0, count(48_000, 48_000, null))
        assertEquals(0, count(48_000, 48_000, InputRoute(MicKind.PHONE, deviceRate = 48_000)))
        // What was asked for is low: nothing is lost by a device as low
        assertEquals(0, count(16_000, 16_000, InputRoute(MicKind.PHONE, deviceRate = 16_000)))
        assertEquals(1, count(48_000, 44_100, null))
        assertEquals(1, count(48_000, 48_000, InputRoute(MicKind.WIRED, deviceRate = 16_000)))
        assertEquals(2, count(48_000, 48_000, InputRoute(MicKind.BLUETOOTH, deviceRate = 8_000)))
    }

    @Test
    fun notesTheWayTheSoundTakes() {
        assertEquals(1, routeNotes(InputRoute(MicKind.PHONE), processedAsked = false).size)
        assertEquals(3, routeNotes(InputRoute(MicKind.PHONE, effects = true, bluetoothAround = true), false).size)
        assertEquals(1, routeNotes(InputRoute(MicKind.PHONE, effects = true), processedAsked = true).size)
    }
}
