package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.UltronApp
import com.example.agent.AgentExecutionReport
import com.example.agent.AgentStepReport
import com.example.agent.ExecutionMode
import com.example.agent.PrivilegeSnapshot
import com.example.agent.TaskAttachment
import com.example.core.UltronCoreConfig
import com.example.data.db.ActivityLogEntry
import com.example.data.db.MemoryFact
import com.example.data.db.OperatorProfile
import com.example.data.files.FileDetails
import com.example.data.files.FileEntry
import com.example.data.prefs.UltronSettingsState
import com.example.permissions.PermissionStatusItem
import com.example.services.ShizukuConnectionState
import com.example.services.UltronAccessibilityService
import com.example.services.UltronVoiceService
import com.example.tools.ConfirmationRequest
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.KeyValidationResult
import com.example.voice.UltronFaceMode
import com.example.voice.UltronTextToSpeech
import com.example.voice.VoiceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class StartDestination {
    data object Loading : StartDestination()
    data object AccessKey : StartDestination()
    data object Permissions : StartDestination()
    data object OperatorProfile : StartDestination()
    data object Home : StartDestination()
}

data class FilesUiState(
    val currentPath: String = "",
    val canNavigateUp: Boolean = false,
    val searchQuery: String = "",
    val entries: List<FileEntry> = emptyList(),
    val statusMessage: String? = null
)

class UltronViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as UltronApp
    val permissionManager = app.permissionManager

    val settings: StateFlow<UltronSettingsState> = app.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UltronSettingsState())

    val operatorProfile: StateFlow<OperatorProfile?> = app.memoryRepository.operatorProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val memoryFacts: StateFlow<List<MemoryFact>> = app.memoryRepository.memoryFacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activityLogs: StateFlow<List<ActivityLogEntry>> = app.memoryRepository.activityLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceState: StateFlow<VoiceUiState> = app.voiceStateHolder.state
    val chatMessages: StateFlow<List<ChatMessage>> = app.voiceStateHolder.chatMessages

    val pendingConfirmation: StateFlow<ConfirmationRequest?> = app.confirmationManager.pendingRequest

    val shizukuState: StateFlow<ShizukuConnectionState> = app.shizukuController.state

    val privilegeSnapshot: StateFlow<PrivilegeSnapshot> = app.privilegeDetector.snapshot
    val agentSteps: StateFlow<List<AgentStepReport>> = app.autonomousLoop.steps
    val isAgentRunning: StateFlow<Boolean> = app.autonomousLoop.isRunning

    private val tts = UltronTextToSpeech(app, viewModelScope, app.voiceStateHolder)
    val isTtsSpeaking: StateFlow<Boolean> = tts.isSpeaking

    private val _autoSpeakReplies = MutableStateFlow(true)
    val autoSpeakReplies: StateFlow<Boolean> = _autoSpeakReplies.asStateFlow()

    private val _isChatThinking = MutableStateFlow(false)
    val isChatThinking: StateFlow<Boolean> = _isChatThinking.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<TaskAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<TaskAttachment>> = _pendingAttachments.asStateFlow()

    private val _dryRunEnabled = MutableStateFlow(false)
    val dryRunEnabled: StateFlow<Boolean> = _dryRunEnabled.asStateFlow()

    private val _allowRootEnabled = MutableStateFlow(false)
    val allowRootEnabled: StateFlow<Boolean> = _allowRootEnabled.asStateFlow()

    private val _lastAgentReport = MutableStateFlow<AgentExecutionReport?>(null)
    val lastAgentReport: StateFlow<AgentExecutionReport?> = _lastAgentReport.asStateFlow()

    private val _permissionStatuses = MutableStateFlow(permissionManager.getAllStatuses())
    val permissionStatuses: StateFlow<List<PermissionStatusItem>> = _permissionStatuses.asStateFlow()

    private val _isDigitalAssistantActive = MutableStateFlow(permissionManager.isDigitalAssistantEnabled())
    val isDigitalAssistantActive: StateFlow<Boolean> = _isDigitalAssistantActive.asStateFlow()

    private val _filesState = MutableStateFlow(FilesUiState())
    val filesState: StateFlow<FilesUiState> = _filesState.asStateFlow()

    private val _isValidatingKey = MutableStateFlow(false)
    val isValidatingKey: StateFlow<Boolean> = _isValidatingKey.asStateFlow()

    private val _keyError = MutableStateFlow<String?>(null)
    val keyError: StateFlow<String?> = _keyError.asStateFlow()

    private var currentDir: File = app.filesRepository.getRootDirectory()

    init {
        refreshFiles()
        refreshPrivileges()
    }

    suspend fun resolveStartDestination(): StartDestination {
        val hasKey = app.keystoreVault.hasCoreAccessKey()
        val prefs = app.preferences.currentSettings()
        val profile = app.memoryRepository.getOperatorProfileOnce()
        return when {
            !hasKey -> StartDestination.AccessKey
            !prefs.onboardingComplete && profile == null -> StartDestination.Permissions
            !prefs.onboardingComplete -> StartDestination.OperatorProfile
            else -> StartDestination.Home
        }
    }

    fun clearKeyError() {
        _keyError.value = null
    }

    fun validateAndSaveAccessKey(rawKey: String, onSuccess: () -> Unit) {
        if (_isValidatingKey.value) return
        viewModelScope.launch {
            _isValidatingKey.value = true
            _keyError.value = null
            when (val result = app.keyValidator.validate(rawKey)) {
                is KeyValidationResult.Valid -> {
                    app.keystoreVault.saveCoreAccessKey(rawKey.trim())
                    app.memoryRepository.logActivity("Core access key verified")
                    _isValidatingKey.value = false
                    onSuccess()
                }
                is KeyValidationResult.Invalid -> {
                    _keyError.value = result.message
                    _isValidatingKey.value = false
                }
                is KeyValidationResult.Offline -> {
                    _keyError.value = result.message
                    _isValidatingKey.value = false
                }
            }
        }
    }

    fun refreshPermissions() {
        app.shizukuController.refreshState()
        app.shizukuController.bindIfReady()
        _permissionStatuses.value = permissionManager.getAllStatuses()
        _isDigitalAssistantActive.value = permissionManager.isDigitalAssistantEnabled()
        refreshPrivileges()
    }

    fun refreshPrivileges() {
        viewModelScope.launch {
            app.privilegeDetector.refresh()
        }
    }

    fun handleIncomingIntent(intent: Intent?, fromAssistExtraKey: String = "extra_from_assist") {
        intent ?: return
        val action = intent.action
        if (action == Intent.ACTION_ASSIST ||
            action == Intent.ACTION_VOICE_COMMAND ||
            intent.getBooleanExtra(fromAssistExtraKey, false)
        ) {
            if (app.keystoreVault.hasCoreAccessKey()) {
                UltronVoiceService.wakeNow(app)
            }
            return
        }
        handleIncomingShareIntent(intent)
    }

    fun handleIncomingShareIntent(intent: Intent?) {
        intent ?: return
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        viewModelScope.launch {
            val shared = app.multimodalPipeline.extractUrisFromShareIntent(intent)
            if (shared.isNotEmpty()) {
                _pendingAttachments.value = (_pendingAttachments.value + shared).distinctBy { it.uriString }
                app.memoryRepository.logActivity("Attached ${shared.size} shared item(s)")
            }
        }
    }

    fun attachUri(uri: Uri, isScreenshot: Boolean = false) {
        viewModelScope.launch {
            app.multimodalPipeline.ingestUri(uri, forceScreenshotKind = isScreenshot).onSuccess { att ->
                _pendingAttachments.value = _pendingAttachments.value + att
            }
        }
    }

    fun attachCapturedScreenshot() {
        viewModelScope.launch {
            val out = File(app.cacheDir, "ultron_shot_${System.currentTimeMillis()}.png")
            val svc = UltronAccessibilityService.instance
            val captured = when {
                svc != null -> svc.captureScreenshotToFile(out)
                app.shizukuController.state.value.isReady ->
                    app.shizukuController.captureScreenshot(out.absolutePath).getOrNull()?.isSuccess == true
                else -> false
            }
            if (captured && out.exists()) {
                val att = app.multimodalPipeline.ingestLocalFile(out, "image/png", isScreenshot = true)
                _pendingAttachments.value = _pendingAttachments.value + att
            } else {
                _lastAgentReport.value = AgentExecutionReport(
                    success = false,
                    summary = "Enable Screen control or Shizuku to capture the current screen.",
                    verifiedScreenOrFile = "No screenshot captured",
                    blocker = "Screen capture permission inactive"
                )
            }
        }
    }

    fun removeAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun toggleDryRun() {
        _dryRunEnabled.value = !_dryRunEnabled.value
    }

    fun toggleAllowRoot() {
        _allowRootEnabled.value = !_allowRootEnabled.value
    }

    fun toggleAutoSpeak() {
        val next = !_autoSpeakReplies.value
        _autoSpeakReplies.value = next
        if (!next) tts.stop()
    }

    fun speakText(text: String) {
        if (tts.isSpeaking.value) {
            tts.stop()
        } else {
            tts.speak(text, settings.value.selectedVoice)
        }
    }

    fun clearChat() {
        tts.stop()
        app.voiceStateHolder.clearChat()
        _lastAgentReport.value = null
    }

    fun clearAgentReport() {
        _lastAgentReport.value = null
    }

    fun submitMultimodalTask(goal: String) {
        val attachments = _pendingAttachments.value
        if (goal.isBlank() && attachments.isEmpty()) return
        if (_isChatThinking.value || app.autonomousLoop.isRunning.value) return

        val displayUserText = goal.trim().ifBlank {
            "Attached: ${attachments.joinToString(", ") { it.name }}"
        }
        val priorHistory = app.voiceStateHolder.chatMessages.value

        app.voiceStateHolder.addMessage(
            ChatMessage(
                role = ChatRole.USER,
                text = displayUserText,
                attachmentNames = attachments.map { it.name },
                isVoice = false
            )
        )

        val payload = app.multimodalPipeline.normalizeRequest(
            goal = goal,
            attachments = attachments,
            allowRoot = _allowRootEnabled.value,
            dryRun = _dryRunEnabled.value,
            executionMode = ExecutionMode.MULTIMODAL_TEXT
        )

        tts.stop()
        _isChatThinking.value = true
        _pendingAttachments.value = emptyList()

        viewModelScope.launch {
            try {
                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.THINKING,
                        statusHeadline = "Thinking",
                        transcriptLine = displayUserText,
                        noticeMessage = null
                    )
                }

                val result = app.chatClient.sendTurn(payload, priorHistory)
                val toolsSummary = result.usedTools.distinct().takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")

                app.voiceStateHolder.addMessage(
                    ChatMessage(
                        role = ChatRole.ULTRON,
                        text = result.replyText,
                        toolNote = toolsSummary,
                        isVoice = false,
                        isError = !result.success
                    )
                )

                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Standby",
                        transcriptLine = result.replyText,
                        noticeMessage = result.errorMessage
                    )
                }

                if (result.success && _autoSpeakReplies.value && !app.voiceStateHolder.state.value.isLiveConnected) {
                    tts.speak(result.replyText, settings.value.selectedVoice)
                }
            } finally {
                _isChatThinking.value = false
            }
        }
    }

    override fun onCleared() {
        tts.shutdown()
        super.onCleared()
    }

    fun requestShizukuConnection() {
        app.shizukuController.requestOrOpenShizuku()
        refreshPermissions()
    }

    fun saveOperatorProfile(
        fullName: String,
        callName: String,
        languages: String,
        about: String,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            app.memoryRepository.saveOperatorProfile(
                OperatorProfile(
                    fullName = fullName.ifBlank { "Operator" },
                    callName = callName.ifBlank { fullName.ifBlank { "Operator" } },
                    languages = languages.ifBlank { "Urdu, Roman Urdu, English" },
                    about = about
                )
            )
            app.preferences.setOnboardingComplete(true)
            app.memoryRepository.logActivity("Operator profile saved")
            onDone()
        }
    }

    fun startVoiceServiceIfReady() {
        if (!app.keystoreVault.hasCoreAccessKey()) return
        UltronVoiceService.startStandby(app)
    }

    fun onOrbTapped() {
        val current = voiceState.value
        if (current.faceMode == UltronFaceMode.IDLE) {
            UltronVoiceService.wakeNow(app)
        } else {
            UltronVoiceService.stopLiveSession(app)
        }
    }

    fun toggleListeningService() {
        val current = voiceState.value
        if (current.isServiceActive) {
            UltronVoiceService.shutdown(app)
        } else {
            UltronVoiceService.wakeNow(app)
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        app.confirmationManager.resolve(approved)
    }

    // Settings toggles
    fun toggleWakeWord() {
        viewModelScope.launch {
            val next = !settings.value.wakeWordEnabled
            app.preferences.setWakeWordEnabled(next)
            if (next) {
                UltronVoiceService.startStandby(app)
            }
        }
    }

    fun toggleWebAccess() {
        viewModelScope.launch {
            app.preferences.setWebAccessEnabled(!settings.value.webAccessEnabled)
        }
    }

    fun toggleAskBeforeRisky() {
        viewModelScope.launch {
            app.preferences.setAskBeforeRiskyActions(!settings.value.askBeforeRiskyActions)
        }
    }

    fun cycleVoice() {
        viewModelScope.launch {
            val voices = UltronCoreConfig.availableVoices
            val idx = voices.indexOf(settings.value.selectedVoice)
            val next = voices[(idx + 1) % voices.size]
            app.preferences.setSelectedVoice(next)
        }
    }

    // Memory CRUD
    fun addMemoryFact(category: String, fact: String) {
        if (fact.isBlank()) return
        viewModelScope.launch {
            app.memoryRepository.addMemoryFact(category, fact)
        }
    }

    fun updateMemoryFact(id: Long, category: String, fact: String) {
        if (fact.isBlank()) return
        viewModelScope.launch {
            app.memoryRepository.updateMemoryFact(id, category, fact)
        }
    }

    fun deleteMemoryFact(id: Long) {
        viewModelScope.launch {
            app.memoryRepository.deleteMemoryFact(id)
        }
    }

    fun eraseAllMemory() {
        viewModelScope.launch {
            app.memoryRepository.eraseAllMemory()
            app.memoryRepository.logActivity("Erased all memory")
        }
    }

    fun clearActivityLogs() {
        viewModelScope.launch {
            app.memoryRepository.clearActivityLogs()
        }
    }

    // Files management
    fun refreshFiles() {
        viewModelScope.launch {
            val root = app.filesRepository.getRootDirectory()
            if (!currentDir.exists() || !currentDir.isDirectory) {
                currentDir = root
            }
            val query = _filesState.value.searchQuery
            val list = withContext(Dispatchers.IO) {
                if (query.isBlank()) {
                    app.filesRepository.listDirectory(currentDir)
                } else {
                    app.filesRepository.searchFiles(query, currentDir)
                }
            }
            _filesState.value = _filesState.value.copy(
                currentPath = currentDir.absolutePath,
                canNavigateUp = currentDir.absolutePath != root.absolutePath && currentDir.parentFile != null,
                entries = list
            )
        }
    }

    fun setFileSearchQuery(query: String) {
        _filesState.value = _filesState.value.copy(searchQuery = query)
        refreshFiles()
    }

    fun openFolder(path: String) {
        val target = File(path)
        if (target.exists() && target.isDirectory) {
            currentDir = target
            _filesState.value = _filesState.value.copy(searchQuery = "")
            refreshFiles()
        }
    }

    fun navigateUpFolder() {
        val root = app.filesRepository.getRootDirectory()
        val parent = currentDir.parentFile
        if (parent != null && currentDir.absolutePath != root.absolutePath) {
            currentDir = parent
            refreshFiles()
        }
    }

    suspend fun readFileText(path: String): Result<String> = withContext(Dispatchers.IO) {
        app.filesRepository.readTextFile(path)
    }

    suspend fun getFileDetails(path: String): Result<FileDetails> = withContext(Dispatchers.IO) {
        app.filesRepository.getFileDetails(path)
    }

    fun createFileOrFolder(name: String, content: String, isFolder: Boolean) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                app.filesRepository.createFile(currentDir, name, content, isFolder)
            }
            res.onSuccess {
                app.memoryRepository.logActivity("Created ${it.name}")
                _filesState.value = _filesState.value.copy(statusMessage = "Created ${it.name}")
                refreshFiles()
            }.onFailure {
                _filesState.value = _filesState.value.copy(statusMessage = it.message)
            }
        }
    }

    fun saveFileText(path: String, newContent: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                app.filesRepository.editTextFile(path, newContent)
            }
            res.onSuccess {
                app.memoryRepository.logActivity("Edited ${it.name}")
                _filesState.value = _filesState.value.copy(statusMessage = "Saved ${it.name}")
                refreshFiles()
            }.onFailure {
                _filesState.value = _filesState.value.copy(statusMessage = it.message)
            }
        }
    }

    fun renameFile(path: String, newName: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                app.filesRepository.renameFile(path, newName)
            }
            res.onSuccess {
                app.memoryRepository.logActivity("Renamed to ${it.name}")
                _filesState.value = _filesState.value.copy(statusMessage = "Renamed to ${it.name}")
                refreshFiles()
            }.onFailure {
                _filesState.value = _filesState.value.copy(statusMessage = it.message)
            }
        }
    }

    fun moveFile(path: String, destFolderPath: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                app.filesRepository.moveFile(path, destFolderPath)
            }
            res.onSuccess {
                app.memoryRepository.logActivity("Moved ${it.name}")
                _filesState.value = _filesState.value.copy(statusMessage = "Moved ${it.name}")
                refreshFiles()
            }.onFailure {
                _filesState.value = _filesState.value.copy(statusMessage = it.message)
            }
        }
    }

    fun deleteFile(path: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                app.filesRepository.deleteFile(path)
            }
            res.onSuccess {
                app.memoryRepository.logActivity("Deleted item")
                _filesState.value = _filesState.value.copy(statusMessage = "Deleted")
                refreshFiles()
            }.onFailure {
                _filesState.value = _filesState.value.copy(statusMessage = it.message)
            }
        }
    }

    fun clearFilesStatus() {
        _filesState.value = _filesState.value.copy(statusMessage = null)
    }
}
