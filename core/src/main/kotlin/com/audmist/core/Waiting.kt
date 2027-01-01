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
