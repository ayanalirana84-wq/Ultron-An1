package com.example.tools

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.util.Locale

class DeviceInfoProvider(private val context: Context) {

    fun getDeviceSummary(): Map<String, Any> {
        val battery = getBatteryInfo()
        val storage = getStorageInfo()
        val ram = getRamInfo()
        val network = getNetworkInfo()
        val apps = getInstalledLaunchableApps()

        return mapOf(
            "battery" to battery,
            "storage" to storage,
            "ram" to ram,
            "network" to network,
            "installed_app_count" to apps.size,
            "sample_installed_apps" to apps.take(40)
        )
    }

    fun getBatteryInfo(): Map<String, Any> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return mapOf(
            "level_percent" to pct,
            "is_charging" to charging
        )
    }

    fun getStorageInfo(): Map<String, Any> {
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalGb = (stat.totalBytes / (1024.0 * 1024.0 * 1024.0))
        val freeGb = (stat.availableBytes / (1024.0 * 1024.0 * 1024.0))
        return mapOf(
            "total_gb" to String.format(Locale.US, "%.1f", totalGb),
            "free_gb" to String.format(Locale.US, "%.1f", freeGb)
        )
    }

    fun getRamInfo(): Map<String, Any> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val freeGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        return mapOf(
            "total_gb" to String.format(Locale.US, "%.1f", totalGb),
            "available_gb" to String.format(Locale.US, "%.1f", freeGb),
            "low_memory" to memInfo.lowMemory
        )
    }

    fun getNetworkInfo(): Map<String, Any> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork
        val caps = if (active != null) cm.getNetworkCapabilities(active) else null
        val type = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return mapOf(
            "connected" to (caps != null),
            "type" to type,
            "internet_validated" to validated
        )
    }

    fun getInstalledLaunchableApps(): List<String> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        return resolveInfos
            .mapNotNull { it.loadLabel(pm)?.toString() }
            .distinct()
            .sorted()
    }
}
