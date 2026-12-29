package com.audmist.core

import java.io.File
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private var now = 20_000 * day

    private val folder: File by lazy { temp.newFolder() }
    private val store by lazy { ProjectStore(folder, "test", { now }, TimeZone.getTimeZone("UTC")) }

    private fun save(name: String, after: Long = minute) {
        now += after
        assertEquals(Outcome.Success(Unit), store.save(Project(name)))
    }

    private fun current() = (store.load() as Outcome.Success).value.project.name

    private fun kept() = store.revisions().map { (store.preview(it) as Outcome.Success).value.project.name }

    @Test
    fun savesAndLoads() {
        save("a")
        save("b")

        assertEquals("b", current())
    }

    @Test
    fun quickSavesDoNotFillTheHistory() {
        save("a")
        repeat(30) { save("edit $it") }

        // The first state, then one about every ten minutes
        assertEquals(listOf("edit 20", "edit 10", "a"), kept())
    }

    @Test
    fun yesterdaysLastStateCanBeRestored() {
        save("a")
        save("b")
        save("yesterday evening")
        save("today", after = day)

        assertEquals("yesterday evening", kept().first())

        store.restore(store.revisions().first())

        assertEquals("yesterday evening", current())
        // Going back is not a one way door
        assertEquals("today", kept().first())
    }

    @Test
    fun unchangedProjectsAreNotKeptAgain() {
        save("a")
        save("a", after = day)

        assertTrue(store.revisions().isEmpty())
    }

    @Test
    fun namedRevisionsSurviveCleaning() {
        save("start")
        store.saveRevision("before mixing")
        repeat(80) { save("day $it", after = day) }

        val revisions = store.revisions()

        assertEquals("before mixing", revisions.last().name)
        // The newest twenty, one a day up to thirty days back, and the named one
        assertTrue("${revisions.size}", revisions.size in 29..32)
    }

    @Test
    fun damagedFileFallsBackToTheBackup() {
        save("a")
        save("b")
        File(folder, "project.json").writeText("{ half")

        assertEquals("a", current())
        // Saving over the damage must not replace the good backup with it
        save("c")
        assertEquals("c", current())
        assertTrue(File(folder, "project.json.bak").readText().contains("\"a\""))
    }

    @Test
    fun projectThatMustNotBeOverwrittenIsLeftAlone() {
        save("a")
        val future = File(folder, "project.json")
        future.writeText("""{"format":"audmist-project","version":9,"minVersion":9}""")

        val result = store.save(Project("b"))

        assertTrue((result as Outcome.Failure).error is AppError.NewerVersion)
        assertTrue(future.readText().contains("minVersion"))
    }
}
