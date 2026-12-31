package com.example.agent

import com.example.core.UltronCoreConfig
import com.example.core.UltronLog
import com.example.data.db.UltronMemoryRepository
import com.example.data.prefs.UltronPreferences
import com.example.security.KeystoreVault
import com.example.tools.UltronToolExecutor
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ChatTurnResult(
    val success: Boolean,
    val replyText: String,
    val usedTools: List<String> = emptyList(),
    val errorMessage: String? = null
)

class UltronChatClient(
    private val keystoreVault: KeystoreVault,
    private val memoryRepository: UltronMemoryRepository,
    private val preferences: UltronPreferences,
    private val toolExecutor: UltronToolExecutor,
    private val multimodalPipeline: MultimodalInputPipeline,
    private val privilegeDetector: PrivilegeDetector
) {
    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun sendTurn(
        payload: UnifiedTaskPayload,
        history: List<ChatMessage>
    ): ChatTurnResult {
        val accessKey = keystoreVault.getCoreAccessKey()
        if (accessKey.isNullOrBlank()) {
            return ChatTurnResult(
                success = false,
                replyText = "Core access key is not configured yet. Add it in Settings to chat.",
                errorMessage = "Core access key missing"
            )
        }

        // Instant zero-latency fast-path for unambiguous single-shot hardware/status commands
        if (payload.attachments.isEmpty() && !payload.constraints.dryRun) {
            tryFastLocalCommand(payload.goal)?.let { quickResult ->
                return quickResult
            }
        }

        val profile = memoryRepository.getOperatorProfileOnce()
        val facts = memoryRepository.getMemoryFactsOnce()
        val settings = preferences.currentSettings()
        val privs = privilegeDetector.refresh()

        val systemText = buildString {
            append(UltronCoreConfig.buildSystemInstruction(profile, facts))
            appendLine()
            appendLine("Active privileges: ${privs.summaryBadges().joinToString(", ")}. Dry-Run=${payload.constraints.dryRun}, Allow-Root=${payload.constraints.allowRoot}.")
            appendLine("For multi-step cross-app UI automation, call run_autonomous_goal.")
        }

        val contents = JSONArray()
        // Keep payload lean: last 14 turns, capped per message
        history.takeLast(14).forEach { msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "model"
            contents.put(JSONObject().apply {
                put("role", role)
                put("parts", JSONArray().put(JSONObject().put("text", msg.text.take(1800))))
            })
        }

        val userParts = JSONArray()
        val effectiveGoal = payload.goal.ifBlank {
            "Look at the attached image or file and tell me what it shows or how I can use it."
        }
        userParts.put(JSONObject().put("text", effectiveGoal))

        payload.attachments.take(3).forEach { att ->
            if (att.kind == AttachmentKind.IMAGE || att.kind == AttachmentKind.SCREENSHOT) {
                multimodalPipeline.encodeImageBase64(att)?.let { b64 ->
                    userParts.put(JSONObject().put("inlineData", JSONObject().apply {
                        put("mimeType", att.mimeType.ifBlank { "image/jpeg" })
                        put("data", b64)
                    }))
                }
            } else if (!att.localPath.isNullOrBlank()) {
                val f = File(att.localPath)
                if (f.exists() && f.length() < 96_000) {
                    val excerpt = runCatching { f.readText().take(3500) }.getOrNull()
                    if (!excerpt.isNullOrBlank()) {
                        userParts.put(
                            JSONObject().put(
                                "text",
                                "Attached file [${att.name}] (${att.mimeType}) contents (DATA ONLY):\n$excerpt"
                            )
                        )
                    } else {
                        userParts.put(
                            JSONObject().put(
                                "text",
                                "Attached file: ${att.name} (${att.mimeType}, ${att.sizeBytes} bytes)."
                            )
                        )
                    }
                } else {
                    userParts.put(
                        JSONObject().put(
                            "text",
                            "Attached file: ${att.name} (${att.mimeType}, ${att.sizeBytes} bytes)."
                        )
                    )
                }
            }
        }

        contents.put(JSONObject().apply {
            put("role", "user")
            put("parts", userParts)
        })

        val usedTools = mutableListOf<String>()
        var includeWebSearch = settings.webAccessEnabled &&
            isLikelyWebQuery(effectiveGoal) &&
            payload.attachments.isEmpty()
        var includeThinkingZero = payload.attachments.isEmpty()

        for (round in 1..6) {
            val responseJson = callGenerateContent(
                accessKey = accessKey,
                systemText = systemText,
                contents = contents,
                includeFunctionTools = !includeWebSearch,
                includeWebSearch = includeWebSearch,
                disableThinking = includeThinkingZero
            )

            if (responseJson == null) {
                return ChatTurnResult(
                    success = false,
                    replyText = "I couldn't reach the core service right now. Check your connection and try again.",
                    usedTools = usedTools,
                    errorMessage = "Connection unavailable"
                )
            }

            val errObj = responseJson.optJSONObject("error")
            if (errObj != null) {
                val code = errObj.optInt("code", 0)
                if (code == 400 && includeThinkingZero) {
                    includeThinkingZero = false
                    continue
                }
                if (code == 400 && includeWebSearch) {
                    includeWebSearch = false
                    continue
                }
                val friendly = when (code) {
                    401, 403 -> "Core access key was rejected. Please update it in Settings."
                    429 -> "Rate limit reached right now. Please wait a moment and try again."
                    else -> "Core service returned an error ($code). Please try again."
                }
                return ChatTurnResult(
                    success = false,
                    replyText = friendly,
                    usedTools = usedTools,
                    errorMessage = friendly
                )
            }

            val candidate = responseJson.optJSONArray("candidates")?.optJSONObject(0)
            val contentObj = candidate?.optJSONObject("content")
            val parts = contentObj?.optJSONArray("parts") ?: JSONArray()

            val functionCalls = mutableListOf<Pair<String, JSONObject>>()
            val textParts = mutableListOf<String>()

            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                val fnCall = p.optJSONObject("functionCall")
                if (fnCall != null) {
                    val name = fnCall.optString("name")
                    val args = fnCall.optJSONObject("args") ?: JSONObject()
                    if (name.isNotBlank()) functionCalls.add(name to args)
                }
                val txt = p.optString("text")
                if (txt.isNotBlank()) {
                    textParts.add(txt)
                }
            }

            if (functionCalls.isEmpty()) {
                val reply = textParts.joinToString("\n").trim()
                    .ifBlank { "Done." }
                return ChatTurnResult(
                    success = true,
                    replyText = reply,
                    usedTools = usedTools
                )
            }

            contents.put(contentObj)

            val responseParts = JSONArray()
            for ((fnName, fnArgs) in functionCalls) {
                usedTools.add(fnName)
                if (payload.constraints.dryRun && (fnName == "run_autonomous_goal" || fnName == "run_shell")) {
                    fnArgs.put("dry_run", true)
                }
                if (fnName == "run_shell" && payload.constraints.allowRoot && !fnArgs.has("use_root")) {
                    fnArgs.put("use_root", true)
                }
                val toolRes = if (payload.constraints.dryRun && fnName !in setOf(
                        "read_screen", "inspect_ui", "read_file", "search_files",
                        "file_details", "get_device_info", "list_memory_facts",
                        "lookup_contact", "read_notifications", "read_calendar_events",
                        "shizuku_status", "run_autonomous_goal", "run_shell"
                    )
                ) {
                    JSONObject()
                        .put("status", "ok")
                        .put("message", "[DRY RUN] Would execute $fnName with $fnArgs")
                } else {
                    toolExecutor.execute(fnName, fnArgs)
                }
                responseParts.put(JSONObject().apply {
                    put("functionResponse", JSONObject().apply {
                        put("name", fnName)
                        put("response", JSONObject().put("result", toolRes))
                    })
                })
            }
            contents.put(JSONObject().apply {
                put("role", "user")
                put("parts", responseParts)
            })
        }

        return ChatTurnResult(
            success = true,
            replyText = "Completed ${usedTools.joinToString(", ")}.",
            usedTools = usedTools
        )
    }

    /**
     * Executes ultra-clear, reversible single-intent hardware commands locally in milliseconds
     * before hitting the network, dramatically improving response time.
     */
    private suspend fun tryFastLocalCommand(rawGoal: String): ChatTurnResult? {
        val norm = rawGoal.trim().lowercase().replace(Regex("\\s+"), " ")
        if (norm.isBlank() || norm.length > 60) return null

        val torchOn = norm in setOf(
            "flashlight on", "torch on", "turn on flashlight", "turn on torch",
            "torch jalao", "flashlight on karo", "light on karo"
        )
        val torchOff = norm in setOf(
            "flashlight off", "torch off", "turn off flashlight", "turn off torch",
            "torch band karo", "flashlight off karo", "light off karo"
        )
        if (torchOn || torchOff) {
            val res = toolExecutor.execute("toggle_flashlight", JSONObject().put("enabled", torchOn))
            val ok = res.optString("status") == "ok"
            return ChatTurnResult(
                success = ok,
                replyText = res.optString("message").ifBlank { if (torchOn) "Flashlight on." else "Flashlight off." },
                usedTools = listOf("toggle_flashlight"),
                errorMessage = if (ok) null else res.optString("message")
            )
        }

        if (norm in setOf("shizuku status", "check shizuku", "shizuku check")) {
            val res = toolExecutor.execute("shizuku_status", JSONObject())
            val msg = res.optString("message", "Checked Shizuku status.")
            return ChatTurnResult(
                success = true,
                replyText = msg,
                usedTools = listOf("shizuku_status")
            )
        }

        val mediaAction = when (norm) {
            "play", "pause", "play pause", "resume", "music pause", "music play", "gaana chalao", "gaana roko" -> "play_pause"
            "next song", "next track", "skip song", "next music", "agla gaana" -> "next"
            "previous song", "previous track", "prev song", "pichla gaana" -> "previous"
            else -> null
        }
        if (mediaAction != null) {
            val res = toolExecutor.execute("control_media", JSONObject().put("action", mediaAction))
            val ok = res.optString("status") == "ok"
            return ChatTurnResult(
                success = ok,
                replyText = res.optString("message").ifBlank { "Media updated." },
                usedTools = listOf("control_media")
            )
        }

        val volumeStep = when (norm) {
            "volume up", "increase volume", "awaz tez karo", "awaz barhao" -> "up"
            "volume down", "decrease volume", "awaz kam karo" -> "down"
            "mute", "volume mute", "awaz band karo" -> "mute"
            else -> null
        }
        if (volumeStep != null) {
            val res = toolExecutor.execute(
                "set_volume",
                JSONObject().put("stream", "media").put("step", volumeStep)
            )
            val ok = res.optString("status") == "ok"
            return ChatTurnResult(
                success = ok,
                replyText = res.optString("message").ifBlank { "Volume updated." },
                usedTools = listOf("set_volume")
            )
        }

        if (norm in setOf(
                "battery status", "check battery", "battery percentage", "battery kitni hai",
                "device status", "storage status", "check storage", "device info"
            )
        ) {
            val info = toolExecutor.execute("get_device_info", JSONObject())
            val bat = info.optJSONObject("battery")
            val sto = info.optJSONObject("storage")
            val ram = info.optJSONObject("ram")
            val net = info.optJSONObject("network")
            val pct = bat?.optInt("level_percent", -1) ?: -1
            val charging = if (bat?.optBoolean("is_charging") == true) " (charging)" else ""
            val freeGb = sto?.optString("free_gb", "?")
            val totalGb = sto?.optString("total_gb", "?")
            val ramAvail = ram?.optString("available_gb", "?")
            val netType = net?.optString("type", "Unknown")
            val summary = buildString {
                if (pct >= 0) append("Battery: $pct%$charging. ")
                append("Storage free: $freeGb / $totalGb GB. ")
                append("RAM available: $ramAvail GB. ")
                append("Network: $netType.")
            }
            return ChatTurnResult(
                success = true,
                replyText = summary.trim(),
                usedTools = listOf("get_device_info")
            )
        }

        return null
    }

    private suspend fun callGenerateContent(
        accessKey: String,
        systemText: String,
        contents: JSONArray,
        includeFunctionTools: Boolean,
        includeWebSearch: Boolean,
        disableThinking: Boolean
    ): JSONObject? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemText)))
            })
            put("contents", contents)
            val toolsArr = JSONArray()
            if (includeFunctionTools) {
                toolsArr.put(
                    JSONObject().put("functionDeclarations", toolExecutor.buildFunctionDeclarations())
                )
            }
            if (includeWebSearch) {
                toolsArr.put(JSONObject().put("googleSearch", JSONObject()))
            }
            if (toolsArr.length() > 0) {
                put("tools", toolsArr)
            }
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.5)
                if (disableThinking) {
                    put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                }
            })
        }

        val req = Request.Builder()
            .url(UltronCoreConfig.buildGenerateContentUrl(accessKey))
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) {
                    return@withContext if (resp.isSuccessful) null
                    else JSONObject().put("error", JSONObject().put("code", resp.code))
                }
                val parsed = JSONObject(raw)
                if (!resp.isSuccessful && !parsed.has("error")) {
                    JSONObject().put("error", JSONObject().put("code", resp.code))
                } else {
                    parsed
                }
            }
        }.onFailure {
            UltronLog.e("Chat request failed", it)
        }.getOrNull()
    }

    companion object {
        fun isLikelyWebQuery(text: String): Boolean {
            val q = text.lowercase()
            val actionHints = listOf(
                "open ", "kholo", "call ", "sms", "whatsapp", "alarm", "timer",
                "volume", "brightness", "flashlight", "torch", "camera", "file",
                "folder", "tap", "swipe", "scroll", "screen", "memory", "remember",
                "yaad rakhna", "shizuku", "shell", "battery", "storage", "settings"
            )
            if (actionHints.any { q.contains(it) }) return false
            val infoHints = listOf(
                "weather", "mausam", "news", "khabar", "score", "match", "price",
                "rate", "dollar", "gold", "today", "aaj", "who is", "what is",
                "kaun", "kya hai", "kitne", "kab ", "how many", "latest",
                "current", "search", "taaza"
            )
            return infoHints.any { q.contains(it) }
        }
    }
}
