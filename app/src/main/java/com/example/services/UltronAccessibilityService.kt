package com.example.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.core.UltronLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

data class ScreenNodeSnapshot(
    val index: Int,
    val text: String,
    val contentDescription: String,
    val className: String,
    val viewId: String = "",
    val hintText: String = "",
    val clickable: Boolean,
    val longClickable: Boolean = false,
    val editable: Boolean,
    val scrollable: Boolean,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val focused: Boolean = false,
    val enabled: Boolean = true,
    val bounds: Rect
)

class UltronAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        UltronLog.d("Accessibility control connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Tracked on demand across active & interactive windows
    }

    override fun onInterrupt() {
        UltronLog.w("Accessibility control interrupted")
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun readScreenTree(maxNodes: Int = 110): Pair<String, List<ScreenNodeSnapshot>> {
        val activeRoot = rootInActiveWindow
        val roots = collectInteractiveRoots(activeRoot)
        if (roots.isEmpty()) return Pair("unknown", emptyList())

        val pkg = activeRoot?.packageName?.toString()
            ?: roots.firstOrNull()?.packageName?.toString()
            ?: "unknown"

        val nodes = mutableListOf<ScreenNodeSnapshot>()
        val counter = AtomicInteger(0)
        val seenBoundsKeys = HashSet<String>()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || nodes.size >= maxNodes) return
            if (!node.isVisibleToUser) {
                return
            }

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val hasValidBounds = rect.width() > 0 && rect.height() > 0

            val isPassword = node.isPassword
            val rawText = if (isPassword) "[REDACTED_PASSWORD_FIELD]" else node.text?.toString()?.trim().orEmpty()
            val rawDesc = if (isPassword) "[REDACTED]" else node.contentDescription?.toString()?.trim().orEmpty()
            val rawHint = if (isPassword || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                ""
            } else {
                node.hintText?.toString()?.trim().orEmpty()
            }
            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()

            val looksSensitive = containsSensitiveOtpOrPayment(rawText) ||
                containsSensitiveOtpOrPayment(rawDesc) ||
                containsSensitiveOtpOrPayment(rawHint)
            val safeText = if (looksSensitive) "[REDACTED_SENSITIVE_CODE]" else rawText
            val safeDesc = if (looksSensitive) "[REDACTED_SENSITIVE_CODE]" else rawDesc
            val safeHint = if (looksSensitive) "[REDACTED_SENSITIVE_CODE]" else rawHint

            val isMeaningful = safeText.isNotEmpty() ||
                safeDesc.isNotEmpty() ||
                safeHint.isNotEmpty() ||
                node.isClickable ||
                node.isLongClickable ||
                node.isEditable ||
                node.isScrollable ||
                node.isCheckable

            if (hasValidBounds && isMeaningful) {
                val dedupKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}:$safeText:$safeDesc:$viewId"
                if (seenBoundsKeys.add(dedupKey)) {
                    nodes.add(
                        ScreenNodeSnapshot(
                            index = counter.getAndIncrement(),
                            text = safeText,
                            contentDescription = safeDesc,
                            className = node.className?.toString()?.substringAfterLast('.') ?: "",
                            viewId = viewId,
                            hintText = safeHint,
                            clickable = node.isClickable,
                            longClickable = node.isLongClickable,
                            editable = node.isEditable,
                            scrollable = node.isScrollable,
                            checked = node.isChecked,
                            selected = node.isSelected,
                            focused = node.isFocused,
                            enabled = node.isEnabled,
                            bounds = rect
                        )
                    )
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        roots.forEach { traverse(it) }
        return Pair(pkg, nodes)
    }

    private fun collectInteractiveRoots(activeRoot: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val list = mutableListOf<AccessibilityNodeInfo>()
        if (activeRoot != null) list.add(activeRoot)

        val extraWindows = runCatching { windows }.getOrNull().orEmpty()
        for (win in extraWindows) {
            if (win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val root = win.root ?: continue
            if (root !== activeRoot && list.none { it == root }) {
                list.add(root)
            }
        }
        return list
    }

    suspend fun tapByTextOrIndex(query: String?, index: Int?): Boolean {
        val (_, snapshots) = readScreenTree()
        val match = findBestMatchingNode(snapshots, query, index) ?: return false
        return tapSnapshotNode(match)
    }

    suspend fun tapSnapshotNode(match: ScreenNodeSnapshot): Boolean {
        val roots = collectInteractiveRoots(rootInActiveWindow)
        for (root in roots) {
            val node = findNodeByBounds(root, match.bounds)
            var current: AccessibilityNodeInfo? = node
            var depth = 0
            while (current != null && depth < 6) {
                if (current.isClickable && current.isEnabled) {
                    if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                }
                current = current.parent
                depth++
            }
        }

        // Reliable human-like gesture fallback for Compose/Flutter/WebView/custom views
        val cx = match.bounds.centerX().toFloat()
        val cy = match.bounds.centerY().toFloat()
        if (cx > 0f && cy > 0f) {
            return tapCoordinates(cx, cy)
        }
        return false
    }

    suspend fun longPressByTextOrIndex(query: String?, index: Int?): Boolean {
        val (_, snapshots) = readScreenTree()
        val match = findBestMatchingNode(snapshots, query, index) ?: return false
        val roots = collectInteractiveRoots(rootInActiveWindow)
        for (root in roots) {
            val node = findNodeByBounds(root, match.bounds)
            var current: AccessibilityNodeInfo? = node
            var depth = 0
            while (current != null && depth < 5) {
                if (current.isLongClickable && current.isEnabled) {
                    if (current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                        return true
                    }
                }
                current = current.parent
                depth++
            }
        }
        val cx = match.bounds.centerX().toFloat()
        val cy = match.bounds.centerY().toFloat()
        return if (cx > 0f && cy > 0f) longPressCoordinates(cx, cy) else false
    }

    suspend fun tapCoordinates(x: Float, y: Float): Boolean = performStrokeGesture(
        x1 = x, y1 = y, x2 = x, y2 = y, durationMs = 65L
    )

    suspend fun longPressCoordinates(x: Float, y: Float, durationMs: Long = 650L): Boolean =
        performStrokeGesture(x1 = x, y1 = y, x2 = x, y2 = y, durationMs = durationMs)

    suspend fun doubleTapCoordinates(x: Float, y: Float): Boolean {
        val first = tapCoordinates(x, y)
        if (!first) return false
        delay(85L)
        return tapCoordinates(x, y)
    }

    fun typeText(text: String, targetHint: String?, submitIme: Boolean = false): Boolean {
        if (containsSensitiveOtpOrPayment(text)) return false
        val roots = collectInteractiveRoots(rootInActiveWindow)
        if (roots.isEmpty()) return false

        val editableNodes = mutableListOf<AccessibilityNodeInfo>()
        fun collectEditable(node: AccessibilityNodeInfo?) {
            if (node == null || !node.isVisibleToUser) return
            if (node.isEditable && !node.isPassword && node.isEnabled) {
                editableNodes.add(node)
            }
            for (i in 0 until node.childCount) {
                collectEditable(node.getChild(i))
            }
        }
        roots.forEach { collectEditable(it) }

        val target = if (!targetHint.isNullOrBlank()) {
            editableNodes.firstOrNull { node ->
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString().orEmpty()
                } else ""
                val vid = node.viewIdResourceName?.substringAfterLast('/').orEmpty()
                node.text?.toString()?.contains(targetHint, ignoreCase = true) == true ||
                    hint.contains(targetHint, ignoreCase = true) ||
                    node.contentDescription?.toString()?.contains(targetHint, ignoreCase = true) == true ||
                    vid.contains(targetHint, ignoreCase = true)
            } ?: editableNodes.firstOrNull { it.isFocused } ?: editableNodes.firstOrNull()
        } else {
            editableNodes.firstOrNull { it.isFocused } ?: editableNodes.firstOrNull()
        } ?: return false

        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (typed && submitIme && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return typed
    }

    suspend fun scrollScreen(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollables = mutableListOf<AccessibilityNodeInfo>()
        fun collectScrollable(node: AccessibilityNodeInfo?) {
            if (node == null || !node.isVisibleToUser) return
            if (node.isScrollable) scrollables.add(node)
            for (i in 0 until node.childCount) collectScrollable(node.getChild(i))
        }
        collectScrollable(root)

        val action = when (direction.lowercase()) {
            "up", "backward", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        for (node in scrollables) {
            if (node.performAction(action)) return true
        }

        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val dist = dm.heightPixels * 0.28f
        return when (direction.lowercase()) {
            "up", "backward" -> swipeCoordinates(cx, cy - dist, cx, cy + dist)
            else -> swipeCoordinates(cx, cy + dist, cx, cy - dist)
        }
    }

    suspend fun scrollToText(query: String, maxScrolls: Int = 5, direction: String = "down"): ScreenNodeSnapshot? {
        repeat(maxScrolls + 1) { attempt ->
            val (_, nodes) = readScreenTree()
            val match = findBestMatchingNode(nodes, query, null)
            if (match != null) return match
            if (attempt < maxScrolls) {
                val moved = scrollScreen(direction)
                if (!moved) return null
                delay(380L)
            }
        }
        return null
    }

    suspend fun swipeDirection(direction: String, durationMs: Long = 260L): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return when (direction.lowercase()) {
            "left" -> swipeCoordinates(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f, durationMs)
            "right" -> swipeCoordinates(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f, durationMs)
            "up" -> swipeCoordinates(w * 0.5f, h * 0.76f, w * 0.5f, h * 0.24f, durationMs)
            "down" -> swipeCoordinates(w * 0.5f, h * 0.24f, w * 0.5f, h * 0.76f, durationMs)
            else -> false
        }
    }

    suspend fun swipeCoordinates(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 260L
    ): Boolean = performStrokeGesture(x1, y1, x2, y2, durationMs)

    private suspend fun performStrokeGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): Boolean = withContext(Dispatchers.Main) {
        val safeDuration = durationMs.coerceIn(30L, 3000L)
        val path = Path().apply {
            moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
            if (x1 != x2 || y1 != y2) {
                lineTo(x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, safeDuration))
            .build()
        val result = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                result.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                result.complete(false)
            }
        }, null)
        if (!dispatched) return@withContext false
        result.await()
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun openPowerDialog(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun getScreenDimensions(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        return Pair(dm.widthPixels, dm.heightPixels)
    }

    suspend fun captureScreenshotToFile(outputFile: File): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext false
        val deferred = CompletableDeferred<Boolean>()
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                            if (hwBitmap == null) {
                                deferred.complete(false)
                                return
                            }
                            val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            outputFile.parentFile?.mkdirs()
                            FileOutputStream(outputFile).use { out ->
                                softBitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                            }
                            softBitmap.recycle()
                            deferred.complete(outputFile.exists() && outputFile.length() > 0L)
                        } catch (t: Throwable) {
                            UltronLog.e("Screenshot encoding failed", t)
                            deferred.complete(false)
                        } finally {
                            buffer.close()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        UltronLog.w("Accessibility screenshot failed code=$errorCode")
                        deferred.complete(false)
                    }
                }
            )
            deferred.await()
        } catch (t: Throwable) {
            UltronLog.e("Accessibility screenshot unavailable", t)
            false
        }
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo?, target: Rect): AccessibilityNodeInfo? {
        if (node == null) return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect == target) return node
        for (i in 0 until node.childCount) {
            val found = findNodeByBounds(node.getChild(i), target)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: UltronAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null

        fun findBestMatchingNode(
            snapshots: List<ScreenNodeSnapshot>,
            query: String?,
            index: Int?
        ): ScreenNodeSnapshot? {
            if (index != null) {
                return snapshots.firstOrNull { it.index == index }
            }
            val clean = query?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val qLower = clean.lowercase()

            return snapshots
                .mapNotNull { snap ->
                    val score = scoreNodeMatch(snap, qLower)
                    if (score > 0) snap to score else null
                }
                .maxByOrNull { it.second }
                ?.first
        }

        private fun scoreNodeMatch(snap: ScreenNodeSnapshot, qLower: String): Int {
            val fields = listOf(
                snap.text.lowercase(),
                snap.contentDescription.lowercase(),
                snap.hintText.lowercase(),
                snap.viewId.lowercase()
            ).filter { it.isNotBlank() }

            if (fields.isEmpty()) return 0

            var best = 0
            for (f in fields) {
                val base = when {
                    f == qLower -> 100
                    f.startsWith(qLower) -> 75
                    f.split(" ", "_", "-", "/").any { it == qLower } -> 65
                    f.contains(qLower) -> 45
                    else -> 0
                }
                if (base > best) best = base
            }
            if (best == 0) return 0
            if (snap.clickable) best += 12
            if (snap.enabled) best += 8
            if (snap.editable) best += 4
            return best
        }

        fun openAppByName(context: android.content.Context, appName: String): Boolean {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(mainIntent, 0)
            val query = appName.trim().lowercase()
            val match = apps.firstOrNull {
                it.loadLabel(pm).toString().equals(query, ignoreCase = true)
            } ?: apps.firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(query)
            } ?: return false

            val launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            return true
        }

        private fun containsSensitiveOtpOrPayment(text: String): Boolean {
            if (text.isBlank()) return false
            val lower = text.lowercase()
            val sensitiveKeywords = listOf("otp", "verification code", "one-time password", "pin code", "cvv", "mpin")
            return sensitiveKeywords.any { lower.contains(it) }
        }
    }
}
