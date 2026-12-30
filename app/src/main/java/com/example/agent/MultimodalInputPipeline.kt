package com.example.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MultimodalInputPipeline(private val context: Context) {

    private val attachmentsDir: File by lazy {
        File(context.cacheDir, "ultron_attachments").apply { if (!exists()) mkdirs() }
    }

    suspend fun ingestUri(uri: Uri, forceScreenshotKind: Boolean = false): Result<TaskAttachment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                var displayName = "attachment_${System.currentTimeMillis()}"
                var sizeBytes = 0L

                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx) ?: displayName
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }

                val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(attachmentsDir, "${System.currentTimeMillis()}_$safeName")
                resolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: error("Unable to open selected attachment.")

                if (sizeBytes <= 0L) {
                    sizeBytes = dest.length()
                }

                val kind = when {
                    forceScreenshotKind -> AttachmentKind.SCREENSHOT
                    mime.startsWith("image/") -> AttachmentKind.IMAGE
                    mime.startsWith("text/") || mime.contains("pdf") || mime.contains("json") -> AttachmentKind.DOCUMENT
                    else -> AttachmentKind.OTHER
                }

                TaskAttachment(
                    id = UUID.randomUUID().toString(),
                    name = displayName,
                    mimeType = mime,
                    sizeBytes = sizeBytes,
                    uriString = uri.toString(),
                    localPath = dest.absolutePath,
                    kind = kind
                )
            }
        }

    fun ingestLocalFile(file: File, mimeType: String = "application/octet-stream", isScreenshot: Boolean = false): TaskAttachment {
        val kind = when {
            isScreenshot -> AttachmentKind.SCREENSHOT
            mimeType.startsWith("image/") -> AttachmentKind.IMAGE
            mimeType.startsWith("text/") || mimeType.contains("json") -> AttachmentKind.DOCUMENT
            else -> AttachmentKind.OTHER
        }
        return TaskAttachment(
            id = UUID.randomUUID().toString(),
            name = file.name,
            mimeType = mimeType,
            sizeBytes = file.length(),
            uriString = Uri.fromFile(file).toString(),
            localPath = file.absolutePath,
            kind = kind
        )
    }

    suspend fun extractUrisFromShareIntent(intent: Intent?): List<TaskAttachment> {
        intent ?: return emptyList()
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val single = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (single != null) uris.add(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val list = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (list != null) uris.addAll(list)
            }
        }
        return uris.mapNotNull { uri -> ingestUri(uri).getOrNull() }
    }

    fun normalizeRequest(
        goal: String,
        attachments: List<TaskAttachment>,
        allowRoot: Boolean = false,
        dryRun: Boolean = false,
        executionMode: ExecutionMode = ExecutionMode.AUTONOMOUS_AGENT
    ): UnifiedTaskPayload {
        return UnifiedTaskPayload(
            goal = goal.trim(),
            attachments = attachments,
            constraints = TaskConstraints(
                allowRoot = allowRoot,
                dryRun = dryRun,
                requireConfirmDestructive = true,
                maxRetriesPerSubgoal = 4
            ),
            executionMode = executionMode
        )
    }

    fun encodeImageBase64(attachment: TaskAttachment, maxBytes: Int = 2_000_000): String? {
        val path = attachment.localPath ?: return null
        val file = File(path)
        if (!file.exists() || file.length() > maxBytes) return null
        return Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }
}
