package com.screenflow.recorder.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.screenflow.recorder.MainActivity
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.data.repository.RecordingStateRepository

/**
 * Android Quick-Settings-Kachel fuer Schnellstart & Stopp aus der Statusleiste.
 */
class ScreenRecordTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    // Der alte Aufruf laeuft nur auf Android 13 und aelter
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val phase = RecordingStateRepository.state.value.phase
        if (phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED || phase == RecordingPhase.COUNTDOWN) {
            startService(ScreenRecordService.createActionIntent(this, ScreenRecordService.ACTION_STOP))
        } else {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_AUTO_START_RECORDING, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    100,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val phase = RecordingStateRepository.state.value.phase
        when (phase) {
            RecordingPhase.RECORDING, RecordingPhase.COUNTDOWN -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "Läuft – tippen zum Stoppen"
            }
            RecordingPhase.PAUSED -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "Pausiert"
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Bereit"
            }
        }
        tile.updateTile()
    }
}
