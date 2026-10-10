package com.example.dms.core.monitoring

import com.example.dms.core.contracts.EyeState
import com.example.dms.core.contracts.MouthState
import com.example.dms.core.contracts.TimeSeriesFixtureV1
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TemporalMonitoringParityTest {
    private val json = Json { ignoreUnknownKeys = false }
    private val config = desktopParityConfig()

    @Test
    fun defaultConfigurationMatchesSharedDesktopBehaviorContract() {
        assertEquals(config, TemporalMonitoringConfig())
    }

    @Test
    fun eyeTimelineMatchesSharedDesktopFixture() {
        val tracker = EyeClosureTracker(config)
        val fixture = fixture("fixtures/eye_closure_timeline_v1.json")

        fixture.samples.forEach { sample ->
            val actual = tracker.update(
                sample.input.nullableDouble("average_ear"),
                sample.timestampSeconds,
            )
            val expected = sample.expected
            assertEquals(expected.string("eye_state"), actual.eyeState.serializedName())
            assertDouble(expected.double("eye_closure_duration_s"), actual.eyeClosureDurationSeconds)
            assertEquals(expected.int("blink_count"), actual.blinkCount)
            assertNullableDouble(expected.nullableDouble("last_blink_duration_s"), actual.lastBlinkDurationSeconds)
            assertEquals(expected.boolean("prolonged_eye_closure"), actual.prolongedEyeClosure)
        }
    }

    @Test
    fun yawnTimelineMatchesSharedDesktopFixture() {
        val tracker = YawnTracker(config)
        val fixture = fixture("fixtures/yawn_timeline_v1.json")

        fixture.samples.forEach { sample ->
            val actual = tracker.update(sample.input.nullableDouble("mor"), sample.timestampSeconds)
            val expected = sample.expected
            assertEquals(expected.string("mouth_state"), actual.mouthState.serializedName())
            assertDouble(expected.double("mouth_open_duration_s"), actual.mouthOpenDurationSeconds)
            assertEquals(expected.int("yawn_count"), actual.yawnCount)
            assertNullableDouble(expected.nullableDouble("last_yawn_duration_s"), actual.lastYawnDurationSeconds)
            assertEquals(expected.boolean("sustained_yawn_observed"), actual.sustainedYawnObserved)
        }
    }

    @Test
    fun perclosTimelineMatchesSharedDesktopFixture() {
        val monitor = PerclosMonitor(config)
        val fixture = fixture("fixtures/perclos_timeline_v1.json")

        fixture.samples.forEach { sample ->
            val eyeState = EyeState.valueOf(sample.input.string("eye_state").uppercase())
            val actual = monitor.update(eyeState, sample.timestampSeconds)
            val expected = sample.expected
            assertNullableDouble(expected.nullableDouble("perclos"), actual.perclos)
            assertDouble(expected.double("observed_s"), actual.observedSeconds)
            assertDouble(expected.double("closed_s"), actual.closedSeconds)
            assertDouble(expected.double("coverage"), actual.coverage)
        }
    }

    @Test
    fun missingObservationsInterruptDurationsAndAreNotInventedAsEvents() {
        val monitor = DriverTemporalMonitor(config)
        monitor.update(averageEar = 0.1, openingRatio = 0.5, timestampSeconds = 0.0)
        val missing = monitor.update(averageEar = null, openingRatio = null, timestampSeconds = 2.0)
        val recovered = monitor.update(averageEar = 0.3, openingRatio = 0.1, timestampSeconds = 5.0)

        assertEquals(EyeState.UNKNOWN, missing.eye.eyeState)
        assertEquals(MouthState.UNKNOWN, missing.yawn.mouthState)
        assertEquals(0, recovered.eye.blinkCount)
        assertEquals(0, recovered.yawn.yawnCount)
        assertDouble(2.0, recovered.perclos.observedSeconds)
        assertDouble(2.0, recovered.perclos.closedSeconds)
    }

    @Test
    fun allTrackersRejectNonMonotonicElapsedTime() {
        val eye = EyeClosureTracker(config)
        eye.update(0.3, 2.0)
        assertThrows(IllegalArgumentException::class.java) { eye.update(0.3, 1.0) }

        val yawn = YawnTracker(config)
        yawn.update(0.1, 2.0)
        assertThrows(IllegalArgumentException::class.java) { yawn.update(0.1, 1.0) }

        val perclos = PerclosMonitor(config)
        perclos.update(EyeState.OPEN, 2.0)
        assertThrows(IllegalArgumentException::class.java) { perclos.update(EyeState.OPEN, 1.0) }
    }

    private fun desktopParityConfig(): TemporalMonitoringConfig {
        val behavior = json.parseToJsonElement(resource("contracts/behavior-v1.json")).jsonObject
        val eye = behavior.getValue("eye").jsonObject
        val mouth = behavior.getValue("mouth").jsonObject
        val drowsiness = behavior.getValue("drowsiness").jsonObject
        return TemporalMonitoringConfig(
            closedEarThreshold = eye.double("closed_ear_threshold"),
            minimumBlinkDurationSeconds = eye.double("minimum_blink_duration_s"),
            prolongedEyeClosureSeconds = eye.double("prolonged_eye_closure_s"),
            openMorThreshold = mouth.double("open_mor_threshold"),
            minimumYawnDurationSeconds = mouth.double("minimum_yawn_duration_s"),
            perclosWindowSeconds = drowsiness.double("perclos_window_s"),
            minimumPerclosObservedSeconds = drowsiness.double("minimum_observed_s"),
        )
    }

    private fun fixture(path: String): TimeSeriesFixtureV1 =
        json.decodeFromString(resource(path))

    private fun resource(path: String): String = requireNotNull(javaClass.classLoader.getResource(path)) {
        "Missing shared resource: $path"
    }.readText()

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.double(key: String) = getValue(key).jsonPrimitive.double
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.boolean(key: String) = getValue(key).jsonPrimitive.boolean
    private fun JsonObject.nullableDouble(key: String): Double? =
        getValue(key).let { if (it === JsonNull) null else it.jsonPrimitive.double }

    private fun EyeState.serializedName() = name.lowercase()
    private fun MouthState.serializedName() = name.lowercase()

    private fun assertDouble(expected: Double, actual: Double) =
        assertEquals(expected, actual, 1e-12)

    private fun assertNullableDouble(expected: Double?, actual: Double?) {
        if (expected == null) assertNull(actual) else assertEquals(expected, actual ?: Double.NaN, 1e-12)
    }
}
