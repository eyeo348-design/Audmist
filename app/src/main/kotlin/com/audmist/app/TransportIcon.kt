package com.audmist.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The signs of the transport and the tools, drawn rather than written: emoji look different
 * on every phone. Each is designed on a 24 by 24 square, centred in the button.
 *
 * To be read on a small screen: strokes 2 thick with round ends, 2 units clear
 * around, solid shapes for what must be seen first, as few parts as say it,
 * and no two signs that differ only in a detail.
 */
class TransportIcon(private val sign: Sign, private val color: Int, private val density: Float) : Drawable() {
    enum class Sign {
        PLAY, PAUSE, PREVIOUS, NEXT, BACK_FIVE, FORWARD_FIVE, LOOP, FLAG,
        SELECT_ALL, CLOSE, CUT, COPY, PASTE, DELETE, CROP, SILENCE, GAIN, FADE_IN, FADE_OUT,
        ADD_FILE, ADD_SILENCE, TRIM_START, TRIM_END, MARKERS, DRAG_SELECT,
        BACK, EXPORT, MORE, ZOOM_IN, ZOOM_OUT, ZOOM_ALL, ZOOM_SELECTION, PRESETS,
        RECORD, STOP, MIC, SETTINGS, LIST,
    }

    override fun getIntrinsicWidth() = (24 * density).toInt()

    override fun getIntrinsicHeight() = (24 * density).toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.exactCenterX() - 12 * density, bounds.exactCenterY() - 12 * density)
        canvas.scale(density, density)
        paint.color = color
        paint.style = Paint.Style.FILL
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (sign) {
            Sign.RECORD -> canvas.drawCircle(12f, 12f, 8f, paint)
            Sign.STOP -> canvas.drawRoundRect(RectF(5.5f, 5.5f, 18.5f, 18.5f), 2f, 2f, paint)
            Sign.MIC -> {
                canvas.drawRoundRect(RectF(9f, 2f, 15f, 14f), 3f, 3f, paint)
                stroke()
                canvas.drawArc(RectF(5f, 5f, 19f, 18f), 0f, 180f, false, paint)
                lines(canvas, 12f, 18f, 12f, 21f, 8f, 21.5f, 16f, 21.5f)
            }
            // Lines with a dot at the head of each, on the right where Arabic starts
            Sign.LIST -> {
                stroke()
                lines(canvas, 3f, 6f, 15f, 6f, 3f, 12f, 15f, 12f, 3f, 18f, 15f, 18f)
                paint.style = Paint.Style.FILL
                for (y in listOf(6f, 12f, 18f)) canvas.drawCircle(20f, y, 1.8f, paint)
            }
            // Three sliders
            Sign.SETTINGS -> {
                stroke()
                lines(canvas, 3f, 6f, 21f, 6f, 3f, 12f, 21f, 12f, 3f, 18f, 21f, 18f)
                paint.style = Paint.Style.FILL
                for ((x, y) in listOf(15f to 6f, 8f to 12f, 13f to 18f)) canvas.drawCircle(x, y, 2.8f, paint)
            }
            Sign.PLAY -> triangle(canvas, 8f, 5f, 20f, 12f, 8f, 19f)
            Sign.PAUSE -> {
                canvas.drawRect(6.5f, 5f, 10.5f, 19f, paint)
                canvas.drawRect(13.5f, 5f, 17.5f, 19f, paint)
            }
            Sign.PREVIOUS -> {
                canvas.drawRect(5f, 6f, 7.5f, 18f, paint)
                triangle(canvas, 19f, 6f, 9f, 12f, 19f, 18f)
            }
            Sign.NEXT -> {
                canvas.drawRect(16.5f, 6f, 19f, 18f, paint)
                triangle(canvas, 5f, 6f, 15f, 12f, 5f, 18f)
            }
            Sign.BACK_FIVE -> five(canvas, forward = false)
            Sign.FORWARD_FIVE -> five(canvas, forward = true)
            Sign.LOOP -> {
                stroke()
                canvas.drawRoundRect(RectF(4f, 7f, 20f, 17f), 5f, 5f, paint)
                paint.style = Paint.Style.FILL
                triangle(canvas, 11f, 3.5f, 16f, 7f, 11f, 10.5f)
                triangle(canvas, 13f, 13.5f, 8f, 17f, 13f, 20.5f)
            }
            Sign.FLAG -> {
                canvas.drawRect(6f, 4f, 8f, 21f, paint)
                triangle(canvas, 8f, 4f, 19f, 8.5f, 8f, 13f)
            }
            Sign.SELECT_ALL -> {
                stroke()
                for ((x, dx) in listOf(4f to 5f, 20f to -5f)) for ((y, dy) in listOf(5f to 5f, 19f to -5f)) {
                    canvas.drawLine(x, y, x + dx, y, paint)
                    canvas.drawLine(x, y, x, y + dy, paint)
                }
                paint.style = Paint.Style.FILL
                canvas.drawRect(9f, 9f, 15f, 15f, paint)
            }
            // The text cursor of Audacity's selection tool, pulled both ways
            Sign.DRAG_SELECT -> {
                stroke()
                lines(canvas, 12f, 4f, 12f, 20f, 9f, 4f, 15f, 4f, 9f, 20f, 15f, 20f)
                paint.style = Paint.Style.FILL
                triangle(canvas, 2f, 12f, 8f, 7.5f, 8f, 16.5f)
                triangle(canvas, 22f, 12f, 16f, 7.5f, 16f, 16.5f)
            }
            Sign.CLOSE -> {
                stroke()
                lines(canvas, 6f, 6f, 18f, 18f, 18f, 6f, 6f, 18f)
            }
            Sign.CUT -> {
                stroke()
                canvas.drawCircle(6.5f, 17.5f, 3f, paint)
                canvas.drawCircle(17.5f, 17.5f, 3f, paint)
                lines(canvas, 8.5f, 15f, 18f, 3f, 15.5f, 15f, 6f, 3f)
            }
            Sign.COPY -> {
                stroke()
                canvas.drawRoundRect(RectF(8f, 8f, 20f, 21f), 2f, 2f, paint)
                lines(canvas, 4f, 16f, 4f, 3f, 4f, 3f, 15f, 3f)
            }
            Sign.PASTE -> {
                stroke()
                canvas.drawRoundRect(RectF(5f, 5f, 19f, 21f), 2f, 2f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRect(8.5f, 2.5f, 15.5f, 7.5f, paint)
            }
            Sign.DELETE -> {
                stroke()
                lines(canvas, 4f, 6f, 20f, 6f, 9f, 3f, 15f, 3f, 10f, 10f, 10f, 17f, 14f, 10f, 14f, 17f)
                canvas.drawRoundRect(RectF(6f, 6f, 18f, 21f), 2f, 2f, paint)
            }
            Sign.CROP -> {
                stroke()
                lines(canvas, 7f, 2f, 7f, 17f, 7f, 17f, 22f, 17f, 2f, 7f, 17f, 7f, 17f, 7f, 17f, 22f)
            }
            Sign.SILENCE -> {
                speaker(canvas)
                stroke()
                lines(canvas, 15f, 9f, 21f, 15f, 21f, 9f, 15f, 15f)
            }
            Sign.GAIN -> {
                speaker(canvas)
                stroke()
                canvas.drawArc(RectF(9f, 7f, 17f, 17f), -55f, 110f, false, paint)
                canvas.drawArc(RectF(8f, 3f, 22f, 21f), -55f, 110f, false, paint)
            }
            // Bars rather than a ramp: a solid triangle read like play
            Sign.FADE_IN -> bars(canvas, 4f, 8f, 12f, 16f)
            Sign.FADE_OUT -> bars(canvas, 16f, 12f, 8f, 4f)
            Sign.ADD_FILE -> {
                stroke()
                lines(canvas, 5f, 3f, 14f, 3f, 14f, 3f, 19f, 8f, 19f, 8f, 19f, 21f,
                    19f, 21f, 5f, 21f, 5f, 21f, 5f, 3f)
                lines(canvas, 12f, 9f, 12f, 17f, 8f, 13f, 16f, 13f)
            }
            // A flat line, which is silence, and a plus over it
            Sign.ADD_SILENCE -> {
                stroke()
                lines(canvas, 3f, 18f, 21f, 18f, 12f, 4f, 12f, 12f, 8f, 8f, 16f, 8f)
            }
            // What stays is solid, what goes is crossed out, the cut between
            Sign.TRIM_START -> trim(canvas, keptFrom = 14f, crossFrom = 3f)
            Sign.TRIM_END -> trim(canvas, keptFrom = 3f, crossFrom = 14f)
            Sign.MARKERS -> {
                for (y in listOf(6f, 12f, 18f)) {
                    canvas.drawCircle(5f, y, 1.7f, paint)
                    canvas.drawRect(9f, y - 1f, 21f, y + 1f, paint)
                }
            }
            // Points right: the way back where reading starts at the right
            Sign.BACK -> {
                stroke()
                lines(canvas, 4f, 12f, 19f, 12f, 13f, 5f, 20f, 12f, 13f, 19f, 20f, 12f)
            }
            Sign.EXPORT -> {
                stroke()
                lines(canvas, 12f, 3f, 12f, 15f, 7f, 8f, 12f, 3f, 17f, 8f, 12f, 3f)
                lines(canvas, 4f, 14f, 4f, 20f, 4f, 20f, 20f, 20f, 20f, 20f, 20f, 14f)
            }
            Sign.MORE -> for (y in listOf(5f, 12f, 19f)) canvas.drawCircle(12f, y, 2f, paint)
            Sign.ZOOM_IN -> {
                magnifier(canvas)
                canvas.drawLine(10f, 7f, 10f, 13f, paint)
            }
            Sign.ZOOM_OUT -> magnifier(canvas)
            // All of it: an arrow from wall to wall
            Sign.ZOOM_ALL -> {
                stroke()
                lines(canvas, 3f, 4f, 3f, 20f, 21f, 4f, 21f, 20f, 8f, 12f, 16f, 12f)
                paint.style = Paint.Style.FILL
                triangle(canvas, 5f, 12f, 10f, 8f, 10f, 16f)
                triangle(canvas, 19f, 12f, 14f, 8f, 14f, 16f)
            }
            // The sparkles of a ready-made job
            Sign.PRESETS -> {
                sparkle(canvas, 10f, 13f, 8.5f)
                sparkle(canvas, 18.5f, 5.5f, 4.5f)
            }
            // The chosen stretch pushed out to the sides
            Sign.ZOOM_SELECTION -> {
                canvas.drawRect(9f, 5f, 15f, 19f, paint)
                triangle(canvas, 1.5f, 12f, 7f, 7.5f, 7f, 16.5f)
                triangle(canvas, 22.5f, 12f, 17f, 7.5f, 17f, 16.5f)
            }
        }
        canvas.restore()
    }

    /** Straight strokes, four numbers each. */
    private fun lines(canvas: Canvas, vararg ends: Float) = canvas.drawLines(ends, paint)

    /** A star of four points, [reach] from its middle. */
    private fun sparkle(canvas: Canvas, x: Float, y: Float, reach: Float) {
        path.reset()
        path.moveTo(x, y - reach)
        path.quadTo(x, y, x + reach, y)
        path.quadTo(x, y, x, y + reach)
        path.quadTo(x, y, x - reach, y)
        path.quadTo(x, y, x, y - reach)
        canvas.drawPath(path, paint)
    }

    /** Four bars on one floor, of these heights. */
    private fun bars(canvas: Canvas, vararg heights: Float) {
        for ((i, tall) in heights.withIndex()) canvas.drawRect(3f + i * 5f, 20f - tall, 6f + i * 5f, 20f, paint)
    }

    private fun trim(canvas: Canvas, keptFrom: Float, crossFrom: Float) {
        canvas.drawRect(keptFrom, 7f, keptFrom + 7f, 17f, paint)
        stroke()
        lines(canvas, 12f, 3f, 12f, 21f)
        lines(canvas, crossFrom, 9f, crossFrom + 6f, 15f, crossFrom + 6f, 9f, crossFrom, 15f)
    }

    /** The glass with the minus in it; zooming in crosses it. */
    private fun magnifier(canvas: Canvas) {
        stroke()
        canvas.drawCircle(10f, 10f, 7f, paint)
        lines(canvas, 15f, 15f, 21f, 21f, 7f, 10f, 13f, 10f)
    }

    private fun speaker(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        // One shape: pieces side by side leave a seam when small
        path.reset()
        path.moveTo(3f, 9f)
        for ((x, y) in listOf(7f to 9f, 12f to 4f, 12f to 20f, 7f to 15f, 3f to 15f)) path.lineTo(x, y)
        path.close()
        canvas.drawPath(path, paint)
    }

    /** An open circle with an arrow head, the way it turns, around the number. */
    private fun five(canvas: Canvas, forward: Boolean) {
        stroke()
        canvas.drawArc(RectF(3f, 4f, 21f, 22f), if (forward) -60f else -90f, 330f, false, paint)
        paint.style = Paint.Style.FILL
        if (forward) {
            triangle(canvas, 12f, 0.5f, 17f, 4f, 12f, 7.5f)
        } else {
            triangle(canvas, 12f, 0.5f, 7f, 4f, 12f, 7.5f)
        }
        paint.textSize = 11f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText("5", 12f, 17f, paint)
    }

    private fun stroke() {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
    }

    private fun triangle(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.reset()
        path.moveTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        path.close()
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
