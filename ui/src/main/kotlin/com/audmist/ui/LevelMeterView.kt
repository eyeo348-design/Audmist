package com.audmist.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.audmist.core.GOOD_INPUT_BOTTOM_DB
import com.audmist.core.GOOD_INPUT_TOP_DB
import com.audmist.core.LevelMeter
import com.audmist.core.METER_LEAST_DB
import kotlin.math.roundToInt

/** Above these the bar changes colour: loud, then close to the top. */
private const val LOUD_DB = -12f
private const val HOT_DB = -3f

/**
 * How loud it is while it plays: a thin bar for each channel, a tick where the
 * highest was, and that height in figures. Blue for the sound, yellow when loud,
 * red near the top. A top that was reached stays written until tapped.
 *
 * With [scale], for recording, the bars are thick, the dB are written under them
 * and a green line marks where the input is best.
 */
class LevelMeterView(context: Context, private val scale: Boolean = false) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Type.CAPTION * density }
    private var channels = listOf(LevelMeter())

    init {
        contentDescription = "مستوى الصوت"
        setOnClickListener {
            channels.forEach { it.forgetClipping() }
            invalidate()
        }
    }

    /** The loudest sample of each channel being heard now; empty when nothing is. */
    fun show(amplitudes: FloatArray) {
        val now = System.nanoTime()
        if (amplitudes.isNotEmpty() && amplitudes.size != channels.size) channels = List(amplitudes.size) { LevelMeter() }
        channels.forEachIndexed { i, meter -> meter.feed(amplitudes.getOrElse(i) { 0f }, now) }
        invalidate()
    }

    /** For another sound. */
    fun reset() {
        channels.forEach { it.reset() }
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), ((if (scale) 48 else 16) * density).toInt())
    }

    @SuppressLint("DrawAllocation")
    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        paint.color = Palette.DEEP
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        // The figures have their place at the right, whatever they say
        val figures = 48 * density
        val from = 8 * density
        val to = width - figures
        fun x(decibels: Float) = from + (to - from) * (1 - decibels / METER_LEAST_DB)
        val gap = 2 * density
        // Under the bars: the green line and the figures of the scale
        val bars = if (scale) height - 20 * density else height.toFloat()
        val tall = (bars - gap * (channels.size + 1)) / channels.size
        var highest = METER_LEAST_DB
        var clipped = false
        for ((i, meter) in channels.withIndex()) {
            val top = gap + i * (tall + gap)
            paint.color = Palette.TRACK
            canvas.drawRect(from, top, to, top + tall, paint)
            val level = meter.level(now)
            fun part(low: Float, high: Float, color: Int) {
                if (level <= low) return
                paint.color = color
                canvas.drawRect(x(low), top, x(minOf(level, high)), top + tall, paint)
            }
            part(METER_LEAST_DB, LOUD_DB, Palette.WAVE_AHEAD)
            part(LOUD_DB, HOT_DB, Palette.ACCENT)
            part(HOT_DB, 0f, Palette.CLIPPED)
            val peak = meter.peak(now)
            if (peak > METER_LEAST_DB) {
                paint.color = Palette.TEXT
                canvas.drawRect(x(peak) - 2 * density, top, x(peak), top + tall, paint)
            }
            highest = maxOf(highest, peak)
            clipped = clipped || meter.clipped
        }
        if (scale) {
            paint.color = Palette.MARKER
            canvas.drawRect(x(GOOD_INPUT_BOTTOM_DB), bars, x(GOOD_INPUT_TOP_DB), bars + 3 * density, paint)
            paint.color = Palette.TEXT_DIM
            val size = paint.textSize
            paint.textSize = Type.SMALLEST * density
            paint.textAlign = Paint.Align.CENTER
            for (mark in listOf(-36, -24, -18, -12, -6)) {
                canvas.drawText("\u200E$mark", x(mark.toFloat()), height - 4 * density, paint)
            }
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = size
        }
        paint.color = if (clipped) Palette.REMOVES else Palette.TEXT_DIM
        val text = when {
            clipped -> "تشبع!"
            highest <= METER_LEAST_DB -> "dB"
            else -> "${highest.roundToInt()} dB"
        }
        canvas.drawText(text, to + 6 * density, bars / 2f + 4.5f * density, paint)
        // Still falling: drawn again until it rests
        if (channels.any { !it.isResting(now) }) postInvalidateOnAnimation()
    }
}
