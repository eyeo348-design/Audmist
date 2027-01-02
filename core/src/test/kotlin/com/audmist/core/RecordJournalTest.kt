package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordJournalTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsTheShapeAndThePausesUntilDone() {
        val journal = RecordJournal(File(folder.root, "notes"))
        assertNull(journal.read("a.wav"))
        journal.begin("a.wav", AudioFormat(48_000, 2))
        journal.mark("a.wav", 100)
        journal.mark("a.wav", 250)
        val entry = journal.read("a.wav")!!
        assertEquals(48_000, entry.format?.sampleRate)
        assertEquals(2, entry.format?.channels)
        assertEquals(listOf(100L, 250L), entry.marks)
        journal.done("a.wav")
        assertNull(journal.read("a.wav"))
    }

    @Test
    fun aLineCutInTheMiddleIsNotBelieved() {
        val notes = folder.newFolder("notes")
        File(notes, "a.wav.note").writeText("48000 1\n100\n25")
        assertEquals(listOf(100L), RecordJournal(notes).read("a.wav")!!.marks)
    }
}
