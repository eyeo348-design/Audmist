package com.audmist.app

import com.audmist.core.AppLog
import com.audmist.core.PlaybackController
import com.audmist.core.seekAndWait
import kotlin.random.Random

private const val JUMPS = 30
private const val SLIDES = 200

/**
 * Temporary tool for debug builds: jumps all over the file being played and
 * times how long the sound takes to follow. Blocks for some seconds.
 */
fun timeSeeks(
    controller: PlaybackController,
    total: Long,
    sampleRate: Int,
    isCancelled: () -> Boolean,
    report: (String) -> Unit,
): String? {
    val room = total - sampleRate * 10L
    fun anywhere() = Random.nextLong(room)

    val times = mutableListOf<Long>()
    var lost = 0
    for (jump in 1..JUMPS) {
        if (isCancelled()) return null
        report("قفزة $jump من $JUMPS...")
        val took = controller.seekAndWait(anywhere(), sampleRate, isCancelled)
        if (took == null) lost++ else times += took
        Thread.sleep(150)
    }
    report("تزحلق سريع...")
    repeat(SLIDES) {
        if (isCancelled()) return null
        controller.seek(anywhere())
        Thread.sleep(10)
    }
    val last = controller.seekAndWait(anywhere(), sampleRate, isCancelled)
    if (isCancelled()) return null

    val result = buildString {
        if (times.isNotEmpty()) {
            times.sort()
            append("$JUMPS قفزة: المتوسط ${times.average().toInt()} ms، ")
            append("الوسيط ${times[times.size / 2]} ms، الأسوأ ${times.last()} ms")
        }
        append("\nما وصلش صوت: $lost")
        append("\nبعد $SLIDES قفزة ورا بعض: ")
        append(if (last == null) "الصوت ما رجعش" else "$last ms")
    }
    AppLog.i("SeekTest", result.replace('\n', ' '))
    return result
}
