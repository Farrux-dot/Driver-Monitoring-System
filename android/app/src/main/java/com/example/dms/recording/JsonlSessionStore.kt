package com.example.dms.recording

import com.example.dms.core.contracts.AlertEvent
import com.example.dms.core.contracts.CameraMetadataV1
import com.example.dms.core.contracts.DMS_CONFIG_VERSION
import com.example.dms.core.contracts.DMS_CONTRACT_VERSION
import com.example.dms.core.contracts.DeviceMetadataV1
import com.example.dms.core.contracts.DmsPlatform
import com.example.dms.core.contracts.EyeObservationV1
import com.example.dms.core.contracts.HeadAttentionObservationV1
import com.example.dms.core.contracts.ModelMetadataV1
import com.example.dms.core.contracts.MouthObservationV1
import com.example.dms.core.contracts.ObservationEventType
import com.example.dms.core.contracts.ObservationEventV1
import com.example.dms.core.contracts.PerformanceObservationV1
import com.example.dms.core.contracts.RecordType
import com.example.dms.core.contracts.RuleEngineOutputV1
import com.example.dms.core.contracts.SessionRecordType
import com.example.dms.core.contracts.SessionStartV1
import com.example.dms.core.contracts.ValidityV1
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class RecordingEnvironment(
    val appVersion: String,
    val device: DeviceMetadataV1,
    val model: ModelMetadataV1,
)

internal data class RecordingObservationSnapshot(
    val monotonicTimestampMs: Long,
    val frameTimestampMs: Long,
    val validity: ValidityV1,
    val eye: EyeObservationV1,
    val mouth: MouthObservationV1,
    val headAttention: HeadAttentionObservationV1,
    val drowsinessScore: Double?,
    val drowsinessState: com.example.dms.core.contracts.DrowsinessState,
    val riskState: com.example.dms.core.contracts.RiskState,
    val riskReasons: List<String>,
    val alertLevel: Int,
    val alertAudioEmitted: Boolean,
    val performance: PerformanceObservationV1,
)

internal data class CompletedRecordingSession(
    val subjectId: String,
    val sessionId: String,
    val startedAtUtc: Instant,
    val file: File,
    val observationCount: Long,
)

private data class ObservationFingerprint(
    val eyeState: Any,
    val blinkCount: Int,
    val mouthState: Any,
    val yawnCount: Int,
    val attentionState: Any,
    val drowsinessState: Any,
    val riskState: Any,
    val riskReasons: List<String>,
    val alertLevel: Int,
)

private data class ActiveRecording(
    val session: CompletedRecordingSession,
    val startedAtMonotonicMs: Long,
    val initialBlinkCount: Int,
    val initialYawnCount: Int,
    val writer: BufferedWriter,
    var observationCount: Long = 0,
    var lastFlushMonotonicMs: Long,
    var previousFingerprint: ObservationFingerprint? = null,
    var previousAlertLevel: Int = 0,
)

/** Owns schema-valid JSONL files. It has no camera, Compose, or Android dependency. */
internal class JsonlSessionStore(
    private val logDirectory: File,
    private val environment: RecordingEnvironment,
    private val utcNow: () -> Instant = Instant::now,
) {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = false
    }
    private var active: ActiveRecording? = null
    val recoveredInterruptedSessionCount: Int = recoverInterruptedSessionTails()

    @Synchronized
    fun start(
        subjectId: String,
        camera: CameraMetadataV1,
        startedAtMonotonicMs: Long,
        initialBlinkCount: Int,
        initialYawnCount: Int,
    ): CompletedRecordingSession {
        check(active == null) { "A recording session is already active." }
        require(startedAtMonotonicMs >= 0) { "startedAtMonotonicMs cannot be negative." }
        require(initialBlinkCount >= 0) { "initialBlinkCount cannot be negative." }
        require(initialYawnCount >= 0) { "initialYawnCount cannot be negative." }

        val cleanSubjectId = safeIdentifier(subjectId, "subject")
        if (!logDirectory.exists() && !logDirectory.mkdirs()) {
            throw RecordingStorageException("Could not create the session-log directory.")
        }
        if (!logDirectory.isDirectory) {
            throw RecordingStorageException("The configured session-log location is not a directory.")
        }

        val startedAt = utcNow()
        val sessionAndFile = availableSession(cleanSubjectId, startedAt)
        val session = CompletedRecordingSession(
            subjectId = cleanSubjectId,
            sessionId = sessionAndFile.first,
            startedAtUtc = startedAt,
            file = sessionAndFile.second,
            observationCount = 0,
        )
        val writer = try {
            session.file.outputStream().bufferedWriter(StandardCharsets.UTF_8)
        } catch (error: Exception) {
            throw RecordingStorageException("Could not create the session log.", error)
        }

        try {
            val header = SessionStartV1(
                schemaVersion = DMS_CONTRACT_VERSION,
                recordType = SessionRecordType.SESSION_START,
                appVersion = environment.appVersion,
                platform = DmsPlatform.ANDROID,
                subjectId = session.subjectId,
                sessionId = session.sessionId,
                configVersion = DMS_CONFIG_VERSION,
                timestampUtc = startedAt.toString(),
                elapsedMs = 0,
                device = environment.device,
                camera = camera,
                model = environment.model,
            )
            writer.append(json.encodeToString(header)).append('\n')
            writer.flush()
        } catch (error: Exception) {
            runCatching { writer.close() }
            runCatching { session.file.delete() }
            throw RecordingStorageException("Could not initialize the session log.", error)
        }

        active = ActiveRecording(
            session = session,
            startedAtMonotonicMs = startedAtMonotonicMs,
            initialBlinkCount = initialBlinkCount,
            initialYawnCount = initialYawnCount,
            writer = writer,
            lastFlushMonotonicMs = startedAtMonotonicMs,
        )
        return session
    }

    @Synchronized
    fun record(snapshot: RecordingObservationSnapshot): Boolean {
        val recording = active ?: return false
        val elapsedMs = (snapshot.monotonicTimestampMs - recording.startedAtMonotonicMs)
            .coerceAtLeast(0)
        val frameTimestampMs = (snapshot.frameTimestampMs - recording.startedAtMonotonicMs)
            .coerceAtLeast(0)
        val eye = snapshot.eye.copy(
            blinkCount = (snapshot.eye.blinkCount - recording.initialBlinkCount).coerceAtLeast(0),
        )
        val mouth = snapshot.mouth.copy(
            yawnCount = (snapshot.mouth.yawnCount - recording.initialYawnCount).coerceAtLeast(0),
        )
        val fingerprint = ObservationFingerprint(
            eyeState = eye.eyeState,
            blinkCount = eye.blinkCount,
            mouthState = mouth.mouthState,
            yawnCount = mouth.yawnCount,
            attentionState = snapshot.headAttention.attentionState,
            drowsinessState = snapshot.drowsinessState,
            riskState = snapshot.riskState,
            riskReasons = snapshot.riskReasons,
            alertLevel = snapshot.alertLevel,
        )
        val alertEvent = classifyAlertEvent(
            currentLevel = snapshot.alertLevel,
            previousLevel = recording.previousAlertLevel,
            audioEmitted = snapshot.alertAudioEmitted,
        )
        val eventType = when {
            alertEvent != AlertEvent.NONE -> ObservationEventType.ALERT_EVENT
            recording.previousFingerprint != null && recording.previousFingerprint != fingerprint ->
                ObservationEventType.STATE_CHANGE
            else -> ObservationEventType.FRAME
        }
        val event = ObservationEventV1(
            schemaVersion = DMS_CONTRACT_VERSION,
            recordType = RecordType.OBSERVATION,
            appVersion = environment.appVersion,
            platform = DmsPlatform.ANDROID,
            subjectId = recording.session.subjectId,
            sessionId = recording.session.sessionId,
            configVersion = DMS_CONFIG_VERSION,
            timestampUtc = utcNow().toString(),
            elapsedMs = elapsedMs,
            frameTimestampMs = frameTimestampMs,
            eventType = eventType,
            validity = snapshot.validity,
            eye = eye,
            mouth = mouth,
            headAttention = snapshot.headAttention,
            ruleEngineOutput = RuleEngineOutputV1(
                drowsinessScore = snapshot.drowsinessScore,
                drowsinessState = snapshot.drowsinessState,
                riskState = snapshot.riskState,
                riskReasons = snapshot.riskReasons.distinct(),
                alertLevel = snapshot.alertLevel,
                alertEvent = alertEvent,
            ),
            performance = snapshot.performance,
        )

        try {
            recording.writer.append(json.encodeToString(event)).append('\n')
            recording.observationCount += 1
            recording.previousFingerprint = fingerprint
            recording.previousAlertLevel = snapshot.alertLevel
            if (
                snapshot.monotonicTimestampMs - recording.lastFlushMonotonicMs >=
                FLUSH_INTERVAL_MILLIS
            ) {
                recording.writer.flush()
                recording.lastFlushMonotonicMs = snapshot.monotonicTimestampMs
            }
        } catch (error: Exception) {
            abort()
            throw RecordingStorageException("Could not write the session observation.", error)
        }
        return true
    }

    @Synchronized
    fun stop(): CompletedRecordingSession? {
        val recording = active ?: return null
        active = null
        try {
            recording.writer.flush()
            recording.writer.close()
        } catch (error: Exception) {
            runCatching { recording.writer.close() }
            throw RecordingStorageException("Could not finalize the session log.", error)
        }
        return recording.session.copy(observationCount = recording.observationCount)
    }

    @Synchronized
    fun abort() {
        val recording = active ?: return
        active = null
        runCatching { recording.writer.flush() }
        runCatching { recording.writer.close() }
    }

    fun export(session: CompletedRecordingSession, destination: OutputStream) {
        if (!session.file.isFile) {
            throw RecordingStorageException("The selected session log no longer exists.")
        }
        try {
            session.file.inputStream().use { input -> destination.use { input.copyTo(it) } }
        } catch (error: Exception) {
            throw RecordingStorageException("Could not export the session log.", error)
        }
    }

    fun latestCompletedSession(): CompletedRecordingSession? {
        return completedSessions().firstOrNull()
    }

    fun completedSessions(): List<CompletedRecordingSession> {
        if (!logDirectory.isDirectory) return emptyList()
        return logDirectory.listFiles { file -> file.isFile && file.extension == "jsonl" }
            .orEmpty()
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .mapNotNull(::readSessionHeader)
    }

    /**
     * Makes an abruptly interrupted JSONL file readable again.
     *
     * Cleanly finalized files already end in a newline. If process death left
     * a complete final JSON object without its newline, the newline is added.
     * If the final object is partial, only that incomplete tail is truncated;
     * all previously flushed records remain untouched.
     */
    private fun recoverInterruptedSessionTails(): Int {
        if (!logDirectory.isDirectory) return 0
        return logDirectory.listFiles { file -> file.isFile && file.extension == "jsonl" }
            .orEmpty()
            .count(::recoverInterruptedTail)
    }

    private fun recoverInterruptedTail(file: File): Boolean = runCatching {
        RandomAccessFile(file, "rw").use { randomFile ->
            val length = randomFile.length()
            if (length == 0L) return@use false
            randomFile.seek(length - 1)
            if (randomFile.readByte().toInt() == NEWLINE_BYTE) return@use false

            var cursor = length - 1
            while (cursor >= 0) {
                randomFile.seek(cursor)
                if (randomFile.readByte().toInt() == NEWLINE_BYTE) break
                cursor -= 1
            }
            val tailStart = cursor + 1
            val tailLength = length - tailStart
            if (tailLength <= 0 || tailLength > MAX_RECOVERABLE_LINE_BYTES) {
                randomFile.setLength(tailStart)
                return@use true
            }

            val tail = ByteArray(tailLength.toInt())
            randomFile.seek(tailStart)
            randomFile.readFully(tail)
            val completeJson = runCatching {
                json.parseToJsonElement(String(tail, StandardCharsets.UTF_8))
            }.isSuccess
            if (completeJson) {
                randomFile.seek(length)
                randomFile.write(NEWLINE_BYTE)
            } else {
                randomFile.setLength(tailStart)
            }
            true
        }
    }.getOrDefault(false)

    private fun readSessionHeader(file: File): CompletedRecordingSession? = runCatching {
        val firstLine = file.bufferedReader(StandardCharsets.UTF_8).use { it.readLine() }
            ?: return@runCatching null
        val header = json.decodeFromString<SessionStartV1>(firstLine)
        CompletedRecordingSession(
            subjectId = header.subjectId,
            sessionId = header.sessionId,
            startedAtUtc = Instant.parse(header.timestampUtc),
            file = file,
            observationCount = -1,
        )
    }.getOrNull()

    private fun availableSession(subjectId: String, startedAt: Instant): Pair<String, File> {
        val base = "${subjectId}_${SESSION_TIME_FORMAT.format(startedAt)}"
        var sessionId = base
        var file = File(logDirectory, "$sessionId.jsonl")
        var suffix = 2
        while (file.exists()) {
            sessionId = "${base}_$suffix"
            file = File(logDirectory, "$sessionId.jsonl")
            suffix += 1
        }
        return sessionId to file
    }

    private fun classifyAlertEvent(
        currentLevel: Int,
        previousLevel: Int,
        audioEmitted: Boolean,
    ): AlertEvent = when {
        audioEmitted && currentLevel >= 3 -> AlertEvent.PERSISTENT
        audioEmitted -> AlertEvent.AUDIO
        currentLevel > 0 && currentLevel != previousLevel -> AlertEvent.VISUAL
        else -> AlertEvent.NONE
    }

    private companion object {
        const val FLUSH_INTERVAL_MILLIS = 1_000L
        const val NEWLINE_BYTE = 10
        const val MAX_RECOVERABLE_LINE_BYTES = 1_048_576L
        val SESSION_TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                .withZone(ZoneOffset.UTC)
    }
}

internal class RecordingStorageException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

internal fun safeIdentifier(value: String, fieldName: String): String {
    val normalized = value.trim()
        .replace(Regex("[^A-Za-z0-9_-]+"), "_")
        .trim('_', '-')
        .take(MAX_IDENTIFIER_LENGTH)
    require(normalized.isNotEmpty()) {
        "${fieldName}_id must contain letters, numbers, '_' or '-'."
    }
    return normalized
}

private const val MAX_IDENTIFIER_LENGTH = 96
