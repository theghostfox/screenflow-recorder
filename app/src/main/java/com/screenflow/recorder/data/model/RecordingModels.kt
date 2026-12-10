package com.screenflow.recorder.data.model

import android.net.Uri

enum class RecordingPhase {
    IDLE,
    COUNTDOWN,
    RECORDING,
    PAUSED,
    STOPPING
}

data class RecordingState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val countdownRemainingSec: Int = 0,
    val elapsedMillis: Long = 0L,
    val lastSavedUri: Uri? = null,
    val lastSavedName: String? = null,
    val errorMessage: String? = null
)

data class RecordedVideo(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val width: Int,
    val height: Int
)
