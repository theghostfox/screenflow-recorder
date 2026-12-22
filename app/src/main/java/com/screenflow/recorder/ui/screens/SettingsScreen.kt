package com.screenflow.recorder.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.screenflow.recorder.data.model.AudioBitrateOption
import com.screenflow.recorder.data.model.AudioSampleRateOption
import com.screenflow.recorder.data.model.AudioSourceOption
import com.screenflow.recorder.data.model.CountdownOption
import com.screenflow.recorder.data.model.FrameRateOption
import com.screenflow.recorder.data.model.OrientationOption
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.ResolutionPreset
import com.screenflow.recorder.data.model.ThemeModeOption
import com.screenflow.recorder.data.model.VideoBitrateOption
import com.screenflow.recorder.data.model.VideoCodecOption

@Composable
fun SettingsScreen(
    settings: RecorderSettings,
    isRecordingActive: Boolean,
    onUpdateSettings: ((RecorderSettings) -> RecorderSettings) -> Unit,
    onResetDefaults: () -> Unit
) {
    val context = LocalContext.current
    var showPrefixDialog by remember { mutableStateOf(false) }
    var prefixInput by remember(settings.filePrefix) { mutableStateOf(settings.filePrefix) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isRecordingActive) {
            Text(
                text = "Während einer aktiven Aufnahme sind Änderungen gesperrt.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // VIDEO-EINSTELLUNGEN
        SettingsSectionCard(title = "Video") {
            OptionPickerRow(
                title = "Auflösung",
                currentLabel = settings.resolution.label,
                options = ResolutionPreset.entries,
                optionLabel = { it.label },
                selected = settings.resolution,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(resolution = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Bildwiederholrate (FPS)",
                currentLabel = settings.frameRate.label,
                options = FrameRateOption.entries,
                optionLabel = { it.label },
                selected = settings.frameRate,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(frameRate = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Video-Bitrate",
                currentLabel = settings.videoBitrate.label,
                options = VideoBitrateOption.entries,
                optionLabel = { it.label },
                selected = settings.videoBitrate,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(videoBitrate = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Video-Codec",
                currentLabel = settings.videoCodec.label,
                options = VideoCodecOption.entries,
                optionLabel = { it.label },
                selected = settings.videoCodec,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(videoCodec = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Ausrichtung",
                currentLabel = settings.orientation.label,
                options = OrientationOption.entries,
                optionLabel = { it.label },
                selected = settings.orientation,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(orientation = chosen) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Beim Drehen neue Datei",
                subtitle = "Speichert Hoch- und Querformat getrennt in voller Größe. Aus: eine Datei, " +
                    "gedrehtes Bild wird verkleinert.",
                checked = settings.newFileOnRotation,
                enabled = !isRecordingActive && settings.orientation == OrientationOption.AUTO,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(newFileOnRotation = checked) } }
            )
        }

        // AUDIO-EINSTELLUNGEN
        SettingsSectionCard(title = "Audio") {
            OptionPickerRow(
                title = "Audioquelle",
                currentLabel = settings.audioSource.label,
                options = AudioSourceOption.entries,
                optionLabel = { "${it.label} – ${it.description}" },
                selected = settings.audioSource,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(audioSource = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Audio-Bitrate",
                currentLabel = settings.audioBitrate.label,
                options = AudioBitrateOption.entries,
                optionLabel = { it.label },
                selected = settings.audioBitrate,
                enabled = !isRecordingActive && settings.audioSource != AudioSourceOption.NONE,
                onSelect = { chosen -> onUpdateSettings { it.copy(audioBitrate = chosen) } }
            )
            HorizontalDivider()
            OptionPickerRow(
                title = "Abtastrate",
                currentLabel = settings.audioSampleRate.label,
                options = AudioSampleRateOption.entries,
                optionLabel = { it.label },
                selected = settings.audioSampleRate,
                enabled = !isRecordingActive && settings.audioSource != AudioSourceOption.NONE,
                onSelect = { chosen -> onUpdateSettings { it.copy(audioSampleRate = chosen) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Stereo-Aufnahme",
                subtitle = if (settings.audioStereo) "2 Kanäle (Stereo)" else "1 Kanal (Mono)",
                checked = settings.audioStereo,
                enabled = !isRecordingActive && settings.audioSource != AudioSourceOption.NONE,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(audioStereo = checked) } }
            )
        }

        // STEUERUNG & KOMFORT
        SettingsSectionCard(title = "Steuerung & Komfort") {
            OptionPickerRow(
                title = "Countdown vor Start",
                currentLabel = settings.countdown.label,
                options = CountdownOption.entries,
                optionLabel = { it.label },
                selected = settings.countdown,
                enabled = !isRecordingActive,
                onSelect = { chosen -> onUpdateSettings { it.copy(countdown = chosen) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Schwebende Steuerung",
                subtitle = "Timer, Pause und Stopp als Overlay über anderen Apps",
                checked = settings.showFloatingControls,
                enabled = !isRecordingActive,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(showFloatingControls = checked) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Schütteln zum Stoppen",
                subtitle = "Aufnahme durch kräftiges Schütteln beenden",
                checked = settings.shakeToStop,
                enabled = !isRecordingActive,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(shakeToStop = checked) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Stopp bei Bildschirm-Aus",
                subtitle = "Aufnahme automatisch speichern, wenn Display gesperrt wird",
                checked = settings.stopOnScreenOff,
                enabled = !isRecordingActive,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(stopOnScreenOff = checked) } }
            )
            HorizontalDivider()
            SwitchSettingRow(
                title = "Vibration bei Start & Stopp",
                subtitle = "Kurzes haptisches Feedback",
                checked = settings.vibrateOnStartStop,
                enabled = !isRecordingActive,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(vibrateOnStartStop = checked) } }
            )
        }

        // DATEIEN & DARSTELLUNG
        SettingsSectionCard(title = "Speicherung & Darstellung") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isRecordingActive) { showPrefixDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dateiname-Präfix", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${settings.filePrefix}_YYYYMMDD_HHmmss.mp4",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider()
            OptionPickerRow(
                title = "App-Design",
                currentLabel = settings.themeMode.label,
                options = ThemeModeOption.entries,
                optionLabel = { it.label },
                selected = settings.themeMode,
                enabled = true,
                onSelect = { chosen -> onUpdateSettings { it.copy(themeMode = chosen) } }
            )
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Berührungen anzeigen (Entwickleroptionen)", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Öffnet die Android-Entwickleroptionen für sichtbare Tipp-Punkte",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        OutlinedButton(
            onClick = onResetDefaults,
            enabled = !isRecordingActive,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Auf Standardwerte zurücksetzen")
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showPrefixDialog) {
        AlertDialog(
            onDismissRequest = { showPrefixDialog = false },
            title = { Text("Dateiname-Präfix") },
            text = {
                OutlinedTextField(
                    value = prefixInput,
                    onValueChange = { prefixInput = it },
                    singleLine = true,
                    label = { Text("Präfix") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateSettings { it.copy(filePrefix = prefixInput.trim().ifBlank { "ScreenFlow" }) }
                        showPrefixDialog = false
                    }
                ) {
                    Text("Übernehmen")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrefixDialog = false }) {
                    Text("Abbrechen")
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun <T> OptionPickerRow(
    title: String,
    currentLabel: String,
    options: List<T>,
    optionLabel: (T) -> String,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { open = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
            )
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelect(item)
                                    open = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = item == selected,
                                onClick = {
                                    onSelect(item)
                                    open = false
                                }
                            )
                            Text(
                                text = optionLabel(item),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) {
                    Text("Schließen")
                }
            }
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}
