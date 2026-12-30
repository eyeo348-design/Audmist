package com.audmist.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import com.audmist.core.ColumnGrid
import com.audmist.core.Outcome
import com.audmist.core.PeakData
import com.audmist.core.SAMPLES_BELOW
import com.audmist.core.SampleWindow
import com.audmist.core.Viewport
import com.audmist.core.WaveColumns
import com.audmist.core.drawnHeight
import kotlin.concurrent.thread

private val PLAYED = Color.rgb(64, 140, 220)
private val AHEAD = Color.rgb(96, 180, 255)
private val BODY = Color.rgb(180, 222, 255) // the average loudness, as in Audacity
private val CLIPPED = Color.rgb(255, 80, 80)

/**
 * Paints the waveform, one lane per channel. Far out it draws from the summary;
 * close in it reads the samples, on a thread of its own, and asks to be drawn
 * again with [redraw] once they are there. Use from the main thread.
 */
internal class WaveformRenderer(private val density: Float, private val redraw: () -> Unit) {
    private var source: AudioSource? = null
    private var window: SampleWindow? = null
    private var loading = false

    var peaks: PeakData? = null
        set(value) {
            field = value
            cached = null
        }

    /** How much the height is magnified, to see quiet sound. */
    var amplitude = 1f

    /** Heights in decibels instead of as they are. */
    var decibels = false

    private val paint = Paint()
    private var lines = FloatArray(0)

    private var cachedGrid: ColumnGrid? = null
    private var cached: List<WaveColumns>? = null

    fun show(source: AudioSource?) {
        this.source = source
        window = null
        peaks = null
    }

    fun draw(canvas: Canvas, view: Viewport, width: Int, top: Float, bottom: Float, playhead: Long, total: Long) {
        val channels = source?.format?.channels ?: return
        val lane = (bottom - top) / channels

        paint.color = Color.argb(60, 255, 255, 255)
        paint.strokeWidth = 1f
        for (c in 0 until channels) {
            val middle = top + lane * (c + 0.5f)
            canvas.drawLine(0f, middle, view.xOf(total).coerceAtMost(width.toFloat()), middle, paint)
        }

        val close = view.framesPerPixel < SAMPLES_BELOW
        val grid = ColumnGrid(view, width)
        if (close) request(grid, total)
        // Only when they cover the screen: a part would leave the rest flat.
        // Until then the summary stands in.
        val end = minOf(grid.endFrame, total)
        val samples = window?.takeIf { close && it.covers(grid.startFrame.coerceAtMost(end), end) }

        if (samples != null && view.framesPerPixel < 1) {
            drawSamples(canvas, view, samples, width, top, lane)
            return
        }
        val columns = columns(grid, samples, channels) ?: return
        val known = samples?.end ?: peaks?.totalFrames ?: 0
        val x = view.xOf(grid.startFrame)
        val perColumn = (grid.endFrame - grid.startFrame).toDouble() / grid.count
        val playedColumns = ((playhead - grid.startFrame) / perColumn).toInt().coerceIn(0, grid.count)
        val knownColumns = ((known - grid.startFrame) / perColumn).toInt().coerceIn(0, grid.count)

        for (c in 0 until channels) {
            val middle = top + lane * (c + 0.5f)
            val half = lane / 2 - density
            val data = columns[c]
            fun y(value: Float) = middle - drawnHeight(value, amplitude, decibels) * half

            val split = minOf(playedColumns, knownColumns)
            paint.color = PLAYED
            bars(canvas, 0, split, x) { i -> y(data.max[i]) to y(data.min[i]) }
            paint.color = AHEAD
            bars(canvas, split, knownColumns, x) { i -> y(data.max[i]) to y(data.min[i]) }
            paint.color = BODY
            bars(canvas, 0, knownColumns, x) { i -> y(data.rms[i]) to y(-data.rms[i]) }

            paint.color = CLIPPED
            for (i in 0 until knownColumns) {
                if (data.isClipped(i)) canvas.drawLine(x + i + 0.5f, middle - half, x + i + 0.5f, middle + half, paint)
            }
        }
    }

    /** One upright line for each column in [from] until [to], drawn in one go. */
    private inline fun bars(canvas: Canvas, from: Int, to: Int, x: Float, ends: (Int) -> Pair<Float, Float>) {
        if (to <= from) return
        if (lines.size < (to - from) * 4) lines = FloatArray((to - from) * 4)
        var at = 0
        for (i in from until to) {
            val (high, low) = ends(i)
            lines[at++] = x + i + 0.5f
            lines[at++] = high
            lines[at++] = x + i + 0.5f
            lines[at++] = maxOf(low, high + 1) // silence still shows
        }
        canvas.drawLines(lines, 0, at, paint)
    }

    /** Sample by sample: a line through them, and dots once they are far apart. */
    private fun drawSamples(canvas: Canvas, view: Viewport, samples: SampleWindow, width: Int, top: Float, lane: Float) {
        val first = maxOf(view.frameAt(0f) - 1, samples.start)
        val last = minOf(view.frameAt(width.toFloat()) + 2, samples.end)
        paint.strokeWidth = density
        for (c in 0 until samples.channels) {
            val middle = top + lane * (c + 0.5f)
            val half = lane / 2 - density
            fun y(frame: Long) = middle - drawnHeight(samples.at(c, frame), amplitude, decibels) * half
            paint.color = AHEAD
            for (frame in first until last - 1) {
                canvas.drawLine(view.xOf(frame), y(frame), view.xOf(frame + 1), y(frame + 1), paint)
            }
            if (view.framesPerPixel <= 0.125) {
                paint.color = BODY
                for (frame in first until last) canvas.drawCircle(view.xOf(frame), y(frame), 2.5f * density, paint)
            }
        }
        paint.strokeWidth = 1f
    }

    private fun columns(grid: ColumnGrid, samples: SampleWindow?, channels: Int): List<WaveColumns>? {
        // Kept between frames: the playhead moves far more often than the view
        if (samples == null) {
            val summary = peaks ?: return null
            if (grid != cachedGrid || cached == null) {
                cached = List(channels) { summary.columns(it, grid.startFrame, grid.endFrame, grid.count) }
                cachedGrid = grid
            }
            return cached
        }
        cached = null
        return List(channels) { samples.columns(it, grid) }
    }

    /** Reads the samples on screen and some to each side, unless already there. */
    private fun request(grid: ColumnGrid, total: Long) {
        val reading = source ?: return
        // Only what has been decoded so far
        val readable = minOf(total, reading.readyFrames)
        // Read well past the screen, and again before reaching the edge of what
        // was read, so that playing close in does not outrun it
        val margin = maxOf(grid.endFrame - grid.startFrame, reading.format.sampleRate.toLong())
        val from = grid.startFrame.coerceAtMost(readable)
        val to = grid.endFrame.coerceAtMost(readable)
        val soonFrom = (from - margin / 2).coerceAtLeast(0)
        val soonTo = minOf(to + margin / 2, readable)
        if (loading || window?.covers(soonFrom, soonTo) == true) return
        val start = (from - margin).coerceAtLeast(0)
        val length = (minOf(to + margin, readable) - start).toInt()
        if (length <= 0) return
        loading = true
        thread(name = "waveform-samples") {
            val buffer = AudioBuffer(reading.format, length)
            val read = reading.read(start, buffer)
            handler.post {
                loading = false
                if (reading !== source) return@post
                // A failure leaves the summary on screen rather than trying for ever
                if (read is Outcome.Success && buffer.frames > 0) {
                    window = SampleWindow(start, buffer)
                    redraw()
                }
            }
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
}
