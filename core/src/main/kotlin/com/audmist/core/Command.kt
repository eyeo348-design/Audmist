package com.audmist.core

/**
 * One edit. It turns a state into a new one without changing the old, which is
 * all that undo needs. Keep states immutable and share what did not change:
 * audio is never copied, only the description of the edit.
 */
interface Command<S> {
    /** Shown to the user next to undo and redo. */
    val label: String

    /**
     * Commands run one after another with the same key, such as the steps of a
     * slider being dragged, are undone together. Null never merges.
     */
    val mergeKey: String? get() = null

    /** The stretch the edit is about, to show it again on undo and redo. */
    val focus: FrameRange? get() = null

    /** Throw if the edit is not possible: the state then stays as it was. */
    fun apply(state: S): S
}
