package com.audmist.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.audmist.core.CLIP_LEVEL

/** Bars kept: more than the widest screen shows. */
private const val KEPT = 600

/**
 * The sound as it comes in: a bar for each moment, the newest at the right, as
 * the voice recorders of BandLab and AudioLab scroll it. Red where it clipped,
 * and a yellow line where a pause joined two pieces.
 */
class RecordWaveView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bars = ArrayDeque<Float>()

    init {
        contentDescription = "موجة الصوت الداخل"
    }

    /** [peak] is the loudest sample of the moment, 1 being the most. */
    fun add(peak: Float) = push(peak.coerceIn(0f, 1f))

    /** Where a pause was. */
    fun mark() = push(-1f)

    fun reset() {
        bars.clear()
        invalidate()
    }

    private fun push(value: Float) {
        bars.addLast(value)
        if (bars.size > KEPT) bars.removeFirst()
        invalidate()
    }

    @SuppressLint("DrawAllocation")
    override fun onDraw(canvas: Canvas) {
        paint.color = Palette.DEEP
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val middle = height / 2f
        paint.color = Palette.TRACK
        canvas.drawRect(0f, middle - density / 2, width.toFloat(), middle + density / 2, paint)
        val step = 4 * density
        var right = width.toFloat()
        for (i in bars.indices.reversed()) {
            if (right <= 0) break
            val peak = bars[i]
            val reach = if (peak < 0) middle else maxOf(density, peak * (middle - 2 * density))
            paint.color = when {
                peak < 0 -> Palette.ACCENT
                peak >= CLIP_LEVEL -> Palette.CLIPPED
                else -> Palette.WAVE_AHEAD
            }
            canvas.drawRect(right - step + density, middle - reach, right, middle + reach, paint)
            right -= step
        }
    }
}
