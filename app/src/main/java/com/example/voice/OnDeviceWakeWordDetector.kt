package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.core.UltronLog

/**
 * On-device wake word detector for "Ultron".
 * - Uses on-device SpeechRecognizer when available so no cloud audio quota is used on standby.
 * - Automatically yields and releases the microphone whenever a phone/VoIP call or another app
 *   holds an active microphone recording, and seamlessly resumes standby once the mic is free.
 */
class OnDeviceWakeWordDetector(
    private val context: Context,
    private val onWakeWordDetected: () -> Unit,
    private val onUnavailable: (String) -> Unit,
    private val onMicYieldChanged: (Boolean) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var shouldRun = false
    private var isPausedForExternalMic = false
    private var callbackRegistered = false
    private var lastExternalMicPollScheduled = false

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val activeConfigs = configs.orEmpty()
            mainHandler.post {
                handleAudioEnvironmentChanged(activeConfigs)
            }
        }
    }

    private val micRecoveryRunnable = object : Runnable {
        override fun run() {
            lastExternalMicPollScheduled = false
            if (!shouldRun || !isPausedForExternalMic) return
            if (isExternalMicBusy()) {
                scheduleExternalMicPoll()
            } else {
                resumeAfterExternalMicFree()
            }
        }
    }

    fun start() {
        mainHandler.post {
            shouldRun = true
            registerAudioCallback()
            if (isExternalMicBusy()) {
                enterExternalMicYieldState()
            } else {
                isPausedForExternalMic = false
                startCycle()
            }
        }
    }

    fun stop() {
        mainHandler.post {
            shouldRun = false
            isListening = false
            isPausedForExternalMic = false
            mainHandler.removeCallbacks(micRecoveryRunnable)
            lastExternalMicPollScheduled = false
            unregisterAudioCallback()
            destroyRecognizer()
        }
    }

    /**
     * Re-checks standby health (e.g. on screen-on / unlock) and restarts the recognizer
     * if OEM power rules stopped it while standby is supposed to remain active.
     */
    fun ensureActiveIfStandby() {
        mainHandler.post {
            if (!shouldRun) return@post
            if (isExternalMicBusy()) {
                if (!isPausedForExternalMic) enterExternalMicYieldState()
            } else if (isPausedForExternalMic) {
                resumeAfterExternalMicFree()
            } else if (!isListening && recognizer == null) {
                startCycle()
            }
        }
    }

    private fun registerAudioCallback() {
        if (callbackRegistered) return
        runCatching {
            audioManager?.registerAudioRecordingCallback(recordingCallback, mainHandler)
            callbackRegistered = true
        }
    }

    private fun unregisterAudioCallback() {
        if (!callbackRegistered) return
        runCatching {
            audioManager?.unregisterAudioRecordingCallback(recordingCallback)
        }
        callbackRegistered = false
    }

    private fun handleAudioEnvironmentChanged(configs: List<AudioRecordingConfiguration>) {
        if (!shouldRun) return
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        val callOrVoip = isCallOrCommunicationMode(mode)

        // When paused or not actively listening with our recognizer, any active recording belongs
        // to another app — stay yielded until all external recordings clear.
        val externalRec = (!isListening || isPausedForExternalMic) && configs.isNotEmpty()
        if (shouldYieldMicrophone(mode, externalRec)) {
            if (!isPausedForExternalMic) {
                enterExternalMicYieldState()
            }
        } else if (isPausedForExternalMic && !callOrVoip && configs.isEmpty()) {
            resumeAfterExternalMicFree()
        }
    }

    private fun isExternalMicBusy(): Boolean {
        val am = audioManager ?: return false
        val mode = am.mode
        val configs = runCatching { am.activeRecordingConfigurations }.getOrElse { emptyList() }
        val externalRec = (!isListening || isPausedForExternalMic) && configs.isNotEmpty()
        return shouldYieldMicrophone(mode, externalRec)
    }

    private fun enterExternalMicYieldState() {
        isPausedForExternalMic = true
        isListening = false
        destroyRecognizer()
        UltronLog.d("Wake detector paused — mic in use by call or another app")
        onMicYieldChanged(true)
        scheduleExternalMicPoll()
    }

    private fun resumeAfterExternalMicFree() {
        if (!shouldRun || !isPausedForExternalMic) return
        isPausedForExternalMic = false
        mainHandler.removeCallbacks(micRecoveryRunnable)
        lastExternalMicPollScheduled = false
        UltronLog.d("Mic free again — resuming wake-word standby")
        onMicYieldChanged(false)
        mainHandler.postDelayed({
            if (shouldRun && !isPausedForExternalMic) {
                startCycle()
            }
        }, 700L)
    }

    private fun scheduleExternalMicPoll() {
        if (lastExternalMicPollScheduled) return
        lastExternalMicPollScheduled = true
        mainHandler.postDelayed(micRecoveryRunnable, 1500L)
    }

    private fun startCycle() {
        if (!shouldRun || isListening || isPausedForExternalMic) return
        if (isExternalMicBusy()) {
            enterExternalMicYieldState()
            return
        }

        val available = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context) ||
                SpeechRecognizer.isRecognitionAvailable(context)
        } else {
            SpeechRecognizer.isRecognitionAvailable(context)
        }
        if (!available) {
            onUnavailable("Tap the orb to talk")
            return
        }

        destroyRecognizer()
        val sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                isListening = false
            }

            override fun onError(error: Int) {
                isListening = false
                if (!shouldRun) return
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    shouldRun = false
                    onUnavailable("Microphone permission needed")
                    return
                }
                val isMicConflict = error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                if (isMicConflict && isExternalMicBusy()) {
                    enterExternalMicYieldState()
                    return
                }
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 800L
                    SpeechRecognizer.ERROR_AUDIO -> 900L
                    else -> 350L
                }
                mainHandler.postDelayed({ startCycle() }, delayMs)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                if (handleMatch(results)) return
                if (shouldRun && !isPausedForExternalMic) {
                    mainHandler.postDelayed({ startCycle() }, 250L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                handleMatch(partialResults)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            sr.startListening(intent)
        } catch (_: Throwable) {
            UltronLog.w("Wake listener could not start")
            isListening = false
            if (isExternalMicBusy()) {
                enterExternalMicYieldState()
            } else {
                onUnavailable("Tap the orb to talk")
            }
        }
    }

    private fun handleMatch(bundle: Bundle?): Boolean {
        val matches = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val detected = matches.any { text -> containsWakeWord(text) }
        if (detected) {
            UltronLog.d("Wake word detected on device")
            shouldRun = false
            isListening = false
            isPausedForExternalMic = false
            unregisterAudioCallback()
            destroyRecognizer()
            onWakeWordDetected()
            return true
        }
        return false
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Throwable) {
        } finally {
            recognizer = null
        }
    }

    companion object {
        private val WAKE_VARIANTS = listOf(
            "ultron", "altron", "oltron", "ultran", "ultram", "iltron", "eltron"
        )

        fun containsWakeWord(text: String): Boolean {
            val normalized = text.lowercase()
            return WAKE_VARIANTS.any { variant -> normalized.contains(variant) }
        }

        fun isCallOrCommunicationMode(audioMode: Int): Boolean {
            return audioMode == AudioManager.MODE_IN_CALL ||
                audioMode == AudioManager.MODE_IN_COMMUNICATION ||
                audioMode == AudioManager.MODE_RINGTONE
        }

        fun shouldYieldMicrophone(audioMode: Int, hasExternalRecording: Boolean): Boolean {
            return isCallOrCommunicationMode(audioMode) || hasExternalRecording
        }
    }
}
