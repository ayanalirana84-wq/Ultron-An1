package com.example.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings

data class AppSubTarget(
    val key: String,
    val aliases: List<String>,
    val deepLinkUri: String? = null,
    val intentAction: String? = null,
    val explicitActivity: String? = null,
    val uiAnchors: List<String> = emptyList()
)

data class AppCapability(
    val displayName: String,
    val candidatePackages: List<String>,
    val subTargets: List<AppSubTarget>,
    val commonAnchors: List<String> = emptyList(),
    val fallbackSearchHint: String? = null
)

class AppCapabilityRegistry(private val context: Context) {

    private val capabilities = listOf(
        AppCapability(
            displayName = "Files",
            candidatePackages = listOf(
                "com.google.android.apps.nbu.files",
                "com.android.documentsui",
                "com.google.android.documentsui",
                "com.sec.android.app.myfiles",
                "com.mi.android.globalFileexplorer",
                "com.coloros.filemanager"
            ),
            subTargets = listOf(
                AppSubTarget(
                    key = "home",
                    aliases = listOf("file manager home", "files home", "home", "browse"),
                    uiAnchors = listOf("Browse", "Internal storage", "Categories", "Recent")
                ),
                AppSubTarget(
                    key = "downloads",
                    aliases = listOf("downloads", "download folder"),
                    intentAction = "android.intent.action.VIEW_DOWNLOADS",
                    uiAnchors = listOf("Downloads", "Download")
                ),
                AppSubTarget(
                    key = "documents",
                    aliases = listOf("documents", "docs"),
                    uiAnchors = listOf("Documents", "Documents & other")
                )
            ),
            commonAnchors = listOf("Browse", "Search", "Internal storage", "Downloads"),
            fallbackSearchHint = "Search"
        ),
        AppCapability(
            displayName = "YouTube",
            candidatePackages = listOf("com.google.android.youtube"),
            subTargets = listOf(
                AppSubTarget(
                    key = "downloads",
                    aliases = listOf("youtube downloads", "downloads", "offline videos"),
                    deepLinkUri = "https://www.youtube.com/feed/downloads",
                    uiAnchors = listOf("Downloads", "You", "Library")
                ),
                AppSubTarget(
                    key = "library",
                    aliases = listOf("youtube library", "library", "you", "history", "playlists"),
                    deepLinkUri = "https://www.youtube.com/feed/library",
                    uiAnchors = listOf("You", "Library", "History", "Playlists")
                ),
                AppSubTarget(
                    key = "subscriptions",
                    aliases = listOf("subscriptions", "subs"),
                    deepLinkUri = "https://www.youtube.com/feed/subscriptions",
                    uiAnchors = listOf("Subscriptions")
                )
            ),
            commonAnchors = listOf("Home", "Shorts", "Subscriptions", "You", "Search"),
            fallbackSearchHint = "Search YouTube"
        ),
        AppCapability(
            displayName = "WhatsApp",
            candidatePackages = listOf("com.whatsapp", "com.whatsapp.w4b"),
            subTargets = listOf(
                AppSubTarget(
                    key = "chats",
                    aliases = listOf("chats", "messages", "home"),
                    uiAnchors = listOf("Chats", "Search")
                ),
                AppSubTarget(
                    key = "calls",
                    aliases = listOf("calls", "call log"),
                    uiAnchors = listOf("Calls")
                ),
                AppSubTarget(
                    key = "updates",
                    aliases = listOf("status", "updates"),
                    uiAnchors = listOf("Updates", "Status")
                )
            ),
            commonAnchors = listOf("Chats", "Updates", "Calls", "Search", "Send"),
            fallbackSearchHint = "Search"
        ),
        AppCapability(
            displayName = "Settings",
            candidatePackages = listOf("com.android.settings"),
            subTargets = listOf(
                AppSubTarget("wifi", listOf("wifi", "wi-fi", "internet"), intentAction = Settings.ACTION_WIFI_SETTINGS, uiAnchors = listOf("Wi-Fi", "Internet")),
                AppSubTarget("bluetooth", listOf("bluetooth", "bt"), intentAction = Settings.ACTION_BLUETOOTH_SETTINGS, uiAnchors = listOf("Bluetooth")),
                AppSubTarget("display", listOf("display", "brightness", "screen"), intentAction = Settings.ACTION_DISPLAY_SETTINGS, uiAnchors = listOf("Display")),
                AppSubTarget("sound", listOf("sound", "volume", "vibration"), intentAction = Settings.ACTION_SOUND_SETTINGS, uiAnchors = listOf("Sound")),
                AppSubTarget("battery", listOf("battery", "power"), intentAction = Intent.ACTION_POWER_USAGE_SUMMARY, uiAnchors = listOf("Battery")),
                AppSubTarget("apps", listOf("apps", "applications", "installed apps"), intentAction = Settings.ACTION_APPLICATION_SETTINGS, uiAnchors = listOf("Apps")),
                AppSubTarget("storage", listOf("storage", "space"), intentAction = Settings.ACTION_INTERNAL_STORAGE_SETTINGS, uiAnchors = listOf("Storage")),
                AppSubTarget("accessibility", listOf("accessibility"), intentAction = Settings.ACTION_ACCESSIBILITY_SETTINGS, uiAnchors = listOf("Accessibility"))
            ),
            commonAnchors = listOf("Search settings", "Network", "Connected devices", "Apps", "Battery"),
            fallbackSearchHint = "Search settings"
        ),
        AppCapability(
            displayName = "Chrome",
            candidatePackages = listOf("com.android.chrome", "com.chrome.beta", "org.mozilla.firefox", "com.sec.android.app.sbrowser"),
            subTargets = listOf(
                AppSubTarget("tabs", listOf("tabs", "open tabs"), uiAnchors = listOf("New tab", "Tabs")),
                AppSubTarget("downloads", listOf("chrome downloads", "downloads"), uiAnchors = listOf("Downloads"))
            ),
            commonAnchors = listOf("Search or type URL", "Home", "Tabs", "More options"),
            fallbackSearchHint = "Search or type URL"
        ),
        AppCapability(
            displayName = "Clock",
            candidatePackages = listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage", "com.android.deskclock"),
            subTargets = listOf(
                AppSubTarget("alarm", listOf("alarm", "alarms"), intentAction = AlarmClock.ACTION_SHOW_ALARMS, uiAnchors = listOf("Alarm")),
                AppSubTarget("timer", listOf("timer", "timers"), intentAction = AlarmClock.ACTION_SHOW_TIMERS, uiAnchors = listOf("Timer"))
            ),
            commonAnchors = listOf("Alarm", "Clock", "Timer", "Stopwatch")
        ),
        AppCapability(
            displayName = "Camera",
            candidatePackages = listOf("com.android.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.oplus.camera"),
            subTargets = listOf(
                AppSubTarget("photo", listOf("photo", "picture"), intentAction = MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                AppSubTarget("video", listOf("video", "record video"), intentAction = MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            ),
            commonAnchors = listOf("Shutter", "Video", "Photo")
        ),
        AppCapability(
            displayName = "Phone",
            candidatePackages = listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer"),
            subTargets = listOf(
                AppSubTarget("dial", listOf("dialer", "keypad", "call"), intentAction = Intent.ACTION_DIAL, uiAnchors = listOf("Recents", "Contacts", "Keypad"))
            ),
            commonAnchors = listOf("Recents", "Contacts", "Favorites", "Keypad")
        ),
        AppCapability(
            displayName = "Play Store",
            candidatePackages = listOf("com.android.vending"),
            subTargets = listOf(
                AppSubTarget("apps", listOf("store", "play store", "apps"), uiAnchors = listOf("Games", "Apps", "Search"))
            ),
            commonAnchors = listOf("Search", "Apps", "Games", "Install", "Update"),
            fallbackSearchHint = "Search apps"
        )
    )

    fun resolveInstalledPackage(appQuery: String): String? {
        val clean = appQuery.trim().lowercase()
        capabilities.firstOrNull { cap ->
            cap.displayName.lowercase() == clean ||
                clean.contains(cap.displayName.lowercase()) ||
                cap.candidatePackages.any { it.lowercase() == clean }
        }?.let { cap ->
            cap.candidatePackages.firstOrNull { isPackageInstalled(it) }?.let { return it }
        }

        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        return apps.firstOrNull {
            it.loadLabel(pm).toString().equals(clean, ignoreCase = true)
        }?.activityInfo?.packageName ?: apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase().contains(clean)
        }?.activityInfo?.packageName
    }

    fun findCapabilityForTarget(targetQuery: String, subScreen: String? = null): Pair<AppCapability?, AppSubTarget?> {
        val q = "$targetQuery ${subScreen.orEmpty()}".lowercase()
        val cap = capabilities.firstOrNull { c ->
            q.contains(c.displayName.lowercase()) ||
                c.candidatePackages.any { q.contains(it.lowercase()) }
        } ?: return Pair(null, null)

        val sub = cap.subTargets.firstOrNull { st ->
            st.aliases.any { alias -> q.contains(alias) } ||
                (!subScreen.isNullOrBlank() && st.key.equals(subScreen, ignoreCase = true))
        }
        return Pair(cap, sub)
    }

    fun buildTargetIntent(targetQuery: String, subScreen: String? = null, explicitPackage: String? = null): Intent? {
        val (cap, sub) = findCapabilityForTarget(targetQuery, subScreen)
        val pkg = explicitPackage?.takeIf { isPackageInstalled(it) }
            ?: cap?.candidatePackages?.firstOrNull { isPackageInstalled(it) }
            ?: resolveInstalledPackage(targetQuery)

        if (sub != null) {
            if (!sub.intentAction.isNullOrBlank()) {
                return Intent(sub.intentAction).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (!sub.deepLinkUri.isNullOrBlank()) {
                return Intent(Intent.ACTION_VIEW, Uri.parse(sub.deepLinkUri)).apply {
                    if (!pkg.isNullOrBlank()) setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        if (!pkg.isNullOrBlank()) {
            return context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return null
    }

    fun getUiAnchorsFor(packageName: String, subScreen: String? = null): List<String> {
        val cap = capabilities.firstOrNull { packageName in it.candidatePackages } ?: return emptyList()
        val sub = subScreen?.let { s ->
            cap.subTargets.firstOrNull { it.key.equals(s, ignoreCase = true) || it.aliases.any { a -> s.contains(a, true) } }
        }
        return (sub?.uiAnchors ?: emptyList()) + cap.commonAnchors
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
