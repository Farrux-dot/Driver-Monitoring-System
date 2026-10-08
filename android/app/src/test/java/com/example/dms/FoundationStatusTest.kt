package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneOneDoesNotClaimMonitoringIsImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 1", status.milestone)
        assertTrue(status.detail.contains("camera and monitoring are not implemented"))
    }
}
