package com.example.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class UltronFaceMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

enum class ChatRole {
    USER,
    ULTRON
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val attachmentNames: List<String> = emptyList(),
    val toolNote: String? = null,
    val isVoice: Boolean = false,
    val isError: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VoiceUiState(
    val faceMode: UltronFaceMode = UltronFaceMode.IDLE,
    val statusHeadline: String = "Standby",
    val transcriptLine: String = "Say \"Ultron\" or type below to chat",
    val isServiceActive: Boolean = false,
    val isLiveConnected: Boolean = false,
    val audioLevel: Float = 0f,
    val noticeMessage: String? = null
)

class VoiceSessionStateHolder {
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    fun update(transform: (VoiceUiState) -> VoiceUiState) {
        _state.update(transform)
    }

    fun addMessage(message: ChatMessage) {
        _chatMessages.update { list ->
            (list + message).takeLast(60)
        }
    }

    fun appendOrUpdateTurnMessage(
        turnId: String,
        role: ChatRole,
        chunk: String,
        isVoice: Boolean
    ) {
        val clean = chunk.trim()
        if (clean.isEmpty()) return
        _chatMessages.update { list ->
            val existingIdx = list.indexOfFirst { it.id == turnId }
            if (existingIdx >= 0) {
                val existing = list[existingIdx]
                val merged = mergeTranscriptText(existing.text, clean)
                list.toMutableList().apply {
                    this[existingIdx] = existing.copy(text = merged)
                }
            } else {
                (list + ChatMessage(
                    id = turnId,
                    role = role,
                    text = clean,
                    isVoice = isVoice
                )).takeLast(60)
            }
        }
    }

    fun clearChat() {
        _chatMessages.value = emptyList()
    }

    private fun mergeTranscriptText(existing: String, incoming: String): String {
        if (existing.isBlank()) return incoming
        if (incoming.startsWith(existing)) return incoming
        if (existing.endsWith(incoming)) return existing
        return "$existing $incoming".replace(Regex("\\s+"), " ").trim()
    }
}
