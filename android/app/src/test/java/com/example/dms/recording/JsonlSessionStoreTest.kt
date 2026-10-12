package com.example.dms.recording

import com.example.dms.core.contracts.AlertEvent
import com.example.dms.core.contracts.AttentionState
import com.example.dms.core.contracts.CameraMetadataV1
import com.example.dms.core.contracts.DeviceMetadataV1
import com.example.dms.core.contracts.DmsPlatform
import com.example.dms.core.contracts.DrowsinessState
import com.example.dms.core.contracts.EyeObservationV1
import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.HeadAttentionObservationV1
import com.example.dms.core.contracts.ModelMetadataV1
import com.example.dms.core.contracts.MouthObservationV1
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.ObservationEventType
import com.example.dms.core.contracts.ObservationEventV1
import com.example.dms.core.contracts.PerformanceObservationV1
import com.example.dms.core.contracts.RiskState
import com.example.dms.core.contracts.SessionStartV1
import com.example.dms.core.contracts.ValidityV1
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.time.Instant
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JsonlSessionStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = false }
    private val fixedUtc = Instant.parse("2026-10-12T03:00:00Z")

    @Test
    fun startRecordAndStopWriteCanonicalSessionWithRelativeCounters() {
        val store = store()
        val session = store.start(
            subjectId = "Driver One",
            camera = camera(),
            startedAtMonotonicMs = 1_000,
            initialBlinkCount = 5,
            initialYawnCount = 2,
        )

        assertTrue(store.record(snapshot(1_500, blinkCount = 7, yawnCount = 3)))
        val completed = requireNotNull(store.stop())
        val lines = completed.file.readLines()
        val header = json.decodeFromString<SessionStartV1>(lines[0])
        val observation = json.decodeFromString<ObservationEventV1>(lines[1])

        assertEquals("Driver_One", session.subjectId)
        assertEquals(DmsPlatform.ANDROID, header.platform)
        assertEquals(session.sessionId, header.sessionId)
        assertEquals(0L, header.elapsedMs)
        assertEquals(500L, observation.elapsedMs)
        assertEquals(400L, observation.frameTimestampMs)
        assertEquals(2, observation.eye.blinkCount)
        assertEquals(1, observation.mouth.yawnCount)
        assertEquals(1L, completed.observationCount)
        assertFalse(lines.joinToString().contains("\"landmarks\":"))
        assertFalse(lines.joinToString().contains("\"video\":"))
        assertFalse(store.record(snapshot(1_600)))
    }

    @Test
    fun duplicateStartIsRejectedAndConsecutiveSessionsUseUniqueIds() {
        val store = store()
        val first = store.start("Driver_01", camera(), 1_000, 0, 0)

        val duplicate = runCatching { store.start("Driver_01", camera(), 1_001, 0, 0) }
        assertTrue(duplicate.isFailure)
        store.stop()
        val second = store.start("Driver_01", camera(), 2_000, 0, 0)
        store.stop()

        assertNotEquals(first.sessionId, second.sessionId)
        assertTrue(first.file.isFile)
        assertTrue(second.file.isFile)
    }

    @Test
    fun stateChangesAndAlertEmissionsReceiveExplicitEventTypes() {
        val store = store()
        store.start("Driver_01", camera(), 1_000, 0, 0)

        store.record(snapshot(1_100))
        store.record(snapshot(1_200, eyeState = EyeState.CLOSED))
        store.record(snapshot(1_300, alertLevel = 3, audioEmitted = true))
        val completed = requireNotNull(store.stop())
        val events = completed.file.readLines().drop(1).map {
            json.decodeFromString<ObservationEventV1>(it)
        }

        assertEquals(ObservationEventType.FRAME, events[0].eventType)
        assertEquals(ObservationEventType.STATE_CHANGE, events[1].eventType)
        assertEquals(ObservationEventType.ALERT_EVENT, events[2].eventType)
        assertEquals(AlertEvent.PERSISTENT, events[2].ruleEngineOutput.alertEvent)
    }

    @Test
    fun completedSessionCanBeExportedWithoutChangingOriginal() {
        val store = store()
        store.start("Driver_01", camera(), 1_000, 0, 0)
        store.record(snapshot(1_100))
        val completed = requireNotNull(store.stop())
        val output = ByteArrayOutputStream()

        store.export(completed, output)

        assertTrue(completed.file.readBytes().contentEquals(output.toByteArray()))
        assertEquals(completed.sessionId, store.latestCompletedSession()?.sessionId)
    }

    @Test
    fun invalidStorageTargetFailsWithoutCreatingAnActiveRecording() {
        val invalidDirectory = temporaryFolder.newFile("not-a-directory")
        val store = JsonlSessionStore(
            logDirectory = invalidDirectory,
            environment = RecordingEnvironment(
                appVersion = "0.8.0-test",
                device = DeviceMetadataV1("test-phone", "Android test", null),
                model = ModelMetadataV1("test-model", null),
            ),
            utcNow = { fixedUtc },
        )

        val result = runCatching { store.start("Driver_01", camera(), 1_000, 0, 0) }

        assertTrue(result.exceptionOrNull() is RecordingStorageException)
        assertFalse(store.record(snapshot(1_100)))
        assertEquals(null, store.stop())
    }

    @Test
    fun subjectIdentifierIsNormalizedToTheSharedContractPattern() {
        assertEquals("Driver_One", safeIdentifier("-- Driver One --", "subject"))
        assertTrue(runCatching { safeIdentifier("---", "subject") }.isFailure)
    }

    @Test
    fun interruptedPartialJsonTailIsTruncatedWithoutLosingFlushedRecords() {
        val directory = temporaryFolder.newFolder("recovery-partial")
        val original = store(directory)
        original.start("Driver_01", camera(), 1_000, 0, 0)
        original.record(snapshot(1_100))
        val completed = requireNotNull(original.stop())
        completed.file.appendText("{\"incomplete\":")

        val recovered = store(directory)
        val lines = completed.file.readLines()

        assertEquals(1, recovered.recoveredInterruptedSessionCount)
        assertEquals(2, lines.size)
        json.decodeFromString<SessionStartV1>(lines[0])
        json.decodeFromString<ObservationEventV1>(lines[1])
    }

    @Test
    fun completeJsonTailMissingOnlyNewlineIsPreserved() {
        val directory = temporaryFolder.newFolder("recovery-newline")
        val original = store(directory)
        original.start("Driver_01", camera(), 1_000, 0, 0)
        original.record(snapshot(1_100))
        val completed = requireNotNull(original.stop())
        RandomAccessFile(completed.file, "rw").use { file ->
            file.setLength(file.length() - 1)
        }

        val recovered = store(directory)
        val lines = completed.file.readLines()

        assertEquals(1, recovered.recoveredInterruptedSessionCount)
        assertEquals(2, lines.size)
        json.decodeFromString<ObservationEventV1>(lines[1])
        assertEquals('\n'.code.toByte(), completed.file.readBytes().last())
    }

    private fun store(
        directory: java.io.File = temporaryFolder.newFolder("logs-${System.nanoTime()}"),
    ) = JsonlSessionStore(
        logDirectory = directory,
        environment = RecordingEnvironment(
            appVersion = "0.8.0-test",
            device = DeviceMetadataV1("test-phone", "Android test", null),
            model = ModelMetadataV1("face_landmarker/float16/1", "a".repeat(64)),
        ),
        utcNow = { fixedUtc },
    )

    private fun camera() = CameraMetadataV1("front", 720, 1280)

    private fun snapshot(
        monotonicMs: Long,
        blinkCount: Int = 0,
        yawnCount: Int = 0,
        eyeState: EyeState = EyeState.OPEN,
        alertLevel: Int = 0,
        audioEmitted: Boolean = false,
    ) = RecordingObservationSnapshot(
        monotonicTimestampMs = monotonicMs,
        frameTimestampMs = monotonicMs - 100,
        validity = ValidityV1(true, true, true, true, true),
        eye = EyeObservationV1(0.29, 0.30, 0.295, eyeState, 0.0, blinkCount, 0.1, 60.0),
        mouth = MouthObservationV1(0.12, MouthState.CLOSED, 0.0, yawnCount),
        headAttention = HeadAttentionObservationV1(
            0.0,
            0.0,
            0.0,
            AttentionState.FORWARD,
            0.0,
            0.0,
        ),
        drowsinessScore = 10.0,
        drowsinessState = DrowsinessState.NORMAL,
        riskState = if (alertLevel == 0) RiskState.NORMAL else RiskState.HIGH_RISK,
        riskReasons = if (alertLevel == 0) emptyList() else listOf("high_drowsiness"),
        alertLevel = alertLevel,
        alertAudioEmitted = audioEmitted,
        performance = PerformanceObservationV1(30.0, 20.0, 40.0, 30.0, 0),
    )
}
