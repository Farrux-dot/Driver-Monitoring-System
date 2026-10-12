package com.example.dms

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.dms.camera.CameraPreviewController
import com.example.dms.camera.CameraPreviewState
import com.example.dms.camera.CameraPreviewStatus
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DmsCameraApp(lifecycleOwner = this)
        }
    }
}

@Composable
internal fun DmsCameraApp(lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { cameraPermissionGranted = it },
    )

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraPermissionGranted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!cameraPermissionGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            if (cameraPermissionGranted) {
                CameraPreviewScreen(lifecycleOwner = lifecycleOwner)
            } else {
                CameraPermissionRequired(
                    onRequestPermission = {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                )
            }
        }
    }
}

@Composable
private fun CameraPreviewScreen(lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var cameraState by remember { mutableStateOf(CameraPreviewState()) }
    val cameraController = remember(previewView, lifecycleOwner) {
        CameraPreviewController(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            onStateChanged = { cameraState = it },
        )
    }

    DisposableEffect(cameraController) {
        cameraController.start()
        onDispose { cameraController.close() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )
        LandmarkOverlay(
            state = cameraState,
            modifier = Modifier.fillMaxSize(),
        )
        CameraStatusOverlay(
            state = cameraState,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(12.dp),
        )
        AlertBanner(
            state = cameraState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun LandmarkOverlay(
    state: CameraPreviewState,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val dotRadius = 1.6.dp.toPx()
        state.previewLandmarks.forEach { point ->
            if (!point.x.isFinite() || !point.y.isFinite()) return@forEach
            drawCircle(
                color = Color(0xFF45FF9A),
                radius = dotRadius,
                center = androidx.compose.ui.geometry.Offset(point.x, point.y),
            )
        }
    }
}

@Composable
private fun CameraStatusOverlay(
    state: CameraPreviewState,
    modifier: Modifier = Modifier,
) {
    val status = foundationStatus()
    val statusText = when (state.status) {
        CameraPreviewStatus.STARTING -> "Starting front camera…"
        CameraPreviewStatus.ACTIVE -> "Front camera active"
        CameraPreviewStatus.ERROR -> state.errorMessage ?: "Camera unavailable"
    }

    Column(
        modifier = modifier
            .background(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = status.title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = statusText,
            color = if (state.status == CameraPreviewStatus.ERROR) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                Color.White
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = String.format(
                Locale.US,
                "Capture %.1f FPS | Analyzed %.1f FPS",
                state.captureFps,
                state.analyzedFps,
            ),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "Frame ${state.frameWidth}×${state.frameHeight} | " +
                "Rotation ${state.rotationDegrees}° | " +
                String.format(Locale.US, "Pipeline %.1f ms", state.analysisLatencyMs),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = if (state.faceDetected) {
                "Face: detected | Landmarks: ${state.landmarks.size}"
            } else {
                "Face: not detected | Landmarks: 0"
            },
            color = if (state.faceDetected) Color(0xFF45FF9A) else Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.landmarkInferenceLatencyMs?.let { latency ->
                String.format(Locale.US, "MediaPipe inference %.1f ms", latency)
            } ?: "MediaPipe inference unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.featureMetrics?.eyes?.let { eyes ->
                val temporal = state.temporalObservation?.eye
                String.format(
                    Locale.US,
                    "Eyes: %s | EAR %.3f (L %.3f / R %.3f) | Closed %.2fs | Blinks %d",
                    temporal?.eyeState?.name?.lowercase() ?: "unknown",
                    eyes.averageEar,
                    eyes.leftEar,
                    eyes.rightEar,
                    temporal?.eyeClosureDurationSeconds ?: 0.0,
                    temporal?.blinkCount ?: 0,
                )
            } ?: "Eyes: unknown | EAR unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.featureMetrics?.mouth?.let { mouth ->
                val temporal = state.temporalObservation?.yawn
                String.format(
                    Locale.US,
                    "Mouth: %s | MOR %.3f | Open %.2fs | Yawns %d",
                    temporal?.mouthState?.name?.lowercase() ?: "unknown",
                    mouth.openingRatio,
                    temporal?.mouthOpenDurationSeconds ?: 0.0,
                    temporal?.yawnCount ?: 0,
                )
            } ?: "Mouth: unknown | MOR unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.temporalObservation?.perclos?.let { observation ->
                observation.perclos?.let { value ->
                    String.format(
                        Locale.US,
                        "PERCLOS %.2f | Observed %.1fs | Coverage %.0f%%",
                        value,
                        observation.observedSeconds,
                        observation.coverage * 100.0,
                    )
                } ?: String.format(
                    Locale.US,
                    "PERCLOS collecting | Observed %.1f/%.1fs",
                    observation.observedSeconds,
                    observation.minimumRequiredObservedSeconds,
                )
            } ?: "PERCLOS unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.headPose?.let { pose ->
                String.format(
                    Locale.US,
                    "Head: yaw %+.1f° | pitch %+.1f° | roll %+.1f°",
                    pose.yawDegrees,
                    pose.pitchDegrees,
                    pose.rollDegrees,
                )
            } ?: "Head pose: unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.distractionObservation?.let { observation ->
                String.format(
                    Locale.US,
                    "Attention: %s | Away %.1fs | Face absent %.1fs",
                    observation.attentionState.name.lowercase(),
                    observation.lookingAwayDurationSeconds,
                    observation.faceAbsentDurationSeconds,
                )
            } ?: "Attention: unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.drowsinessObservation?.let { observation ->
                observation.score?.let { score ->
                    String.format(
                        Locale.US,
                        "Drowsiness: %s | Score %.1f | History %s | Recovery %s open %.1fs / history %.1fs",
                        observation.state.name.lowercase(),
                        score,
                        observation.historicalPerclosState.name.lowercase(),
                        observation.recoveryPhase.name.lowercase(),
                        observation.confirmedOpenSeconds,
                        observation.historicalRecoverySeconds,
                    )
                } ?: "Drowsiness: insufficient data"
            } ?: "Drowsiness: unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.riskAssessment?.let { assessment ->
                val reasons = assessment.reasons.ifEmpty { listOf("none") }.joinToString(", ")
                "Risk: ${assessment.riskState.name} | Reasons: $reasons"
            } ?: "Risk: unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = state.alertDecision?.let { decision ->
                "Alert: L${decision.level.value} | " +
                    if (decision.emitAudio) "device signal emitted" else "no new device signal"
            } ?: "Alert: unavailable",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        state.featureError?.let { message ->
            Text(
                text = "Feature error: $message",
                color = MaterialTheme.colorScheme.errorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.headPoseError?.let { message ->
            Text(
                text = "Head-pose error: $message",
                color = MaterialTheme.colorScheme.errorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.alertOutputError?.let { message ->
            Text(
                text = "Alert output: $message",
                color = MaterialTheme.colorScheme.errorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.landmarkError?.let { message ->
            Text(
                text = "Landmarker error: $message",
                color = MaterialTheme.colorScheme.errorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            text = status.detail,
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun AlertBanner(
    state: CameraPreviewState,
    modifier: Modifier = Modifier,
) {
    val display = state.alertDisplay ?: return
    if (!display.visible) return

    val background = if (display.isHeld) {
        Color(0xFF37474F)
    } else {
        when (display.level.value) {
            3 -> Color(0xFFD32F2F)
            2 -> Color(0xFFF57C00)
            else -> Color(0xFFF9A825)
        }
    }
    Column(
        modifier = modifier
            .background(background.copy(alpha = 0.94f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = if (display.isHeld) {
                "RECENT EVENT — CLEARED"
            } else {
                "ALERT L${display.level.value}"
            },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = display.message,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CameraPermissionRequired(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Camera permission required",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "The front camera is used only for this on-device preview. " +
                "This milestone does not upload or store video.",
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(
            onClick = onRequestPermission,
            modifier = Modifier.padding(top = 20.dp),
        ) {
            Text("Allow camera")
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CameraPermissionPreview() {
    MaterialTheme {
        CameraPermissionRequired(onRequestPermission = {})
    }
}
