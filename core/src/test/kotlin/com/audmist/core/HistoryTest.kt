package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private class Add(val amount: Int, override val mergeKey: String? = null) : Command<Int> {
        override val label = "add $amount"
        override fun apply(state: Int) = state + amount
    }

    @Test
    fun undoAndRedo() {
        val history = History(0)
        history.execute(Add(1))
        history.execute(Add(2))

        assertEquals("add 2", history.undoLabel)
        assertEquals(1, history.undo())
        assertEquals("add 2", history.redoLabel)
        assertEquals(3, history.redo())
        assertEquals(0, history.jumpTo(-5))
        assertNull(history.undoLabel)
        assertEquals(listOf("add 1", "add 2"), history.labels)
    }

    @Test
    fun newEditForgetsRedo() {
        val history = History(0)
        history.execute(Add(1))
        history.undo()
        history.execute(Add(5))

        assertFalse(history.canRedo)
        assertEquals(listOf("add 5"), history.labels)
    }

    @Test
    fun failedOrEmptyEditsChangeNothing() {
        val history = History(0)
        history.execute(Add(1))
        history.undo()
        val failing = object : Command<Int> {
            override val label = "fail"
            override fun apply(state: Int): Int = throw IllegalStateException()
        }

        assertTrue(history.execute(failing) is Outcome.Failure)
        history.execute(Add(0))

        assertEquals(0, history.state)
        assertTrue(history.canRedo)
    }

    @Test
    fun draggingIsOneStep() {
        val history = History(0)
        history.execute(Add(1, "volume"))
        history.execute(Add(1, "volume"))
        history.endMerge()
        history.execute(Add(1, "volume"))

        assertEquals(3, history.state)
        assertEquals(2, history.undo())
        assertEquals(0, history.undo())
    }

    @Test
    fun draggingBackLeavesNoStep() {
        val history = History(0)
        history.execute(Add(1, "volume"))
        history.execute(Add(-1, "volume"))

        assertFalse(history.canUndo)
    }

    @Test
    fun oldestStepsAreDropped() {
        val history = History(0, limit = 2)
        repeat(5) { history.execute(Add(1)) }

        assertEquals(2, history.labels.size)
        assertEquals(4, history.undo())
        // The first state stays, whatever else is forgotten
        assertEquals(0, history.jumpTo(0))
    }

    @Test
    fun countsTheStepsBothWays() {
        val history = History(0, limit = 3)
        repeat(5) { history.execute(Add(1)) }
        // No more than are remembered
        assertEquals(3, history.undoCount)
        assertEquals(0, history.redoCount)

        history.undo()
        history.undo()
        assertEquals(1, history.undoCount)
        assertEquals(2, history.redoCount)

        // A new edit forgets what could be redone
        history.execute(Add(7))
        assertEquals(2, history.undoCount)
        assertEquals(0, history.redoCount)
    }

    @Test
    fun knowsWhenThereIsSomethingToSave() {
        val history = History(0)
        history.execute(Add(1))
        history.markSaved()
        history.execute(Add(1))
        assertTrue(history.isModified)

        history.undo()
        assertFalse(history.isModified)
    }
}
