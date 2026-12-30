package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.AgentExecutionReport
import com.example.agent.AgentStepReport
import com.example.agent.PrivilegeSnapshot
import com.example.agent.TaskAttachment
import com.example.data.db.ActivityLogEntry
import com.example.data.db.OperatorProfile
import com.example.ui.components.MainTab
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronBottomNavBar
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronFaceOrb
import com.example.ui.components.UltronOutlinedButton
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCardBorder
import com.example.ui.theme.UltronCrimson
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronMotion
import com.example.ui.theme.UltronPillBg
import com.example.ui.theme.UltronPillText
import com.example.ui.theme.UltronSuccessBg
import com.example.ui.theme.UltronSuccessText
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosPressScale
import com.example.voice.VoiceUiState

@Composable
fun HomeScreen(
    operatorProfile: OperatorProfile?,
    voiceState: VoiceUiState,
    latestActivity: ActivityLogEntry?,
    privilegeSnapshot: PrivilegeSnapshot,
    pendingAttachments: List<TaskAttachment>,
    dryRunEnabled: Boolean,
    allowRootEnabled: Boolean,
    agentSteps: List<AgentStepReport>,
    isAgentRunning: Boolean,
    lastAgentReport: AgentExecutionReport?,
    onStartService: () -> Unit,
    onOrbClick: () -> Unit,
    onToggleListening: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onAttachUri: (Uri, Boolean) -> Unit,
    onCaptureScreen: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleDryRun: () -> Unit,
    onToggleAllowRoot: () -> Unit,
    onSubmitTask: (String) -> Unit,
    onDismissReport: () -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    LaunchedEffect(Unit) {
        onStartService()
    }

    var commandText by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onAttachUri(uri, false)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onAttachUri(uri, false)
    }

    val operatorLabel = operatorProfile?.callName?.takeIf { it.isNotBlank() }
        ?: operatorProfile?.fullName?.takeIf { it.isNotBlank() }
        ?: "Operator"

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("home_screen"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top header: operator label + active privilege badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Operator: $operatorLabel",
                        color = UltronTextMuted,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Privilege & execution guard chips row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    privilegeSnapshot.summaryBadges().forEach { badge ->
                        StatusChip(
                            label = badge,
                            active = true,
                            onClick = null
                        )
                    }
                    StatusChip(
                        label = if (dryRunEnabled) "Dry-Run: ON" else "Dry-Run",
                        active = dryRunEnabled,
                        onClick = onToggleDryRun,
                        testTag = "dry_run_chip"
                    )
                    if (privilegeSnapshot.hasRootSu) {
                        StatusChip(
                            label = if (allowRootEnabled) "Root: ON" else "Root: Safe",
                            active = allowRootEnabled,
                            onClick = onToggleAllowRoot,
                            testTag = "root_guard_chip"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Center animated HUD + face orb
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .iosPressScale(0.95f)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOrbClick)
                        .testTag("ultron_orb_button"),
                    contentAlignment = Alignment.Center
                ) {
                    UltronFaceOrb(
                        mode = voiceState.faceMode,
                        audioLevel = voiceState.audioLevel,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                AnimatedContent(
                    targetState = voiceState.statusHeadline,
                    transitionSpec = {
                        (slideInVertically { it / 3 } + fadeIn()) togetherWith
                            (slideOutVertically { -it / 3 } + fadeOut())
                    },
                    label = "status_headline"
                ) { headline ->
                    Text(
                        text = headline,
                        color = UltronTextPrimary,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 28.sp
                        ),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                val lineText = voiceState.noticeMessage ?: voiceState.transcriptLine
                AnimatedContent(
                    targetState = lineText,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "transcript_line"
                ) { line ->
                    Text(
                        text = line,
                        color = if (voiceState.noticeMessage != null) UltronCrimsonBright else UltronTextMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Live ReAct step tracker or last execution report
                AnimatedVisibility(
                    visible = isAgentRunning || lastAgentReport != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    AgentStatusCard(
                        isRunning = isAgentRunning,
                        steps = agentSteps,
                        report = lastAgentReport,
                        onDismiss = onDismissReport
                    )
                }

                // Removable Attachment Chips
                AnimatedVisibility(
                    visible = pendingAttachments.isNotEmpty(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pendingAttachments.forEach { att ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(UltronCardBg)
                                    .border(1.dp, UltronCardBorder, RoundedCornerShape(50))
                                    .padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = att.name,
                                    color = UltronTextPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                                IconButton(
                                    onClick = { onRemoveAttachment(att.id) },
                                    modifier = Modifier.testTag("remove_attachment_${att.name}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Remove attachment",
                                        tint = UltronCrimsonBright,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Multimodal Command Bar (text + photo + screenshot + file + execute)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(UltronCardBg)
                        .border(1.dp, UltronCardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        placeholder = {
                            Text(
                                text = "Command Ultron, attach image or file...",
                                color = UltronTextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (commandText.isNotBlank() || pendingAttachments.isNotEmpty()) {
                                val goal = commandText
                                commandText = ""
                                onSubmitTask(goal)
                            }
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = UltronCardBg,
                            unfocusedContainerColor = UltronCardBg,
                            focusedBorderColor = UltronCrimson,
                            unfocusedBorderColor = UltronCardBorder,
                            cursorColor = UltronCrimson,
                            focusedTextColor = UltronTextPrimary,
                            unfocusedTextColor = UltronTextPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("multimodal_command_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .iosPressScale(0.90f)
                                    .testTag("attach_image_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = "Attach image or screenshot",
                                    tint = UltronTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(
                                onClick = onCaptureScreen,
                                modifier = Modifier
                                    .iosPressScale(0.90f)
                                    .testTag("attach_screenshot_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Screenshot,
                                    contentDescription = "Capture screen",
                                    tint = UltronTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(
                                onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .iosPressScale(0.90f)
                                    .testTag("attach_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AttachFile,
                                    contentDescription = "Attach file",
                                    tint = UltronTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                if (commandText.isNotBlank() || pendingAttachments.isNotEmpty()) {
                                    val goal = commandText
                                    commandText = ""
                                    onSubmitTask(goal)
                                }
                            },
                            enabled = !isAgentRunning && (commandText.isNotBlank() || pendingAttachments.isNotEmpty()),
                            modifier = Modifier
                                .iosPressScale(0.90f)
                                .clip(CircleShape)
                                .background(
                                    if (!isAgentRunning && (commandText.isNotBlank() || pendingAttachments.isNotEmpty())) {
                                        UltronCrimson
                                    } else {
                                        UltronPillBg
                                    }
                                )
                                .testTag("submit_multimodal_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Execute command",
                                tint = UltronTextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                UltronCardRow(
                    title = latestActivity?.action ?: "Ready for commands",
                    actionLabel = latestActivity?.status ?: "Ready",
                    onActionClick = onOpenActivityLog,
                    onRowClick = onOpenActivityLog,
                    testTag = "home_recent_action"
                )

                Spacer(modifier = Modifier.height(10.dp))

                UltronOutlinedButton(
                    text = if (voiceState.isServiceActive) "Stop listening" else "Start listening",
                    onClick = onToggleListening,
                    testTag = "toggle_listening_button"
                )
            }

            UltronBottomNavBar(
                selectedTab = MainTab.HOME,
                onSelectTab = onSelectTab
            )
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    active: Boolean,
    onClick: (() -> Unit)?,
    testTag: String = ""
) {
    val bg = if (active) UltronSuccessBg else UltronPillBg
    val fg = if (active) UltronSuccessText else UltronPillText
    val baseMod = Modifier
        .minimumInteractiveComponentSize()
        .then(if (onClick != null) Modifier.iosPressScale(0.93f) else Modifier)
        .clip(RoundedCornerShape(50))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
        .padding(vertical = 4.dp)

    Box(modifier = baseMod, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                color = fg,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AgentStatusCard(
    isRunning: Boolean,
    steps: List<AgentStepReport>,
    report: AgentExecutionReport?,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(UltronCardBg)
            .border(1.dp, UltronCardBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    isRunning -> "Autonomous loop running..."
                    report?.success == true -> "Verified result"
                    else -> "Execution report"
                },
                color = if (report?.success == false && !isRunning) UltronCrimsonBright else UltronTextPrimary,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
            )
            if (!isRunning && report != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss report",
                        tint = UltronTextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (report != null && !isRunning) {
            Text(
                text = report.summary,
                color = UltronTextPrimary,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Verified: ${report.verifiedScreenOrFile}",
                color = UltronSuccessText,
                style = MaterialTheme.typography.labelMedium
            )
            if (!report.blocker.isNullOrBlank()) {
                Text(
                    text = "Blocker: ${report.blocker}",
                    color = UltronCrimsonBright,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (report.nextOptions.isNotEmpty()) {
                Text(
                    text = "Next: ${report.nextOptions.joinToString(" • ")}",
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        } else {
            steps.takeLast(3).forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = step.phase,
                        color = UltronCrimsonBright,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = step.summary,
                        color = UltronTextMuted,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
