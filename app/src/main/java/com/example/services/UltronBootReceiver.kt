package com.example.services

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.UltronApp
import com.example.core.UltronLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores Ultron's wake-word standby after device boot, app update, or user unlock
 * whenever wake word is enabled and microphone + access key are configured.
 */
class UltronBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) {
            return
        }

        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) return

        val app = context.applicationContext as? UltronApp ?: return
        if (!app.keystoreVault.hasCoreAccessKey()) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val settings = app.preferences.currentSettings()
                if (settings.wakeWordEnabled) {
                    runCatching {
                        UltronVoiceService.startStandby(context)
                        UltronLog.d("Restored wake-word standby after $action")
                    }.onFailure {
                        UltronLog.w("Deferred standby start after $action")
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
