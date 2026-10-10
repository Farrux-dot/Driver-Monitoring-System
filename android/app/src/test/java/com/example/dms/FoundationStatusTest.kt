package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneSevenDoesNotClaimRiskAlertsAreImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 7", status.milestone)
        assertTrue(status.detail.contains("no risk alerts yet"))
    }
}
