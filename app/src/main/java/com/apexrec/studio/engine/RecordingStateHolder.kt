package com.apexrec.studio.engine

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class RecordingState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val countdownRemaining: Int = 0,
    val elapsedSeconds: Long = 0L,
    val autoStopTotalSeconds: Long = 0L,
    val estimatedSizeMb: Float = 0f,
    val batteryTempC: Float = 32.0f,
    val overheatWarning: Boolean = false,
    val activeFps: Int = 60,
    val activeResolutionLabel: String = "1080p",
    val activeAudioLabel: String = "",
    val activeOverdrive: Boolean = false,
    val lastSavedUri: Uri? = null,
    val lastError: String? = null
)

object RecordingStateHolder {
    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    fun update(transform: (RecordingState) -> RecordingState) {
        _state.update(transform)
    }

    fun formatDuration(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format("%02d:%02d:%02d", h, m, s)
        } else {
            String.format("%02d:%02d", m, s)
        }
    }
}
