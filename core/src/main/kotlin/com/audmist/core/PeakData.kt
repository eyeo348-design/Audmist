package com.audmist.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val BUCKET = 256 // frames summarised by one fine entry
private const val GROUP = 256 // fine entries summarised by one coarse entry
private const val CLIP = 0.9999f // the highest 16-bit sample is just under 1

/** One column per pixel of a waveform. */
class WaveColumns(val min: FloatArray, val max: FloatArray, val rms: FloatArray) {
    val size get() = min.size

    /** Whether a column reaches full scale, to mark it on screen. */
    fun isClipped(column: Int): Boolean = max[column] >= CLIP || min[column] <= -CLIP
}

private class Level(size: Int) {
    val min = FloatArray(size)
    val max = FloatArray(size)
    val power = FloatArray(size) // mean of the squares
}

/**
 * A small summary of a long sound, so its waveform can be drawn at any zoom
 * without reading the audio again. An hour of stereo takes about 16 MB.
 */
class PeakData private constructor(
    val channels: Int,
    val totalFrames: Long,
    private val fine: Array<Level>,
    private val coarse: Array<Level>,
) {
    /**
     * Summarises [startFrame] until [endFrame] into [count] columns. Edges are
     * rounded to 256 frames: when a column is narrower than that, draw the
     * samples themselves. Columns past the end are silent.
     */
    fun columns(channel: Int, startFrame: Long, endFrame: Long, count: Int): WaveColumns {
        require(startFrame >= 0 && endFrame >= startFrame && count > 0) { "Bad range" }
        val result = WaveColumns(FloatArray(count), FloatArray(count), FloatArray(count))
        val length = endFrame - startFrame
        for (column in 0 until count) {
            val from = startFrame + length * column / count
            val to = max(startFrame + length * (column + 1) / count, from + 1)
            if (from >= totalFrames) continue

            var index = (from / BUCKET).toInt()
            val last = ((min(to, totalFrames) + BUCKET - 1) / BUCKET).toInt()
            var low = Float.MAX_VALUE
            var high = -Float.MAX_VALUE
            var power = 0.0
            var frames = 0L
            while (index < last) {
                val grouped = index % GROUP == 0 && index + GROUP <= last
                val level = if (grouped) coarse[channel] else fine[channel]
                val at = if (grouped) index / GROUP else index
                val width = if (grouped) BUCKET * GROUP else BUCKET
                val covered = min(width.toLong(), totalFrames - index.toLong() * BUCKET)
                low = min(low, level.min[at])
                high = max(high, level.max[at])
                power += level.power[at].toDouble() * covered
                frames += covered
                index += if (grouped) GROUP else 1
            }
            result.min[column] = low
            result.max[column] = high
            result.rms[column] = sqrt(power / frames).toFloat()
        }
        return result
    }

    /** Collects the summary from consecutive blocks of one sound. */
    class Builder(private val channels: Int, private val totalFrames: Long) {
        private val size = ((totalFrames + BUCKET - 1) / BUCKET).toInt()
        private val fine = Array(channels) { Level(size) }
        private val low = FloatArray(channels)
        private val high = FloatArray(channels)
        private val squares = DoubleArray(channels)
        private var filled = 0
        private var bucket = 0

        var frames = 0L
            private set

        fun add(buffer: AudioBuffer) {
            require(buffer.format.channels == channels) { "Channel count differs" }
            require(frames + buffer.frames <= totalFrames) { "More audio than announced" }
            for (i in 0 until buffer.frames) {
                for (c in 0 until channels) {
                    val sample = buffer.channel(c)[i]
                    if (filled == 0 || sample < low[c]) low[c] = sample
                    if (filled == 0 || sample > high[c]) high[c] = sample
                    squares[c] += (sample * sample).toDouble()
                }
                if (++filled == BUCKET) close()
            }
            frames += buffer.frames
        }

        private fun close() {
            for (c in 0 until channels) {
                fine[c].min[bucket] = low[c]
                fine[c].max[bucket] = high[c]
                fine[c].power[bucket] = (squares[c] / filled).toFloat()
                squares[c] = 0.0
            }
            bucket++
            filled = 0
        }

        fun build(): PeakData {
            check(frames == totalFrames) { "Audio is missing: $frames of $totalFrames frames" }
            if (filled > 0) close()
            return summary(totalFrames, size)
        }

        /**
         * What has been collected so far, to draw while the rest is still
         * being read: it ends where the last whole 256 frames do. Later [add]
         * calls do not change it.
         */
        fun snapshot(): PeakData = summary(minOf(bucket.toLong() * BUCKET, totalFrames), bucket)

        private fun summary(length: Long, entries: Int): PeakData {
            val coarse = Array(channels) { summarise(fine[it], length, entries) }
            return PeakData(channels, length, fine, coarse)
        }

        private fun summarise(level: Level, length: Long, entries: Int): Level {
            val result = Level((entries + GROUP - 1) / GROUP)
            for (group in result.min.indices) {
                val start = group * GROUP
                val end = min(start + GROUP, entries)
                var low = level.min[start]
                var high = level.max[start]
                var power = 0.0
                var covered = 0L
                for (i in start until end) {
                    val frames = min(BUCKET.toLong(), length - i.toLong() * BUCKET)
                    low = min(low, level.min[i])
                    high = max(high, level.max[i])
                    power += level.power[i].toDouble() * frames
                    covered += frames
                }
                result.min[group] = low
                result.max[group] = high
                result.power[group] = (power / covered).toFloat()
            }
            return result
        }
    }
}
