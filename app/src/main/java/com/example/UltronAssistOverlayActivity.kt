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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agent.ExecutionMode
import com.example.services.UltronVoiceService
import com.example.ui.components.UltronFaceOrb
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCrimson
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.UltronTheme
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.UltronFaceMode
import com.example.voice.UltronTextToSpeech
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Compact floating popup card shown when Ultron is invoked via the device power/side
 * assistant button, corner swipe, or lockscreen wake.
 * Keeps the active app or lockscreen wallpaper visible underneath.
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
                    isPreviewOnly = intent?.getBooleanExtra(EXTRA_PREVIEW_ONLY, false) == true,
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
    isPreviewOnly: Boolean,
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
    var hasSubmittedPromptHere by remember { mutableStateOf(false) }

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
        hasSubmittedPromptHere = true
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
                        statusHeadline = "Thinking...",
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
                        statusHeadline = "Ready",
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

    val displayFaceMode = when {
        isThinking -> UltronFaceMode.THINKING
        isPreviewOnly && voiceState.faceMode == UltronFaceMode.IDLE -> UltronFaceMode.LISTENING
        else -> voiceState.faceMode
    }

    val displayHeadline = when {
        isThinking -> "Thinking..."
        displayFaceMode == UltronFaceMode.LISTENING -> "Listening..."
        displayFaceMode == UltronFaceMode.SPEAKING -> "Speaking..."
        displayFaceMode == UltronFaceMode.THINKING -> "Thinking..."
        hasSubmittedPromptHere && chatMessages.lastOrNull()?.role == ChatRole.ULTRON -> "Ultron"
        else -> "Listening..."
    }

    val latestMessage = if (hasSubmittedPromptHere) chatMessages.lastOrNull() else null
    val activeTranscript = when {
        latestMessage != null -> latestMessage.text
        voiceState.faceMode != UltronFaceMode.IDLE &&
            voiceState.transcriptLine.isNotBlank() &&
            !voiceState.transcriptLine.startsWith("Say \"Ultron\"") &&
            !voiceState.transcriptLine.startsWith("Tap ") -> voiceState.transcriptLine
        else -> null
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
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .border(
                        width = 1.5.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                UltronCrimsonBright.copy(alpha = 0.90f),
                                UltronCrimson.copy(alpha = 0.55f)
                            )
                        ),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .testTag("assist_overlay_sheet"),
                shape = RoundedCornerShape(28.dp),
                color = Color(0xF5110407),
                tonalElevation = 8.dp,
                shadowElevation = 20.dp
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Subtle expand-to-full-app button in top-right corner
                    IconButton(
                        onClick = onOpenFullApp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .testTag("assist_overlay_expand")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInFull,
                            contentDescription = "Open full Ultron app",
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Centered animated Ultron face orb
                        Box(
                            modifier = Modifier
                                .size(86.dp)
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

                        Spacer(modifier = Modifier.height(10.dp))

                        // Bold centered status headline
                        Text(
                            text = displayHeadline,
                            color = UltronTextPrimary,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Animated crimson vertical-bar waveform
                        UltronCrimsonWaveform(
                            mode = displayFaceMode,
                            audioLevel = if (isPreviewOnly && voiceState.audioLevel < 0.1f) 0.45f else voiceState.audioLevel,
                            modifier = Modifier
                                .fillMaxWidth(0.78f)
                                .height(34.dp)
                        )

                        if (!activeTranscript.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 104.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = activeTranscript,
                                    color = UltronTextPrimary.copy(alpha = 0.92f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Pill input bar with inline crimson mic / send control
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(26.dp))
                                .background(Color(0xFF19070B))
                                .border(
                                    width = 1.dp,
                                    color = UltronCrimsonBright.copy(alpha = 0.38f),
                                    shape = RoundedCornerShape(26.dp)
                                )
                                .padding(start = 18.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (inputText.isEmpty()) {
                                    Text(
                                        text = "Talk or type to Ultron...",
                                        color = UltronTextMuted.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = UltronTextPrimary
                                    ),
                                    cursorBrush = SolidColor(UltronCrimsonBright),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(onSend = { submitQuickPrompt(inputText) }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("assist_overlay_input")
                                )
                            }

                            if (inputText.isNotBlank()) {
                                IconButton(
                                    onClick = { submitQuickPrompt(inputText) },
                                    modifier = Modifier.testTag("assist_overlay_send")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send command",
                                        tint = UltronCrimsonBright,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        if (voiceState.faceMode == UltronFaceMode.IDLE) {
                                            UltronVoiceService.wakeNow(context)
                                        } else {
                                            UltronVoiceService.stopLiveSession(context)
                                        }
                                    },
                                    modifier = Modifier.testTag("assist_overlay_mic")
                                ) {
                                    Icon(
                                        imageVector = if (voiceState.faceMode == UltronFaceMode.LISTENING) {
                                            Icons.Outlined.Mic
                                        } else if (voiceState.faceMode != UltronFaceMode.IDLE) {
                                            Icons.Outlined.Stop
                                        } else {
                                            Icons.Outlined.Mic
                                        },
                                        contentDescription = "Toggle voice listening",
                                        tint = UltronCrimsonBright,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UltronCrimsonWaveform(
    mode: UltronFaceMode,
    audioLevel: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "ultron_waveform")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mode == UltronFaceMode.THINKING) 800 else 1150,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wave_pulse"
    )

    val activeAmp = when (mode) {
        UltronFaceMode.SPEAKING -> (0.55f + audioLevel.coerceIn(0f, 1f) * 0.45f) * pulse
        UltronFaceMode.LISTENING -> (0.42f + audioLevel.coerceIn(0f, 1f) * 0.58f) * pulse
        UltronFaceMode.THINKING -> 0.52f
        UltronFaceMode.IDLE -> 0.24f
    }.coerceIn(0.18f, 1.0f)

    Canvas(modifier = modifier) {
        val barCount = 27
        val slotW = size.width / barCount
        val barW = (slotW * 0.46f).coerceIn(3.dp.toPx(), 6.dp.toPx())
        val midY = size.height / 2f
        val maxH = size.height * 0.92f
        val minDotH = barW

        for (i in 0 until barCount) {
            val normCenter = 1f - abs((i - (barCount - 1) / 2f) / ((barCount - 1) / 2f))
            val envelope = 0.25f + 0.75f * (normCenter * normCenter * 0.6f + normCenter * 0.4f)
            val ripple = abs(sin(phase + i * 0.65f))
            val h = (minDotH + (maxH - minDotH) * envelope * (0.28f + 0.72f * ripple) * activeAmp)
                .coerceIn(minDotH, maxH)
            val x = i * slotW + (slotW - barW) / 2f
            val y = midY - h / 2f
            drawRoundRect(
                color = UltronCrimsonBright.copy(alpha = 0.75f + 0.25f * normCenter),
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}
