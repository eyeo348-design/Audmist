package com.audmist.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectVersioningTest {
    /**
     * A real version 1 file. It must keep opening in every future version:
     * never edit it, add a new file beside it for each new version.
     */
    @Test
    fun versionOneFilesStillOpen() {
        val text = javaClass.getResource("/project-v1.json")!!.readText()

        val loaded = (ProjectJson.read(text) as Outcome.Success).value

        assertEquals("0.0.1", loaded.savedBy)
        assertNull(loaded.upgradedFrom)
        assertEquals("حلقة 1", loaded.project.name)
        assertEquals(480_000L, loaded.project.length)
        assertEquals(24_000L, loaded.project.track(2)!!.clips.single().fadeOut)
        assertEquals("المقدمة", loaded.project.markers.single().name)
    }

    @Test
    fun upgradesRunOneByOneInOrder() {
        fun append(letter: String): Upgrade = { old ->
            JsonObject(old + ("trail" to JsonPrimitive((old["trail"] as JsonPrimitive).content + letter)))
        }
        val start = JsonObject(mapOf("trail" to JsonPrimitive("")))
        val steps = mapOf(1 to append("a"), 2 to append("b"))

        assertEquals(JsonPrimitive("ab"), start.upgraded(1, 3, steps)["trail"])
        assertEquals(JsonPrimitive("b"), start.upgraded(2, 3, steps)["trail"])
        assertEquals(start, start.upgraded(5, 3, steps))
        assertThrows(IllegalStateException::class.java) { start.upgraded(1, 4, steps) }
    }

    @Test
    fun theSavingAppIsRecorded() {
        val saved = ProjectJson.write(Project("p"), savedBy = "0.3.0")

        assertEquals("0.3.0", (ProjectJson.read(saved) as Outcome.Success).value.savedBy)
    }
}
