package com.screenflow.recorder.data.repository

import android.net.Uri
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.data.model.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Prozessweiter State-Holder zur Synchronisation zwischen ScreenRecordService,
 * FloatingControlOverlay, QuickSettingsTile und Jetpack Compose UI.
 */
object RecordingStateRepository {
    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    fun setCountdown(secondsRemaining: Int) {
        _state.update {
            it.copy(
                phase = RecordingPhase.COUNTDOWN,
                countdownRemainingSec = secondsRemaining,
                elapsedMillis = 0L,
                errorMessage = null
            )
        }
    }

    fun setRecording(elapsedMillis: Long = 0L) {
        _state.update {
            it.copy(
                phase = RecordingPhase.RECORDING,
                countdownRemainingSec = 0,
                elapsedMillis = elapsedMillis,
                errorMessage = null
            )
        }
    }

    fun updateElapsed(elapsedMillis: Long) {
        _state.update { it.copy(elapsedMillis = elapsedMillis) }
    }

    fun setPaused() {
        _state.update { it.copy(phase = RecordingPhase.PAUSED) }
    }

    fun setStopping() {
        _state.update { it.copy(phase = RecordingPhase.STOPPING) }
    }

    fun setIdle(savedUri: Uri? = null, savedName: String? = null, error: String? = null) {
        _state.update {
            RecordingState(
                phase = RecordingPhase.IDLE,
                countdownRemainingSec = 0,
                elapsedMillis = 0L,
                lastSavedUri = savedUri ?: it.lastSavedUri,
                lastSavedName = savedName ?: it.lastSavedName,
                errorMessage = error
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }
}
