package com.screenflow.recorder.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.screenflow.recorder.data.model.AudioSourceOption
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.data.model.RecordingState
import com.screenflow.recorder.data.model.VideoCodecOption
import com.screenflow.recorder.util.RecordingMath
import com.screenflow.recorder.util.StorageSpace

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordScreen(
    settings: RecorderSettings,
    recordingState: RecordingState,
    freeStorageBytes: Long?,
    hasAudioPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasOverlayPermission: Boolean,
    onStartClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onQuickAudioChange: (AudioSourceOption) -> Unit,
    onDismissError: () -> Unit
) {
    val isActive = recordingState.phase == RecordingPhase.RECORDING ||
        recordingState.phase == RecordingPhase.PAUSED ||
        recordingState.phase == RecordingPhase.COUNTDOWN

    val statusColor by animateColorAsState(
        targetValue = when (recordingState.phase) {
            RecordingPhase.RECORDING -> Color(0xFFEF4444)
            RecordingPhase.PAUSED -> Color(0xFFF59E0B)
            RecordingPhase.COUNTDOWN -> Color(0xFF3B82F6)
            else -> MaterialTheme.colorScheme.primary
        },
        label = "statusColor"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Fehlermeldung falls vorhanden
        recordingState.errorMessage?.let { error ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onDismissError) {
                        Text("OK")
                    }
                }
            }
        }

        // Haupt-Aufnahmekarte
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Status-Pill
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when (recordingState.phase) {
                                RecordingPhase.IDLE -> "Bereit zur Aufnahme"
                                RecordingPhase.COUNTDOWN -> "Startet in ${recordingState.countdownRemainingSec} s..."
                                RecordingPhase.RECORDING -> "Aufnahme läuft"
                                RecordingPhase.PAUSED -> "Aufnahme pausiert"
                                RecordingPhase.STOPPING -> "Speichere Video..."
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                // Großer Timer / Countdown
                Text(
                    text = when (recordingState.phase) {
                        RecordingPhase.COUNTDOWN -> "${recordingState.countdownRemainingSec}"
                        else -> RecordingMath.formatDuration(recordingState.elapsedMillis)
                    },
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(24.dp))

                // Steuerungs-Buttons
                if (!isActive) {
                    Button(
                        onClick = onStartClick,
                        enabled = recordingState.phase == RecordingPhase.IDLE,
                        modifier = Modifier.size(92.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = "Aufnahme starten",
                            modifier = Modifier.size(44.dp),
                            tint = Color.White
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Tippen zum Starten",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (recordingState.phase == RecordingPhase.RECORDING || recordingState.phase == RecordingPhase.PAUSED) {
                            FilledTonalButton(
                                onClick = onPauseResumeClick,
                                modifier = Modifier.height(56.dp),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Icon(
                                    imageVector = if (recordingState.phase == RecordingPhase.PAUSED) {
                                        Icons.Rounded.PlayArrow
                                    } else {
                                        Icons.Rounded.Pause
                                    },
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (recordingState.phase == RecordingPhase.PAUSED) "Fortsetzen" else "Pause"
                                )
                            }
                        }

                        Button(
                            onClick = onStopClick,
                            modifier = Modifier.height(56.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Stoppen")
                        }
                    }
                }

                recordingState.lastSavedName?.let { lastFile ->
                    if (!isActive) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "Zuletzt gespeichert: $lastFile",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Aktive Konfiguration auf einen Blick
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Aktives Profil",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(onClick = {}, label = { Text(settings.resolution.label) })
                    AssistChip(onClick = {}, label = { Text(settings.frameRate.label) })
                    AssistChip(onClick = {}, label = { Text(settings.videoBitrate.label) })
                    AssistChip(onClick = {}, label = { Text(settings.videoCodec.name) })
                    AssistChip(onClick = {}, label = { Text("Countdown: ${settings.countdown.label}") })
                }
                if (freeStorageBytes != null) {
                    Spacer(Modifier.height(8.dp))
                    FreeStorageText(freeBytes = freeStorageBytes, settings = settings)
                }
            }
        }

        // Audio-Schnellauswahl
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Audioquelle schnell wählen",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioSourceOption.entries.forEach { option ->
                        val selected = settings.audioSource == option
                        if (selected) {
                            Button(
                                onClick = { if (!isActive) onQuickAudioChange(option) },
                                enabled = !isActive,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(option.label)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { if (!isActive) onQuickAudioChange(option) },
                                enabled = !isActive,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(option.label)
                            }
                        }
                    }
                }
            }
        }

        // Berechtigungs-Status
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Berechtigungen",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                PermissionStatusRow(
                    icon = Icons.Rounded.Notifications,
                    title = "Benachrichtigungen",
                    subtitle = "Steuerung in der Statusleiste (Android 13+)",
                    granted = hasNotificationPermission,
                    onRequest = onRequestNotificationPermission
                )

                PermissionStatusRow(
                    icon = Icons.Rounded.Mic,
                    title = "Audioaufnahme",
                    subtitle = "Erforderlich für Mikrofon & internes Audio",
                    granted = hasAudioPermission,
                    onRequest = onRequestAudioPermission
                )

                PermissionStatusRow(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    title = "Schwebende Steuerung",
                    subtitle = "Optionales Overlay-Menü über anderen Apps",
                    granted = hasOverlayPermission,
                    onRequest = onRequestOverlayPermission
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (granted) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Erteilt",
                tint = Color(0xFF16A34A)
            )
        } else {
            FilledTonalButton(onClick = onRequest) {
                Text("Erlauben")
            }
        }
    }
}

@Composable
private fun FreeStorageText(freeBytes: Long, settings: RecorderSettings) {
    val metrics = LocalContext.current.resources.displayMetrics
    val dimensions = RecordingMath.calculateVideoDimensions(
        screenWidth = metrics.widthPixels,
        screenHeight = metrics.heightPixels,
        preset = settings.resolution,
        orientation = settings.orientation
    )
    val minutes = RecordingMath.estimateRecordingMinutes(
        freeBytes = freeBytes,
        videoBps = RecordingMath.resolveVideoBitrate(
            dimensions = dimensions,
            fps = settings.frameRate.fps,
            option = settings.videoBitrate,
            isHevc = settings.videoCodec == VideoCodecOption.H265
        ),
        audioBps = if (settings.audioSource == AudioSourceOption.NONE) 0 else settings.audioBitrate.bps,
        reserveBytes = StorageSpace.STOP_BELOW_BYTES
    )
    val isLow = freeBytes < StorageSpace.MIN_BYTES_TO_START
    val duration = if (minutes >= 120) "${minutes / 60} Stunden" else "$minutes Minuten"
    Text(
        text = if (isLow) {
            "Zu wenig Speicher frei: ${RecordingMath.formatFileSize(freeBytes)}"
        } else {
            "${RecordingMath.formatFileSize(freeBytes)} frei – reicht für etwa $duration"
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}
