package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agent.ExecutionMode
import com.example.services.UltronVoiceService
import com.example.ui.components.UltronFaceOrb
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCardBorder
import com.example.ui.theme.UltronCrimson
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronPillBg
import com.example.ui.theme.UltronPillText
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.UltronTheme
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.UltronFaceMode
import com.example.voice.UltronTextToSpeech
import kotlinx.coroutines.launch

/**
 * Compact floating bottom-sheet overlay shown when Ultron is invoked via
 * the device side/power assist button, corner swipe, or lockscreen assist trigger.
 * Keeps the user's current app or lockscreen visible underneath.
 */
class UltronAssistOverlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockscreenFlags()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        triggerVoiceWakeIfReady(intent)

        setContent {
            UltronTheme {
                UltronAssistOverlaySheet(
                    onDismiss = {
                        UltronVoiceService.stopLiveSession(this)
                        finish()
                    },
                    onOpenFullApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLockscreenFlags()
        triggerVoiceWakeIfReady(intent)
    }

    private fun triggerVoiceWakeIfReady(incoming: Intent?) {
        val isPreviewOnly = incoming?.getBooleanExtra(EXTRA_PREVIEW_ONLY, false) == true
        if (isPreviewOnly) return
        val app = application as? UltronApp ?: return
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic && app.keystoreVault.hasCoreAccessKey()) {
            UltronVoiceService.wakeNow(this)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    companion object {
        const val EXTRA_PREVIEW_ONLY = "extra_preview_only"
    }
}

@Composable
private fun UltronAssistOverlaySheet(
    onDismiss: () -> Unit,
    onOpenFullApp: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as UltronApp
    val scope = rememberCoroutineScope()

    val voiceState by app.voiceStateHolder.state.collectAsStateWithLifecycle()
    val chatMessages by app.voiceStateHolder.chatMessages.collectAsStateWithLifecycle()
    val settings by app.preferences.settingsFlow.collectAsStateWithLifecycle(
        initialValue = com.example.data.prefs.UltronSettingsState()
    )

    var visible by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }

    val tts = remember { UltronTextToSpeech(app, scope, app.voiceStateHolder) }
    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    LaunchedEffect(Unit) {
        visible = true
    }

    fun submitQuickPrompt(promptText: String) {
        val clean = promptText.trim()
        if (clean.isEmpty() || isThinking) return
        inputText = ""
        val prior = app.voiceStateHolder.chatMessages.value
        app.voiceStateHolder.addMessage(
            ChatMessage(role = ChatRole.USER, text = clean, isVoice = false)
        )
        val payload = app.multimodalPipeline.normalizeRequest(
            goal = clean,
            attachments = emptyList(),
            allowRoot = false,
            dryRun = false,
            executionMode = ExecutionMode.MULTIMODAL_TEXT
        )
        isThinking = true
        scope.launch {
            try {
                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.THINKING,
                        statusHeadline = "Thinking",
                        transcriptLine = clean
                    )
                }
                val result = app.chatClient.sendTurn(payload, prior)
                app.voiceStateHolder.addMessage(
                    ChatMessage(
                        role = ChatRole.ULTRON,
                        text = result.replyText,
                        toolNote = result.usedTools.distinct().takeIf { it.isNotEmpty() }?.joinToString(", "),
                        isVoice = false,
                        isError = !result.success
                    )
                )
                app.voiceStateHolder.update {
                    it.copy(
                        faceMode = UltronFaceMode.IDLE,
                        statusHeadline = "Standby",
                        transcriptLine = result.replyText,
                        noticeMessage = result.errorMessage
                    )
                }
                if (result.success && !voiceState.isLiveConnected) {
                    tts.speak(result.replyText, settings.selectedVoice)
                }
            } finally {
                isThinking = false
            }
        }
    }

    val latestMessage = chatMessages.lastOrNull()
    val displayFaceMode = if (isThinking) UltronFaceMode.THINKING else voiceState.faceMode
    val displayStatus = if (isThinking) "Thinking" else voiceState.statusHeadline
    val displayBody = when {
        isThinking -> "Working on it..."
        latestMessage != null -> latestMessage.text
        else -> voiceState.transcriptLine
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("assist_overlay_backdrop"),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.84f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .border(
                        width = 1.2.dp,
                        brush = Brush.verticalGradient(
                            listOf(UltronCrimsonBright.copy(alpha = 0.85f), UltronCardBorder)
                        ),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .testTag("assist_overlay_sheet"),
                shape = RoundedCornerShape(28.dp),
                color = UltronCardBg.copy(alpha = 0.96f),
                tonalElevation = 10.dp,
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Drag pill
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.25f))
                        )
                    }

                    // Top bar: mini face orb + status + Full App + Close
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Toggle voice listening"
                                    ) {
                                        if (voiceState.faceMode == UltronFaceMode.IDLE) {
                                            UltronVoiceService.wakeNow(context)
                                        } else {
                                            UltronVoiceService.stopLiveSession(context)
                                        }
                                    }
                                    .testTag("assist_overlay_orb"),
                                contentAlignment = Alignment.Center
                            ) {
                                UltronFaceOrb(
                                    mode = displayFaceMode,
                                    audioLevel = voiceState.audioLevel,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column {
                                Text(
                                    text = "Ultron",
                                    color = UltronTextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = displayStatus,
                                    color = UltronCrimsonBright,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onOpenFullApp,
                                modifier = Modifier.testTag("assist_overlay_expand")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInFull,
                                    contentDescription = "Open full Ultron app",
                                    tint = UltronTextPrimary
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("assist_overlay_close")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close assistant",
                                    tint = UltronTextMuted
                                )
                            }
                        }
                    }

                    // Live transcript / answer card
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp, max = 140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = displayBody,
                            color = UltronTextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    // Quick suggestion chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "Screen samjhao" to "What is on my screen right now?",
                            "Torch" to "Flashlight on",
                            "Notifications" to "Read my notifications",
                            "Battery" to "Get device battery and storage status",
                            "Files" to "Open Files home"
                        ).forEach { (label, query) ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(UltronPillBg)
                                    .border(1.dp, UltronCardBorder, RoundedCornerShape(18.dp))
                                    .clickable(role = Role.Button) {
                                        submitQuickPrompt(query)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = UltronPillText,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Quick text / mic bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assist_overlay_input"),
                            placeholder = {
                                Text("Ask or type command...", color = UltronTextMuted)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(22.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = UltronCrimsonBright,
                                unfocusedBorderColor = UltronCardBorder,
                                focusedTextColor = UltronTextPrimary,
                                unfocusedTextColor = UltronTextPrimary,
                                cursorColor = UltronCrimsonBright,
                                focusedContainerColor = Color.White.copy(alpha = 0.04f),
                                unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submitQuickPrompt(inputText) })
                        )

                        IconButton(
                            onClick = {
                                if (voiceState.faceMode == UltronFaceMode.IDLE) {
                                    UltronVoiceService.wakeNow(context)
                                } else {
                                    UltronVoiceService.stopLiveSession(context)
                                }
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (voiceState.faceMode == UltronFaceMode.LISTENING) UltronCrimson
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .testTag("assist_overlay_mic")
                        ) {
                            Icon(
                                imageVector = if (voiceState.faceMode == UltronFaceMode.LISTENING) {
                                    Icons.Outlined.Stop
                                } else {
                                    Icons.Outlined.Mic
                                },
                                contentDescription = "Toggle voice listening",
                                tint = UltronTextPrimary
                            )
                        }

                        if (inputText.isNotBlank()) {
                            IconButton(
                                onClick = { submitQuickPrompt(inputText) },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(UltronCrimson)
                                    .testTag("assist_overlay_send")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send command",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
