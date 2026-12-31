package com.example.services

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.view.LayoutInflater
import android.view.View
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.UltronApp
import com.example.core.UltronLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Registers Ultron as an Android Digital Assistant (VoiceInteractionService).
 * When selected as the system's Default Digital Assistant, Android keeps this service
 * bound and grants background assist privileges.
 */
class UltronVoiceInteractionService : VoiceInteractionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onReady() {
        super.onReady()
        UltronLog.d("Digital assistant service ready")
        val app = application as? UltronApp ?: return
        scope.launch {
            val settings = app.preferences.currentSettings()
            val hasMic = ContextCompat.checkSelfPermission(
                this@UltronVoiceInteractionService,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (settings.wakeWordEnabled && hasMic && app.keystoreVault.hasCoreAccessKey()) {
                runCatching {
                    UltronVoiceService.startStandby(this@UltronVoiceInteractionService)
                }.onFailure {
                    UltronLog.w("Standby launch from assistant service deferred")
                }
            }
        }
    }

    override fun onShutdown() {
        scope.cancel()
        super.onShutdown()
    }
}

class UltronVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return UltronVoiceInteractionSession(this)
    }
}

class UltronVoiceInteractionSession(
    private val hostContext: Context
) : VoiceInteractionSession(hostContext) {

    override fun onCreateContentView(): View {
        return View(hostContext)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        UltronLog.d("Digital assistant session triggered (flags=$showFlags)")

        val app = hostContext.applicationContext as? UltronApp
        val hasMic = ContextCompat.checkSelfPermission(
            hostContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (app != null && hasMic && app.keystoreVault.hasCoreAccessKey()) {
            runCatching { UltronVoiceService.wakeNow(hostContext) }
        }

        val launchIntent = Intent(hostContext, MainActivity::class.java).apply {
            action = Intent.ACTION_ASSIST
            putExtra(MainActivity.EXTRA_FROM_ASSIST, true)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching {
            hostContext.startActivity(launchIntent)
        }.onFailure {
            UltronLog.w("Could not open assistant activity directly")
        }

        // Hide the lightweight system overlay so Ultron's full orb & conversation UI stays interactive.
        runCatching { hide() }
    }
}
