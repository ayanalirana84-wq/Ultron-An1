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
import com.example.core.UltronLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

data class ScreenNodeSnapshot(
    val index: Int,
    val text: String,
    val contentDescription: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: Rect
)

class UltronAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        UltronLog.d("Accessibility control connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events handled reactively when tools inspect rootInActiveWindow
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

    fun readScreenTree(maxNodes: Int = 80): Pair<String, List<ScreenNodeSnapshot>> {
        val root = rootInActiveWindow ?: return Pair("unknown", emptyList())
        val pkg = root.packageName?.toString() ?: "unknown"
        val nodes = mutableListOf<ScreenNodeSnapshot>()
        val counter = AtomicInteger(0)

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || nodes.size >= maxNodes) return
            val isPassword = node.isPassword
            val rawText = if (isPassword) "[REDACTED_PASSWORD_FIELD]" else node.text?.toString()?.trim().orEmpty()
            val rawDesc = if (isPassword) "[REDACTED]" else node.contentDescription?.toString()?.trim().orEmpty()

            val looksSensitive = containsSensitiveOtpOrPayment(rawText) || containsSensitiveOtpOrPayment(rawDesc)
            val safeText = if (looksSensitive) "[REDACTED_SENSITIVE_CODE]" else rawText
            val safeDesc = if (looksSensitive) "[REDACTED_SENSITIVE_CODE]" else rawDesc

            if (safeText.isNotEmpty() || safeDesc.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                nodes.add(
                    ScreenNodeSnapshot(
                        index = counter.getAndIncrement(),
                        text = safeText,
                        contentDescription = safeDesc,
                        className = node.className?.toString()?.substringAfterLast('.') ?: "",
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable,
                        bounds = rect
                    )
                )
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)
        return Pair(pkg, nodes)
    }

    fun tapByTextOrIndex(query: String?, index: Int?): Boolean {
        val root = rootInActiveWindow ?: return false
        val (_, snapshots) = readScreenTree()
        val match = when {
            index != null -> snapshots.firstOrNull { it.index == index }
            !query.isNullOrBlank() -> snapshots.firstOrNull {
                it.text.equals(query, ignoreCase = true) ||
                    it.contentDescription.equals(query, ignoreCase = true) ||
                    it.text.contains(query, ignoreCase = true) ||
                    it.contentDescription.contains(query, ignoreCase = true)
            }
            else -> null
        } ?: return false

        val node = findNodeByBounds(root, match.bounds)
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            current = current.parent
        }
        return false
    }

    suspend fun tapCoordinates(x: Float, y: Float): Boolean = withContext(Dispatchers.Main) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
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

    fun typeText(text: String, targetHint: String?): Boolean {
        if (containsSensitiveOtpOrPayment(text)) return false
        val root = rootInActiveWindow ?: return false
        val editableNodes = mutableListOf<AccessibilityNodeInfo>()

        fun collectEditable(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.isEditable && !node.isPassword) {
                editableNodes.add(node)
            }
            for (i in 0 until node.childCount) {
                collectEditable(node.getChild(i))
            }
        }
        collectEditable(root)

        val target = if (!targetHint.isNullOrBlank()) {
            editableNodes.firstOrNull {
                it.text?.toString()?.contains(targetHint, ignoreCase = true) == true ||
                    it.hintText?.toString()?.contains(targetHint, ignoreCase = true) == true ||
                    it.contentDescription?.toString()?.contains(targetHint, ignoreCase = true) == true
            }
        } else {
            editableNodes.firstOrNull { it.isFocused } ?: editableNodes.firstOrNull()
        } ?: return false

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun scrollScreen(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollables = mutableListOf<AccessibilityNodeInfo>()
        fun collectScrollable(node: AccessibilityNodeInfo?) {
            if (node == null) return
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

        // Fallback gesture swipe
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val dist = dm.heightPixels * 0.28f
        return when (direction.lowercase()) {
            "up", "backward" -> swipeCoordinates(cx, cy - dist, cx, cy + dist)
            else -> swipeCoordinates(cx, cy + dist, cx, cy - dist)
        }
    }

    suspend fun swipeDirection(direction: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return when (direction.lowercase()) {
            "left" -> swipeCoordinates(w * 0.8f, h * 0.5f, w * 0.2f, h * 0.5f)
            "right" -> swipeCoordinates(w * 0.2f, h * 0.5f, w * 0.8f, h * 0.5f)
            "up" -> swipeCoordinates(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f)
            "down" -> swipeCoordinates(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.75f)
            else -> false
        }
    }

    suspend fun swipeCoordinates(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        withContext(Dispatchers.Main) {
            val path = Path().apply {
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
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
