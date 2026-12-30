package com.example.services

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import com.example.BuildConfig
import com.example.core.UltronLog
import com.example.shizuku.IUltronShellService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import rikka.shizuku.Shizuku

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
            // Brief wait for binder connection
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

    suspend fun inputTap(x: Int, y: Int): Result<ShellExecResult> =
        execShell("input tap $x $y")

    suspend fun inputSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 250): Result<ShellExecResult> =
        execShell("input swipe $x1 $y1 $x2 $y2 $durationMs")

    suspend fun inputKeyEvent(keyCode: Int): Result<ShellExecResult> =
        execShell("input keyevent $keyCode")

    suspend fun inputText(text: String): Result<ShellExecResult> {
        val escaped = text.replace("'", "'\"'\"'").replace(" ", "%s")
        return execShell("input text '$escaped'")
    }

    suspend fun setWifiEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("svc wifi ${if (enabled) "enable" else "disable"}")

    suspend fun setMobileDataEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("svc data ${if (enabled) "enable" else "disable"}")

    suspend fun setBluetoothEnabled(enabled: Boolean): Result<ShellExecResult> =
        execShell("cmd bluetooth_manager ${if (enabled) "enable" else "disable"}")

    suspend fun forceStopPackage(packageName: String): Result<ShellExecResult> =
        execShell("am force-stop ${sanitizeArg(packageName)}")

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
        return input.replace(Regex("[^A-Za-z0-9_.:-]"), "")
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE_SHIZUKU = 8401
    }
}
