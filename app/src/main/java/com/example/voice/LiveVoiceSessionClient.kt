package com.example.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import com.example.core.UltronCoreConfig
import com.example.core.UltronLog
import com.example.data.db.UltronMemoryRepository
import com.example.data.prefs.UltronPreferences
import com.example.tools.ConfirmationManager
import com.example.tools.UltronToolExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

class LiveVoiceSessionClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val stateHolder: VoiceSessionStateHolder,
    private val memoryRepository: UltronMemoryRepository,
    private val preferences: UltronPreferences,
    private val toolExecutor: UltronToolExecutor,
    private val confirmationManager: ConfirmationManager,
    private val onSessionEnded: () -> Unit
) {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var captureJob: Job? = null
    private var silenceWatchJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val isActiveSession = AtomicBoolean(false)
    private val isClosingIntentionally = AtomicBoolean(false)
    private val isSetupComplete = AtomicBoolean(false)
    private val lastActivityAtMs = AtomicLong(0L)
    private var reconnectAttempts = 0
    private var currentAccessKey: String = ""
    private var currentUserTurnId: String = "voice_user_init"
    private var currentAssistantTurnId: String = "voice_ai_init"

    fun startSession(accessKey: String) {
        if (isActiveSession.getAndSet(true)) return
        currentAccessKey = accessKey
        isClosingIntentionally.set(false)
        isSetupComplete.set(false)
        reconnectAttempts = 0
        currentUserTurnId = "voice_user_${System.currentTimeMillis()}"
        currentAssistantTurnId = "voice_ai_${System.currentTimeMillis()}"
        lastActivityAtMs.set(System.currentTimeMillis())

        stateHolder.update {
            it.copy(
                faceMode = UltronFaceMode.THINKING,
                statusHeadline = "Connecting",
                transcriptLine = "Opening voice channel...",
                isLiveConnected = false,
                noticeMessage = null
            )
        }
        openWebSocket()
        startSilenceWatcher()
    }

    fun stopSession(reasonNotice: String? = null) {
        isClosingIntentionally.set(true)
        isActiveSession.set(false)
        isSetupComplete.set(false)
        silenceWatchJob?.cancel()
        silenceWatchJob = null
        captureJob?.cancel()
        captureJob = null
        releaseAudioHardware()
        try {
            webSocket?.close(1000, "Session ended")
        } catch (_: Throwable) {
        }
        webSocket = null

        stateHolder.update {
            it.copy(
                faceMode = UltronFaceMode.IDLE,
                statusHeadline = "Standby",
                isLiveConnected = false,
                audioLevel = 0f,
                noticeMessage = reasonNotice
            )
        }
        onSessionEnded()
    }

    private fun openWebSocket() {
        val url = UltronCoreConfig.buildLiveSessionSocketUrl(currentAccessKey)
        val request = Request.Builder().url(url).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                UltronLog.d("Voice channel opened")
                reconnectAttempts = 0
                scope.launch {
                    sendSetupPayload(webSocket)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingJson(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingJson(bytes.utf8())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                UltronLog.w("Voice channel failure code=${code ?: -1}")
                if (isClosingIntentionally.get() || !isActiveSession.get()) return

                when (code) {
                    401, 403 -> {
                        stopSession("Core access key was rejected. Update it in Settings.")
                        return
                    }
                    429 -> {
                        stopSession("Daily voice limit reached. Try again in a bit.")
                        return
                    }
                }

                if (reconnectAttempts < 3) {
                    reconnectAttempts++
                    stateHolder.update {
                        it.copy(
                            faceMode = UltronFaceMode.THINKING,
                            statusHeadline = "Reconnecting",
                            transcriptLine = "Connection dropped. Retrying ($reconnectAttempts/3)..."
                        )
                    }
                    scope.launch {
                        delay(1000L * reconnectAttempts)
                        if (isActiveSession.get() && !isClosingIntentionally.get()) {
                            openWebSocket()
                        }
                    }
                } else {
                    stopSession("You appear to be offline. Check your connection and try again.")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!isClosingIntentionally.get() && isActiveSession.get()) {
                    if (code == 1008 || code == 1011) {
                        stopSession("Voice service limit reached or key rejected.")
                    } else {
                        stopSession()
                    }
                }
            }
        })
    }

    private suspend fun sendSetupPayload(ws: WebSocket) {
        val profile = memoryRepository.getOperatorProfileOnce()
        val facts = memoryRepository.getMemoryFactsOnce()
        val settings = preferences.currentSettings()

        val recentChatContext = stateHolder.chatMessages.value.takeLast(6)
        val systemInstruction = buildString {
            append(UltronCoreConfig.buildSystemInstruction(profile, facts))
            if (recentChatContext.isNotEmpty()) {
                appendLine()
                appendLine("RECENT CHAT CONTEXT:")
                recentChatContext.forEach { msg ->
                    val speaker = if (msg.role == ChatRole.USER) "Operator" else "Ultron"
                    appendLine("$speaker: ${msg.text.take(200)}")
                }
            }
        }
        val voiceName = UltronCoreConfig.mapVoiceSelection(settings.selectedVoice)

        val toolsArray = JSONArray().apply {
            if (settings.webAccessEnabled) {
                put(JSONObject().put("googleSearch", JSONObject()))
            }
            put(JSONObject().put("functionDeclarations", toolExecutor.buildFunctionDeclarations()))
        }

        val setupBody = JSONObject().apply {
            put("model", "models/${UltronCoreConfig.LIVE_SESSION_ENGINE_ID}")
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", voiceName)
                        })
                    })
                })
            })
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            })
            put("tools", toolsArray)
            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
        }

        val root = JSONObject().put("setup", setupBody)
        ws.send(root.toString())
    }

    private fun handleIncomingJson(raw: String) {
        val json = try {
            JSONObject(raw)
        } catch (_: Throwable) {
            return
        }

        if (json.has("setupComplete")) {
            isSetupComplete.set(true)
            lastActivityAtMs.set(System.currentTimeMillis())
            initPlaybackTrack()
            startMicStreaming()
            stateHolder.update {
                it.copy(
                    faceMode = UltronFaceMode.LISTENING,
                    statusHeadline = "Listening",
                    transcriptLine = "Listening...",
                    isLiveConnected = true
                )
            }
            return
        }

        val serverContent = json.optJSONObject("serverContent")
        if (serverContent != null) {
            if (serverContent.optBoolean("interrupted", false)) {
                flushPlaybackTrack()
                stateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.LISTENING,
                        statusHeadline = "Listening",
                        audioLevel = 0f
                    )
                }
            }

            serverContent.optJSONObject("inputTranscription")?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?.let { userText ->
                    lastActivityAtMs.set(System.currentTimeMillis())
                    stateHolder.update { it.copy(transcriptLine = "“$userText”") }
                    stateHolder.appendOrUpdateTurnMessage(
                        turnId = currentUserTurnId,
                        role = ChatRole.USER,
                        chunk = userText,
                        isVoice = true
                    )
                }

            serverContent.optJSONObject("outputTranscription")?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?.let { replyText ->
                    lastActivityAtMs.set(System.currentTimeMillis())
                    stateHolder.update { it.copy(transcriptLine = replyText) }
                    stateHolder.appendOrUpdateTurnMessage(
                        turnId = currentAssistantTurnId,
                        role = ChatRole.ULTRON,
                        chunk = replyText,
                        isVoice = true
                    )
                }

            val modelTurn = serverContent.optJSONObject("modelTurn")
            val parts = modelTurn?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inlineData = part.optJSONObject("inlineData")
                    val mime = inlineData?.optString("mimeType").orEmpty()
                    val b64 = inlineData?.optString("data").orEmpty()
                    if (mime.startsWith("audio/") && b64.isNotEmpty()) {
                        lastActivityAtMs.set(System.currentTimeMillis())
                        playPcmChunk(b64)
                    }
                    val textPart = part.optString("text")
                    if (textPart.isNotBlank()) {
                        stateHolder.update { it.copy(transcriptLine = textPart) }
                    }
                }
            }

            if (serverContent.optBoolean("turnComplete", false)) {
                lastActivityAtMs.set(System.currentTimeMillis())
                val now = System.currentTimeMillis()
                currentUserTurnId = "voice_user_$now"
                currentAssistantTurnId = "voice_ai_$now"
                stateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.LISTENING,
                        statusHeadline = "Listening",
                        audioLevel = 0f
                    )
                }
            }
        }

        val toolCall = json.optJSONObject("toolCall")
        if (toolCall != null) {
            lastActivityAtMs.set(System.currentTimeMillis())
            val calls = toolCall.optJSONArray("functionCalls") ?: return
            stateHolder.update {
                it.copy(
                    faceMode = UltronFaceMode.THINKING,
                    statusHeadline = "Thinking",
                    audioLevel = 0f
                )
            }
            scope.launch(Dispatchers.IO) {
                val responses = JSONArray()
                for (i in 0 until calls.length()) {
                    val call = calls.optJSONObject(i) ?: continue
                    val callId = call.optString("id")
                    val name = call.optString("name")
                    val args = call.optJSONObject("args") ?: JSONObject()
                    val result = toolExecutor.execute(name, args)
                    lastActivityAtMs.set(System.currentTimeMillis())
                    responses.put(JSONObject().apply {
                        put("id", callId)
                        put("name", name)
                        put("response", JSONObject().put("result", result))
                    })
                }
                val payload = JSONObject().put(
                    "toolResponse",
                    JSONObject().put("functionResponses", responses)
                )
                webSocket?.send(payload.toString())
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicStreaming() {
        captureJob?.cancel()
        captureJob = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                UltronCoreConfig.INPUT_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    UltronCoreConfig.INPUT_SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } catch (t: Throwable) {
                UltronLog.e("AudioRecord creation failed", t)
                stopSession("Microphone could not be opened.")
                return@launch
            }
            audioRecord = record

            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                stopSession("Microphone hardware is unavailable.")
                return@launch
            }

            record.startRecording()
            val buffer = ByteArray(1600) // ~50ms chunks at 16kHz 16-bit mono

            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var loopCount = 0

            while (isActive && isActiveSession.get()) {
                if (loopCount % 10 == 0) {
                    val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
                    if (OnDeviceWakeWordDetector.isCallOrCommunicationMode(mode)) {
                        UltronLog.d("Yielding live microphone to active call")
                        scope.launch {
                            stopSession("Paused microphone for active call")
                        }
                        break
                    }
                }
                loopCount++

                val read = record.read(buffer, 0, buffer.size)
                if (read > 0 && isSetupComplete.get()) {
                    val rms = computeRms16Bit(buffer, read)
                    if (rms > 0.03f) {
                        lastActivityAtMs.set(System.currentTimeMillis())
                    }
                    if (stateHolder.state.value.faceMode == UltronFaceMode.LISTENING) {
                        val normalized = (rms * 4.5f).coerceIn(0f, 1f)
                        stateHolder.update { it.copy(audioLevel = normalized) }
                    }
                    val encoded = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                    val frame = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "mediaChunks",
                            JSONArray().put(
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=${UltronCoreConfig.INPUT_SAMPLE_RATE_HZ}")
                                    .put("data", encoded)
                            )
                        )
                    )
                    webSocket?.send(frame.toString())
                }
            }
        }
    }

    private fun initPlaybackTrack() {
        if (audioTrack != null) return
        val minBuf = AudioTrack.getMinBufferSize(
            UltronCoreConfig.OUTPUT_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(UltronCoreConfig.OUTPUT_SAMPLE_RATE_HZ)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().apply {
                play()
            }
    }

    private fun playPcmChunk(base64Data: String) {
        val bytes = Base64.decode(base64Data, Base64.DEFAULT)
        if (bytes.isEmpty()) return
        val rms = computeRms16Bit(bytes, bytes.size)
        val level = (rms * 5f).coerceIn(0.08f, 1f)
        stateHolder.update {
            it.copy(
                faceMode = UltronFaceMode.SPEAKING,
                statusHeadline = "Speaking",
                audioLevel = level
            )
        }
        try {
            audioTrack?.write(bytes, 0, bytes.size)
        } catch (_: Throwable) {
        }
    }

    private fun flushPlaybackTrack() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Throwable) {
        }
    }

    private fun startSilenceWatcher() {
        silenceWatchJob?.cancel()
        silenceWatchJob = scope.launch {
            while (isActive && isActiveSession.get()) {
                delay(1_000L)
                val awaitingConfirmation = confirmationManager.pendingRequest.value != null
                val mode = stateHolder.state.value.faceMode
                if (!awaitingConfirmation && mode != UltronFaceMode.SPEAKING) {
                    val elapsed = System.currentTimeMillis() - lastActivityAtMs.get()
                    if (elapsed >= UltronCoreConfig.SILENCE_TIMEOUT_MS) {
                        UltronLog.d("20s silence timeout reached, closing live channel")
                        stopSession()
                        break
                    }
                } else {
                    lastActivityAtMs.set(System.currentTimeMillis())
                }
            }
        }
    }

    private fun releaseAudioHardware() {
        try {
            echoCanceler?.release()
            noiseSuppressor?.release()
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Throwable) {
        }
        echoCanceler = null
        noiseSuppressor = null
        audioRecord = null

        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Throwable) {
        }
        audioTrack = null
    }

    private fun computeRms16Bit(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        val sampleCount = length / 2
        val shortBuffer = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val s = shortBuffer.get(i) / 32768.0
            sumSq += s * s
        }
        return sqrt(sumSq / sampleCount).toFloat()
    }
}
