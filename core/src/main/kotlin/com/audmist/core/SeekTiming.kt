package com.audmist.core

private const val TIMEOUT_MS = 3_000L

/**
 * Seeks while playing and waits until sound from the new place is being heard.
 * Returns the milliseconds that took, or null if it never came. Blocks: keep
 * it off the UI thread.
 */
fun PlaybackController.seekAndWait(
    target: Long,
    sampleRate: Int,
    isCancelled: () -> Boolean = { false },
): Long? {
    val started = System.nanoTime()
    seek(target)
    val heard = target + 1..target + sampleRate * (TIMEOUT_MS / 1000)
    while (!isCancelled()) {
        val now = state
        val waited = (System.nanoTime() - started) / 1_000_000
        if (now.status == PlaybackStatus.PLAYING && now.position in heard) return waited
        if (waited > TIMEOUT_MS) break
        Thread.sleep(1)
    }
    return null
}
