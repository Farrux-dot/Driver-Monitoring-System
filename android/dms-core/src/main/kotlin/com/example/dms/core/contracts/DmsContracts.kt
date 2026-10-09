package com.example.dms.core.contracts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

const val DMS_CONTRACT_VERSION = "1.0.0"
const val DMS_CONFIG_VERSION = "desktop_rules_1.0.0"

@Serializable
enum class RecordType {
    @SerialName("observation") OBSERVATION,
}

@Serializable
enum class SessionRecordType {
    @SerialName("session_start") SESSION_START,
}

@Serializable
enum class ObservationEventType {
    @SerialName("frame") FRAME,
    @SerialName("state_change") STATE_CHANGE,
    @SerialName("alert_event") ALERT_EVENT,
    @SerialName("diagnostic") DIAGNOSTIC,
}

@Serializable
enum class AlertEvent {
    @SerialName("none") NONE,
    @SerialName("visual") VISUAL,
    @SerialName("audio") AUDIO,
    @SerialName("persistent") PERSISTENT,
}

@Serializable
enum class DmsPlatform {
    @SerialName("desktop")
    DESKTOP,

    @SerialName("android")
    ANDROID,
}

@Serializable
enum class EyeState {
    @SerialName("open") OPEN,
    @SerialName("closed") CLOSED,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class MouthState {
    @SerialName("open") OPEN,
    @SerialName("closed") CLOSED,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class AttentionState {
    @SerialName("forward") FORWARD,
    @SerialName("brief_glance") BRIEF_GLANCE,
    @SerialName("looking_away") LOOKING_AWAY,
    @SerialName("brief_face_loss") BRIEF_FACE_LOSS,
    @SerialName("face_not_detected") FACE_NOT_DETECTED,
    @SerialName("pose_unavailable") POSE_UNAVAILABLE,
}

@Serializable
enum class DrowsinessState {
    @SerialName("insufficient_data") INSUFFICIENT_DATA,
    @SerialName("normal") NORMAL,
    @SerialName("elevated") ELEVATED,
    @SerialName("high") HIGH,
}

@Serializable
enum class RiskState {
    @SerialName("normal") NORMAL,
    @SerialName("monitoring_limited") MONITORING_LIMITED,
    @SerialName("distracted") DISTRACTED,
    @SerialName("drowsy") DROWSY,
    @SerialName("high_risk") HIGH_RISK,
    @SerialName("face_not_detected") FACE_NOT_DETECTED,
}

@Serializable
data class ValidityV1(
    @SerialName("face_detected") val faceDetected: Boolean,
    @SerialName("landmarks_valid") val landmarksValid: Boolean,
    @SerialName("eyes_valid") val eyesValid: Boolean,
    @SerialName("mouth_valid") val mouthValid: Boolean,
    @SerialName("head_pose_valid") val headPoseValid: Boolean,
)

@Serializable
data class EyeObservationV1(
    @SerialName("left_ear") val leftEar: Double?,
    @SerialName("right_ear") val rightEar: Double?,
    val ear: Double?,
    @SerialName("eye_state") val eyeState: EyeState,
    @SerialName("eye_closure_duration_s") val eyeClosureDurationSeconds: Double,
    @SerialName("blink_count") val blinkCount: Int,
    val perclos: Double?,
    @SerialName("perclos_window_s") val perclosWindowSeconds: Double,
)

@Serializable
data class MouthObservationV1(
    val mor: Double?,
    @SerialName("mouth_state") val mouthState: MouthState,
    @SerialName("yawn_duration_s") val yawnDurationSeconds: Double,
    @SerialName("yawn_count") val yawnCount: Int,
)

@Serializable
data class HeadAttentionObservationV1(
    @SerialName("head_yaw_deg") val headYawDegrees: Double?,
    @SerialName("head_pitch_deg") val headPitchDegrees: Double?,
    @SerialName("head_roll_deg") val headRollDegrees: Double?,
    @SerialName("attention_state") val attentionState: AttentionState,
    @SerialName("looking_away_duration_s") val lookingAwayDurationSeconds: Double,
    @SerialName("face_absent_duration_s") val faceAbsentDurationSeconds: Double,
)

@Serializable
data class RuleEngineOutputV1(
    @SerialName("drowsiness_score") val drowsinessScore: Double?,
    @SerialName("drowsiness_state") val drowsinessState: DrowsinessState,
    @SerialName("risk_state") val riskState: RiskState,
    @SerialName("risk_reasons") val riskReasons: List<String>,
    @SerialName("alert_level") val alertLevel: Int,
    @SerialName("alert_event") val alertEvent: AlertEvent,
)

@Serializable
data class PerformanceObservationV1(
    @SerialName("capture_fps") val captureFps: Double?,
    @SerialName("analyzed_fps") val analyzedFps: Double?,
    @SerialName("end_to_end_latency_ms") val endToEndLatencyMs: Double?,
    @SerialName("inference_latency_ms") val inferenceLatencyMs: Double?,
    @SerialName("dropped_or_skipped_frames") val droppedOrSkippedFrames: Long,
)

@Serializable
data class DeviceMetadataV1(
    @SerialName("device_model") val deviceModel: String,
    @SerialName("os_version") val osVersion: String,
    @SerialName("device_id_hash") val deviceIdHash: String?,
)

@Serializable
data class CameraMetadataV1(
    @SerialName("lens_facing") val lensFacing: String,
    @SerialName("resolution_width") val resolutionWidth: Int?,
    @SerialName("resolution_height") val resolutionHeight: Int?,
)

@Serializable
data class ModelMetadataV1(
    @SerialName("asset_id") val assetId: String?,
    @SerialName("sha256") val sha256: String?,
)

@Serializable
data class SessionStartV1(
    @SerialName("schema_version") val schemaVersion: String,
    @SerialName("record_type") val recordType: SessionRecordType,
    @SerialName("app_version") val appVersion: String,
    val platform: DmsPlatform,
    @SerialName("subject_id") val subjectId: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("config_version") val configVersion: String,
    @SerialName("timestamp_utc") val timestampUtc: String,
    @SerialName("elapsed_ms") val elapsedMs: Long,
    val device: DeviceMetadataV1,
    val camera: CameraMetadataV1,
    val model: ModelMetadataV1,
)

/** Canonical cross-platform observation. Rule output is explicitly not ground truth. */
@Serializable
data class ObservationEventV1(
    @SerialName("schema_version") val schemaVersion: String,
    @SerialName("record_type") val recordType: RecordType,
    @SerialName("app_version") val appVersion: String,
    val platform: DmsPlatform,
    @SerialName("subject_id") val subjectId: String,
    @SerialName("session_id") val sessionId: String,
    @SerialName("config_version") val configVersion: String,
    @SerialName("timestamp_utc") val timestampUtc: String,
    @SerialName("elapsed_ms") val elapsedMs: Long,
    @SerialName("frame_timestamp_ms") val frameTimestampMs: Long,
    @SerialName("event_type") val eventType: ObservationEventType,
    val validity: ValidityV1,
    val eye: EyeObservationV1,
    val mouth: MouthObservationV1,
    @SerialName("head_attention") val headAttention: HeadAttentionObservationV1,
    @SerialName("rule_engine_output") val ruleEngineOutput: RuleEngineOutputV1,
    val performance: PerformanceObservationV1,
)

@Serializable
data class TimeSeriesSampleV1(
    @SerialName("timestamp_s") val timestampSeconds: Double,
    val input: JsonObject,
    val expected: JsonObject,
)

@Serializable
data class TimeSeriesFixtureV1(
    @SerialName("contract_version") val contractVersion: String,
    @SerialName("fixture_id") val fixtureId: String,
    @SerialName("fixture_type") val fixtureType: String,
    val description: String,
    val samples: List<TimeSeriesSampleV1>,
)
