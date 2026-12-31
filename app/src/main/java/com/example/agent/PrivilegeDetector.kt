package com.example.agent

import com.example.core.UltronLog
import com.example.data.db.UltronMemoryRepository
import com.example.services.ShellExecResult
import com.example.services.ShizukuController
import com.example.services.UltronAccessibilityService
import com.example.tools.ConfirmationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

class PrivilegeDetector(
    private val shizukuController: ShizukuController
) {
    private val _snapshot = MutableStateFlow(
        PrivilegeSnapshot(
            hasRootSu = false,
            hasShizuku = false,
            hasAccessibility = false,
            preferredLayer = ControlLayer.APP_INTENT
        )
    )
    val snapshot: StateFlow<PrivilegeSnapshot> = _snapshot.asStateFlow()

    suspend fun refresh(): PrivilegeSnapshot = withContext(Dispatchers.IO) {
        shizukuController.refreshState()
        val hasRoot = probeRootAvailable()
        val hasShizuku = shizukuController.state.value.isReady
        val hasA11y = UltronAccessibilityService.isConnected()

        val preferred = when {
            hasShizuku -> ControlLayer.SHIZUKU
            hasA11y -> ControlLayer.ACCESSIBILITY
            hasRoot -> ControlLayer.ROOT_SU
            else -> ControlLayer.APP_INTENT
        }

        val updated = PrivilegeSnapshot(
            hasRootSu = hasRoot,
            hasShizuku = hasShizuku,
            hasAccessibility = hasA11y,
            preferredLayer = preferred
        )
        _snapshot.value = updated
        updated
    }

    private fun probeRootAvailable(): Boolean {
        return try {
            val proc = ProcessBuilder("su", "-c", "id")
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(1200, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return false
            }
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            proc.exitValue() == 0 && out.contains("uid=0")
        } catch (_: Throwable) {
            false
        }
    }
}

class GuardedShellExecutor(
    private val shizukuController: ShizukuController,
    private val memoryRepository: UltronMemoryRepository,
    private val confirmationManager: ConfirmationManager
) {
    suspend fun execute(
        command: String,
        useRoot: Boolean,
        dryRun: Boolean,
        allowRoot: Boolean
    ): Result<ShellExecResult> {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Command cannot be empty."))
        }

        if (isBlockedCredentialOrSystemDanger(trimmed)) {
            return Result.failure(
                SecurityException("Refused: command touches protected credentials, keys, or critical partitions.")
            )
        }

        if (useRoot && !allowRoot) {
            return Result.failure(
                SecurityException("Root access is disabled for this task. Enable root authorization to continue.")
            )
        }

        if (dryRun) {
            return Result.success(
                ShellExecResult(
                    exitCode = 0,
                    stdout = "[DRY RUN] Would execute (${if (useRoot) "root" else "shizuku"}): $trimmed",
                    stderr = ""
                )
            )
        }

        val destructive = isDestructiveCommand(trimmed)
        if (useRoot || destructive) {
            val approved = confirmationManager.requestConfirmation(
                title = if (useRoot) "Run root command?" else "Run system command?",
                subtitle = if (useRoot) "Protected Root (uid=0) shell" else "Privileged Shizuku shell",
                previewText = trimmed,
                confirmButtonLabel = "Run command",
                isDestructive = destructive
            )
            if (!approved) {
                return Result.failure(IllegalStateException("Operator cancelled command."))
            }
        }

        val result = if (useRoot) {
            runSuCommand(trimmed)
        } else {
            shizukuController.execShell(trimmed)
        }

        result.onSuccess { res ->
            memoryRepository.logActivity(
                action = "${if (useRoot) "Root" else "Shell"}: ${trimmed.take(48)}",
                status = if (res.isSuccess) "Done" else "Exit ${res.exitCode}"
            )
        }
        return result
    }

    private suspend fun runSuCommand(command: String): Result<ShellExecResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val proc = ProcessBuilder("su", "-c", command).start()
                val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
                val err = BufferedReader(InputStreamReader(proc.errorStream)).use { it.readText() }
                val done = proc.waitFor(15, TimeUnit.SECONDS)
                if (!done) {
                    proc.destroyForcibly()
                    ShellExecResult(-2, out.trim(), "Root command timed out")
                } else {
                    ShellExecResult(proc.exitValue(), out.trim(), err.trim())
                }
            }.onFailure {
                UltronLog.w("Root execution unavailable")
            }
        }

    private fun isBlockedCredentialOrSystemDanger(cmd: String): Boolean {
        val lower = cmd.lowercase()
        val blockedPaths = listOf(
            "/data/misc/keystore",
            "/data/system/users",
            "/data/system/locksettings",
            "accounts.db",
            "/dev/block/",
            "mkfs.",
            "dd if=",
            "format /"
        )
        return blockedPaths.any { lower.contains(it) } ||
            (lower.contains("sqlite") && (lower.contains("password") || lower.contains("otp")))
    }

    private fun isDestructiveCommand(cmd: String): Boolean {
        val lower = cmd.lowercase()
        return listOf("rm ", "rmdir", "uninstall", "pm clear", "reboot", "shutdown", "mv ", "chmod", "chown")
            .any { lower.contains(it) }
    }
}
