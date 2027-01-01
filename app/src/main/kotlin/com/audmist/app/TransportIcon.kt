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
 */
class TransportIcon(private val sign: Sign, private val color: Int, private val density: Float) : Drawable() {
    enum class Sign {
        PLAY, PAUSE, PREVIOUS, NEXT, BACK_FIVE, FORWARD_FIVE, LOOP, FLAG,
        SELECT_ALL, CLOSE, CUT, COPY, PASTE, DELETE, CROP, SILENCE, GAIN, FADE_IN, FADE_OUT,
        ADD_FILE, ADD_SILENCE, TRIM_START, TRIM_END, MARKERS, DRAG_SELECT,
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
        when (sign) {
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
            // The text cursor of Audacity's selection tool, between what it takes
            Sign.DRAG_SELECT -> {
                stroke()
                lines(canvas, 12f, 4f, 12f, 20f, 9f, 4f, 15f, 4f, 9f, 20f, 15f, 20f)
                lines(canvas, 3f, 12f, 8f, 12f, 16f, 12f, 21f, 12f)
                lines(canvas, 5.5f, 9.5f, 3f, 12f, 3f, 12f, 5.5f, 14.5f)
                lines(canvas, 18.5f, 9.5f, 21f, 12f, 21f, 12f, 18.5f, 14.5f)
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
            Sign.FADE_IN -> triangle(canvas, 3f, 19f, 21f, 5f, 21f, 19f)
            Sign.FADE_OUT -> triangle(canvas, 3f, 5f, 21f, 19f, 3f, 19f)
            Sign.ADD_FILE -> {
                canvas.drawCircle(7f, 17f, 3f, paint)
                canvas.drawRect(8.5f, 4f, 10f, 17f, paint)
                stroke()
                lines(canvas, 10f, 5f, 14f, 8f, 17f, 11f, 17f, 21f, 12f, 16f, 22f, 16f)
            }
            Sign.ADD_SILENCE -> {
                stroke()
                lines(canvas, 2f, 12f, 11f, 12f, 17f, 7f, 17f, 17f, 12f, 12f, 22f, 12f)
            }
            Sign.TRIM_START -> {
                stroke()
                lines(canvas, 12f, 3f, 12f, 21f, 15f, 8f, 15f, 16f, 18f, 6f, 18f, 18f, 21f, 9f, 21f, 15f)
                lines(canvas, 3f, 8f, 9f, 16f, 9f, 8f, 3f, 16f)
            }
            Sign.TRIM_END -> {
                stroke()
                lines(canvas, 12f, 3f, 12f, 21f, 9f, 8f, 9f, 16f, 6f, 6f, 6f, 18f, 3f, 9f, 3f, 15f)
                lines(canvas, 15f, 8f, 21f, 16f, 21f, 8f, 15f, 16f)
            }
            Sign.MARKERS -> {
                for (y in listOf(6f, 12f, 18f)) {
                    canvas.drawCircle(5f, y, 1.7f, paint)
                    canvas.drawRect(9f, y - 1f, 21f, y + 1f, paint)
                }
            }
        }
        canvas.restore()
    }

    /** Straight strokes, four numbers each. */
    private fun lines(canvas: Canvas, vararg ends: Float) = canvas.drawLines(ends, paint)

    private fun speaker(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        canvas.drawRect(3f, 9f, 7f, 15f, paint)
        triangle(canvas, 6f, 9f, 12f, 4f, 12f, 20f)
        triangle(canvas, 6f, 9f, 12f, 20f, 6f, 15f)
    }

    /** An open circle with an arrow head, the way it turns, around the number. */
    private fun five(canvas: Canvas, forward: Boolean) {
        stroke()
        canvas.drawArc(RectF(4f, 5f, 20f, 21f), if (forward) -60f else -90f, 330f, false, paint)
        paint.style = Paint.Style.FILL
        if (forward) {
            triangle(canvas, 12f, 1.5f, 17f, 5f, 12f, 8.5f)
        } else {
            triangle(canvas, 12f, 1.5f, 7f, 5f, 12f, 8.5f)
        }
        paint.textSize = 9f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText("5", 12f, 16.5f, paint)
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
