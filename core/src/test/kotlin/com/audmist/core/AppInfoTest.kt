package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppInfoTest {
    @Test
    fun appNameIsAudmist() {
        assertEquals("Audmist", AppInfo.NAME)
    }
}
