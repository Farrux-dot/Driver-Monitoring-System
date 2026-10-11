package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneEightDoesNotClaimSessionLoggingIsImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 8", status.milestone)
        assertTrue(status.detail.contains("Pixel-corrected eye geometry"))
        assertTrue(status.detail.contains("no session logging yet"))
    }
}
