package com.audmist.core

/**
 * The undo and redo history of one document. Every change goes through
 * [execute]. The first state is never dropped: past [limit], the step after it
 * goes, so the untouched document is always one jump away. Use it from one
 * thread only.
 */
class History<S>(initial: S, private val limit: Int = 100) {
    private class Entry<S>(val label: String, val mergeKey: String?, val state: S, val focus: FrameRange? = null)

    init {
        require(limit > 0) { "limit must be positive" }
    }

    private val entries = mutableListOf(Entry("", null, initial))
    private var saved = initial
    private var canMerge = false

    /** The step the document is at: 0 is before the oldest remembered edit. */
    var position = 0
        private set

    val state: S get() = entries[position].state

    /** How many times undo, and redo, can be used from here. */
    val undoCount: Int get() = position
    val redoCount: Int get() = entries.lastIndex - position

    val canUndo: Boolean get() = undoCount > 0
    val canRedo: Boolean get() = redoCount > 0
    val undoLabel: String? get() = if (canUndo) entries[position].label else null
    val redoLabel: String? get() = if (canRedo) entries[position + 1].label else null

    /** Where the edit that undo takes back was made, if it said. */
    val undoFocus: FrameRange? get() = if (canUndo) entries[position].focus else null
    val redoFocus: FrameRange? get() = if (canRedo) entries[position + 1].focus else null

    /** Every remembered edit, oldest first, for a history list. */
    val labels: List<String> get() = entries.drop(1).map { it.label }

    /** Whether there is something to save. */
    val isModified: Boolean get() = state != saved

    fun execute(command: Command<S>): Outcome<S> {
        val before = state
        val result = outcomeOf { command.apply(before) }
        // Nothing changed: not worth an undo step, and redo stays available
        if (result !is Outcome.Success || result.value == before) return result

        entries.subList(position + 1, entries.size).clear()
        val entry = Entry(command.label, command.mergeKey, result.value, command.focus)
        if (canMerge && command.mergeKey != null && command.mergeKey == entries[position].mergeKey) {
            // Back where the drag started: there is nothing left to undo
            if (result.value == entries[position - 1].state) {
                entries.removeAt(position--)
                canMerge = false
            } else {
                entries[position] = entry
            }
        } else {
            entries.add(entry)
            position++
            canMerge = true
            if (entries.size > limit + 1) {
                entries.removeAt(1)
                position--
            }
        }
        return result
    }

    /** Call when a gesture ends, so that the next one is its own undo step. */
    fun endMerge() {
        canMerge = false
    }

    fun undo(): S = jumpTo(position - 1)

    fun redo(): S = jumpTo(position + 1)

    /** Goes straight to any step. Out of range values stop at the ends. */
    fun jumpTo(step: Int): S {
        position = step.coerceIn(0, entries.lastIndex)
        canMerge = false
        return state
    }

    fun markSaved() {
        saved = state
        canMerge = false
    }
}
