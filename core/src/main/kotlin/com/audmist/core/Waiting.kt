package com.audmist.core

/**
 * How many seconds a job that is [percent] done has left, going at the speed it
 * went in [elapsedMillis]. Null while it is too early to say: a guess that jumps
 * about is worse than none.
 */
fun remainingSeconds(percent: Int, elapsedMillis: Long): Int? {
    if (percent < 5 || percent >= 100 || elapsedMillis < 2000) return null
    return ((elapsedMillis * (100 - percent) / percent + 999) / 1000).toInt()
}

/**
 * One bar for a job done in stages: each has its part of the whole, by the time
 * it usually takes. The bar never goes back.
 */
class StagedProgress(private vararg val parts: Float) {
    private var reached = 0

    /** [done] of the stage numbered [stage], from 0 to 1. Returns percent of the whole job. */
    fun percent(stage: Int, done: Float): Int {
        val before = parts.take(stage).sum()
        val now = ((before + parts[stage] * done.coerceIn(0f, 1f)) / parts.sum() * 100).toInt()
        reached = maxOf(reached, now.coerceIn(0, 100))
        return reached
    }
}

/** What a progress bar says: the job, how far, and how long is left when that can be told. */
fun progressLine(job: String, percent: Int, left: Int?): String =
    "$job $percent%" + if (left == null) "" else " · باقي حوالي $left ث"
