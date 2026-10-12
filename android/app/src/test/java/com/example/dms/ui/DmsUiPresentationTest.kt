package com.example.dms.ui

import com.example.dms.core.contracts.RiskState
import org.junit.Assert.assertEquals
import org.junit.Test

class DmsUiPresentationTest {
    @Test
    fun riskLabelsAreShortAndDriverReadable() {
        assertEquals("STARTING", riskLabel(null))
        assertEquals("NORMAL", riskLabel(RiskState.NORMAL))
        assertEquals("LIMITED", riskLabel(RiskState.MONITORING_LIMITED))
        assertEquals("DISTRACTED", riskLabel(RiskState.DISTRACTED))
        assertEquals("DROWSY", riskLabel(RiskState.DROWSY))
        assertEquals("HIGH RISK", riskLabel(RiskState.HIGH_RISK))
        assertEquals("NO FACE", riskLabel(RiskState.FACE_NOT_DETECTED))
    }

    @Test
    fun riskReasonCodesBecomeHumanReadableWithoutChangingTheirMeaning() {
        assertEquals("prolonged eye closure", humanReadableReason("current_prolonged_eye_closure"))
        assertEquals("prolonged looking away", humanReadableReason("continuous_looking_away"))
        assertEquals("face not detected", humanReadableReason("sustained_face_absence"))
        assertEquals("new reason", humanReadableReason("new_reason"))
    }

    @Test
    fun monitoringLabelsRepresentActualLifecycleState() {
        assertEquals("STOPPED", monitoringLabel(MonitoringStatus.STOPPED))
        assertEquals("STARTING", monitoringLabel(MonitoringStatus.STARTING))
        assertEquals("ACTIVE", monitoringLabel(MonitoringStatus.ACTIVE))
        assertEquals("ERROR", monitoringLabel(MonitoringStatus.ERROR))
    }
}
