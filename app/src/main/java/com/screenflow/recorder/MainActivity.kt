package com.screenflow.recorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.service.ScreenRecordService
import com.screenflow.recorder.ui.RecorderViewModel
import com.screenflow.recorder.ui.screens.RecordScreen
import com.screenflow.recorder.ui.screens.RecordingsScreen
import com.screenflow.recorder.ui.screens.SettingsScreen
import com.screenflow.recorder.ui.theme.ScreenFlowTheme

class MainActivity : ComponentActivity() {

    private val viewModel: RecorderViewModel by viewModels()

    private var hasAudioPermission by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasOverlayPermission by mutableStateOf(false)
    private var pendingStartAfterPermission = false

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = ScreenRecordService.createStartIntent(
                context = this,
                resultCode = result.resultCode,
                data = result.data!!
            )
            ContextCompat.startForegroundService(this, serviceIntent)
        }
    }

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissions()
        if (pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            launchMediaProjectionConsent()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissions()

        // Nur beim echten Start: Nach dem Drehen liegt derselbe Intent noch vor
        if (savedInstanceState == null && intent?.getBooleanExtra(EXTRA_AUTO_START_RECORDING, false) == true) {
            initiateRecordingFlow()
        }

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
            val recordings by viewModel.recordings.collectAsStateWithLifecycle()
            val freeStorageBytes by viewModel.freeStorageBytes.collectAsStateWithLifecycle()

            var selectedTab by rememberTabState()
            val isRecordingActive = recordingState.phase != RecordingPhase.IDLE

            ScreenFlowTheme(themeMode = settings.themeMode) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = when (selectedTab) {
                                        0 -> "ScreenFlow Recorder"
                                        1 -> "Aufnahmen"
                                        else -> "Einstellungen"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Rounded.FiberManualRecord, contentDescription = null) },
                                label = { Text("Aufnehmen") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = {
                                    selectedTab = 1
                                    viewModel.refreshRecordings()
                                },
                                icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                                label = { Text("Aufnahmen") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                label = { Text("Einstellungen") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedTab) {
                            0 -> RecordScreen(
                                settings = settings,
                                recordingState = recordingState,
                                freeStorageBytes = freeStorageBytes,
                                hasAudioPermission = hasAudioPermission,
                                hasNotificationPermission = hasNotificationPermission,
                                hasOverlayPermission = hasOverlayPermission,
                                onStartClick = { initiateRecordingFlow() },
                                onPauseResumeClick = {
                                    startService(
                                        ScreenRecordService.createActionIntent(
                                            this@MainActivity,
                                            ScreenRecordService.ACTION_TOGGLE_PAUSE
                                        )
                                    )
                                },
                                onStopClick = {
                                    startService(
                                        ScreenRecordService.createActionIntent(
                                            this@MainActivity,
                                            ScreenRecordService.ACTION_STOP
                                        )
                                    )
                                },
                                onRequestAudioPermission = {
                                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                },
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        runtimePermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                    }
                                },
                                onRequestOverlayPermission = { requestOverlayPermission() },
                                onQuickAudioChange = { source ->
                                    viewModel.updateSettings { it.copy(audioSource = source) }
                                },
                                onDismissError = { viewModel.dismissError() }
                            )

                            1 -> RecordingsScreen(
                                recordings = recordings,
                                onRefresh = { viewModel.refreshRecordings() },
                                onDelete = { viewModel.deleteRecording(it.uri) },
                                onRename = { video, newName -> viewModel.renameRecording(video.uri, newName) }
                            )

                            2 -> SettingsScreen(
                                settings = settings,
                                isRecordingActive = isRecordingActive,
                                onUpdateSettings = { viewModel.updateSettings(it) },
                                onResetDefaults = { viewModel.resetSettings() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        viewModel.refreshFreeStorage()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_START_RECORDING, false)) {
            initiateRecordingFlow()
        }
    }

    private fun initiateRecordingFlow() {
        // Laeuft oder speichert noch eine Aufnahme, erst deren Ende abwarten
        if (viewModel.recordingState.value.phase != RecordingPhase.IDLE) return
        refreshPermissions()
        val settings = viewModel.settings.value
        val neededPermissions = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            neededPermissions += Manifest.permission.POST_NOTIFICATIONS
        }
        if (settings.requiresRecordAudioPermission && !hasAudioPermission) {
            neededPermissions += Manifest.permission.RECORD_AUDIO
        }

        if (neededPermissions.isNotEmpty()) {
            pendingStartAfterPermission = true
            runtimePermissionLauncher.launch(neededPermissions.toTypedArray())
        } else {
            launchMediaProjectionConsent()
        }
    }

    private fun launchMediaProjectionConsent() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun refreshPermissions() {
        hasAudioPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        hasOverlayPermission = Settings.canDrawOverlays(this)
    }

    companion object {
        const val EXTRA_AUTO_START_RECORDING = "extra_auto_start_recording"
    }
}

@androidx.compose.runtime.Composable
private fun rememberTabState() = androidx.compose.runtime.remember { mutableIntStateOf(0) }
