package com.example.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.UltronApp
import com.example.UltronAssistOverlayActivity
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
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenReceiverRegistered = false
    @Volatile
    private var isExplicitShutdown = false
    @Volatile
    private var isWakeWordEnabledCached = true

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON ||
                action == Intent.ACTION_USER_PRESENT ||
                action == Intent.ACTION_SCREEN_OFF
            ) {
                if (!app.voiceStateHolder.state.value.isLiveConnected) {
                    wakeWordDetector.ensureActiveIfStandby()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as UltronApp
        createNotificationChannel()
        registerScreenStateReceiver()

        wakeWordDetector = OnDeviceWakeWordDetector(
            context = this,
            onWakeWordDetected = {
                onWakeTriggeredFromStandby()
            },
            onUnavailable = { fallbackHint ->
                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Standby",
                        transcriptLine = fallbackHint
                    )
                }
            },
            onMicYieldChanged = { yielded ->
                if (!app.voiceStateHolder.state.value.isLiveConnected) {
                    app.voiceStateHolder.update {
                        if (yielded) {
                            it.copy(
                                faceMode = UltronFaceMode.IDLE,
                                statusHeadline = "Mic Yielded",
                                transcriptLine = getString(R.string.mic_yielded_status)
                            )
                        } else {
                            it.copy(
                                faceMode = UltronFaceMode.IDLE,
                                statusHeadline = "Standby",
                                transcriptLine = "Say \"Ultron\" or tap to speak"
                            )
                        }
                    }
                }
            }
        )

        liveClient = LiveVoiceSessionClient(
            context = this,
            scope = serviceScope,
            stateHolder = app.voiceStateHolder,
            memoryRepository = app.memoryRepository,
            preferences = app.preferences,
            toolExecutor = app.toolExecutor,
            confirmationManager = app.confirmationManager,
            onSessionEnded = {
                releaseTransientWakeLock()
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
            ACTION_WAKE_NOW -> {
                isExplicitShutdown = false
                activateLiveSession()
            }
            ACTION_STOP_LIVE -> {
                isExplicitShutdown = false
                liveClient.stopSession()
            }
            ACTION_SHUTDOWN -> {
                isExplicitShutdown = true
                wakeWordDetector.stop()
                liveClient.stopSession()
                releaseTransientWakeLock()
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
                isExplicitShutdown = false
                serviceScope.launch {
                    val settings = app.preferences.currentSettings()
                    isWakeWordEnabledCached = settings.wakeWordEnabled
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

    @SuppressLint("WakelockTimeout")
    private fun onWakeTriggeredFromStandby() {
        acquireTransientWakeLock()
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        val screenOffOrLocked = (pm != null && !pm.isInteractive) || (km != null && km.isKeyguardLocked)
        if (screenOffOrLocked && (Settings.canDrawOverlays(this) || app.permissionManager.isDigitalAssistantEnabled())) {
            val launchIntent = Intent(this, UltronAssistOverlayActivity::class.java).apply {
                action = Intent.ACTION_ASSIST
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            runCatching { startActivity(launchIntent) }
        }
        activateLiveSession()
    }

    private fun acquireTransientWakeLock() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Ultron::WakeTrigger"
                ).apply { setReferenceCounted(false) }
            }
            wakeLock?.acquire(10_000L)
        }
    }

    private fun releaseTransientWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isExplicitShutdown &&
            isWakeWordEnabledCached &&
            hasMicPermission() &&
            app.keystoreVault.hasCoreAccessKey()
        ) {
            scheduleStandbyRestart()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun scheduleStandbyRestart() {
        runCatching {
            val restartIntent = Intent(applicationContext, UltronVoiceService::class.java).apply {
                action = ACTION_START_STANDBY
            }
            val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(applicationContext, 4209, restartIntent, flags)
            } else {
                PendingIntent.getService(applicationContext, 4209, restartIntent, flags)
            }
            val am = getSystemService(AlarmManager::class.java) ?: return
            val triggerAt = SystemClock.elapsedRealtime() + 1200L
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
        }
    }

    override fun onDestroy() {
        UltronLog.d("Voice service stopping")
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenReceiverRegistered = false
        }
        wakeWordDetector.stop()
        liveClient.stopSession()
        releaseTransientWakeLock()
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
