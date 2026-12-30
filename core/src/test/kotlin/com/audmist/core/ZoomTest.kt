package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    private val total = 48_000L * 600
    private val width = 1000f

    @Test
    fun aSelectionFillsTheScreen() {
        val range = FrameRange(48_000, 96_000)
        val view = showing(range, total, width)

        assertTrue(view.xOf(range.start) in 30f..60f)
        assertTrue(view.xOf(range.end) in 940f..970f)
    }

    @Test
    fun aSelectionAtAnEdgeStaysOverTheSound() {
        assertEquals(0.0, showing(FrameRange(0, 1000), total, width).start, 0.0)
        val last = showing(FrameRange(total - 1000, total), total, width)
        assertEquals(width, last.xOf(total), 0.1f)
    }

    @Test
    fun decibelsRaiseQuietSound() {
        assertEquals(0.01f, drawnHeight(0.01f, 1f, false), 0f)
        assertEquals(1f / 3, drawnHeight(0.01f, 1f, true), 1e-5f) // -40 dB of 60
        assertEquals(-1f / 3, drawnHeight(-0.01f, 1f, true), 1e-5f)
        assertEquals(1f, drawnHeight(1f, 1f, true), 0f)
        assertEquals(0f, drawnHeight(0.0001f, 1f, true), 0f)
        assertEquals(0f, drawnHeight(0f, 8f, true), 0f)
        assertEquals(1f, drawnHeight(0.5f, 4f, false), 0f)
    }
}
