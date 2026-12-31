package com.example.services

import android.os.Process
import androidx.annotation.Keep
import com.example.shizuku.IUltronShellService
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

@Keep
class UltronShizukuUserService : IUltronShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun execCommand(command: String?): String {
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) {
            return JSONObject()
                .put("exit_code", -1)
                .put("stdout", "")
                .put("stderr", "Empty command")
                .toString()
        }
        return try {
            val proc = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(false)
                .start()

            val stdoutReader = BufferedReader(InputStreamReader(proc.inputStream))
            val stderrReader = BufferedReader(InputStreamReader(proc.errorStream))
            val outBuilder = StringBuilder()
            val errBuilder = StringBuilder()

            val outThread = Thread {
                stdoutReader.useLines { lines ->
                    lines.forEach { line ->
                        if (outBuilder.length < 64_000) {
                            outBuilder.append(line).append('\n')
                        }
                    }
                }
            }
            val errThread = Thread {
                stderrReader.useLines { lines ->
                    lines.forEach { line ->
                        if (errBuilder.length < 12_000) {
                            errBuilder.append(line).append('\n')
                        }
                    }
                }
            }
            outThread.start()
            errThread.start()

            val finished = proc.waitFor(25, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return JSONObject()
                    .put("exit_code", -2)
                    .put("stdout", outBuilder.toString().trim())
                    .put("stderr", "Command timed out")
                    .toString()
            }
            outThread.join(1200)
            errThread.join(1200)

            JSONObject()
                .put("exit_code", proc.exitValue())
                .put("stdout", outBuilder.toString().trim())
                .put("stderr", errBuilder.toString().trim())
                .toString()
        } catch (t: Throwable) {
            JSONObject()
                .put("exit_code", -1)
                .put("stdout", "")
                .put("stderr", t.message ?: "Execution failed")
                .toString()
        }
    }
}
