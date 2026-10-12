package com.example.dms

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.dms.ui.DmsMonitoringScreen
import com.example.dms.ui.DmsTheme
import com.example.dms.ui.DmsViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: DmsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DmsApp(lifecycleOwner = this, viewModel = viewModel)
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onHostStarted(hasCameraPermission())
    }

    override fun onStop() {
        viewModel.onHostStopped(changingConfigurations = isChangingConfigurations)
        super.onStop()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
}

@Composable
internal fun DmsApp(lifecycleOwner: LifecycleOwner, viewModel: DmsViewModel) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var automaticRequestAttempted by rememberSaveable { mutableStateOf(false) }
    var permissionPermanentlyDenied by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            cameraPermissionGranted = granted
            permissionPermanentlyDenied = !granted &&
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
            viewModel.onCameraPermissionChanged(granted)
        },
    )

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted != cameraPermissionGranted) {
                    cameraPermissionGranted = granted
                    if (granted) permissionPermanentlyDenied = false
                    viewModel.onCameraPermissionChanged(granted)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(cameraPermissionGranted, automaticRequestAttempted) {
        if (!cameraPermissionGranted && !automaticRequestAttempted) {
            automaticRequestAttempted = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DmsTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            if (cameraPermissionGranted) {
                DmsMonitoringScreen(lifecycleOwner = lifecycleOwner, viewModel = viewModel)
            } else {
                CameraPermissionRequired(
                    permanentlyDenied = permissionPermanentlyDenied,
                    onRequestPermission = {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun CameraPermissionRequired(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Camera access is required",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "MONITORING ERROR",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = "The front camera is processed on this device. Raw video is not " +
                    "recorded or uploaded by default.",
                modifier = Modifier.padding(vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = if (permanentlyDenied) onOpenSettings else onRequestPermission) {
                Text(if (permanentlyDenied) "Open app settings" else "Grant camera permission")
            }
        }
    }
}
