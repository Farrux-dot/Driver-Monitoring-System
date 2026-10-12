package com.example.dms.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dms.camera.CameraPreviewController
import com.example.dms.camera.CameraPreviewState
import com.example.dms.core.alerts.AlertLevel
import com.example.dms.core.contracts.RiskState
import com.example.dms.recording.RecordingPhase
import java.util.Locale

@Composable
internal fun DmsMonitoringScreen(
    lifecycleOwner: LifecycleOwner,
    viewModel: DmsViewModel,
) {
    val context = LocalContext.current
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-ndjson"),
        onResult = { destination -> destination?.let(viewModel::exportSelected) },
    )

    DisposableEffect(
        uiState.monitoringEngaged,
        uiState.cameraControllerGeneration,
        previewView,
        lifecycleOwner,
    ) {
        if (!uiState.monitoringEngaged) return@DisposableEffect onDispose { }
        val cameraController = CameraPreviewController(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            onStateChanged = viewModel::onCameraStateChanged,
            onObservationAnalyzed = viewModel::onObservationAnalyzed,
        )
        cameraController.start()
        onDispose { cameraController.close() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(DmsColors.Background)
            .safeDrawingPadding(),
    ) {
        val wideLayout = maxWidth >= 760.dp || maxWidth > maxHeight
        if (wideLayout) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CameraPane(
                    state = uiState,
                    previewView = previewView,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                Dashboard(
                    state = uiState,
                    viewModel = viewModel,
                    onExport = {
                        exportLauncher.launch(
                            uiState.recording.selectedExportSession?.file?.name
                                ?: "dms-session.jsonl",
                        )
                    },
                    modifier = Modifier
                        .widthIn(min = 360.dp, max = 480.dp)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CameraPane(
                    state = uiState,
                    previewView = previewView,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (uiState.displayMode == DmsDisplayMode.DRIVER) 0.52f else 0.42f),
                )
                Dashboard(
                    state = uiState,
                    viewModel = viewModel,
                    onExport = {
                        exportLauncher.launch(
                            uiState.recording.selectedExportSession?.file?.name
                                ?: "dms-session.jsonl",
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(if (uiState.displayMode == DmsDisplayMode.DRIVER) 0.48f else 0.58f),
                )
            }
        }
    }
}

@Composable
private fun CameraPane(
    state: DmsUiState,
    previewView: PreviewView,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF02070B),
        border = BorderStroke(1.dp, DmsColors.Border),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.monitoringEngaged) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                if (state.displayMode == DmsDisplayMode.DEVELOPER) {
                    LandmarkOverlay(state.camera, Modifier.fillMaxSize())
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        if (state.monitoringStatus == MonitoringStatus.ERROR) {
                            "CAMERA ERROR"
                        } else {
                            "CAMERA OFF"
                        },
                        color = DmsColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (state.monitoringStatus == MonitoringStatus.ERROR) {
                            state.monitoringMessage
                                ?: state.camera.errorMessage
                                ?: "Camera monitoring error"
                        } else {
                            "Start monitoring to activate the front camera"
                        },
                        color = if (state.monitoringStatus == MonitoringStatus.ERROR) {
                            DmsColors.Critical
                        } else {
                            DmsColors.TextSecondary
                        },
                    )
                }
            }

            MonitoringBadge(
                status = state.monitoringStatus,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            )
            RiskBadge(state, Modifier.align(Alignment.TopEnd).padding(12.dp))
            AlertCard(state, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp))
        }
    }
}

@Composable
private fun Dashboard(
    state: DmsUiState,
    viewModel: DmsViewModel,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("DRIVER MONITORING", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                Text("Android UI V1 · on-device prototype", color = DmsColors.TextSecondary)
            }
            StatusDot(state.monitoringActive)
        }
        ModeSelector(state.displayMode, viewModel::setDisplayMode)
        if (state.displayMode == DmsDisplayMode.DRIVER) {
            DriverSummary(state)
        } else {
            DeveloperDiagnostics(state)
        }
        MonitoringControls(state, viewModel::startMonitoring, viewModel::stopMonitoring)
        RecordingPanel(state, viewModel, onExport)
        Text(
            "Educational prototype — not an automotive-certified safety system.",
            color = DmsColors.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun ModeSelector(selected: DmsDisplayMode, onSelect: (DmsDisplayMode) -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = DmsColors.PanelSoft) {
        Row(Modifier.fillMaxWidth().padding(4.dp)) {
            DmsDisplayMode.entries.forEach { mode ->
                val active = selected == mode
                Button(
                    onClick = { onSelect(mode) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) DmsColors.PrimaryDark else Color.Transparent,
                        contentColor = DmsColors.TextPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(if (mode == DmsDisplayMode.DRIVER) "Driver Mode" else "Developer Mode")
                }
            }
        }
    }
}

@Composable
private fun DriverSummary(state: DmsUiState) {
    val camera = state.camera
    val temporal = camera.temporalObservation
    Section("DRIVER STATUS") {
        Text(
            if (state.monitoringActive) {
                riskLabel(camera.riskAssessment?.riskState)
            } else {
                monitoringLabel(state.monitoringStatus)
            },
            color = riskColor(camera.riskAssessment?.riskState),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
        )
        Text(
            if (state.monitoringActive) {
                camera.alertDisplay?.takeIf { it.visible }?.message ?: "No active warning"
            } else {
                when (state.monitoringStatus) {
                    MonitoringStatus.STOPPED -> "Monitoring is stopped"
                    MonitoringStatus.STARTING -> "Camera is starting"
                    MonitoringStatus.ERROR -> state.monitoringMessage
                        ?: state.camera.errorMessage
                        ?: "Camera error"
                    MonitoringStatus.ACTIVE -> "No active warning"
                }
            },
            color = DmsColors.TextSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("FACE", if (camera.faceDetected) "Detected" else "Not detected", Modifier.weight(1f))
            Metric("EYES", temporal?.eye?.eyeState?.name ?: "UNKNOWN", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("ATTENTION", camera.distractionObservation?.attentionState?.name?.replace('_', ' ') ?: "UNKNOWN", Modifier.weight(1f))
            Metric("ALERT", "L${camera.alertDecision?.level?.value ?: 0}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("PERCLOS", formatNumber(temporal?.perclos?.perclos, 2), Modifier.weight(1f))
            Metric("YAWNS", "${temporal?.yawn?.yawnCount ?: 0}", Modifier.weight(1f))
        }
    }
}

@Composable
private fun DeveloperDiagnostics(state: DmsUiState) {
    val camera = state.camera
    val metrics = camera.featureMetrics
    val temporal = camera.temporalObservation
    val pose = camera.headPose
    val distraction = camera.distractionObservation
    val drowsiness = camera.drowsinessObservation
    Section("DEVELOPER DIAGNOSTICS") {
        DiagnosticRow("EAR avg / closure", "${formatNumber(metrics?.eyes?.averageEar, 3)} / ${formatNumber(metrics?.eyes?.bilateralClosureEar, 3)}")
        DiagnosticRow("EAR left / right", "${formatNumber(metrics?.eyes?.leftEar, 3)} / ${formatNumber(metrics?.eyes?.rightEar, 3)}")
        DiagnosticRow("MOR", formatNumber(metrics?.mouth?.openingRatio, 3))
        DiagnosticRow("PERCLOS / coverage", "${formatNumber(temporal?.perclos?.perclos, 2)} / ${formatPercent(temporal?.perclos?.coverage)}")
        DiagnosticRow("Eye / closure", "${temporal?.eye?.eyeState?.name ?: "UNKNOWN"} · ${formatNumber(temporal?.eye?.eyeClosureDurationSeconds, 2)} s")
        DiagnosticRow("Blinks / yawns", "${temporal?.eye?.blinkCount ?: 0} / ${temporal?.yawn?.yawnCount ?: 0}")
        DiagnosticRow("Yaw / pitch / roll", "${signed(pose?.yawDegrees)} / ${signed(pose?.pitchDegrees)} / ${signed(pose?.rollDegrees)}")
        DiagnosticRow("Attention / away", "${distraction?.attentionState?.name ?: "UNKNOWN"} · ${formatNumber(distraction?.lookingAwayDurationSeconds, 2)} s")
        DiagnosticRow("Face / absence", "${if (camera.faceDetected) "PRESENT" else "ABSENT"} · ${formatNumber(distraction?.faceAbsentDurationSeconds, 2)} s")
        DiagnosticRow("Drowsiness score", formatNumber(drowsiness?.score, 1))
        DiagnosticRow("Risk reasons", camera.riskAssessment?.reasons?.joinToString { humanReadableReason(it) }?.ifBlank { "None" } ?: "None")
        DiagnosticRow("Alert", "L${camera.alertDecision?.level?.value ?: 0}${if (camera.alertDisplay?.isHeld == true) " · visual history" else ""}")
        DiagnosticRow("Capture / analyzed", "${formatNumber(camera.captureFps, 1)} / ${formatNumber(camera.analyzedFps, 1)} FPS")
        DiagnosticRow("Inference / processing", "${formatNumber(camera.landmarkInferenceLatencyMs, 1)} / ${formatNumber(camera.analysisLatencyMs, 1)} ms")
        DiagnosticRow("Capture-to-decision", "${formatNumber(camera.decisionLatencyMs, 1)} ms")
        DiagnosticRow("Skipped estimate", "${camera.estimatedSkippedFrames}")
        DiagnosticRow(
            "Memory PSS / native",
            "${formatNumber(camera.devicePerformance.totalPssMb, 1)} / ${formatNumber(camera.devicePerformance.nativeHeapMb, 1)} MB",
        )
        DiagnosticRow("Process CPU", "${formatNumber(camera.devicePerformance.processCpuPercent, 1)}%")
        DiagnosticRow(
            "Battery",
            "${camera.devicePerformance.batteryPercent?.let { "$it%" } ?: "—"} · " +
                if (camera.devicePerformance.charging == true) "charging" else "not charging",
        )
        DiagnosticRow(
            "Battery current / thermal",
            "${formatNumber(camera.devicePerformance.batteryCurrentMa, 2)} mA · ${camera.devicePerformance.thermalStatus}",
        )
        DiagnosticRow("Frame", "${camera.frameWidth}×${camera.frameHeight} · ${camera.rotationDegrees}° · #${camera.framesAnalyzed}")
        DiagnosticRow(
            "Recording",
            "${state.recording.phase.name} · ${state.recording.savedSessions.size} saved",
        )
        DiagnosticRow(
            "Active session",
            state.recording.activeSession?.sessionId ?: "None",
        )
        listOfNotNull(camera.landmarkError, camera.featureError, camera.headPoseError, camera.alertOutputError, camera.errorMessage)
            .firstOrNull()?.let { Text("Diagnostic: $it", color = DmsColors.Critical) }
    }
}

@Composable
private fun MonitoringControls(state: DmsUiState, onStart: () -> Unit, onStop: () -> Unit) {
    val engaged = state.monitoringEngaged
    Section("MONITORING") {
        Text(
            when {
                state.stopMonitoringPending -> "Finalizing the active recording before monitoring stops."
                state.monitoringStatus == MonitoringStatus.ACTIVE ->
                    "Camera analysis and safety alerts are active."
                state.monitoringStatus == MonitoringStatus.STARTING -> "Camera monitoring is starting."
                state.monitoringStatus == MonitoringStatus.ERROR ->
                    state.monitoringMessage
                        ?: state.camera.errorMessage
                        ?: "Camera monitoring could not start."
                else -> "Camera analysis and safety alerts are stopped."
            },
            color = DmsColors.TextSecondary,
        )
        Button(
            onClick = if (engaged) onStop else onStart,
            enabled = !state.stopMonitoringPending,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (engaged) DmsColors.Critical else DmsColors.Primary,
                contentColor = if (engaged) Color.White else Color(0xFF002116),
            ),
        ) {
            Text(
                when {
                    state.stopMonitoringPending -> "Finalizing Recording…"
                    engaged -> "Stop Monitoring"
                    else -> "Start Monitoring"
                },
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun RecordingPanel(state: DmsUiState, viewModel: DmsViewModel, onExport: () -> Unit) {
    val recording = state.recording
    val isRecording = recording.phase == RecordingPhase.RECORDING
    val operationActive = recording.phase != RecordingPhase.IDLE
    Section("RESEARCH SESSION") {
        if (isRecording) {
            Text("● RECORDING  ${formatDuration(state.recordingElapsedMs)}", color = DmsColors.Critical, fontWeight = FontWeight.Black)
            Text("Subject ${recording.activeSession?.subjectId.orEmpty()}", color = DmsColors.TextSecondary)
            Text("Session ${recording.activeSession?.sessionId.orEmpty()}", color = DmsColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            OutlinedTextField(
                value = state.subjectId,
                onValueChange = viewModel::setSubjectId,
                label = { Text("Subject ID") },
                enabled = !operationActive,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DmsColors.Primary,
                    focusedLabelColor = DmsColors.Primary,
                ),
            )
        }
        Button(
            onClick = if (isRecording) viewModel::stopRecording else viewModel::startRecording,
            enabled = if (isRecording) true else state.monitoringActive && !operationActive && state.subjectId.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = if (isRecording) DmsColors.Critical else DmsColors.PrimaryDark),
        ) { Text(if (isRecording) "Stop Recording" else "Start Recording", fontWeight = FontWeight.Bold) }
        if (!state.monitoringActive && !isRecording) {
            Text(
                if (state.monitoringStatus == MonitoringStatus.STARTING) {
                    "Wait for monitoring to become active before recording."
                } else {
                    "Start monitoring before recording observations."
                },
                color = DmsColors.Warning,
            )
        }
        recording.statusMessage?.let { Text(it, color = DmsColors.Primary, style = MaterialTheme.typography.bodySmall) }
        recording.errorMessage?.let { Text(it, color = DmsColors.Critical, style = MaterialTheme.typography.bodySmall) }
        val selected = recording.selectedExportSession
        if (selected != null) {
            Text("Saved sessions: ${recording.savedSessions.size}", color = DmsColors.TextSecondary)
            Text(selected.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::selectNewerExportSession, enabled = recording.selectedExportIndex > 0, modifier = Modifier.weight(1f)) { Text("Newer") }
                OutlinedButton(onClick = viewModel::selectOlderExportSession, enabled = recording.selectedExportIndex < recording.savedSessions.lastIndex, modifier = Modifier.weight(1f)) { Text("Older") }
                Button(onClick = onExport, modifier = Modifier.weight(1f)) { Text("Export") }
            }
        } else {
            Text("No saved session is available for export yet.", color = DmsColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Text("Numerical observations only · no raw video or audio", color = DmsColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = DmsColors.Panel,
        border = BorderStroke(1.dp, DmsColors.Border),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(title, color = DmsColors.Primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.heightIn(min = 66.dp), shape = RoundedCornerShape(10.dp), color = DmsColors.PanelSoft) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = DmsColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(value, color = DmsColors.TextPrimary, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = DmsColors.TextSecondary, modifier = Modifier.weight(0.46f))
        Text(value, color = DmsColors.TextPrimary, textAlign = TextAlign.End, modifier = Modifier.weight(0.54f))
    }
}

@Composable
private fun MonitoringBadge(status: MonitoringStatus, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.72f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(status == MonitoringStatus.ACTIVE)
            Spacer(Modifier.width(7.dp))
            Text(
                "MONITORING ${monitoringLabel(status)}",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun RiskBadge(state: DmsUiState, modifier: Modifier = Modifier) {
    val risk = state.camera.riskAssessment?.riskState.takeIf { state.monitoringActive }
    val label = if (state.monitoringActive) riskLabel(risk) else monitoringLabel(state.monitoringStatus)
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = riskColor(risk).copy(alpha = 0.90f)) {
        Text(label, color = Color(0xFF04100C), fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

@Composable
private fun AlertCard(state: DmsUiState, modifier: Modifier = Modifier) {
    val display = state.camera.alertDisplay?.takeIf { state.monitoringActive && it.visible }
    val visible = display != null
    val level = display?.level ?: AlertLevel.NONE
    val background = when {
        display?.isHeld == true -> Color(0xFF3C4A54)
        level == AlertLevel.PERSISTENT -> DmsColors.Critical
        level == AlertLevel.AUDIO -> DmsColors.Alert
        level == AlertLevel.VISUAL -> DmsColors.Warning
        else -> Color.Black.copy(alpha = 0.68f)
    }
    Surface(modifier = modifier.heightIn(min = 76.dp), color = background.copy(alpha = 0.94f), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    !state.monitoringActive -> "MONITORING ${monitoringLabel(state.monitoringStatus)}"
                    !visible -> "NO ACTIVE WARNING"
                    display.isHeld -> "RECENT EVENT · CLEARED"
                    else -> "ALERT L${level.value}"
                },
                color = Color.White,
                fontWeight = FontWeight.Black,
            )
            Text(
                when {
                    state.monitoringStatus == MonitoringStatus.STOPPED ->
                        "Camera and safety alerts are inactive"
                    state.monitoringStatus == MonitoringStatus.STARTING ->
                        "Waiting for the front camera"
                    state.monitoringStatus == MonitoringStatus.ERROR ->
                        state.monitoringMessage
                            ?: state.camera.errorMessage
                            ?: "Camera monitoring error"
                    visible -> display.message
                    else -> "Driver state is currently clear"
                },
                color = Color.White.copy(alpha = 0.90f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun LandmarkOverlay(state: CameraPreviewState, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val radius = 1.5.dp.toPx()
        state.previewLandmarks.forEach { point ->
            if (point.x.isFinite() && point.y.isFinite()) {
                drawCircle(DmsColors.Primary, radius, Offset(point.x, point.y))
            }
        }
    }
}

@Composable
private fun StatusDot(active: Boolean) {
    Box(Modifier.size(10.dp).background(if (active) DmsColors.Normal else DmsColors.Limited, CircleShape))
}

internal fun riskLabel(risk: RiskState?): String = when (risk) {
    RiskState.NORMAL -> "NORMAL"
    RiskState.MONITORING_LIMITED -> "LIMITED"
    RiskState.DISTRACTED -> "DISTRACTED"
    RiskState.DROWSY -> "DROWSY"
    RiskState.HIGH_RISK -> "HIGH RISK"
    RiskState.FACE_NOT_DETECTED -> "NO FACE"
    null -> "STARTING"
}

internal fun monitoringLabel(status: MonitoringStatus): String = when (status) {
    MonitoringStatus.STOPPED -> "STOPPED"
    MonitoringStatus.STARTING -> "STARTING"
    MonitoringStatus.ACTIVE -> "ACTIVE"
    MonitoringStatus.ERROR -> "ERROR"
}

internal fun humanReadableReason(reason: String): String = when (reason) {
    "high_drowsiness" -> "high drowsiness"
    "current_prolonged_eye_closure" -> "prolonged eye closure"
    "confirming_eye_reopening" -> "confirming eye reopening"
    "historical_perclos_evidence" -> "recent eye-closure pattern"
    "elevated_drowsiness" -> "elevated drowsiness"
    "continuous_looking_away" -> "prolonged looking away"
    "looking_away" -> "looking away"
    "sustained_face_absence" -> "face not detected"
    "sustained_yawn" -> "sustained yawn"
    "insufficient_eye_data" -> "insufficient eye data"
    else -> reason.replace('_', ' ')
}

@Composable
private fun riskColor(risk: RiskState?): Color = when (risk) {
    RiskState.NORMAL -> DmsColors.Normal
    RiskState.MONITORING_LIMITED, null -> DmsColors.Limited
    RiskState.DISTRACTED, RiskState.DROWSY -> DmsColors.Warning
    RiskState.HIGH_RISK -> DmsColors.Critical
    RiskState.FACE_NOT_DETECTED -> DmsColors.Alert
}

private fun formatNumber(value: Double?, decimals: Int): String =
    value?.takeIf(Double::isFinite)?.let { String.format(Locale.US, "%.$decimals" + "f", it) } ?: "—"

private fun formatPercent(value: Double?): String =
    value?.takeIf(Double::isFinite)?.let { String.format(Locale.US, "%.0f%%", it * 100.0) } ?: "—"

private fun signed(value: Double?): String =
    value?.takeIf(Double::isFinite)?.let { String.format(Locale.US, "%+.1f°", it) } ?: "—"

private fun formatDuration(milliseconds: Long): String = String.format(
    Locale.US,
    "%02d:%02d",
    milliseconds / 60_000,
    (milliseconds / 1_000) % 60,
)
