package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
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
import com.example.ui.theme.iosStaggeredEnter
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.VoiceUiState

@Composable
fun HomeScreen(
    operatorProfile: OperatorProfile?,
    voiceState: VoiceUiState,
    chatMessages: List<ChatMessage>,
    isChatThinking: Boolean,
    autoSpeakReplies: Boolean,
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
    onToggleAutoSpeak: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onSubmitTask: (String) -> Unit,
    onDismissReport: () -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    LaunchedEffect(Unit) {
        onStartService()
    }

    var commandText by remember { mutableStateOf("") }
    val chatListState = rememberLazyListState()

    LaunchedEffect(chatMessages.size, chatMessages.lastOrNull()?.text) {
        if (chatMessages.isNotEmpty()) {
            chatListState.animateScrollToItem(chatMessages.lastIndex)
        }
    }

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

    val hasConversation = chatMessages.isNotEmpty()
    val orbSize by animateDpAsState(
        targetValue = if (hasConversation) 92.dp else 204.dp,
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "orb_size"
    )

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
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top header: operator label + clear chat button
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
                    if (hasConversation) {
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier
                                .iosPressScale(0.90f)
                                .testTag("clear_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = "Clear conversation",
                                tint = UltronTextMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Privilege & execution guard chips row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusChip(
                        label = if (autoSpeakReplies) "Speak: ON" else "Speak: OFF",
                        active = autoSpeakReplies,
                        onClick = onToggleAutoSpeak,
                        testTag = "auto_speak_chip"
                    )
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
                    privilegeSnapshot.summaryBadges().forEach { badge ->
                        StatusChip(
                            label = badge,
                            active = true,
                            onClick = null
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (!hasConversation) {
                    // Hero Orb + Status + Recent Activity + Voice button
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(orbSize)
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
                                        fontSize = 26.sp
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
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            UltronCardRow(
                                title = latestActivity?.action ?: "Ready for voice or text",
                                actionLabel = latestActivity?.status ?: "Ready",
                                onActionClick = onOpenActivityLog,
                                onRowClick = onOpenActivityLog,
                                testTag = "home_recent_action"
                            )

                            UltronOutlinedButton(
                                text = if (voiceState.isServiceActive) "Stop listening" else "Start listening",
                                onClick = onToggleListening,
                                testTag = "toggle_listening_button"
                            )
                        }
                    }
                } else {
                    // Compact HUD Header + Live Scrollable Chat Feed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(UltronCardBg)
                            .border(1.dp, UltronCardBorder, RoundedCornerShape(18.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(orbSize)
                                    .iosPressScale(0.94f)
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
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isChatThinking) "Thinking..." else voiceState.statusHeadline,
                                    color = UltronTextPrimary,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1
                                )
                                Text(
                                    text = voiceState.noticeMessage
                                        ?: if (voiceState.isLiveConnected) "Tap orb to pause voice"
                                        else "Tap orb to speak • Type below",
                                    color = if (voiceState.noticeMessage != null) UltronCrimsonBright else UltronTextMuted,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = onOrbClick,
                            modifier = Modifier
                                .iosPressScale(0.90f)
                                .testTag("compact_voice_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Mic,
                                contentDescription = if (voiceState.isLiveConnected) "Pause voice" else "Speak to Ultron",
                                tint = if (voiceState.isLiveConnected) UltronCrimsonBright else UltronTextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        state = chatListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("chat_message_list"),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(chatMessages, key = { _, m -> m.id }) { idx, msg ->
                            ChatBubble(
                                message = msg,
                                onSpeakClick = { onSpeakMessage(msg.text) },
                                modifier = Modifier.iosStaggeredEnter(idx.coerceAtMost(6), stepDelayMs = 18L)
                            )
                        }
                    }
                }

                // Live ReAct step tracker when autonomous agent is executing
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

                // Unified Conversation & Multimodal Input Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .animateContentSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(UltronCardBg)
                        .border(1.dp, UltronCardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        placeholder = {
                            Text(
                                text = "Talk or type to Ultron...",
                                color = UltronTextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (!isChatThinking && (commandText.isNotBlank() || pendingAttachments.isNotEmpty())) {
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

                            IconButton(
                                onClick = onOrbClick,
                                modifier = Modifier
                                    .iosPressScale(0.90f)
                                    .testTag("voice_input_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = if (voiceState.isLiveConnected) "Stop voice" else "Start voice",
                                    tint = if (voiceState.isLiveConnected) UltronCrimsonBright else UltronTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                if (!isChatThinking && (commandText.isNotBlank() || pendingAttachments.isNotEmpty())) {
                                    val goal = commandText
                                    commandText = ""
                                    onSubmitTask(goal)
                                }
                            },
                            enabled = !isChatThinking && !isAgentRunning && (commandText.isNotBlank() || pendingAttachments.isNotEmpty()),
                            modifier = Modifier
                                .iosPressScale(0.90f)
                                .clip(CircleShape)
                                .background(
                                    if (!isChatThinking && !isAgentRunning && (commandText.isNotBlank() || pendingAttachments.isNotEmpty())) {
                                        UltronCrimson
                                    } else {
                                        UltronPillBg
                                    }
                                )
                                .testTag("submit_multimodal_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = UltronTextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            UltronBottomNavBar(
                selectedTab = MainTab.HOME,
                onSelectTab = onSelectTab
            )
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    onSpeakClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == ChatRole.USER
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isUser) 18.dp else 4.dp,
        bottomEnd = if (isUser) 4.dp else 18.dp
    )
    val bubbleBg = if (isUser) UltronPillBg else UltronCardBg
    val borderColor = when {
        message.isError -> UltronCrimsonBright
        isUser -> UltronCrimson.copy(alpha = 0.55f)
        else -> UltronCardBorder
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(bubbleShape)
                .background(bubbleBg)
                .border(1.dp, borderColor, bubbleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (message.attachmentNames.isNotEmpty()) {
                Text(
                    text = message.attachmentNames.joinToString(" • "),
                    color = UltronCrimsonBright,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
            }

            Text(
                text = message.text,
                color = UltronTextPrimary,
                style = MaterialTheme.typography.bodyMedium
            )

            if (!isUser) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            append(if (message.isVoice) "Voice" else "Ultron")
                            if (!message.toolNote.isNullOrBlank()) {
                                append(" • ${message.toolNote}")
                            }
                        },
                        color = UltronTextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onSpeakClick,
                        modifier = Modifier.iosPressScale(0.90f)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "Read reply aloud",
                            tint = UltronCrimsonBright,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else if (message.isVoice) {
                Text(
                    text = "Spoken",
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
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
            .padding(vertical = 6.dp)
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
