package com.example.voice

import android.content.Context
import android.content.Intent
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
 * Runs SpeechRecognizer on the main looper with offline preference so no cloud audio quota
 * is consumed until the wake word is detected.
 */
class OnDeviceWakeWordDetector(
    private val context: Context,
    private val onWakeWordDetected: () -> Unit,
    private val onUnavailable: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var shouldRun = false

    fun start() {
        mainHandler.post {
            shouldRun = true
            startCycle()
        }
    }

    fun stop() {
        mainHandler.post {
            shouldRun = false
            isListening = false
            destroyRecognizer()
        }
    }

    private fun startCycle() {
        if (!shouldRun || isListening) return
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
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        shouldRun = false
                        onUnavailable("Microphone permission needed")
                        return
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 600L
                    else -> 350L
                }
                mainHandler.postDelayed({ startCycle() }, delayMs)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                if (handleMatch(results)) return
                if (shouldRun) mainHandler.postDelayed({ startCycle() }, 250L)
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
        } catch (t: Throwable) {
            UltronLog.w("Wake listener could not start")
            isListening = false
            onUnavailable("Tap the orb to talk")
        }
    }

    private fun handleMatch(bundle: Bundle?): Boolean {
        val matches = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val detected = matches.any { text -> containsWakeWord(text) }
        if (detected) {
            UltronLog.d("Wake word detected on device")
            shouldRun = false
            isListening = false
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
    }
}
