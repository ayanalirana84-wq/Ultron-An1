package com.example.permissions

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.services.ShizukuController
import com.example.services.UltronAccessibilityService

enum class UltronPermissionKind(
    val title: String,
    val reason: String
) {
    MICROPHONE(
        title = "Microphone",
        reason = "Lets Ultron listen for the wake word \"Ultron\" on device and run live voice conversations."
    ),
    ACCESSIBILITY(
        title = "Accessibility control",
        reason = "Allows Ultron to read what is on screen and perform taps, typing, scrolling, and navigation when you ask."
    ),
    SHIZUKU(
        title = "Shizuku full control",
        reason = "Grants Ultron privileged device control for Wi-Fi, Bluetooth, mobile data, settings, force-stop, screenshots, and reliable taps."
    ),
    NOTIFICATIONS(
        title = "Notifications",
        reason = "Shows Ultron's active listening bar and lets Ultron read and reply to incoming messages when asked."
    ),
    ALL_FILES(
        title = "All files access",
        reason = "Lets Ultron search, read, create, rename, move, and edit files across your phone storage."
    ),
    DISPLAY_OVER_APPS(
        title = "Display over apps",
        reason = "Allows Ultron to show safety confirmation prompts immediately when acting from the background."
    ),
    CONTACTS_AND_PHONE(
        title = "Contacts and phone",
        reason = "Lets Ultron look up contacts by name, place phone calls, and send SMS messages after your confirmation."
    ),
    CAMERA(
        title = "Camera",
        reason = "Allows Ultron to toggle your phone flashlight and open the camera when you ask."
    ),
    IGNORE_BATTERY(
        title = "Ignore battery limits",
        reason = "Prevents Android from putting Ultron's wake-word listener to sleep in the background."
    ),
    DIGITAL_ASSISTANT(
        title = "Default digital assistant",
        reason = "Lets Android launch Ultron from your power button, corner swipe, or lockscreen assist gesture."
    )
}

data class PermissionStatusItem(
    val kind: UltronPermissionKind,
    val isGranted: Boolean
)

class PermissionManager(
    private val context: Context,
    private val shizukuController: ShizukuController
) {

    fun getAllStatuses(): List<PermissionStatusItem> {
        shizukuController.refreshState()
        return UltronPermissionKind.entries.map { kind ->
            PermissionStatusItem(kind = kind, isGranted = isGranted(kind))
        }
    }

    fun isGranted(kind: UltronPermissionKind): Boolean {
        return when (kind) {
            UltronPermissionKind.MICROPHONE -> hasPermission(Manifest.permission.RECORD_AUDIO)
            UltronPermissionKind.ACCESSIBILITY -> isAccessibilityServiceEnabled()
            UltronPermissionKind.SHIZUKU -> {
                val st = shizukuController.state.value
                st.isRunning && st.hasPermission
            }
            UltronPermissionKind.NOTIFICATIONS -> isNotificationsReady()
            UltronPermissionKind.ALL_FILES -> isAllFilesGranted()
            UltronPermissionKind.DISPLAY_OVER_APPS -> Settings.canDrawOverlays(context)
            UltronPermissionKind.CONTACTS_AND_PHONE -> {
                hasPermission(Manifest.permission.READ_CONTACTS) &&
                    hasPermission(Manifest.permission.CALL_PHONE) &&
                    hasPermission(Manifest.permission.SEND_SMS)
            }
            UltronPermissionKind.CAMERA -> hasPermission(Manifest.permission.CAMERA)
            UltronPermissionKind.IGNORE_BATTERY -> isIgnoringBatteryOptimizations()
            UltronPermissionKind.DIGITAL_ASSISTANT -> isDigitalAssistantEnabled()
        }
    }

    fun requestShizuku(): String = shizukuController.requestOrOpenShizuku()

    fun isNotificationPostGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun isNotificationListenerEnabled(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    private fun isNotificationsReady(): Boolean {
        return isNotificationPostGranted() && isNotificationListenerEnabled()
    }

    fun isAllFilesGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isDigitalAssistantEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                return true
            }
        }
        val currentAssistant = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
        }.getOrNull().orEmpty()
        return currentAssistant.contains(context.packageName, ignoreCase = true)
    }

    fun buildDigitalAssistantRoleIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                return rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
            }
        }
        return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponent = ComponentName(context, UltronAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expectedComponent, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    fun buildSettingsIntent(kind: UltronPermissionKind): Intent {
        val packageUri = Uri.parse("package:${context.packageName}")
        val intent = when (kind) {
            UltronPermissionKind.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            UltronPermissionKind.SHIZUKU -> {
                context.packageManager.getLaunchIntentForPackage(ShizukuController.SHIZUKU_PACKAGE)
                    ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            }
            UltronPermissionKind.NOTIFICATIONS -> {
                if (!isNotificationPostGranted()) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                } else {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                }
            }
            UltronPermissionKind.ALL_FILES -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                }
            }
            UltronPermissionKind.DISPLAY_OVER_APPS -> {
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
            }
            UltronPermissionKind.IGNORE_BATTERY -> {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)
            }
            UltronPermissionKind.DIGITAL_ASSISTANT -> {
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            }
            UltronPermissionKind.MICROPHONE,
            UltronPermissionKind.CONTACTS_AND_PHONE,
            UltronPermissionKind.CAMERA -> {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            }
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }
}
