package com.screenflow.recorder.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.screenflow.recorder.data.model.RecordedVideo
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.data.model.RecordingState
import com.screenflow.recorder.data.repository.RecordingStateRepository
import com.screenflow.recorder.data.repository.RecordingsRepository
import com.screenflow.recorder.data.repository.SettingsRepository
import com.screenflow.recorder.util.StorageSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)
    private val recordingsRepository = RecordingsRepository(application)

    val settings: StateFlow<RecorderSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecorderSettings()
    )

    val recordingState: StateFlow<RecordingState> = RecordingStateRepository.state

    private val _recordings = MutableStateFlow<List<RecordedVideo>>(emptyList())
    val recordings: StateFlow<List<RecordedVideo>> = _recordings.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _freeStorageBytes = MutableStateFlow<Long?>(null)
    val freeStorageBytes: StateFlow<Long?> = _freeStorageBytes.asStateFlow()

    init {
        refreshRecordings()
        viewModelScope.launch {
            var previousPhase = RecordingPhase.IDLE
            recordingState.collect { state ->
                if (previousPhase != RecordingPhase.IDLE && state.phase == RecordingPhase.IDLE) {
                    refreshRecordings()
                }
                previousPhase = state.phase
            }
        }
    }

    fun updateSettings(transform: (RecorderSettings) -> RecorderSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings(transform)
        }
    }

    fun resetSettings() {
        viewModelScope.launch {
            settingsRepository.resetToDefaults()
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _isRefreshing.value = true
            refreshFreeStorage()
            _recordings.value = recordingsRepository.loadRecordings()
            _isRefreshing.value = false
        }
    }

    fun refreshFreeStorage() {
        viewModelScope.launch {
            _freeStorageBytes.value = withContext(Dispatchers.IO) { StorageSpace.freeBytes() }
        }
    }

    fun deleteRecording(uri: Uri) {
        viewModelScope.launch {
            if (recordingsRepository.deleteRecording(uri)) {
                refreshRecordings()
            }
        }
    }

    fun renameRecording(uri: Uri, newName: String) {
        viewModelScope.launch {
            if (recordingsRepository.renameRecording(uri, newName)) {
                refreshRecordings()
            }
        }
    }

    fun dismissError() {
        RecordingStateRepository.clearError()
    }
}
