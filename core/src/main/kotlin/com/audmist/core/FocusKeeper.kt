package com.audmist.core

/**
 * The rules of sharing the speaker with the rest of the phone, apart from the
 * phone itself so that they can be tested. [request] asks for the speaker and
 * [abandon] gives it back. Use from one thread.
 */
class FocusKeeper(
    private val request: () -> Boolean,
    private val abandon: () -> Unit,
    private val pause: () -> Unit,
    private val resume: () -> Unit,
) {
    private var held = false

    /** True while paused by something that will give the speaker back. */
    var isInterrupted = false
        private set

    /** Call before playing. False when the phone says no, as during a call. */
    fun acquire(): Boolean {
        if (held && !isInterrupted) return true
        held = request()
        isInterrupted = false
        return held
    }

    /** Also forgets a pending return: after this nothing starts by itself. */
    fun release() {
        isInterrupted = false
        if (held) abandon()
        held = false
    }

    /** Something else wants the speaker, for a moment or [forGood]. */
    fun lost(forGood: Boolean) {
        if (forGood) release() else if (held) isInterrupted = true
        pause()
    }

    fun regained() {
        if (!isInterrupted) return
        isInterrupted = false
        resume()
    }
}
