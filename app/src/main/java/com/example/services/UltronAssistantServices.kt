package com.example.services

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.UltronApp
import com.example.agent.ExecutionMode
import com.example.core.UltronLog
import com.example.voice.ChatMessage
import com.example.voice.ChatRole
import com.example.voice.UltronFaceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Registers Ultron as an Android Digital Assistant (VoiceInteractionService).
 */
class UltronVoiceInteractionService : VoiceInteractionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onReady() {
        super.onReady()
        UltronLog.d("Digital assistant service ready")
        val app = application as? UltronApp ?: return
        scope.launch {
            val settings = app.preferences.currentSettings()
            val hasMic = ContextCompat.checkSelfPermission(
                this@UltronVoiceInteractionService,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (settings.wakeWordEnabled && hasMic && app.keystoreVault.hasCoreAccessKey()) {
                runCatching {
                    UltronVoiceService.startStandby(this@UltronVoiceInteractionService)
                }.onFailure {
                    UltronLog.w("Standby launch from assistant service deferred")
                }
            }
        }
    }

    override fun onShutdown() {
        scope.cancel()
        super.onShutdown()
    }
}

class UltronVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return UltronVoiceInteractionSession(this)
    }
}

/**
 * Renders Ultron's sleek floating bottom popup directly over the active app or lockscreen
 * when triggered by the side/power button or assist gesture.
 */
class UltronVoiceInteractionSession(
    private val hostContext: Context
) : VoiceInteractionSession(hostContext) {

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uiCollectorJob: Job? = null
    private var orbAnimator: ObjectAnimator? = null

    private var statusTextView: TextView? = null
    private var bodyScrollView: ScrollView? = null
    private var bodyTextView: TextView? = null
    private var orbRingView: View? = null
    private var waveformView: UltronWaveformView? = null
    private var actionIconBtn: ImageButton? = null
    private var inputField: EditText? = null
    private var hasPromptedInSession = false

    override fun onCreateContentView(): View {
        val root = FrameLayout(hostContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#22000000"))
            setOnClickListener { dismissSession() }
        }

        val cardWrapper = FrameLayout(hostContext).apply {
            setBackgroundResource(R.drawable.bg_assist_sheet)
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply {
                leftMargin = dp(12)
                rightMargin = dp(12)
                bottomMargin = dp(14)
            }
        }

        // Subtle expand button in top-right corner
        val expandBtn = ImageButton(hostContext).apply {
            setImageResource(R.drawable.ic_assist_expand)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Open full Ultron app"
            layoutParams = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6)
                marginEnd = dp(6)
            }
            setOnClickListener { openFullAppAndHide() }
        }
        cardWrapper.addView(expandBtn)

        val column = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Centered Ultron face orb
        val orbContainer = FrameLayout(hostContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            contentDescription = "Tap to toggle Ultron voice"
            setOnClickListener { toggleVoice() }
        }
        val ring = View(hostContext).apply {
            setBackgroundResource(R.drawable.bg_assist_orb_ring)
            layoutParams = FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER)
        }
        orbRingView = ring
        val face = ImageView(hostContext).apply {
            setImageResource(R.drawable.ultron_face)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER)
        }
        orbContainer.addView(ring)
        orbContainer.addView(face)
        column.addView(orbContainer)

        // Bold centered status headline ("Listening...")
        val statusTv = TextView(hostContext).apply {
            text = "Listening..."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        statusTextView = statusTv
        column.addView(statusTv)

        // Animated crimson audio waveform bars
        val wave = UltronWaveformView(hostContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(250),
                dp(34)
            ).apply {
                topMargin = dp(12)
            }
        }
        waveformView = wave
        column.addView(wave)

        // Compact transcript / reply view (hidden until speech/answer arrives)
        val bodyScroll = ScrollView(hostContext).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        val bodyTv = TextView(hostContext).apply {
            text = ""
            setTextColor(Color.parseColor("#EFE4E6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            gravity = Gravity.CENTER
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        bodyTextView = bodyTv
        bodyScrollView = bodyScroll
        bodyScroll.addView(bodyTv)
        column.addView(bodyScroll)

        // Pill-shaped bottom input bar with integrated crimson mic / send icon
        val inputPill = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_assist_input)
            setPadding(dp(16), dp(2), dp(4), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        }

        val edit = EditText(hostContext).apply {
            hint = "Talk or type to Ultron..."
            setHintTextColor(Color.parseColor("#88EFE4E6"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            background = null
            setPadding(0, dp(10), dp(8), dp(10))
            minHeight = dp(48)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val txt = text?.toString().orEmpty()
                    if (txt.isNotBlank()) {
                        setText("")
                        sendQuickText(txt)
                    }
                    true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    updateInputActionIcon()
                }
            })
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputField = edit
        inputPill.addView(edit)

        val actionBtn = ImageButton(hostContext).apply {
            setImageResource(R.drawable.ic_assist_mic)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Voice or send"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener {
                val txt = inputField?.text?.toString().orEmpty()
                if (txt.isNotBlank()) {
                    inputField?.setText("")
                    sendQuickText(txt)
                } else {
                    toggleVoice()
                }
            }
        }
        actionIconBtn = actionBtn
        inputPill.addView(actionBtn)

        column.addView(inputPill)
        cardWrapper.addView(column)
        root.addView(cardWrapper)
        return root
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        hasPromptedInSession = false
        UltronLog.d("Digital assistant compact popup shown (flags=$showFlags)")

        val app = hostContext.applicationContext as? UltronApp
        val hasMic = ContextCompat.checkSelfPermission(
            hostContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (app != null && hasMic && app.keystoreVault.hasCoreAccessKey()) {
            runCatching { UltronVoiceService.wakeNow(hostContext) }
        }

        startOrbPulse()
        waveformView?.startAnimation()
        observeUiState(app)
    }

    override fun onHide() {
        uiCollectorJob?.cancel()
        uiCollectorJob = null
        orbAnimator?.cancel()
        orbAnimator = null
        waveformView?.stopAnimation()
        super.onHide()
    }

    override fun onDestroy() {
        uiCollectorJob?.cancel()
        orbAnimator?.cancel()
        waveformView?.stopAnimation()
        sessionScope.cancel()
        super.onDestroy()
    }

    private fun updateInputActionIcon() {
        val hasText = !inputField?.text?.toString().isNullOrBlank()
        actionIconBtn?.setImageResource(
            if (hasText) R.drawable.ic_assist_send else R.drawable.ic_assist_mic
        )
    }

    private fun observeUiState(app: UltronApp?) {
        app ?: return
        uiCollectorJob?.cancel()
        uiCollectorJob = sessionScope.launch {
            combine(app.voiceStateHolder.state, app.voiceStateHolder.chatMessages) { ui, msgs ->
                ui to msgs.lastOrNull()
            }.collect { (ui, lastMsg) ->
                val headline = when (ui.faceMode) {
                    UltronFaceMode.LISTENING -> "Listening..."
                    UltronFaceMode.SPEAKING -> "Speaking..."
                    UltronFaceMode.THINKING -> "Thinking..."
                    UltronFaceMode.IDLE -> if (hasPromptedInSession) "Ultron" else "Listening..."
                }
                statusTextView?.text = headline
                waveformView?.updateAudio(ui.faceMode, ui.audioLevel)

                val body = when {
                    hasPromptedInSession && lastMsg != null -> lastMsg.text
                    ui.faceMode != UltronFaceMode.IDLE &&
                        ui.transcriptLine.isNotBlank() &&
                        !ui.transcriptLine.startsWith("Say \"Ultron\"") &&
                        !ui.transcriptLine.startsWith("Tap ") -> ui.transcriptLine
                    else -> ""
                }
                if (body.isNotBlank()) {
                    bodyTextView?.text = body
                    bodyScrollView?.visibility = View.VISIBLE
                } else {
                    bodyScrollView?.visibility = View.GONE
                }
            }
        }
    }

    private fun toggleVoice() {
        val app = hostContext.applicationContext as? UltronApp ?: return
        val mode = app.voiceStateHolder.state.value.faceMode
        if (mode == UltronFaceMode.IDLE) {
            UltronVoiceService.wakeNow(hostContext)
        } else {
            UltronVoiceService.stopLiveSession(hostContext)
        }
    }

    private fun sendQuickText(prompt: String) {
        val app = hostContext.applicationContext as? UltronApp ?: return
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        hasPromptedInSession = true
        val prior = app.voiceStateHolder.chatMessages.value
        app.voiceStateHolder.addMessage(ChatMessage(role = ChatRole.USER, text = clean, isVoice = false))
        val payload = app.multimodalPipeline.normalizeRequest(
            goal = clean,
            attachments = emptyList(),
            allowRoot = false,
            dryRun = false,
            executionMode = ExecutionMode.MULTIMODAL_TEXT
        )
        sessionScope.launch {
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
                    transcriptLine = result.replyText
                )
            }
        }
    }

    private fun openFullAppAndHide() {
        val launchIntent = Intent(hostContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { hostContext.startActivity(launchIntent) }
        runCatching { hide() }
    }

    private fun dismissSession() {
        UltronVoiceService.stopLiveSession(hostContext)
        runCatching { hide() }
    }

    private fun startOrbPulse() {
        val target = orbRingView ?: return
        orbAnimator?.cancel()
        orbAnimator = ObjectAnimator.ofPropertyValuesHolder(
            target,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.12f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.65f, 1.0f)
        ).apply {
            duration = 950L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            hostContext.resources.displayMetrics
        ).toInt()
    }
}

/**
 * Symmetric crimson audio bar waveform for the system VoiceInteractionSession popup.
 */
private class UltronWaveformView(context: Context) : View(context) {
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2439")
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private var phase = 0f
    private var currentMode = UltronFaceMode.LISTENING
    private var audioLevel = 0.35f

    private var animator: ValueAnimator? = null

    fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, (2f * PI).toFloat()).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    fun updateAudio(mode: UltronFaceMode, level: Float) {
        currentMode = mode
        audioLevel = level.coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barCount = 27
        val slotW = w / barCount
        val barW = (slotW * 0.45f).coerceAtLeast(4f)
        val midY = h / 2f
        val maxH = h * 0.90f
        val amp = when (currentMode) {
            UltronFaceMode.SPEAKING -> 0.58f + audioLevel * 0.42f
            UltronFaceMode.LISTENING -> 0.45f + audioLevel * 0.55f
            UltronFaceMode.THINKING -> 0.50f
            UltronFaceMode.IDLE -> 0.25f
        }

        for (i in 0 until barCount) {
            val normCenter = 1f - abs((i - (barCount - 1) / 2f) / ((barCount - 1) / 2f))
            val envelope = 0.25f + 0.75f * (normCenter * normCenter * 0.6f + normCenter * 0.4f)
            val ripple = abs(sin(phase + i * 0.65f))
            val barH = (barW + (maxH - barW) * envelope * (0.28f + 0.72f * ripple) * amp)
                .coerceIn(barW, maxH)
            val x = i * slotW + (slotW - barW) / 2f
            val top = midY - barH / 2f
            barPaint.alpha = (185 + (70 * normCenter).toInt()).coerceIn(0, 255)
            rect.set(x, top, x + barW, top + barH)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
        }
    }
}
