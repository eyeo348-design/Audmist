package com.audmist.app

import android.content.Context
import android.os.ParcelFileDescriptor
import com.audmist.audio.openAudio
import com.audmist.core.AppLog
import com.audmist.core.AudioBuffer
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.PROJECT_SAMPLE_RATE
import com.audmist.core.outcomeOf
import com.audmist.core.resampledTo
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

private const val FOLDER = "formats"
private const val TONE_HERTZ = 1000
private const val TONE_LEVEL = 0.354f // loudness of a half-scale sine

/**
 * Temporary tool for debug builds: decodes the sample files packed with the app,
 * each holding half a second of the same tone, and checks what came out.
 * File names say what to expect: codec-rate-channels.
 */
fun checkAllFormats(context: Context): String {
    val started = System.currentTimeMillis()
    val names = context.assets.list(FOLDER).orEmpty().sorted()
    val failures = names.mapNotNull { name ->
        val problem = outcomeOf { check(context, name) }.let {
            if (it is Outcome.Success) it.value else "خطأ غير متوقع"
        }
        AppLog.i("FormatCheck", "$name: ${problem ?: "OK"}")
        problem?.let { "$name: $it" }
    }
    val took = (System.currentTimeMillis() - started) / 1000.0
    val summary = "نجح ${names.size - failures.size} من ${names.size} في $took ث"
    return (listOf(summary) + failures).joinToString("\n")
}

/** Returns what is wrong with a file, or null when all is well. */
private fun check(context: Context, name: String): String? {
    val parts = name.substringBeforeLast('.').split('-')
    val rate = parts[1].toInt()
    val channels = parts[2].toInt()
    val input = File(context.cacheDir, "format-input")
    val wav = File(context.cacheDir, "format-decoded.wav")
    try {
        context.assets.open("$FOLDER/$name").use { from -> input.outputStream().use { from.copyTo(it) } }
        val opened = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY)
            .use { openAudio(it, wav) }
        if (opened !is Outcome.Success) {
            return (opened as Outcome.Failure).error.javaClass.simpleName
        }
        return opened.value.source.use { source ->
            when {
                source.format.sampleRate != rate -> "المعدل ${source.format.sampleRate}"
                source.format.channels != channels -> "القنوات ${source.format.channels}"
                else -> checkTone(source) ?: checkTone(source.resampledTo(PROJECT_SAMPLE_RATE))
            }
        }
    } finally {
        input.delete()
        wav.delete()
    }
}

private fun checkTone(source: AudioSource): String? {
    val rate = source.format.sampleRate
    val seconds = source.totalFrames.toDouble() / rate
    // Compressed formats pad the ends a little
    if (seconds !in 0.45..0.8) return "المدة $seconds"

    val buffer = AudioBuffer(source.format, source.totalFrames.toInt())
    if (source.read(0, buffer) !is Outcome.Success) return "فشلت القراءة"
    val from = rate / 10
    val to = rate * 4 / 10
    for (c in 0 until source.format.channels) {
        val samples = buffer.channel(c)
        var rises = 0
        var power = 0.0
        for (i in from until to) {
            power += (samples[i] * samples[i]).toDouble()
            if (samples[i - 1] < 0 && samples[i] >= 0) rises++
        }
        val hertz = rises * rate / (to - from)
        val level = sqrt(power / (to - from)).toFloat()
        if (abs(hertz - TONE_HERTZ) > 20) return "النغمة $hertz Hz"
        if (abs(level - TONE_LEVEL) > 0.05f) return "العلو $level"
    }
    return null
}
