package com.audmist.app

import android.graphics.Bitmap
import android.graphics.Canvas
import com.audmist.ui.Palette
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every sign at the size it has on a small phone. The sheet is printed as
 * a PNG in base64, to be looked at from the log of the build.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconSheetTest {
    @Test
    fun everySignIsDrawnAndTheSheetPrinted() {
        val signs = TransportIcon.Sign.entries
        val cell = 64
        val columns = 8
        val sheet = Bitmap.createBitmap(
            cell * columns, cell * ((signs.size + columns - 1) / columns), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(sheet)
        canvas.drawColor(Palette.SURFACE)
        for ((i, sign) in signs.withIndex()) {
            val left = i % columns * cell
            val top = i / columns * cell
            val icon = TransportIcon(sign, Palette.TEXT, 2f)
            icon.setBounds(left, top, left + cell, top + cell)
            icon.draw(canvas)
            val drawn = (left until left + cell).any { x ->
                (top until top + cell).any { y -> sheet.getPixel(x, y) != Palette.SURFACE }
            }
            assertTrue("$sign draws nothing", drawn)
        }
        val png = ByteArrayOutputStream()
        sheet.compress(Bitmap.CompressFormat.PNG, 100, png)
        for (part in Base64.getEncoder().encodeToString(png.toByteArray()).chunked(1000)) println("ICONSHEET $part")
    }
}
