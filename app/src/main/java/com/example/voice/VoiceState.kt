package com.example.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class UltronFaceMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

data class VoiceUiState(
    val faceMode: UltronFaceMode = UltronFaceMode.IDLE,
    val statusHeadline: String = "Standby",
    val transcriptLine: String = "Say \"Ultron\" or tap to speak",
    val isServiceActive: Boolean = false,
    val isLiveConnected: Boolean = false,
    val audioLevel: Float = 0f,
    val noticeMessage: String? = null
)

class VoiceSessionStateHolder {
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    fun update(transform: (VoiceUiState) -> VoiceUiState) {
        _state.update(transform)
    }
}
