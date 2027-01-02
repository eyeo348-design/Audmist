package com.audmist.core

import kotlin.math.floor

/*
 * Ready shortcuts: a common job done in one tap, as the presets of AudioLab and
 * BandLab. Each is made only of the ordinary edits, so a project that used one
 * holds nothing an older version cannot read.
 */

enum class PresetGroup(val title: String) {
    LEVEL("مستوى الصوت"),
    EDGES("البداية والنهاية"),
    CLIPS("قصاصات جاهزة"),
}

/** [seconds] is the length of a piece that is cut out; 0 for one that cuts nothing. */
enum class Preset(val group: PresetGroup, val title: String, val detail: String, val seconds: Int = 0) {
    LOUDEST(PresetGroup.LEVEL, "أعلى صوت", "من غير تشويه"),
    LOUDER(PresetGroup.LEVEL, "ارفع شوية", "لحد \u20663 dB\u2069"),
    QUIETER(PresetGroup.LEVEL, "وطّي شوية", "\u2066−6 dB\u2069"),
    BACKGROUND(PresetGroup.LEVEL, "صوت خلفية", "\u2066−15 dB\u2069 تحت الكلام"),
    SMOOTH(PresetGroup.EDGES, "دخول وخروج ناعم", "ثانيتين من كل ناحية"),
    LONG_END(PresetGroup.EDGES, "نهاية طويلة", "يختفي في 5 ثواني"),
    NO_CLICKS(PresetGroup.EDGES, "منع الطقة", "تنعيم خفيف للطرفين"),
    RINGTONE(PresetGroup.CLIPS, "نغمة رنين", "30 ثانية من المؤشر", seconds = 30),
    ALERT(PresetGroup.CLIPS, "صوت إشعار", "5 ثواني من المؤشر", seconds = 5),
}

/** How far under the most a sample can hold the loudest is left. */
private const val HEADROOM_DB = -1f
private const val LOUDER_DB = 3f

/**
 * What [preset] works on: the selection, or else the whole sound. A piece that is
 * cut out has its own length, from the selection's start or the playhead, moved
 * back when the sound ends before it does.
 */
fun presetRange(preset: Preset, selection: FrameRange?, playhead: Long, total: Long, sampleRate: Int): FrameRange {
    val chosen = selection?.takeUnless { it.isEmpty }
    if (preset.seconds == 0) return chosen ?: FrameRange(0, total)
    val length = minOf(preset.seconds.toLong() * sampleRate, total)
    val start = (chosen?.start ?: playhead).coerceIn(0, total - length)
    return FrameRange(start, start + length)
}

/**
 * The change of loudness of a preset of [PresetGroup.LEVEL], for a stretch whose
 * loudest sample is at [peakDb]. Rounded down, so that it never goes over.
 */
fun presetGain(preset: Preset, peakDb: Float): Float {
    val room = floor((HEADROOM_DB - peakDb) * 10) / 10
    return when (preset) {
        Preset.LOUDEST -> room
        Preset.LOUDER -> room.coerceIn(0f, LOUDER_DB)
        Preset.QUIETER -> -6f
        Preset.BACKGROUND -> -15f
        else -> 0f
    }
}

/** [peakDb] is null for a stretch of silence, which no level changes. */
fun Project.applyPreset(
    preset: Preset,
    range: FrameRange,
    trackIds: Set<Long>,
    peakDb: Float?,
    sampleRate: Int,
): Project {
    if (range.isEmpty) return this
    fun Project.edges(within: FrameRange, fadeIn: Long, fadeOut: Long): Project {
        var result = this
        val first = minOf(fadeIn, within.length / 2)
        val last = minOf(fadeOut, within.length / 2)
        if (first > 0) result = result.fade(FrameRange(within.start, within.start + first), trackIds, isIn = true)
        if (last > 0) result = result.fade(FrameRange(within.end - last, within.end), trackIds, isIn = false)
        return result
    }
    val second = sampleRate.toLong()
    // The piece that is cut out starts at the beginning
    fun piece(fadeIn: Long, fadeOut: Long) =
        cropTo(range, trackIds).edges(FrameRange(0, range.length), fadeIn, fadeOut)
    return when (preset) {
        Preset.LOUDEST, Preset.LOUDER, Preset.QUIETER, Preset.BACKGROUND ->
            if (peakDb == null) this else gain(range, trackIds, presetGain(preset, peakDb))
        Preset.SMOOTH -> edges(range, 2 * second, 2 * second)
        Preset.LONG_END -> fade(FrameRange(range.end - minOf(5 * second, range.length), range.end), trackIds, isIn = false)
        Preset.NO_CLICKS -> edges(range, second / 20, second / 20)
        Preset.RINGTONE -> piece(second, 2 * second)
        Preset.ALERT -> piece(second / 20, second)
    }
}
