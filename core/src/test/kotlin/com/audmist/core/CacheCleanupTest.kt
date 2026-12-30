package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheCleanupTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun onlyOldFilesAreDeleted() {
        val old = temp.newFile("play1.wav").apply {
            writeText("12345")
            setLastModified(1_000_000)
        }
        val fresh = temp.newFile("play2.wav").apply { setLastModified(3_000_000) }
        val folder = temp.newFolder("keep")

        assertEquals(5L, deleteLeftovers(temp.root, before = 2_000_000))

        assertFalse(old.exists())
        assertTrue(fresh.exists() && folder.exists())
    }
}
