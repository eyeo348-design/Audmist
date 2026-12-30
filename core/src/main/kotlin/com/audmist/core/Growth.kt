package com.audmist.core

/**
 * How much of a sound that is still being decoded has arrived. One thread
 * writes, any thread reads. The length starts as the file's own claim and
 * becomes exact at the end.
 */
class Growth(estimatedFrames: Long) {
    @Volatile
    var total = estimatedFrames
        private set

    @Volatile
    var ready = 0L
        private set

    val isDone: Boolean get() = ready == total

    fun reached(frames: Long) {
        ready = frames.coerceAtMost(total).coerceAtLeast(ready)
    }

    fun finish(frames: Long) {
        total = frames
        ready = frames
    }

    /** No more is coming: what has arrived is all there is. */
    fun stop() {
        total = ready
    }
}
