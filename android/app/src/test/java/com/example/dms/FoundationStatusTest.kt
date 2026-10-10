package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneFiveDoesNotClaimTemporalMonitoringIsImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 5", status.milestone)
        assertTrue(status.detail.contains("temporal driver monitoring is not active"))
    }
}
