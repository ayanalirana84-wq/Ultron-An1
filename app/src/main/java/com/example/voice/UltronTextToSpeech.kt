package com.example.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.core.UltronLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class UltronTextToSpeech(
    context: Context,
    private val scope: CoroutineScope,
    private val stateHolder: VoiceSessionStateHolder
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isReady = false
    private var pulseJob: Job? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (t: Throwable) {
            UltronLog.w("Speech engine initialization skipped: ${t.message}")
        }
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            isReady = false
            return
        }
        isReady = true
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
                startSpeakingPulse()
            }

            override fun onDone(utteranceId: String?) {
                finishSpeakingUi()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                finishSpeakingUi()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                finishSpeakingUi()
            }
        })
    }

    fun speak(text: String, voiceStyle: String = "Deep") {
        val clean = text.trim()
        if (!isReady || clean.isBlank()) return
        val engine = tts ?: return

        val hasUrduScript = clean.any { ch -> ch in '\u0600'..'\u06FF' }
        val targetLocale = if (hasUrduScript) Locale("ur", "PK") else Locale.US
        val langRes = engine.isLanguageAvailable(targetLocale)
        if (langRes >= TextToSpeech.LANG_AVAILABLE) {
            engine.language = targetLocale
        } else {
            engine.language = Locale.US
        }

        val pitch = when (voiceStyle) {
            "Deep" -> 0.86f
            "Warm" -> 0.98f
            "Crisp" -> 1.05f
            "Calm" -> 0.92f
            else -> 0.94f
        }
        engine.setPitch(pitch)
        engine.setSpeechRate(1.02f)

        val params = Bundle()
        engine.speak(clean.take(1500), TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
        finishSpeakingUi()
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
        isReady = false
    }

    private fun startSpeakingPulse() {
        pulseJob?.cancel()
        pulseJob = scope.launch(Dispatchers.Main) {
            var tick = 0
            while (isActive && _isSpeaking.value) {
                val level = 0.25f + 0.55f * ((tick % 5) / 4f)
                if (!stateHolder.state.value.isLiveConnected) {
                    stateHolder.update {
                        it.copy(
                            faceMode = UltronFaceMode.SPEAKING,
                            statusHeadline = "Speaking",
                            audioLevel = level
                        )
                    }
                }
                tick++
                delay(90)
            }
        }
    }

    private fun finishSpeakingUi() {
        pulseJob?.cancel()
        pulseJob = null
        _isSpeaking.value = false
        if (!stateHolder.state.value.isLiveConnected) {
            stateHolder.update {
                if (it.faceMode == UltronFaceMode.SPEAKING) {
                    it.copy(
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Standby",
                        audioLevel = 0f
                    )
                } else {
                    it
                }
            }
        }
    }
}
