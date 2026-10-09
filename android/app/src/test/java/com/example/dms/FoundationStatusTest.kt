package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneThreeDoesNotClaimMonitoringIsImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 3", status.milestone)
        assertTrue(status.detail.contains("driver monitoring is not active"))
    }
}
