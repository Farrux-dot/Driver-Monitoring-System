package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneFourDoesNotClaimMonitoringIsImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 4", status.milestone)
        assertTrue(status.detail.contains("driver monitoring is not active"))
    }
}
