package com.audmist.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import com.audmist.core.AudioSource
import com.audmist.core.FrameRange
import com.audmist.core.rulerLabel
import com.audmist.core.minorTicks
import com.audmist.core.edgeAt
import com.audmist.core.dragged
import com.audmist.core.Edge
import com.audmist.core.PROJECT_SAMPLE_RATE
import com.audmist.core.PeakData
import com.audmist.core.Timebase
import com.audmist.core.Viewport
import com.audmist.core.following
import com.audmist.core.rulerStep
import com.audmist.core.seekTarget
import com.audmist.core.showing
import com.audmist.core.shows
import com.audmist.core.wholeSound
import com.audmist.core.within
import com.audmist.core.zoomLimits
import kotlin.math.abs

private enum class Gesture { NONE, TAP, PAN, SCRUB, EDGE, ZOOM }

/**
 * The timeline: a ruler, the waveform, the selection and the playhead. A tap goes there, a
 * double tap zooms in there, a drag scrolls, two fingers zoom, and a drag along the ruler slides the
 * playhead, as in BandLab; dragging an end of the selection on the ruler moves
 * it, as the loop edges of Audacity, and [onSelect] gets the new one. Left is the start in every language.
 */
class TimelineView(
    context: Context,
    private val onSeek: (Long) -> Unit,
    private val onSelect: (FrameRange) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val rulerHeight = 32 * density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private var total = 0L
    private var timebase = Timebase()
    private var viewport: Viewport? = null

    private var gesture = Gesture.NONE
    private var downX = 0f
    private var lastX = 0f
    private var scrubbed: Long? = null
    private var edge = Edge.START
    private val handle = Path()
    private var tappedAt = 0L
    private var tappedX = 0f

    var playhead = 0L
        set(value) {
            if (value == field) return
            val view = viewport
            // Follow only a line that was in sight: the user may be looking elsewhere
            if (view != null && gesture == Gesture.NONE && view.shows(field, width.toFloat())) {
                viewport = view.following(value, width.toFloat()).within(total, width.toFloat())
            }
            field = value
            invalidate()
        }

    /** Colours the bar on the ruler: what is selected repeats. */
    var looping = false
        set(value) {
            field = value
            invalidate()
        }

    var selection: FrameRange? = null
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * density }

    private val pinch = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom(detector.scaleFactor, detector.focusX)
                return true
            }
        },
    ).apply { isQuickScaleEnabled = false }

    private val waveform = WaveformRenderer(density) { invalidate() }

    /** The summary of the sound, which may still be growing. */
    var peaks: PeakData?
        get() = waveform.peaks
        set(value) {
            waveform.peaks = value
            invalidate()
        }

    /** Magnifies the height 1, 2, 4 then 8 times, to see quiet sound. */
    fun nextAmplitude(): Int {
        waveform.amplitude = if (waveform.amplitude >= 8f) 1f else waveform.amplitude * 2
        invalidate()
        return waveform.amplitude.toInt()
    }

    /** For a length that was an estimate and is now known; the zoom stays. */
    fun setLength(totalFrames: Long) {
        total = totalFrames
        viewport = viewport?.within(total, width.toFloat())
        invalidate()
    }

    /** [source] must be safe to read while the player reads it too. Null empties. */
    fun show(source: AudioSource?) {
        total = source?.totalFrames ?: 0
        timebase = Timebase(source?.format?.sampleRate ?: PROJECT_SAMPLE_RATE)
        waveform.show(source)
        viewport = null
        playhead = 0
        selection = null
        invalidate()
    }

    /** Switches the height between as it is and decibels; true for decibels. */
    fun toggleDecibels(): Boolean {
        waveform.decibels = !waveform.decibels
        invalidate()
        return waveform.decibels
    }

    /** Fills the screen with the selection; false when there is none. */
    fun zoomToSelection(): Boolean {
        val range = selection ?: return false
        if (width == 0) return false
        viewport = showing(range, total, width.toFloat())
        invalidate()
        return true
    }

    /** Zooms around the playhead when it is in sight, else around the middle. */
    fun zoom(factor: Float) {
        val view = current() ?: return
        val x = if (view.shows(playhead, width.toFloat())) view.xOf(playhead) else width / 2f
        zoom(factor, x)
    }

    fun showAll() {
        viewport = null
        invalidate()
    }

    private fun zoom(factor: Float, x: Float) {
        val view = current() ?: return
        if (factor <= 0) return
        val wide = width.toFloat()
        viewport = view.zoomedAt(x, factor, zoomLimits(total, wide)).within(total, wide)
        invalidate()
    }

    /** Fitted to the whole sound until the user zooms; needs the width. */
    private fun current(): Viewport? {
        if (width == 0) return null
        return viewport ?: wholeSound(total, width.toFloat()).also { viewport = it }
    }

    override fun onSizeChanged(w: Int, h: Int, oldWidth: Int, oldHeight: Int) {
        viewport = viewport?.within(total, w.toFloat())
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (200 * density).toInt())
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val view = current() ?: return false
        pinch.onTouchEvent(event)
        val x = event.x
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                lastX = x
                gesture = if (event.y < rulerHeight) Gesture.SCRUB else Gesture.TAP
                if (gesture == Gesture.SCRUB) {
                    keepTouch()
                    val held = selection?.let { view.edgeAt(it, x, 16 * density) }
                    if (held != null) {
                        gesture = Gesture.EDGE
                        edge = held
                    } else {
                        scrubbed = view.seekTarget(x, total)
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                gesture = Gesture.ZOOM
                scrubbed = null
                keepTouch()
            }

            MotionEvent.ACTION_MOVE -> {
                if (gesture == Gesture.TAP && abs(x - downX) > slop) {
                    gesture = Gesture.PAN
                    keepTouch()
                }
                if (gesture == Gesture.PAN) {
                    viewport = view.scrolledBy(lastX - x).within(total, width.toFloat())
                }
                if (gesture == Gesture.SCRUB) scrubbed = view.seekTarget(x, total)
                // Not before the finger moves: a touch alone changes nothing
                if (gesture == Gesture.EDGE && x != lastX) dragEdge(view, x)
                lastX = x
            }

            MotionEvent.ACTION_UP -> {
                if (gesture == Gesture.EDGE) selection?.let(onSelect)
                // One seek when the finger lifts, not one for every pixel
                if (gesture == Gesture.TAP || gesture == Gesture.SCRUB) {
                    val target = view.seekTarget(x, total)
                    onSeek(target)
                    playhead = target
                    performClick()
                    if (gesture == Gesture.TAP) doubleTap(event.eventTime, x)
                }
                gesture = Gesture.NONE
                scrubbed = null
            }

            // The page took the touch to scroll up or down
            MotionEvent.ACTION_CANCEL -> {
                if (gesture == Gesture.EDGE) selection?.let(onSelect)
                gesture = Gesture.NONE
                scrubbed = null
            }
        }
        invalidate()
        return true
    }

    private fun dragEdge(view: Viewport, x: Float) {
        val range = selection ?: return
        selection = range.dragged(edge, view.seekTarget(x, total), total, timebase.sampleRate / 100L)
    }

    private fun doubleTap(time: Long, x: Float) {
        val again = time - tappedAt < ViewConfiguration.getDoubleTapTimeout() && abs(x - tappedX) < slop * 3
        if (again) zoom(4f, x)
        tappedAt = if (again) 0 else time
        tappedX = x
    }

    private fun keepTouch() {
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onDraw(canvas: Canvas) {
        val view = current() ?: return
        val wide = width.toFloat()
        val tall = height.toFloat()

        paint.color = Color.rgb(14, 21, 37)
        canvas.drawRect(0f, 0f, wide, tall, paint)
        paint.color = Color.rgb(30, 42, 66)
        canvas.drawRect(0f, rulerHeight, view.xOf(total).coerceAtMost(wide), tall, paint)

        selection?.let {
            paint.color = Color.argb(110, 80, 160, 255)
            canvas.drawRect(view.xOf(it.start), rulerHeight, view.xOf(it.end), tall, paint)
        }

        waveform.draw(canvas, view, width, rulerHeight, tall, scrubbed ?: playhead, total)
        drawRuler(canvas, view, wide)
        drawSpan(canvas, view, wide, tall)

        drawPlayhead(canvas, view, tall)
        drawFingerTime(canvas, view, wide)
    }

    /** A line with a grip on the ruler. */
    private fun drawPlayhead(canvas: Canvas, view: Viewport, tall: Float) {
        val x = view.xOf(scrubbed ?: playhead)
        val half = 6 * density
        paint.color = Color.rgb(255, 196, 0)
        paint.strokeWidth = 2 * density
        canvas.drawLine(x, 0f, x, tall, paint)
        handle.reset()
        handle.moveTo(x - half, rulerHeight - 2 * half)
        handle.lineTo(x + half, rulerHeight - 2 * half)
        handle.lineTo(x, rulerHeight)
        handle.close()
        canvas.drawPath(handle, paint)
    }

    /** The exact time under a dragging finger, shown where the finger does not hide it. */
    private fun drawFingerTime(canvas: Canvas, view: Viewport, wide: Float) {
        val frame = when (gesture) {
            Gesture.SCRUB -> scrubbed
            Gesture.EDGE -> selection?.let { if (edge == Edge.START) it.start else it.end }
            else -> null
        } ?: return
        val text = timebase.format(frame)
        val pad = 6 * density
        val size = paint.textSize
        paint.textSize = 16 * density
        val width = paint.measureText(text) + 2 * pad
        val left = (view.xOf(frame) - width / 2).coerceIn(0f, maxOf(wide - width, 0f))
        val top = rulerHeight + 4 * density
        paint.color = Color.argb(230, 0, 0, 0)
        canvas.drawRect(left, top, left + width, top + 26 * density, paint)
        paint.color = Color.WHITE
        canvas.drawText(text, left + pad, top + 19 * density, paint)
        paint.textSize = size
    }

    /** How much of the sound is on screen, to know how close the zoom is. */
    private fun drawSpan(canvas: Canvas, view: Viewport, wide: Float, tall: Float) {
        val span = (view.framesPerPixel * wide).toLong().coerceAtMost(total)
        val text = if (span < timebase.sampleRate / 100) "$span smp" else timebase.format(span)
        paint.color = Color.argb(200, 255, 255, 255)
        canvas.drawText("↔ $text", wide - paint.measureText("↔ $text") - 4 * density, tall - 4 * density, paint)
    }

    private fun drawRuler(canvas: Canvas, view: Viewport, wide: Float) {
        val rate = timebase.sampleRate
        val step = rulerStep(view.framesPerPixel, rate, 72 * density)
        val parts = minorTicks(step, rate)
        drawSelectionBar(canvas, view)
        paint.strokeWidth = density
        // Start one mark early so that its label does not pop in
        var frame = (view.frameAt(0f) / step - 1).coerceAtLeast(0) * step
        while (frame <= total && view.xOf(frame) <= wide) {
            val x = view.xOf(frame)
            paint.color = Color.argb(200, 255, 255, 255)
            canvas.drawLine(x, rulerHeight * 0.55f, x, rulerHeight, paint)
            canvas.drawText(rulerLabel(frame, step, rate), x + 3 * density, rulerHeight * 0.45f, paint)
            paint.color = Color.argb(90, 255, 255, 255)
            for (part in 1 until parts) {
                val small = frame + step * part / parts
                if (small > total) break
                canvas.drawLine(view.xOf(small), rulerHeight * 0.78f, view.xOf(small), rulerHeight, paint)
            }
            frame += step
        }
    }

    /** The selection along the bottom of the ruler, with a knob at each end to drag. */
    private fun drawSelectionBar(canvas: Canvas, view: Viewport) {
        val range = selection ?: return
        paint.color = if (looping) Color.rgb(80, 210, 130) else Color.rgb(80, 160, 255)
        val from = view.xOf(range.start)
        val to = view.xOf(range.end)
        canvas.drawRect(from, rulerHeight - 5 * density, to, rulerHeight, paint)
        canvas.drawCircle(from, rulerHeight - 4 * density, 5 * density, paint)
        canvas.drawCircle(to, rulerHeight - 4 * density, 5 * density, paint)
    }
}
