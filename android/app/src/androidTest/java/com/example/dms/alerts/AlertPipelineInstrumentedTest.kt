package com.example.dms.alerts

import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.os.VibratorManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dms.core.alerts.AlertLevel
import com.example.dms.core.alerts.AlertManager
import com.example.dms.core.alerts.VisualAlertLatch
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.monitoring.RiskAssessment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlertPipelineInstrumentedTest {
    @Test
    fun alertStateTransitionsMatchSharedDesktopTimelineOnDevice() {
        val fixture = sharedFixture("fixtures/alert_timeline_v1.json")
        val samples = fixture.getJSONArray("samples")
        val manager = AlertManager()
        val latch = VisualAlertLatch()

        repeat(samples.length()) { index ->
            val sample = samples.getJSONObject(index)
            val input = sample.getJSONObject("input")
            val expected = sample.getJSONObject("expected")
            val assessment = RiskAssessment(
                riskState = RiskState.valueOf(input.getString("risk_state").uppercase()),
                reasons = emptyList(),
            )
            val timestamp = sample.getDouble("timestamp_s")
            val decision = manager.update(assessment, timestamp)
            val display = latch.update(decision, timestamp)

            assertEquals(expected.getInt("alert_level"), decision.level.value)
            assertEquals(expected.getBoolean("emit_audio"), decision.emitAudio)
            assertEquals(
                expected.optBoolean("cancel_output", false),
                decision.cancelActiveOutput,
            )
            assertEquals(expected.getInt("display_level"), display.level.value)
            assertEquals(expected.getBoolean("display_visible"), display.visible)
            assertEquals(expected.getBoolean("display_is_held"), display.isHeld)
        }
    }

    @Test
    fun physicalDeviceAcceptsLevelThreeAudioAndVibration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val emitter = AndroidAlertSignalEmitter(context)
        try {
            val result = emitter.emit(AlertLevel.PERSISTENT)
            assertTrue("The Android alarm stream rejected the test tone", result.audioStarted)

            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            }
            val deviceHasVibrator = vibrator?.hasVibrator() == true
            assertEquals(deviceHasVibrator, result.vibrationStarted)
            SystemClock.sleep(LEVEL_3_SIGNAL_TEST_MS)
        } finally {
            emitter.close()
        }
    }

    @Test
    fun historicalPerclosRecoveryRequestsPhysicalOutputCancellation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val emitter = AndroidAlertSignalEmitter(context)
        try {
            val manager = AlertManager()
            val high = manager.update(
                RiskAssessment(RiskState.HIGH_RISK, listOf("high_drowsiness")),
                0.0,
            )
            assertTrue(high.emitAudio)
            emitter.emit(high.level)

            val historicalOnly = manager.update(
                RiskAssessment(
                    RiskState.DROWSY,
                    listOf("historical_perclos_evidence"),
                    activeWarningRequired = false,
                ),
                1.0,
            )
            assertEquals(AlertLevel.NONE, historicalOnly.level)
            assertTrue(historicalOnly.cancelActiveOutput)
            emitter.cancel()
        } finally {
            emitter.close()
        }
    }

    private fun sharedFixture(path: String): JSONObject {
        val instrumentationContext = InstrumentationRegistry.getInstrumentation().context
        return JSONObject(
            instrumentationContext.assets.open(path).bufferedReader().use { it.readText() },
        )
    }

    private companion object {
        const val LEVEL_3_SIGNAL_TEST_MS = 750L
    }
}
