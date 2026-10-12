package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneTenDescribesTheSeparatedMonitoringInterface() {
        val status = foundationStatus()

        assertEquals("Android Milestone 10", status.milestone)
        assertTrue(status.detail.contains("Driver and Developer interfaces"))
        assertTrue(status.detail.contains("independent monitoring and JSONL recording"))
    }
}
