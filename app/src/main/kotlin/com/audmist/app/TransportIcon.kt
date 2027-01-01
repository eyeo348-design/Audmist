package com.audmist.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The signs of the transport, drawn rather than written: emoji look different
 * on every phone. Each is designed on a 24 by 24 square, centred in the button.
 */
class TransportIcon(private val sign: Sign, private val color: Int, private val density: Float) : Drawable() {
    enum class Sign { PLAY, PAUSE, PREVIOUS, NEXT, BACK_FIVE, FORWARD_FIVE, LOOP, FLAG }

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
        }
        canvas.restore()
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
