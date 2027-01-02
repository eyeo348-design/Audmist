package com.audmist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MicAccessTest {
    @Test
    fun eachSituationHasItsStep() {
        assertEquals(MicStep.RECORD, micStep(granted = true, rationale = false, refused = true))
        assertEquals(MicStep.ASK, micStep(granted = false, rationale = false, refused = false))
        assertEquals(MicStep.EXPLAIN, micStep(granted = false, rationale = true, refused = true))
        assertEquals(MicStep.SEND_TO_SETTINGS, micStep(granted = false, rationale = false, refused = true))
    }
}
