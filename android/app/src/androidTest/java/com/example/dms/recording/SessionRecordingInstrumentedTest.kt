package com.example.dms.recording

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.CameraMetadataV1
import com.example.dms.core.contracts.DeviceMetadataV1
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeObservationV1
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.HeadAttentionObservationV1
import com.example.dms.core.contracts.ModelMetadataV1
import com.example.dms.core.contracts.MouthObservationV1
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.PerformanceObservationV1
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.contracts.ValidityV1
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionRecordingInstrumentedTest {
    @Test
    fun deviceStorageSupportsStopRestartAndExport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "recording-test-${System.nanoTime()}")
        val store = JsonlSessionStore(
            logDirectory = directory,
            environment = RecordingEnvironment(
                appVersion = "instrumented-test",
                device = DeviceMetadataV1("physical-test-device", "Android", null),
                model = ModelMetadataV1("test-model", null),
            ),
            utcNow = { Instant.parse("2026-10-12T03:00:00Z") },
        )
        try {
            val first = store.start("Driver_01", camera(), 1_000, 0, 0)
            store.record(snapshot(1_100))
            val firstCompleted = requireNotNull(store.stop())
            val second = store.start("Driver_01", camera(), 2_000, 0, 0)
            store.record(snapshot(2_100))
            val secondCompleted = requireNotNull(store.stop())
            val exported = ByteArrayOutputStream()
            store.export(secondCompleted, exported)

            assertNotEquals(first.sessionId, second.sessionId)
            assertEquals(2, directory.listFiles()?.size)
            assertTrue(firstCompleted.file.isFile)
            assertTrue(secondCompleted.file.readBytes().contentEquals(exported.toByteArray()))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun assertNotEquals(first: String, second: String) {
        assertTrue(first != second)
    }

    private fun camera() = CameraMetadataV1("front", 720, 1280)

    private fun snapshot(monotonicMs: Long) = RecordingObservationSnapshot(
        monotonicTimestampMs = monotonicMs,
        frameTimestampMs = monotonicMs - 50,
        validity = ValidityV1(true, true, true, true, true),
        eye = EyeObservationV1(0.29, 0.30, 0.295, EyeState.OPEN, 0.0, 0, null, 60.0),
        mouth = MouthObservationV1(0.12, MouthState.CLOSED, 0.0, 0),
        headAttention = HeadAttentionObservationV1(
            0.0,
            0.0,
            0.0,
            AttentionState.FORWARD,
            0.0,
            0.0,
        ),
        drowsinessScore = null,
        drowsinessState = DrowsinessState.INSUFFICIENT_DATA,
        riskState = RiskState.MONITORING_LIMITED,
        riskReasons = listOf("insufficient_eye_data"),
        alertLevel = 0,
        alertAudioEmitted = false,
        performance = PerformanceObservationV1(30.0, 20.0, 40.0, 30.0, 0),
    )
}
