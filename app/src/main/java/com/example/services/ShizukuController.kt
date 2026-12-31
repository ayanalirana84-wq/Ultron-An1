package com.example.services

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.IBinder
import android.view.KeyEvent
import com.example.BuildConfig
import com.example.core.UltronLog
import com.example.shizuku.IUltronShellService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import rikka.shizuku.Shizuku
import java.io.StringReader

data class ShizukuConnectionState(
    val isInstalled: Boolean = false,
    val isRunning: Boolean = false,
    val hasPermission: Boolean = false,
    val isServiceBound: Boolean = false,
    val privilegeUid: Int = -1
) {
    val isReady: Boolean
        get() = isRunning && hasPermission && isServiceBound

    val statusLabel: String
        get() = when {
            isReady -> if (privilegeUid == 0) "Root" else "Connected"
            !isInstalled -> "Install"
            !isRunning -> "Stopped"
            !hasPermission -> "Allow"
            else -> "Binding"
        }
}

data class ShellExecResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

class ShizukuController(private val context: Context) {

    private val _state = MutableStateFlow(ShizukuConnectionState())
    val state: StateFlow<ShizukuConnectionState> = _state.asStateFlow()

    @Volatile
    private var shellService: IUltronShellService? = null
    private var isBindAttemptActive = false

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, UltronShizukuUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("ultron_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            isBindAttemptActive = false
            if (service != null && service.pingBinder()) {
                val stub = IUltronShellService.Stub.asInterface(service)
                shellService = stub
                val uid = try {
                    stub.uid
                } catch (_: Throwable) {
                    -1
                }
                UltronLog.d("Shizuku shell connected uid=$uid")
                refreshState(bound = true, uid = uid)
            } else {
                shellService = null
                refreshState(bound = false, uid = -1)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBindAttemptActive = false
            shellService = null
            UltronLog.w("Shizuku shell disconnected")
            refreshState(bound = false, uid = -1)
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        UltronLog.d("Shizuku binder received")
        refreshState()
        bindIfReady()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        UltronLog.w("Shizuku binder dead")
        shellService = null
        isBindAttemptActive = false
        refreshState(bound = false, uid = -1)
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                UltronLog.d("Shizuku permission result granted=$granted")
                refreshState()
                if (granted) {
                    bindIfReady()
                }
            }
        }

    init {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
        }
        refreshState()
        bindIfReady()
    }

    fun refreshState(
        bound: Boolean = shellService?.asBinder()?.pingBinder() == true,
        uid: Int = _state.value.privilegeUid
    ) {
        val installed = isShizukuInstalled()
        val running = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        val permitted = if (running) {
            try {
                if (Shizuku.isPreV11()) false
                else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }
        } else {
            false
        }
        val resolvedUid = if (running && permitted && uid < 0) {
            try {
                Shizuku.getUid()
            } catch (_: Throwable) {
                -1
            }
        } else {
            uid
        }
        _state.value = ShizukuConnectionState(
            isInstalled = installed,
            isRunning = running,
            hasPermission = permitted,
            isServiceBound = bound && running && permitted,
            privilegeUid = resolvedUid
        )
    }

    fun requestOrOpenShizuku(): String {
        refreshState()
        val current = _state.value
        if (!current.isInstalled) {
            openShizukuInstallPage()
            return "Opened Shizuku install page."
        }
        if (!current.isRunning) {
            openShizukuApp()
            return "Opened Shizuku app. Start the Shizuku service, then return."
        }
        if (!current.hasPermission) {
            return try {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
                "Requested Shizuku authorization."
            } catch (_: Throwable) {
                openShizukuApp()
                "Opened Shizuku app to authorize Ultron."
            }
        }
        bindIfReady()
        return "Shizuku is connected."
    }

    fun bindIfReady() {
        refreshState()
        val current = _state.value
        if (!current.isRunning || !current.hasPermission) return
        if (shellService?.asBinder()?.pingBinder() == true || isBindAttemptActive) return
        try {
            isBindAttemptActive = true
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (t: Throwable) {
            isBindAttemptActive = false
            UltronLog.e("Shizuku bind failed", t)
        }
    }

    suspend fun execShell(command: String): Result<ShellExecResult> = withContext(Dispatchers.IO) {
        refreshState()
        val current = _state.value
        if (!current.isRunning) {
            return@withContext Result.failure(IllegalStateException("Shizuku service is not running."))
        }
        if (!current.hasPermission) {
            return@withContext Result.failure(IllegalStateException("Shizuku permission is not granted."))
        }
        var svc = shellService
        if (svc == null || !svc.asBinder().pingBinder()) {
            bindIfReady()
            repeat(15) {
                kotlinx.coroutines.delay(100)
                svc = shellService
                if (svc != null && svc!!.asBinder().pingBinder()) return@repeat
            }
        }
        val activeSvc = svc
            ?: return@withContext Result.failure(IllegalStateException("Shizuku shell is still connecting. Try again."))

        runCatching {
            val rawJson = activeSvc.execCommand(command)
            val json = JSONObject(rawJson)
            ShellExecResult(
                exitCode = json.optInt("exit_code", -1),
                stdout = json.optString("stdout", ""),
                stderr = json.optString("stderr", "")
            )
        }
    }

    /**
     * Reads the live Android UI hierarchy via uiautomator XML dump over Shizuku.
     * Acts as a full-screen fallback whenever Accessibility isn't running or hides nodes.
     */
    suspend fun dumpScreenNodes(maxNodes: Int = 100): Pair<String, List<ScreenNodeSnapshot>> {
        if (!state.value.isReady) return Pair("unknown", emptyList())
        val dumpRes = execShell("uiautomator dump /data/local/tmp/ultron_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/ultron_ui.xml")
        val xml = dumpRes.getOrNull()?.stdout.orEmpty()
        if (!xml.contains("<hierarchy")) return Pair("unknown", emptyList())
        return parseUiAutomatorXml(xml, maxNodes)
    }

    suspend fun tapByTextOrIndex(query: String?, index: Int?): Boolean {
        val (_, nodes) = dumpScreenNodes()
        val target = UltronAccessibilityService.findBestMatchingNode(nodes, query, index) ?: return false
        val cx = target.bounds.centerX()
        val cy = target.bounds.centerY()
        if (cx <= 0 || cy <= 0) return false
        return inputTap(cx, cy).getOrNull()?.isSuccess == true
    }

    suspend fun longPressByTextOrIndex(query: String?, index: Int?): Boolean {
        val (_, nodes) = dumpScreenNodes()
        val target = UltronAccessibilityService.findBestMatchingNode(nodes, query, index) ?: return false
        val cx = target.bounds.centerX()
        val cy = target.bounds.centerY()
        if (cx <= 0 || cy <= 0) return false
        return inputLongPress(cx, cy).getOrNull()?.isSuccess == true
    }

    suspend fun inputTap(x: Int, y: Int): Result<ShellExecResult> =
        execShell("input tap $x $y")

    suspend fun inputLongPress(x: Int, y: Int, durationMs: Int = 680): Result<ShellExecResult> =
        execShell("input swipe $x $y $x $y $durationMs")

    suspend fun inputSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 260): Result<ShellExecResult> =
        execShell("input swipe $x1 $y1 $x2 $y2 $durationMs")

    suspend fun inputKeyEvent(keyCode: Int): Result<ShellExecResult> =
        execShell("input keyevent $keyCode")

    suspend fun inputKeyName(keyName: String): Result<ShellExecResult> {
        val code = when (keyName.lowercase().trim()) {
            "home" -> KeyEvent.KEYCODE_HOME
            "back" -> KeyEvent.KEYCODE_BACK
            "enter", "submit", "send" -> KeyEvent.KEYCODE_ENTER
            "recents", "overview", "switch" -> KeyEvent.KEYCODE_APP_SWITCH
            "power" -> KeyEvent.KEYCODE_POWER
            "volume_up" -> KeyEvent.KEYCODE_VOLUME_UP
            "volume_down" -> KeyEvent.KEYCODE_VOLUME_DOWN
            "mute" -> KeyEvent.KEYCODE_VOLUME_MUTE
            "play_pause", "media_play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "del", "backspace" -> KeyEvent.KEYCODE_DEL
            "tab" -> KeyEvent.KEYCODE_TAB
            "notifications" -> return execShell("cmd statusbar expand-notifications")
            "quick_settings" -> return execShell("cmd statusbar expand-settings")
            else -> keyName.toIntOrNull() ?: KeyEvent.KEYCODE_UNKNOWN
        }
        if (code == KeyEvent.KEYCODE_UNKNOWN) {
            return Result.failure(IllegalArgumentException("Unknown key '$keyName'"))
        }
        return inputKeyEvent(code)
    }

    suspend fun inputText(text: String, pressEnter: Boolean = false): Result<ShellExecResult> {
        val escaped = text
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("'", "'\"'\"'")
            .replace(" ", "%s")
        val cmd = if (pressEnter) {
            "input text '$escaped' && input keyevent ${KeyEvent.KEYCODE_ENTER}"
        } else {
            "input text '$escaped'"
        }
        return execShell(cmd)
    }

    suspend fun getForegroundApp(): Result<String> {
        val res = execShell("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -n 2")
        return res.map { it.stdout.ifBlank { "unknown" } }
    }

    suspend fun launchPackage(packageName: String): Result<ShellExecResult> {
        val pkg = sanitizeArg(packageName)
        return execShell("monkey -p $pkg -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $pkg")
    }

    suspend fun launchUriOrActivity(uriOrComponent: String): Result<ShellExecResult> {
        val safe = uriOrComponent.replace("'", "")
        return if (safe.contains("/")) {
            execShell("am start -n '$safe'")
        } else {
            execShell("am start -a android.intent.action.VIEW -d '$safe'")
        }
    }

    suspend fun listInstalledApps(thirdPartyOnly: Boolean = true): Result<List<String>> {
        val flag = if (thirdPartyOnly) "-3" else ""
        return execShell("pm list packages $flag").map { res ->
            res.stdout.lineSequence()
                .map { it.removePrefix("package:").trim() }
                .filter { it.isNotBlank() }
                .sorted()
                .toList()
        }
    }

    suspend fun setWifiEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("svc wifi ${if (enabled) "enable" else "disable"}")

    suspend fun setMobileDataEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("svc data ${if (enabled) "enable" else "disable"}")

    suspend fun setBluetoothEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("cmd bluetooth_manager ${if (enabled) "enable" else "disable"} || svc bluetooth ${if (enabled) "enable" else "disable"}")

    suspend fun setNfcEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("svc nfc ${if (enabled) "enable" else "disable"}")

    suspend fun setAirplaneMode(enabled: Boolean): Result<ShellExecResult> =
        execShell("cmd connectivity airplane-mode ${if (enabled) "enable" else "disable"}")

    suspend fun setAutoRotate(enabled: Boolean): Result<ShellExecResult> =
        execShell("settings put system accelerometer_rotation ${if (enabled) 1 else 0}")

    suspend fun setLocationEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("settings put secure location_mode ${if (enabled) 3 else 0}")

    suspend fun setBatterySaver(enabled: Boolean): Result<ShellExecResult> =
        execShell("settings put global low_power ${if (enabled) 1 else 0}")

    suspend fun setDndEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("cmd notification set_dnd ${if (enabled) "priority" else "off"}")

    suspend fun setDarkMode(enabled: Boolean): Result<ShellExecResult> =
        execShell("cmd uimode night ${if (enabled) "yes" else "no"}")

    suspend fun setRingerMode(mode: String): Result<ShellExecResult> {
        val normalized = when (mode.lowercase().trim()) {
            "silent", "mute" -> "0"
            "vibrate", "vibration" -> "1"
            else -> "2"
        }
        return execShell("cmd audio set-ringer-mode $normalized 2>/dev/null || settings put global mode_ringer $normalized")
    }

    suspend fun forceStopPackage(packageName: String): Result<ShellExecResult> =
        execShell("am force-stop ${sanitizeArg(packageName)}")

    suspend fun trimCaches(): Result<ShellExecResult> =
        execShell("pm trim-caches 512M")

    suspend fun setSetting(namespace: String, key: String, value: String): Result<ShellExecResult> {
        val ns = when (namespace.lowercase()) {
            "system", "secure", "global" -> namespace.lowercase()
            else -> "system"
        }
        return execShell("settings put $ns ${sanitizeArg(key)} ${sanitizeArg(value)}")
    }

    suspend fun getSetting(namespace: String, key: String): Result<ShellExecResult> {
        val ns = when (namespace.lowercase()) {
            "system", "secure", "global" -> namespace.lowercase()
            else -> "system"
        }
        return execShell("settings get $ns ${sanitizeArg(key)}")
    }

    suspend fun captureScreenshot(outputPath: String): Result<ShellExecResult> =
        execShell("screencap -p '${outputPath.replace("'", "")}'")

    fun openShizukuApp() {
        val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
        } else {
            openShizukuInstallPage()
        }
    }

    fun openShizukuInstallPage() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://shizuku.rikka.app/")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun release() {
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            if (shellService != null) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        } catch (_: Throwable) {
        }
    }

    private fun isShizukuInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun sanitizeArg(input: String): String {
        return input.replace(Regex("[^A-Za-z0-9_.:/-]"), "")
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE_SHIZUKU = 8401
        private val BOUNDS_REGEX = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")

        fun parseUiAutomatorXml(
            xml: String,
            maxNodes: Int = 100
        ): Pair<String, List<ScreenNodeSnapshot>> {
            val nodes = mutableListOf<ScreenNodeSnapshot>()
            var detectedPkg = "unknown"
            runCatching {
                val factory = XmlPullParserFactory.newInstance()
                val parser = factory.newPullParser()
                parser.setInput(StringReader(xml))
                var eventType = parser.eventType
                var indexCounter = 0

                while (eventType != XmlPullParser.END_DOCUMENT && nodes.size < maxNodes) {
                    if (eventType == XmlPullParser.START_TAG && parser.name == "node") {
                        val pkg = parser.getAttributeValue(null, "package").orEmpty()
                        if (detectedPkg == "unknown" && pkg.isNotBlank()) {
                            detectedPkg = pkg
                        }
                        val isPassword = parser.getAttributeValue(null, "password") == "true"
                        val rawText = if (isPassword) "[REDACTED_PASSWORD_FIELD]"
                        else parser.getAttributeValue(null, "text").orEmpty().trim()
                        val rawDesc = if (isPassword) "[REDACTED]"
                        else parser.getAttributeValue(null, "content-desc").orEmpty().trim()
                        val viewId = parser.getAttributeValue(null, "resource-id")
                            .orEmpty().substringAfterLast('/').trim()
                        val className = parser.getAttributeValue(null, "class")
                            .orEmpty().substringAfterLast('.')
                        val clickable = parser.getAttributeValue(null, "clickable") == "true"
                        val longClickable = parser.getAttributeValue(null, "long-clickable") == "true"
                        val scrollable = parser.getAttributeValue(null, "scrollable") == "true"
                        val checked = parser.getAttributeValue(null, "checked") == "true"
                        val selected = parser.getAttributeValue(null, "selected") == "true"
                        val focused = parser.getAttributeValue(null, "focused") == "true"
                        val enabled = parser.getAttributeValue(null, "enabled") != "false"
                        val editable = className.contains("EditText", ignoreCase = true) ||
                            parser.getAttributeValue(null, "editable") == "true"

                        val boundsStr = parser.getAttributeValue(null, "bounds").orEmpty()
                        val match = BOUNDS_REGEX.find(boundsStr)
                        val rect = if (match != null) {
                            Rect(
                                match.groupValues[1].toInt(),
                                match.groupValues[2].toInt(),
                                match.groupValues[3].toInt(),
                                match.groupValues[4].toInt()
                            )
                        } else Rect()

                        val meaningful = rawText.isNotEmpty() ||
                            rawDesc.isNotEmpty() ||
                            clickable ||
                            longClickable ||
                            editable ||
                            scrollable

                        if (meaningful && rect.width() > 0 && rect.height() > 0) {
                            nodes.add(
                                ScreenNodeSnapshot(
                                    index = indexCounter++,
                                    text = rawText,
                                    contentDescription = rawDesc,
                                    className = className,
                                    viewId = viewId,
                                    clickable = clickable,
                                    longClickable = longClickable,
                                    editable = editable,
                                    scrollable = scrollable,
                                    checked = checked,
                                    selected = selected,
                                    focused = focused,
                                    enabled = enabled,
                                    bounds = rect
                                )
                            )
                        }
                    }
                    eventType = parser.next()
                }
            }
            return Pair(detectedPkg, nodes)
        }
    }
}
