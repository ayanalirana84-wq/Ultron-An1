package com.example.services

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.UltronApp
import com.example.core.UltronLog
import com.example.voice.LiveVoiceSessionClient
import com.example.voice.OnDeviceWakeWordDetector
import com.example.voice.UltronFaceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class UltronVoiceService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var app: UltronApp
    private lateinit var wakeWordDetector: OnDeviceWakeWordDetector
    private lateinit var liveClient: LiveVoiceSessionClient

    override fun onCreate() {
        super.onCreate()
        app = application as UltronApp
        createNotificationChannel()

        wakeWordDetector = OnDeviceWakeWordDetector(
            context = this,
            onWakeWordDetected = {
                activateLiveSession()
            },
            onUnavailable = { fallbackHint ->
                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Standby",
                        transcriptLine = fallbackHint
                    )
                }
            }
        )

        liveClient = LiveVoiceSessionClient(
            scope = serviceScope,
            stateHolder = app.voiceStateHolder,
            memoryRepository = app.memoryRepository,
            preferences = app.preferences,
            toolExecutor = app.toolExecutor,
            confirmationManager = app.confirmationManager,
            onSessionEnded = {
                serviceScope.launch {
                    val settings = app.preferences.currentSettings()
                    if (settings.wakeWordEnabled && hasMicPermission()) {
                        startWakeWordStandby()
                    }
                }
            }
        )

        serviceScope.launch {
            app.voiceStateHolder.state.collectLatest { ui ->
                updateNotification(ui.statusHeadline, ui.transcriptLine)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        app.voiceStateHolder.update { it.copy(isServiceActive = true) }

        when (intent?.action) {
            ACTION_WAKE_NOW -> activateLiveSession()
            ACTION_STOP_LIVE -> {
                liveClient.stopSession()
            }
            ACTION_SHUTDOWN -> {
                wakeWordDetector.stop()
                liveClient.stopSession()
                app.voiceStateHolder.update {
                    it.copy(
                        isServiceActive = false,
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Paused",
                        transcriptLine = "Tap to start listening"
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                serviceScope.launch {
                    val settings = app.preferences.currentSettings()
                    if (settings.wakeWordEnabled && hasMicPermission()) {
                        startWakeWordStandby()
                    } else {
                        app.voiceStateHolder.update {
                            it.copy(
                                faceMode = UltronFaceMode.IDLE,
                                statusHeadline = "Standby",
                                transcriptLine = "Tap the orb to speak"
                            )
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startWakeWordStandby() {
        if (!hasMicPermission()) return
        app.voiceStateHolder.update {
            it.copy(
                faceMode = UltronFaceMode.IDLE,
                statusHeadline = "Standby",
                transcriptLine = "Say \"Ultron\" or tap to speak"
            )
        }
        wakeWordDetector.start()
    }

    private fun activateLiveSession() {
        if (!hasMicPermission()) {
            app.voiceStateHolder.update {
                it.copy(noticeMessage = "Microphone permission is needed to listen.")
            }
            return
        }
        val key = app.keystoreVault.getCoreAccessKey()
        if (key.isNullOrBlank()) {
            app.voiceStateHolder.update {
                it.copy(noticeMessage = "Add your Core access key in Settings first.")
            }
            return
        }
        wakeWordDetector.stop()
        liveClient.startSession(key)
    }

    private fun ensureForeground() {
        val notification = buildNotification("Standby", "Say \"Ultron\" to wake")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, subtitle: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
    }

    private fun buildNotification(status: String, detail: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, UltronVoiceService::class.java).apply { action = ACTION_SHUTDOWN },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("Ultron • $status")
            .setContentText(detail.take(80))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.voice_channel_description)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        UltronLog.d("Voice service stopping")
        wakeWordDetector.stop()
        liveClient.stopSession()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "ultron_voice_channel"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START_STANDBY = "com.example.action.START_STANDBY"
        const val ACTION_WAKE_NOW = "com.example.action.WAKE_NOW"
        const val ACTION_STOP_LIVE = "com.example.action.STOP_LIVE"
        const val ACTION_SHUTDOWN = "com.example.action.SHUTDOWN"

        fun startStandby(context: Context) {
            sendAction(context, ACTION_START_STANDBY)
        }

        fun wakeNow(context: Context) {
            sendAction(context, ACTION_WAKE_NOW)
        }

        fun stopLiveSession(context: Context) {
            sendAction(context, ACTION_STOP_LIVE)
        }

        fun shutdown(context: Context) {
            val intent = Intent(context, UltronVoiceService::class.java).apply {
                action = ACTION_SHUTDOWN
            }
            context.startService(intent)
        }

        private fun sendAction(context: Context, actionName: String) {
            val intent = Intent(context, UltronVoiceService::class.java).apply {
                action = actionName
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
