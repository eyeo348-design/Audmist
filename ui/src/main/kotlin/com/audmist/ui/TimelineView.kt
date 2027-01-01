package com.audmist.ui

import android.widget.OverScroller
import android.view.VelocityTracker
import android.os.Build
import android.graphics.Rect
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.animation.ValueAnimator
import com.audmist.core.DEFAULT_WAVE_SHARE
import com.audmist.core.WAVE_SHARES
import com.audmist.core.waveShare
import com.audmist.core.Band
import com.audmist.core.TimelineDisplay
import com.audmist.core.displayAreas
import com.audmist.core.AudioSource
import com.audmist.core.FrameRange
import com.audmist.core.Marker
import com.audmist.core.rulerLabel
import com.audmist.core.minorTicks
import com.audmist.core.edgeAt
import com.audmist.core.edgeScroll
import com.audmist.core.pinched
import com.audmist.core.LimitFeel
import com.audmist.core.stoppedBy
import com.audmist.core.pinchesHeight
import com.audmist.core.spreadFactor
import com.audmist.core.heldTouch
import com.audmist.core.movedTouch
import com.audmist.core.MovedTouch
import com.audmist.core.tapClearsSelection
import com.audmist.core.HeldTouch
import com.audmist.core.touchStart
import com.audmist.core.isDoubleTap
import com.audmist.core.TouchStart
import com.audmist.core.GestureReach
import com.audmist.core.DOUBLE_TAP_ZOOM
import com.audmist.core.snapped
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
import java.util.Locale

/** The most the height of the wave is magnified. */
private const val MOST_AMPLITUDE = 16f

/** How long the reason for a zoom that stopped stays. */
private const val TOLD_MILLIS = 900L

/** Pieces of the strip that shows the spectrogram's colours. */
private const val HEAT_STEPS = 64

/** What the fingers on the view are doing now; how it starts is in core's Gestures. */
private enum class Gesture { NONE, TAP, PAN, SCRUB, SELECT, EDGE, ZOOM, DIVIDER }

/**
 * The timeline: a ruler, the waveform, the selection and the playhead. A tap goes there, a
 * double tap zooms in there, a drag scrolls, two fingers zoom, and a drag along the ruler slides the
 * playhead, as in BandLab. Holding a finger still and then dragging selects;
 * either end of the selection can then be dragged, and [onSelect] gets the
 * result. Left is the start in every language.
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

    /** The selection tool: a drag on the wave selects without holding first. */
    var dragSelects = false

    /** A tap outside the selection asks for it to be dropped. */
    var onDeselect: () -> Unit = {}

    /** Waits out a second tap, which zooms and keeps the selection. */
    private var dropping: Runnable? = null
    private var downOnRuler = false

    private var gesture = Gesture.NONE
    private var downX = 0f
    private var lastX = 0f
    private var scrubbed: Long? = null
        set(value) {
            field = value
            if (value != null) onScrub(value)
        }

    /** Told where a dragging finger is, before the sound goes there. */
    var onScrub: (Long) -> Unit = {}

    val isScrubbing: Boolean get() = scrubbed != null
    private var edge = Edge.START
    /** An end of the selection under the finger, taken if it moves sideways. */
    private var grabbable: Edge? = null
    private var anchor = 0L
    private var before: FrameRange? = null
    private val handle = Path()
    private var tappedAt = 0L
    private var tappedX = 0f

    /**
     * The line stays in the middle and the wave runs under it, as in KineMaster:
     * dragging the wave moves through the sound.
     */
    var centred = false
        set(value) {
            if (field == value) return
            field = value
            shift = 0f
            chooseZoom = value && !zoomChosen
            if (!zoomChosen) viewport = null
            invalidate()
        }

    /** Centred: how far the drawing starts from the left, while the sound's start is right of it. */
    private var shift = 0f

    /**
     * The user picked a zoom: it is kept when the phone turns. Until then each
     * way of holding it has its own start.
     */
    private var zoomChosen = false

    /** Centred starts close enough for the wave to move visibly. */
    private var chooseZoom = false
    private var downRawX = 0f
    private var downFrame = 0L

    var playhead = 0L
        set(value) {
            if (value == field) return
            val view = viewport
            // Follow only a line that was in sight: the user may be looking elsewhere
            if (view != null && gesture == Gesture.NONE && !rolling && view.shows(field, width.toFloat())) {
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

    /** Where the edits joined the sound: drawn, and caught by a finger. */
    var cuts: List<Long> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** Named points and stretches, drawn over the wave and caught by a finger. */
    var markers: List<Marker> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private fun markerEdges() = markers.flatMap { listOf(it.range.start, it.range.end) }

    var selection: FrameRange? = null
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Type.CAPTION * density }

    /* The two fingers of a zoom, as last seen. */
    private var spreadX = 0f
    private var spreadY = 0f
    private var middleX = 0f

    /** Whether they zoom the height: decided by how they were put down. */
    private var upright = false

    /** -1 or 1 while the zoom cannot go further out or in; 0 between. */
    private var limit = 0
    private var feel = LimitFeel()

    /** Says for a moment why a button or a double tap could zoom no further. */
    private var told = false
    private val hush = Runnable {
        told = false
        invalidate()
    }

    /** Told when the magnification of the height changes. */
    var onAmplitude: (Float) -> Unit = {}

    private val waveform = WaveformRenderer(density) { invalidate() }

    /** The summary of the sound, which may still be growing. */
    var peaks: PeakData?
        get() = waveform.peaks
        set(value) {
            waveform.peaks = value
            invalidate()
        }

    /** The wave, the spectrogram or both; kept from one file to the next. */
    var display = TimelineDisplay.WAVE
        set(value) {
            if (field == value) return
            field = value
            slideTo(waveShare(value, bothShare))
        }

    /** The wave's part when both are shown; the divider drags it. */
    var bothShare = DEFAULT_WAVE_SHARE
        set(value) {
            field = value.coerceIn(WAVE_SHARES)
            if (display == TimelineDisplay.BOTH) {
                slide?.cancel()
                drawnShare = field
                invalidate()
            }
        }

    /** Told when the finger that dragged the divider lifts. */
    var onBothShare: (Float) -> Unit = {}

    private var drawnShare = 1f
    private var slide: ValueAnimator? = null

    /** The change of view slides, so that the eye follows where the wave went. */
    private fun slideTo(share: Float) {
        slide?.cancel()
        if (!isAttachedToWindow || !isLaidOut) {
            drawnShare = share
            invalidate()
            return
        }
        slide = ValueAnimator.ofFloat(drawnShare, share).apply {
            duration = 150
            addUpdateListener {
                drawnShare = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** The grip of the divider: at the left, clear of the line in the middle. */
    private fun onDivider(x: Float, y: Float): Boolean {
        if (display != TimelineDisplay.BOTH || x > GestureReach.DIVIDER_ZONE * density) return false
        val split = rulerHeight + (height - rulerHeight) * drawnShare
        return abs(y - split) <= GestureReach.DIVIDER * density
    }

    /** How many times the height is magnified now. */
    val amplitude: Float get() = waveform.amplitude

    /** Magnifies the height 2, 4 then 8 times and back to 1, to see quiet sound. */
    fun nextAmplitude() {
        val now = waveform.amplitude
        magnify(listOf(2f, 4f, 8f).firstOrNull { it > now * 1.01f } ?: 1f)
    }

    private fun magnify(amplitude: Float) {
        waveform.amplitude = amplitude.coerceIn(1f, MOST_AMPLITUDE)
        onAmplitude(waveform.amplitude)
        invalidate()
    }

    /** For a length that was an estimate and is now known; the zoom stays. */
    fun setLength(totalFrames: Long) {
        total = totalFrames
        viewport = viewport?.within(total, width.toFloat())
        invalidate()
    }

    /** [source] must be safe to read while the player reads it too. Null empties. */
    fun show(source: AudioSource?) {
        keepSelection()
        stopRolling()
        total = source?.totalFrames ?: 0
        timebase = Timebase(source?.format?.sampleRate ?: PROJECT_SAMPLE_RATE)
        waveform.show(source)
        viewport = null
        zoomChosen = false
        chooseZoom = centred
        shift = 0f
        playhead = 0
        selection = null
        cuts = emptyList()
        markers = emptyList()
        invalidate()
    }

    /**
     * The sound after an edit: the zoom and the place on screen stay, so the
     * work goes on where it was. Looking at everything stays so.
     */
    fun replace(source: AudioSource) {
        val wide = width.toFloat()
        val kept = viewport?.takeIf { wide > 0 && it.framesPerPixel < wholeSound(total, wide).framesPerPixel }
        val chosen = zoomChosen
        show(source)
        zoomChosen = chosen
        chooseZoom = false
        viewport = kept?.within(total, wide)
    }

    /** Scrolls so that [frame] is in the middle, unless it is in sight already. */
    fun reveal(frame: Long) {
        // Centred, the line's place is always in sight
        if (centred) return
        val view = current() ?: return
        val wide = width.toFloat()
        if (view.shows(frame, wide)) return
        val start = (frame - wide / 2 * view.framesPerPixel).coerceAtLeast(0.0)
        viewport = Viewport(start, view.framesPerPixel).within(total, wide)
        invalidate()
    }

    /** The marker whose flag is under a finger, if any. */
    private fun flagAt(view: Viewport, x: Float, y: Float): Marker? {
        // Taller than drawn: a finger is not a pointer
        if (y < rulerHeight || y > rulerHeight + GestureReach.FLAG_HEIGHT * density) return null
        return markers.lastOrNull {
            val from = view.xOf(it.range.start)
            x >= from && x <= from + maxOf(paint.measureText(it.name.take(18)) + 8 * density, GestureReach.FLAG_LEAST_WIDTH * density)
        }
    }

    val inDecibels: Boolean get() = waveform.decibels

    /** Switches the height between as it is and decibels; true for decibels. */
    fun toggleDecibels(): Boolean {
        waveform.decibels = !waveform.decibels
        invalidate()
        return waveform.decibels
    }

    /** Fills the screen with the selection; false when there is none. */
    fun zoomToSelection(): Boolean {
        stopRolling()
        val range = selection ?: return false
        if (width == 0) return false
        zoomChosen = true
        viewport = showing(range, total, width.toFloat())
        // A stretch too short to fill the screen
        tellIfStopped(2f)
        invalidate()
        return true
    }

    /** Zooms around the playhead when it is in sight, else around the middle. */
    fun zoom(factor: Float) {
        stopRolling()
        val view = shown() ?: return
        val x = if (view.shows(playhead, width.toFloat())) view.xOf(playhead) else width / 2f
        zoom(factor, x)
    }

    fun showAll() {
        stopRolling()
        zoomChosen = true
        chooseZoom = false
        viewport = null
        invalidate()
    }

    private fun zoom(factor: Float, x: Float) {
        val view = current() ?: return
        if (factor <= 0) return
        zoomChosen = true
        val wide = width.toFloat()
        viewport = view.zoomedAt(x, factor, zoomLimits(total, wide)).within(total, wide)
        tellIfStopped(factor)
        invalidate()
    }

    /** Fitted to the whole sound until the user zooms; needs the width. */
    private fun current(): Viewport? {
        if (width == 0) return null
        return viewport ?: wholeSound(total, width.toFloat()).also { viewport = it }
    }

    /**
     * What is on screen now. Centred, it is worked out from the playhead, except
     * while a selection is being made: the wave holds still under the finger.
     */
    private fun shown(): Viewport? {
        if (centred && chooseZoom && width > 0 && total > 0) {
            chooseZoom = false
            val tenSeconds = timebase.sampleRate * 10.0 / width
            viewport = Viewport(0.0, tenSeconds.coerceIn(zoomLimits(total, width.toFloat())))
        }
        val view = current() ?: return null
        if (!centred) {
            shift = 0f
            return view
        }
        if (gesture == Gesture.SELECT || gesture == Gesture.EDGE) return view
        val wanted = (scrubbed ?: playhead) - width / 2.0 * view.framesPerPixel
        val start = wanted.coerceAtLeast(0.0)
        shift = ((start - wanted) / view.framesPerPixel).toFloat()
        return view.copy(start = start).also { viewport = it }
    }

    override fun onSizeChanged(w: Int, h: Int, oldWidth: Int, oldHeight: Int) {
        if (w == oldWidth || w == 0) return
        if (!zoomChosen) {
            viewport = null
            chooseZoom = centred
            return
        }
        val view = viewport ?: return
        val resized = if (oldWidth > 0) view.resized(oldWidth.toFloat(), w.toFloat(), playhead) else view
        viewport = resized.within(total, w.toFloat())
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        // On its side a phone is short: the wave leaves room for the buttons
        val tall = minOf(200f, resources.configuration.screenHeightDp * 0.48f)
        // Given an exact height, as beside the tools when turned, it fills it
        val height = if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightSpec)
        } else {
            (tall * density).toInt()
        }
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        requestLayout()
    }

    /** A finger that stays put starts selecting. */
    private val hold = Runnable {
        val view = shown() ?: return@Runnable
        if (gesture != Gesture.TAP) return@Runnable
        keepTouch()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        when (heldTouch(grabbable != null)) {
            HeldTouch.EDGE -> {
                gesture = Gesture.EDGE
                startEdge()
            }
            HeldTouch.SELECT -> startSelecting(view, lastX)
        }
        invalidate()
    }

    private fun startSelecting(view: Viewport, x: Float) {
        keepSelection()
        gesture = Gesture.SELECT
        anchor = snap(view, x, listOf(0, playhead, total) + cuts + markerEdges())
        selection = FrameRange(anchor)
    }

    private fun dropLater() {
        keepSelection()
        val dropped = selection
        val drop = Runnable {
            // Only the one that was tapped away from
            if (selection == dropped) onDeselect()
        }
        dropping = drop
        postDelayed(drop, ViewConfiguration.getDoubleTapTimeout().toLong())
    }

    private fun keepSelection() {
        dropping?.let { removeCallbacks(it) }
        dropping = null
    }

    /** Scrolls while a selecting finger rests at the side of the screen. */
    private val autoScroll = object : Runnable {
        override fun run() {
            val view = viewport ?: return
            if (gesture != Gesture.SELECT && gesture != Gesture.EDGE) return
            val by = edgeScroll(lastX + shift, width.toFloat(), GestureReach.SCROLL_ZONE * density,
                GestureReach.SCROLL_STEP * density)
            if (by != 0f) {
                viewport = view.scrolledBy(by).within(total, width.toFloat())
                drag(viewport ?: return, lastX)
                invalidate()
            }
            postOnAnimation(this)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val view = shown() ?: return false
        val x = event.x - shift
        if (event.actionMasked != MotionEvent.ACTION_DOWN) speed?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val wasRolling = rolling
                stopRolling()
                speed?.recycle()
                speed = VelocityTracker.obtain().apply { addMovement(event) }
                caught = false
                downX = x
                lastX = x
                downRawX = event.x
                downFrame = playhead
                before = selection
                grabbable = selection?.let { view.edgeAt(it, x, GestureReach.SELECTION_EDGE * density) }
                val onRuler = event.y < rulerHeight
                downOnRuler = onRuler
                val start = touchStart(onDivider(event.x, event.y), grabbable != null, onRuler, centred, wasRolling)
                gesture = when (start) {
                    TouchStart.CATCH -> Gesture.TAP
                    TouchStart.DIVIDER -> Gesture.DIVIDER
                    TouchStart.EDGE -> Gesture.EDGE
                    TouchStart.TAP -> Gesture.TAP
                    TouchStart.SCRUB -> Gesture.SCRUB
                }
                if (start == TouchStart.CATCH) {
                    caught = true
                    // It may go on to drag, and never to take an end of the selection
                    grabbable = null
                }
                if (onRuler || gesture == Gesture.DIVIDER || caught) keepTouch()
                if (gesture == Gesture.SCRUB) scrubbed = view.seekTarget(x, total)
                if (gesture == Gesture.EDGE) startEdge()
                if (gesture == Gesture.TAP && !caught) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger means zooming: a half made selection is dropped
                if (gesture == Gesture.SELECT || gesture == Gesture.EDGE) selection = before
                if (gesture == Gesture.DIVIDER) onBothShare(bothShare)
                removeCallbacks(hold)
                gesture = Gesture.ZOOM
                scrubbed = null
                keepTouch()
                if (event.pointerCount == 2) {
                    upright = pinchesHeight(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))
                    holdFingers(event, 0, 1)
                    // Already at a limit is not news
                    removeCallbacks(hush)
                    told = false
                    limit = zoomLimit(view)
                    feel = LimitFeel(limit)
                }
            }

            // The fingers that stay may be others than the two followed
            MotionEvent.ACTION_POINTER_UP -> if (event.pointerCount > 2) {
                val stay = (0 until event.pointerCount).filter { it != event.actionIndex }
                holdFingers(event, stay[0], stay[1])
            }

            MotionEvent.ACTION_MOVE -> {
                if (gesture == Gesture.ZOOM) {
                    if (event.pointerCount >= 2) pinch(view, event)
                    invalidate()
                    return true
                }
                if (gesture == Gesture.TAP && abs(event.x - downRawX) > slop) {
                    removeCallbacks(hold)
                    keepTouch()
                    when (movedTouch(grabbable != null, dragSelects, downOnRuler)) {
                        MovedTouch.EDGE -> {
                            gesture = Gesture.EDGE
                            startEdge()
                        }
                        // From where the finger went down, not where it is by now
                        MovedTouch.SELECT -> startSelecting(view, downX)
                        MovedTouch.PAN -> gesture = Gesture.PAN
                    }
                }
                when (gesture) {
                    Gesture.PAN -> if (centred) {
                        val moved = (downRawX - event.x) * view.framesPerPixel
                        scrubbed = (downFrame + moved.toLong()).coerceIn(0, total)
                    } else {
                        viewport = view.scrolledBy(lastX - x).within(total, width.toFloat())
                    }
                    Gesture.SCRUB -> scrubbed = view.seekTarget(x, total)
                    Gesture.DIVIDER -> bothShare = (event.y - rulerHeight) / (height - rulerHeight)
                    // Not before the finger moves: a touch alone changes nothing
                    Gesture.SELECT, Gesture.EDGE -> if (x != lastX) {
                        drag(view, x)
                        if (gesture == Gesture.SELECT) {
                            removeCallbacks(autoScroll)
                            postOnAnimation(autoScroll)
                        }
                    }
                    else -> Unit
                }
                lastX = x
            }

            MotionEvent.ACTION_UP -> {
                // One seek when the finger lifts, not one for every pixel
                if ((gesture == Gesture.TAP && !caught) || gesture == Gesture.SCRUB) {
                    // On the ruler, near a marker means the marker
                    val flag = flagAt(view, x, event.y)
                    val target = if (gesture == Gesture.SCRUB) {
                        snap(view, x, markers.map { it.range.start })
                    } else {
                        flag?.range?.start ?: view.seekTarget(x, total)
                    }
                    val drops = gesture == Gesture.TAP &&
                        tapClearsSelection(selection, target, downOnRuler, flag != null)
                    onSeek(target)
                    playhead = target
                    performClick()
                    if (gesture == Gesture.TAP) {
                        if (doubleTap(event.eventTime, x)) {
                            keepSelection()
                        } else if (drops) {
                            dropLater()
                        }
                    }
                }
                if (gesture == Gesture.DIVIDER) onBothShare(bothShare)
                val tracker = speed
                var velocity = 0f
                if (gesture == Gesture.PAN && tracker != null) {
                    val limits = ViewConfiguration.get(context)
                    tracker.computeCurrentVelocity(1000, limits.scaledMaximumFlingVelocity.toFloat())
                    velocity = tracker.xVelocity.takeIf { abs(it) >= limits.scaledMinimumFlingVelocity } ?: 0f
                }
                val dragged = scrubbed
                if (velocity != 0f) {
                    // The sound goes there when the roll stops; until then the place is kept
                    gesture = Gesture.NONE
                    removeCallbacks(hold)
                    startRolling(velocity)
                } else {
                    if (centred && gesture == Gesture.PAN && dragged != null) {
                        onSeek(dragged)
                        playhead = dragged
                    }
                    release()
                }
            }

            // Taken away, by the page scrolling or the system: nothing half made is kept
            MotionEvent.ACTION_CANCEL -> {
                if (gesture == Gesture.SELECT || gesture == Gesture.EDGE) selection = before
                release()
            }
        }
        invalidate()
        return true
    }

    private fun holdFingers(event: MotionEvent, first: Int, second: Int) {
        spreadX = abs(event.getX(second) - event.getX(first))
        spreadY = abs(event.getY(second) - event.getY(first))
        middleX = (event.getX(second) + event.getX(first)) / 2
    }

    /** Side by side they zoom the time, one above the other the height; both scroll. */
    private fun pinch(view: Viewport, event: MotionEvent) {
        val oldX = spreadX
        val oldY = spreadY
        val oldMiddle = middleX
        holdFingers(event, 0, 1)
        val least = GestureReach.PINCH_LEAST * density
        val factor = if (upright) 1f else spreadFactor(oldX, spreadX, least)
        if (factor != 1f) zoomChosen = true
        viewport = if (centred) {
            // About the line, which does not move: only the scale changes
            val zoom = (view.framesPerPixel / factor).coerceIn(zoomLimits(total, width.toFloat()))
            Viewport(view.start, zoom)
        } else {
            view.pinched(oldMiddle, middleX, factor, total, width.toFloat())
        }
        val tall = if (upright) spreadFactor(oldY, spreadY, least) else 1f
        if (upright) magnify(waveform.amplitude * tall)
        limit = zoomLimit(viewport ?: view)
        if (feel.moved(limit, if (upright) tall else factor)) tick()
    }

    private fun tick() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** After a zoom by a button or a double tap: felt and said if it hit an end. */
    private fun tellIfStopped(factor: Float) {
        removeCallbacks(hush)
        told = false
        // Whatever the last pinch was about, these zoom the time
        upright = false
        limit = zoomLimit(viewport ?: return)
        if (!stoppedBy(factor, limit)) return
        told = true
        tick()
        postDelayed(hush, TOLD_MILLIS)
    }

    private fun zoomLimit(view: Viewport): Int {
        if (upright) return when {
            waveform.amplitude >= MOST_AMPLITUDE -> 1
            waveform.amplitude <= 1f -> -1
            else -> 0
        }
        val limits = zoomLimits(total, width.toFloat())
        return when {
            view.framesPerPixel <= limits.start -> 1
            view.framesPerPixel >= limits.endInclusive -> -1
            else -> 0
        }
    }

    /** What the two fingers are changing, in the middle where neither covers it. */
    private fun drawPinch(canvas: Canvas, view: Viewport) {
        if (gesture != Gesture.ZOOM && !told) return
        val text = if (upright) {
            when (limit) {
                1 -> "↕ أقصى ارتفاع"
                -1 -> "↕ الارتفاع الأصلي"
                else -> "↕ ×" + String.format(Locale.US, "%.1f", waveform.amplitude)
            }
        } else {
            when (limit) {
                1 -> "↔ أقصى تكبير"
                -1 -> "↔ الملف كله"
                else -> "↔ " + timebase.format((view.framesPerPixel * width).toLong().coerceAtMost(total))
            }
        }
        val size = paint.textSize
        paint.textSize = Type.READOUT * density
        val half = paint.measureText(text) / 2 + 12 * density
        val middle = width / 2f - shift
        val top = rulerHeight + 36 * density
        paint.color = Palette.shade(220)
        canvas.drawRoundRect(middle - half, top, middle + half, top + 32 * density, 16 * density, 16 * density, paint)
        paint.color = if (limit == 0) Palette.TEXT else Palette.ACCENT
        canvas.drawText(text, middle - half + 12 * density, top + 22 * density, paint)
        paint.textSize = size
    }

    private fun startEdge() {
        grabbable?.let { edge = it }
        removeCallbacks(autoScroll)
        postOnAnimation(autoScroll)
    }

    private fun release() {
        removeCallbacks(hold)
        removeCallbacks(autoScroll)
        if (gesture == Gesture.SELECT || gesture == Gesture.EDGE) {
            val range = selection
            // Too short to be meant: the old selection stays
            if (range == null || range.length < timebase.sampleRate / 100) {
                selection = before
            } else if (range != before) {
                onSelect(range)
            }
        }
        gesture = Gesture.NONE
        scrubbed = null
    }

    private fun drag(view: Viewport, x: Float) {
        val range = selection ?: return
        if (gesture == Gesture.SELECT) {
            selection = FrameRange.between(anchor, snap(view, x, listOf(0, playhead, total) + cuts + markerEdges()))
        } else {
            val to = snap(view, x, listOf(playhead) + cuts + markerEdges())
            selection = range.dragged(edge, to, total, timebase.sampleRate / 100L)
        }
    }

    private fun snap(view: Viewport, x: Float, targets: List<Long>): Long =
        view.snapped(x, targets, GestureReach.SNAP * density, total)

    /** Zooms on a second tap, and says whether this was one. */
    private fun doubleTap(time: Long, x: Float): Boolean {
        val again = isDoubleTap(time - tappedAt, ViewConfiguration.getDoubleTapTimeout(), x - tappedX, slop)
        if (again) zoom(DOUBLE_TAP_ZOOM, x)
        tappedAt = if (again) 0 else time
        tappedX = x
        return again
    }

    private fun keepTouch() {
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onDraw(canvas: Canvas) {
        val view = shown() ?: return
        val tall = height.toFloat()

        paint.color = Palette.BACKGROUND
        canvas.drawRect(0f, 0f, width.toFloat(), tall, paint)
        canvas.save()
        canvas.translate(shift, 0f)
        // What is left of the width once the drawing has started further right
        val wide = width - shift
        paint.color = Palette.TRACK
        canvas.drawRect(0f, rulerHeight, view.xOf(total).coerceAtMost(wide), tall, paint)

        val areas = displayAreas(drawnShare, rulerHeight, tall)
        // The blue goes under the wave only: over a spectrogram it would change
        // what its colours say
        areas.wave?.let { band ->
            selection?.let {
                paint.color = Palette.SELECTION_FILL
                canvas.drawRect(view.xOf(it.start), band.top, view.xOf(it.end), band.bottom, paint)
            }
        }
        areas.wave?.let {
            waveform.draw(canvas, view, wide.toInt() + 1, it.top, it.bottom, scrubbed ?: playhead, total)
        }
        // Where the wave is still on its way, so that it does not pass for silence
        val known = waveform.peaks?.totalFrames
        if (known != null && known < total) {
            paint.color = Palette.white(18)
            canvas.drawRect(view.xOf(known).coerceAtLeast(-shift), rulerHeight, view.xOf(total).coerceAtMost(wide), tall, paint)
        }
        // The selection, the markers and the line are drawn after, across both
        areas.spectrum?.let {
            drawSpectrumPlace(canvas, it, wide)
            shadeUnselected(canvas, view, it, wide)
        }
        drawCuts(canvas, view, wide, tall)
        drawRuler(canvas, view, wide)
        drawSpan(canvas, view, wide, tall)
        drawMarkers(canvas, view, wide, tall)

        drawEdges(canvas, view, tall)
        drawSelectionLength(canvas, view, wide)
        keepBackSwipeOff(view)
        drawWhereInFile(canvas, view, tall)
        if (display == TimelineDisplay.BOTH) areas.spectrum?.let { drawGrip(canvas, it.top) }
        drawPlayhead(canvas, view, tall)
        drawFingerTime(canvas, view, wide)
        drawPinch(canvas, view)
        canvas.restore()
    }

    /** The spectrogram's place. It is drawn here, on the wave's own axis of time. */
    private fun drawSpectrumPlace(canvas: Canvas, area: Band, wide: Float) {
        paint.color = Palette.SPECTRUM
        canvas.drawRect(0f, area.top, wide, area.bottom, paint)
        paint.color = Palette.white(70)
        paint.strokeWidth = density
        canvas.drawLine(0f, area.top, wide, area.top, paint)
        paint.color = Palette.white(150)
        val text = "الطيف (Spectrogram) — جاي في مهمته"
        val middle = area.top + area.height / 2
        canvas.drawText(text, (wide - paint.measureText(text)) / 2, middle, paint)
        // Its colours, weakest to loudest: to see them beside the selection already
        if (area.height < 48 * density) return
        val left = -shift
        val step = (wide - left) / HEAT_STEPS
        for (i in 0 until HEAT_STEPS) {
            paint.color = Palette.heat(i / (HEAT_STEPS - 1f))
            canvas.drawRect(left + i * step, middle + 6 * density, left + (i + 1) * step + 1, middle + 16 * density, paint)
        }
    }

    /**
     * On the spectrogram the selection keeps its true colours and the rest is
     * darkened, so nothing is tinted.
     */
    private fun shadeUnselected(canvas: Canvas, view: Viewport, area: Band, wide: Float) {
        val range = selection?.takeIf { !it.isEmpty } ?: return
        paint.color = Palette.shade(150)
        val from = view.xOf(range.start)
        val to = view.xOf(range.end)
        if (from > -shift) canvas.drawRect(-shift, area.top, from, area.bottom, paint)
        if (to < wide) canvas.drawRect(to, area.top, wide, area.bottom, paint)
    }

    private fun drawGrip(canvas: Canvas, y: Float) {
        // Against the left of the screen, wherever the drawing has started
        val left = 8 * density - shift
        paint.color = Palette.white(220)
        canvas.drawRoundRect(left, y - 4 * density, left + 40 * density, y + 4 * density, 4 * density, 4 * density, paint)
    }

    /** How long the selection is, written on it, as BandLab does on a region. */
    private fun drawSelectionLength(canvas: Canvas, view: Viewport, wide: Float) {
        // Under a working finger the time at its side says it already
        val range = selection?.takeIf { !it.isEmpty && gesture == Gesture.NONE } ?: return
        // The middle of the part in sight, and only where it fits
        val from = maxOf(view.xOf(range.start), -shift)
        val to = minOf(view.xOf(range.end), wide)
        val text = timebase.format(range.length)
        val half = paint.measureText(text) / 2 + 5 * density
        if (to - from < 2 * half) return
        val middle = (from + to) / 2
        val top = rulerHeight + 20 * density
        paint.color = Palette.SELECTION_PILL
        canvas.drawRoundRect(middle - half, top, middle + half, top + 18 * density, 9 * density, 9 * density, paint)
        paint.color = Palette.TEXT
        canvas.drawText(text, middle - half + 5 * density, top + 13 * density, paint)
    }

    /* A flick keeps the wave rolling, slowing down, as every phone list does */
    private val roller = OverScroller(context)
    private var rolling = false
    private var rolledTo = 0
    private var speed: VelocityTracker? = null
    /** This touch only stopped the roll: lifting it is not a tap. */
    private var caught = false

    private val roll = object : Runnable {
        override fun run() {
            if (!rolling) return
            val view = viewport
            if (view == null || !roller.computeScrollOffset()) {
                stopRolling()
                return
            }
            // The wave goes where the finger was going
            val by = (rolledTo - roller.currX).toFloat()
            rolledTo = roller.currX
            if (centred) {
                val at = scrubbed ?: playhead
                val next = (at + (by * view.framesPerPixel).toLong()).coerceIn(0, total)
                scrubbed = next
                if (next == 0L || next == total) {
                    stopRolling()
                    return
                }
            } else {
                viewport = view.scrolledBy(by).within(total, width.toFloat())
            }
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun startRolling(velocity: Float) {
        rolling = true
        rolledTo = 0
        roller.fling(0, 0, velocity.toInt(), 0, Int.MIN_VALUE / 2, Int.MAX_VALUE / 2, 0, 0)
        postOnAnimation(roll)
    }

    /** Where it stops is where the sound goes, when the line stays in the middle. */
    private fun stopRolling() {
        if (!rolling) return
        rolling = false
        roller.forceFinished(true)
        removeCallbacks(roll)
        val at = scrubbed
        if (centred && at != null) {
            onSeek(at)
            scrubbed = null
            playhead = at
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        stopRolling()
        super.onDetachedFromWindow()
    }

    /** Where what is on screen lies in the whole sound, along the foot. */
    private fun drawWhereInFile(canvas: Canvas, view: Viewport, tall: Float) {
        if (total <= 0) return
        val span = width * view.framesPerPixel
        if (span >= total) return
        val first = (view.start - shift * view.framesPerPixel).coerceIn(0.0, total.toDouble())
        val least = 12 * density
        val long = maxOf((span / total * width).toFloat(), least)
        // Screen coordinates inside a drawing that may start further right
        val left = (first / total * width).toFloat().coerceAtMost(width - long) - shift
        paint.color = Palette.white(150)
        canvas.drawRect(left, tall - 3 * density, left + long, tall, paint)
    }

    private var freed: List<Rect> = emptyList()

    /** An end of the selection near a side is dragged, not swiped back from. */
    private fun keepBackSwipeOff(view: Viewport) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val near = GestureReach.BACK_SWIPE * density
        val half = (GestureReach.BACK_SWIPE_FREE * density).toInt()
        val middle = ((rulerHeight + height) / 2).toInt()
        val rects = selection?.let { listOf(it.start, it.end) }.orEmpty()
            .map { view.xOf(it) + shift }
            .filter { it in 0f..near || it in (width - near)..width.toFloat() }
            .map { Rect((it - near).toInt(), middle - half, (it + near).toInt(), middle + half) }
        if (rects == freed) return
        freed = rects
        systemGestureExclusionRects = rects
    }

    private fun drawCuts(canvas: Canvas, view: Viewport, wide: Float, tall: Float) {
        paint.color = Palette.white(150)
        paint.strokeWidth = density
        for (cut in cuts) {
            val x = view.xOf(cut)
            if (x in 0f..wide) canvas.drawLine(x, rulerHeight, x, tall, paint)
        }
    }

    /** A flag with the name at the top of the wave; a stretch is tinted to its end. */
    private fun drawMarkers(canvas: Canvas, view: Viewport, wide: Float, tall: Float) {
        for (marker in markers) {
            val x = view.xOf(marker.range.start)
            val end = view.xOf(marker.range.end)
            if (x > wide || end < -wide / 3) continue
            if (!marker.range.isEmpty) {
                paint.color = Palette.MARKER_FILL
                canvas.drawRect(x, rulerHeight, end, tall, paint)
                paint.color = Palette.MARKER
                paint.strokeWidth = density
                canvas.drawLine(end, rulerHeight, end, tall, paint)
            }
            val name = marker.name.take(18)
            halo(canvas, x, rulerHeight, tall)
            paint.color = Palette.MARKER
            paint.strokeWidth = 1.5f * density
            canvas.drawLine(x, rulerHeight, x, tall, paint)
            canvas.drawRect(x, rulerHeight, x + paint.measureText(name) + 8 * density, rulerHeight + 17 * density, paint)
            paint.color = Palette.ON_MARKER
            canvas.drawText(name, x + 4 * density, rulerHeight + 12.5f * density, paint)
        }
    }

    /** A dark rim, so that a line is seen over the brightest colour under it. */
    private fun halo(canvas: Canvas, x: Float, top: Float, bottom: Float) {
        paint.color = Palette.shade(170)
        paint.strokeWidth = 4 * density
        canvas.drawLine(x, top, x, bottom, paint)
    }

    /** The ends of the selection, with a grip in the middle to take hold of. */
    private fun drawEdges(canvas: Canvas, view: Viewport, tall: Float) {
        val range = selection ?: return
        val middle = (rulerHeight + tall) / 2
        for (frame in listOf(range.start, range.end)) {
            val x = view.xOf(frame)
            halo(canvas, x, rulerHeight, tall)
            paint.color = Palette.SELECTION_TEXT
            paint.strokeWidth = 2 * density
            canvas.drawLine(x, rulerHeight, x, tall, paint)
            canvas.drawRoundRect(x - 5 * density, middle - 16 * density, x + 5 * density, middle + 16 * density,
                5 * density, 5 * density, paint)
        }
    }

    /** A line with a grip on the ruler. */
    private fun drawPlayhead(canvas: Canvas, view: Viewport, tall: Float) {
        val x = view.xOf(scrubbed ?: playhead)
        val half = 6 * density
        halo(canvas, x, rulerHeight, tall)
        paint.color = Palette.ACCENT
        paint.strokeWidth = 2 * density
        canvas.drawLine(x, 0f, x, tall, paint)
        handle.reset()
        handle.moveTo(x - half, rulerHeight - 2 * half)
        handle.lineTo(x + half, rulerHeight - 2 * half)
        handle.lineTo(x, rulerHeight)
        handle.close()
        canvas.drawPath(handle, paint)
        // Upright the line moves, and may be off the screen
        if (x >= -shift && x <= width - shift) drawHeadTime(canvas, x, tall)
    }

    /** The time of the line is read at its foot, kept whole on the screen. */
    private fun drawHeadTime(canvas: Canvas, x: Float, tall: Float) {
        val text = timebase.format(scrubbed ?: playhead)
        val pad = 6 * density
        val size = paint.textSize
        paint.textSize = Type.BODY * density
        val half = paint.measureText(text) / 2 + pad
        paint.color = Palette.ACCENT
        val left = (x - half).coerceIn(-shift, maxOf(-shift, width - shift - 2 * half))
        canvas.drawRoundRect(left, tall - 22 * density, left + 2 * half, tall - 2 * density, 4 * density, 4 * density, paint)
        paint.color = Palette.ON_ACCENT
        canvas.drawText(text, left + pad, tall - 7 * density, paint)
        paint.textSize = size
    }

    /** The exact time under a dragging finger, shown where the finger does not hide it. */
    private fun drawFingerTime(canvas: Canvas, view: Viewport, wide: Float) {
        val range = selection
        val frame = when (gesture) {
            Gesture.SCRUB -> scrubbed
            Gesture.SELECT -> range?.let { if (it.start == anchor) it.end else it.start }
            Gesture.EDGE -> range?.let { if (edge == Edge.START) it.start else it.end }
            else -> null
        } ?: return
        // While selecting, also how long it has become
        val selecting = gesture == Gesture.SELECT || gesture == Gesture.EDGE
        val length = range?.takeIf { selecting }?.let { "  (${timebase.format(it.length)})" } ?: ""
        val text = timebase.format(frame) + length
        val pad = 6 * density
        val size = paint.textSize
        paint.textSize = Type.TITLE * density
        val width = paint.measureText(text) + 2 * pad
        val left = (view.xOf(frame) - width / 2).coerceIn(0f, maxOf(wide - width, 0f))
        val top = rulerHeight + 4 * density
        paint.color = Palette.shade(230)
        canvas.drawRect(left, top, left + width, top + 26 * density, paint)
        paint.color = Palette.TEXT
        canvas.drawText(text, left + pad, top + 19 * density, paint)
        paint.textSize = size
    }

    /** How much of the sound is on screen, to know how close the zoom is. */
    private fun drawSpan(canvas: Canvas, view: Viewport, wide: Float, tall: Float) {
        val span = (view.framesPerPixel * wide).toLong().coerceAtMost(total)
        val text = if (span < timebase.sampleRate / 100) "$span smp" else timebase.format(span)
        paint.color = Palette.white(200)
        // The height in decibels looks like a loud sound: say that it is on
        val label = if (waveform.decibels) "dB   ↔ $text" else "↔ $text"
        canvas.drawText(label, wide - paint.measureText(label) - 4 * density, rulerHeight + 14 * density, paint)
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
            paint.color = Palette.white(200)
            canvas.drawLine(x, rulerHeight * 0.55f, x, rulerHeight, paint)
            canvas.drawText(rulerLabel(frame, step, rate), x + 3 * density, rulerHeight * 0.45f, paint)
            paint.color = Palette.white(90)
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
        paint.color = if (looping) Palette.MARKER else Palette.SELECTION
        val from = view.xOf(range.start)
        val to = view.xOf(range.end)
        canvas.drawRect(from, rulerHeight - 5 * density, to, rulerHeight, paint)
        canvas.drawCircle(from, rulerHeight - 4 * density, 5 * density, paint)
        canvas.drawCircle(to, rulerHeight - 4 * density, 5 * density, paint)
    }
}
