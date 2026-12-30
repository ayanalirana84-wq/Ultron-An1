package com.example.agent

enum class ExecutionMode {
    VOICE_LIVE,
    MULTIMODAL_TEXT,
    AUTONOMOUS_AGENT
}

enum class AttachmentKind {
    IMAGE,
    SCREENSHOT,
    DOCUMENT,
    OTHER
}

data class TaskAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val uriString: String,
    val localPath: String?,
    val kind: AttachmentKind
)

data class TaskConstraints(
    val allowRoot: Boolean = false,
    val dryRun: Boolean = false,
    val requireConfirmDestructive: Boolean = true,
    val maxRetriesPerSubgoal: Int = 4
)

data class UnifiedTaskPayload(
    val goal: String,
    val attachments: List<TaskAttachment> = emptyList(),
    val constraints: TaskConstraints = TaskConstraints(),
    val executionMode: ExecutionMode = ExecutionMode.AUTONOMOUS_AGENT
)

enum class ControlLayer {
    APP_INTENT,
    ACCESSIBILITY,
    SHIZUKU,
    ROOT_SU,
    VISION_OCR
}

data class PrivilegeSnapshot(
    val hasRootSu: Boolean,
    val hasShizuku: Boolean,
    val hasAccessibility: Boolean,
    val hasAppIntents: Boolean = true,
    val preferredLayer: ControlLayer
) {
    fun summaryBadges(): List<String> = buildList {
        if (hasRootSu) add("Root")
        if (hasShizuku) add("Shizuku")
        if (hasAccessibility) add("Screen")
        add("Intents")
    }
}

data class AgentStepReport(
    val stepIndex: Int,
    val phase: String, // Observe, Decide, Act, Verify, Recover
    val summary: String,
    val verifiedState: String? = null
)

data class AgentExecutionReport(
    val success: Boolean,
    val summary: String,
    val verifiedScreenOrFile: String,
    val blocker: String? = null,
    val nextOptions: List<String> = emptyList(),
    val steps: List<AgentStepReport> = emptyList()
)
