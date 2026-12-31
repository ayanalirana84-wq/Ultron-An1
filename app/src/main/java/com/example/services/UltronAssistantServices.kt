package com.example.services

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
 * Renders Ultron's compact bottom-sheet assistant UI directly over the active app or lockscreen
 * when triggered by the side button, power hold, or corner swipe — keeping full-screen MainActivity
 * untouched unless the operator taps "Full App".
 */
class UltronVoiceInteractionSession(
    private val hostContext: Context
) : VoiceInteractionSession(hostContext) {

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uiCollectorJob: Job? = null
    private var orbAnimator: ObjectAnimator? = null

    private var statusTextView: TextView? = null
    private var bodyTextView: TextView? = null
    private var orbRingView: View? = null
    private var micButtonView: TextView? = null
    private var inputField: EditText? = null

    override fun onCreateContentView(): View {
        val root = FrameLayout(hostContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#66000000"))
            setOnClickListener { dismissSession() }
        }

        val sheet = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_assist_sheet)
            setPadding(dp(18), dp(12), dp(18), dp(18))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            }
        }

        // Handle bar
        val handle = View(hostContext).apply {
            setBackgroundColor(Color.parseColor("#44FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
        }
        sheet.addView(handle)

        // Top header row: Mini Orb + Ultron status + Full App + Close
        val headerRow = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val orbContainer = FrameLayout(hostContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            contentDescription = "Tap to toggle Ultron voice"
            setOnClickListener { toggleVoice() }
        }
        val ring = View(hostContext).apply {
            setBackgroundResource(R.drawable.bg_assist_orb_ring)
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER)
        }
        orbRingView = ring
        val face = ImageView(hostContext).apply {
            setImageResource(R.drawable.ultron_face)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
        }
        orbContainer.addView(ring)
        orbContainer.addView(face)
        headerRow.addView(orbContainer)

        val titleCol = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        val titleTv = TextView(hostContext).apply {
            text = "Ultron"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            paint.isFakeBoldText = true
        }
        val statusTv = TextView(hostContext).apply {
            text = "Listening..."
            setTextColor(Color.parseColor("#FF4A5A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        statusTextView = statusTv
        titleCol.addView(titleTv)
        titleCol.addView(statusTv)
        headerRow.addView(titleCol)

        val expandBtn = makeActionPill("Full App") {
            openFullAppAndHide()
        }
        headerRow.addView(expandBtn)

        val closeBtn = makeActionPill("Close") {
            dismissSession()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        }
        headerRow.addView(closeBtn)
        sheet.addView(headerRow)

        // Transcript / Answer scroll box
        val bodyScroll = ScrollView(hostContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        val bodyTv = TextView(hostContext).apply {
            text = "Say a command or ask anything..."
            setTextColor(Color.parseColor("#F5EAEB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#18FFFFFF"))
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
        }
        bodyTextView = bodyTv
        bodyScroll.addView(bodyTv)
        sheet.addView(bodyScroll)

        // Quick action chips row
        val chipScroll = HorizontalScrollView(hostContext).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        val chipRow = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val quickActions = listOf(
            "Screen?" to "What is on my screen right now?",
            "Torch" to "Flashlight on",
            "Alerts" to "Read my notifications",
            "Battery" to "Get device battery and storage status",
            "Files" to "Open Files home"
        )
        quickActions.forEachIndexed { idx, (label, prompt) ->
            val chip = makeActionPill(label) {
                sendQuickText(prompt)
            }
            if (idx > 0) {
                (chip.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            }
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        sheet.addView(chipScroll)

        // Bottom input row: EditText + Mic + Send
        val inputRow = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        val edit = EditText(hostContext).apply {
            hint = "Type command..."
            setHintTextColor(Color.parseColor("#99FFFFFF"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setBackgroundResource(R.drawable.bg_assist_input)
            setPadding(dp(14), dp(10), dp(14), dp(10))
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
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputField = edit
        inputRow.addView(edit)

        val micBtn = makeActionPill("Mic") {
            toggleVoice()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        }
        micButtonView = micBtn
        inputRow.addView(micBtn)

        val sendBtn = makeActionPill("Send") {
            val txt = inputField?.text?.toString().orEmpty()
            if (txt.isNotBlank()) {
                inputField?.setText("")
                sendQuickText(txt)
            }
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
        }
        inputRow.addView(sendBtn)

        sheet.addView(inputRow)
        root.addView(sheet)
        return root
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        UltronLog.d("Digital assistant compact sheet shown (flags=$showFlags)")

        val app = hostContext.applicationContext as? UltronApp
        val hasMic = ContextCompat.checkSelfPermission(
            hostContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (app != null && hasMic && app.keystoreVault.hasCoreAccessKey()) {
            runCatching { UltronVoiceService.wakeNow(hostContext) }
        }

        startOrbPulse()
        observeUiState(app)
    }

    override fun onHide() {
        uiCollectorJob?.cancel()
        uiCollectorJob = null
        orbAnimator?.cancel()
        orbAnimator = null
        super.onHide()
    }

    override fun onDestroy() {
        uiCollectorJob?.cancel()
        orbAnimator?.cancel()
        sessionScope.cancel()
        super.onDestroy()
    }

    private fun observeUiState(app: UltronApp?) {
        app ?: return
        uiCollectorJob?.cancel()
        uiCollectorJob = sessionScope.launch {
            combine(app.voiceStateHolder.state, app.voiceStateHolder.chatMessages) { ui, msgs ->
                ui to msgs.lastOrNull()
            }.collect { (ui, lastMsg) ->
                statusTextView?.text = ui.statusHeadline
                bodyTextView?.text = lastMsg?.text ?: ui.transcriptLine
                micButtonView?.text = if (ui.faceMode == UltronFaceMode.IDLE) "Mic" else "Stop"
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

    private fun makeActionPill(label: String, onClick: () -> Unit): TextView {
        return TextView(hostContext).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_assist_chip)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minWidth = dp(48)
            minHeight = dp(48)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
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
