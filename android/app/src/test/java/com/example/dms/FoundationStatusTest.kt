package com.example.dms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationStatusTest {
    @Test
    fun milestoneSixDoesNotClaimRiskAlertsAreImplemented() {
        val status = foundationStatus()

        assertEquals("Android Milestone 6", status.milestone)
        assertTrue(status.detail.contains("no risk alerts yet"))
    }
}
