package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneNineDescribesOptionalPrivacyConsciousRecording() {
        val status = foundationStatus()

        assertEquals("Android Milestone 9", status.milestone)
        assertTrue(status.detail.contains("optional derived-data JSONL recording"))
        assertTrue(status.detail.contains("no raw video or audio"))
    }
}
