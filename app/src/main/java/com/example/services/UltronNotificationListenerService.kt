package com.example.services

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.core.UltronLog
import java.util.concurrent.ConcurrentHashMap

data class CachedNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val canReply: Boolean,
    val replyAction: Notification.Action? = null
)

class UltronNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        refreshActiveNotifications()
        UltronLog.d("Notification listener connected")
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        cacheNotification(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        cachedNotifications.remove(sbn.key)
    }

    private fun refreshActiveNotifications() {
        try {
            activeNotifications?.forEach { cacheNotification(it) }
        } catch (_: Throwable) {
        }
    }

    private fun cacheNotification(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Safety filter: never store or expose OTPs / verification codes / passwords
        val combined = "$title $text".lowercase()
        if (combined.contains("otp") ||
            combined.contains("verification code") ||
            combined.contains("passcode") ||
            combined.contains("password") ||
            combined.contains("pin ")
        ) {
            return
        }

        val appName = try {
            val appInfo = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Throwable) {
            sbn.packageName
        }

        val replyAction = sbn.notification.actions?.firstOrNull { action ->
            action.remoteInputs?.isNotEmpty() == true
        }

        cachedNotifications[sbn.key] = CachedNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            appName = appName,
            title = title,
            text = text,
            timestamp = sbn.postTime,
            canReply = replyAction != null,
            replyAction = replyAction
        )
    }

    fun sendReply(notificationKey: String, message: String): Boolean {
        val target = cachedNotifications[notificationKey] ?: return false
        val action = target.replyAction ?: return false
        val remoteInputs = action.remoteInputs ?: return false
        if (remoteInputs.isEmpty()) return false

        val intent = Intent()
        val bundle = Bundle()
        for (ri in remoteInputs) {
            bundle.putCharSequence(ri.resultKey, message)
        }
        RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
        return try {
            action.actionIntent.send(this, 0, intent)
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    companion object {
        @Volatile
        var instance: UltronNotificationListenerService? = null
            private set

        private val cachedNotifications = ConcurrentHashMap<String, CachedNotification>()

        fun getRecentNotifications(): List<CachedNotification> {
            return cachedNotifications.values
                .sortedByDescending { it.timestamp }
                .take(20)
        }
    }
}
