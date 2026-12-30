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
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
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

        val profile = memoryRepository.getOperatorProfileOnce()
        val facts = memoryRepository.getMemoryFactsOnce()
        val settings = preferences.currentSettings()
        val privs = privilegeDetector.refresh()

        val systemText = buildString {
            append(UltronCoreConfig.buildSystemInstruction(profile, facts))
            appendLine()
            appendLine("CHAT & TASK MODES:")
            appendLine("- You support normal everyday conversation (greetings, Q&A, explanations, Urdu, Roman Urdu, English) as well as phone control.")
            appendLine("- If the operator just talks or asks a question, answer naturally, concisely, and warmly in their language without forcing phone actions.")
            appendLine("- If the operator asks you to perform a device action (open app, call, message, toggle setting, inspect screen, manage files, remember fact, or run a multi-step flow), call the appropriate tool(s) and report the verified result.")
            appendLine("- For complex multi-step UI tasks across apps, use run_autonomous_goal.")
            appendLine("- Active privileges: ${privs.summaryBadges().joinToString(", ")}. Dry-Run=${payload.constraints.dryRun}, Allow-Root=${payload.constraints.allowRoot}.")
        }

        val contents = JSONArray()
        // Add recent conversation history (excluding the brand-new user message if already appended)
        history.takeLast(14).forEach { msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "model"
            contents.put(JSONObject().apply {
                put("role", role)
                put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            })
        }

        // Current multimodal user message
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
        var includeWebSearch = settings.webAccessEnabled && isLikelyWebQuery(effectiveGoal) && payload.attachments.isEmpty()

        for (round in 1..6) {
            val responseJson = callGenerateContent(
                accessKey = accessKey,
                systemText = systemText,
                contents = contents,
                includeFunctionTools = !includeWebSearch,
                includeWebSearch = includeWebSearch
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
                // If web-search-only mode wasn't needed or failed with 400, fallback cleanly once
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

            // Append model turn containing function calls
            contents.put(contentObj)

            // Execute each requested tool and append functionResponse turn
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

    private suspend fun callGenerateContent(
        accessKey: String,
        systemText: String,
        contents: JSONArray,
        includeFunctionTools: Boolean,
        includeWebSearch: Boolean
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
                put("temperature", 0.55)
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

    private fun isLikelyWebQuery(text: String): Boolean {
        val q = text.lowercase()
        val actionHints = listOf(
            "open ", "kholo", "call ", "sms", "whatsapp", "alarm", "timer",
            "volume", "brightness", "flashlight", "torch", "camera", "file",
            "folder", "tap", "swipe", "scroll", "screen", "memory", "remember",
            "shizuku", "shell", "battery", "storage", "settings"
        )
        if (actionHints.any { q.contains(it) }) return false
        val infoHints = listOf(
            "weather", "mausam", "news", "khabar", "score", "match", "price",
            "rate", "dollar", "gold", "today", "aaj", "who is", "what is",
            "how many", "latest", "current", "search"
        )
        return infoHints.any { q.contains(it) }
    }
}
