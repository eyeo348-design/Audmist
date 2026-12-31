package com.audmist.core

import java.io.DataOutputStream
import java.io.OutputStream
import java.io.InputStream
import java.io.DataInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val BUCKET = 256 // frames summarised by one fine entry
private const val STEP = 16 // entries of one level summarised by one of the next
private const val LEVELS = 3 // 256, 4096 and 65536 frames an entry
private const val MAGIC = 0x41504B31 // "APK1": change it whenever the layout does
private const val HEADER = 16
private const val ENTRY = 6 // minimum, maximum and loudness, 2 bytes each
private const val SCALE = 32768f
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
 * without reading the audio again. It keeps several resolutions, as Audacity
 * does, so a column never adds up more than a few dozen entries. An hour of
 * stereo takes about 16 MB in memory and 8 MB saved.
 */
class PeakData private constructor(
    val channels: Int,
    val totalFrames: Long,
    /** One entry of levels[0] for each channel covers 256 frames. */
    private val levels: List<Array<Level>>,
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
                // The coarsest entry that starts here and stays inside
                var depth = 0
                var width = 1
                while (depth + 1 < LEVELS && index % (width * STEP) == 0 && index + width * STEP <= last) {
                    depth++
                    width *= STEP
                }
                val level = levels[depth][channel]
                val at = index / width
                val covered = min(width.toLong() * BUCKET, totalFrames - index.toLong() * BUCKET)
                low = min(low, level.min[at])
                high = max(high, level.max[at])
                power += level.power[at].toDouble() * covered
                frames += covered
                index += width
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
            return buildShorter()
        }

        /** For a sound that turned out shorter than announced: what came is all. */
        fun buildShorter(): PeakData {
            if (filled > 0) close()
            return summary(channels, frames, fine, bucket)
        }

        /**
         * What has been collected so far, to draw while the rest is still
         * being read: it ends where the last whole 256 frames do. Later [add]
         * calls do not change it.
         */
        fun snapshot(): PeakData =
            summary(channels, minOf(bucket.toLong() * BUCKET, totalFrames), fine, bucket)
    }

    /**
     * The summary of [clips] of the summarised sound, made without reading it
     * again. Where a clip starts in the middle of 256 frames, a neighbouring
     * peak may show: it is off by less than that.
     */
    fun arranged(clips: List<Clip>, summaryOf: (Clip) -> PeakData = { this }): PeakData {
        val length = clips.lastOrNull()?.end ?: 0
        val entries = entriesFor(length)
        val result = Array(channels) { Level(entries) }
        for (c in 0 until channels) {
            val into = result[c]
            val touched = BooleanArray(entries)
            for (clip in clips) {
                if (clip.isSilent) continue
                val summary = summaryOf(clip)
                val from = summary.levels[0][c]
                val factor = Samples.fromDecibels(clip.gainDb)
                var frame = clip.position
                while (frame < clip.end) {
                    val entry = (frame / BUCKET).toInt()
                    val end = min((entry + 1L) * BUCKET, clip.end)
                    val source = clip.range.start + frame - clip.position
                    val first = (source / BUCKET).toInt()
                    val last = ((min(source + end - frame, summary.totalFrames) + BUCKET - 1) / BUCKET).toInt()
                    var power = 0.0
                    // The level of a fade in the middle of this stretch
                    val level = if (clip.isFaded) factor * clip.fadeAt((frame + end) / 2 - clip.position) else factor
                    for (i in first until last) {
                        val low = from.min[i] * level
                        val high = from.max[i] * level
                        if (!touched[entry] || low < into.min[entry]) into.min[entry] = low
                        if (!touched[entry] || high > into.max[entry]) into.max[entry] = high
                        touched[entry] = true
                        power += from.power[i]
                    }
                    val share = (end - frame).toFloat() / min(BUCKET.toLong(), length - entry.toLong() * BUCKET)
                    if (last > first) into.power[entry] += (power / (last - first)).toFloat() * share * level * level
                    frame = end
                }
            }
        }
        return summary(channels, length, result, entries)
    }

    /** Saves the finest level: the others are quickly made again from it. */
    fun writeTo(stream: OutputStream) {
        val out = DataOutputStream(stream.buffered())
        out.writeInt(MAGIC)
        out.writeInt(channels)
        out.writeLong(totalFrames)
        for (level in levels[0]) {
            for (i in 0 until entriesFor(totalFrames)) {
                out.writeShort(pack(level.min[i]))
                out.writeShort(pack(level.max[i]))
                out.writeShort(pack(sqrt(level.power[i])))
            }
        }
        out.flush()
    }

    companion object {
        /**
         * Null when the [length] bytes of [stream] are not a whole summary
         * written by [writeTo].
         */
        fun read(stream: InputStream, length: Long): PeakData? {
            if (length < HEADER) return null
            val data = DataInputStream(stream.buffered())
            if (data.readInt() != MAGIC) return null
            val channels = data.readInt()
            val totalFrames = data.readLong()
            if (channels !in 1..32 || totalFrames < 0 || totalFrames > Int.MAX_VALUE.toLong() * BUCKET) return null
            val entries = entriesFor(totalFrames)
            // Checked before anything that size is asked for
            if (length - HEADER != entries.toLong() * channels * ENTRY) return null
            val fine = Array(channels) {
                val level = Level(entries)
                for (i in 0 until entries) {
                    level.min[i] = data.readShort() / SCALE
                    level.max[i] = data.readShort() / SCALE
                    val rms = data.readShort() / SCALE
                    level.power[i] = rms * rms
                }
                level
            }
            return summary(channels, totalFrames, fine, entries)
        }

        private fun entriesFor(frames: Long) = ((frames + BUCKET - 1) / BUCKET).toInt()

        // Heights past full scale are cut to it: the screen cuts them there too
        private fun pack(value: Float) = (value * SCALE).roundToInt().coerceIn(-32768, 32767)

        private fun summary(channels: Int, length: Long, fine: Array<Level>, entries: Int): PeakData {
            val levels = mutableListOf(fine)
            var count = entries
            var width = BUCKET.toLong()
            repeat(LEVELS - 1) {
                val below = levels.last()
                levels += Array(channels) { summarise(below[it], count, width, length) }
                count = (count + STEP - 1) / STEP
                width *= STEP
            }
            return PeakData(channels, length, levels)
        }

        /** Groups the first [entries] of a level whose entries cover [width] frames. */
        private fun summarise(level: Level, entries: Int, width: Long, length: Long): Level {
            val result = Level((entries + STEP - 1) / STEP)
            for (group in result.min.indices) {
                val start = group * STEP
                var low = level.min[start]
                var high = level.max[start]
                var power = 0.0
                var covered = 0L
                for (i in start until min(start + STEP, entries)) {
                    val frames = min(width, length - i * width)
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
