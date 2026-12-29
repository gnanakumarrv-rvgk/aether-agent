package com.aether.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

class AgentAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.let { pkg ->
            if (pkg.isNotBlank()) {
                _currentPackage.value = pkg
            }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    /**
     * Builds a compact, token-efficient semantic representation of the current screen's
     * interactive and labeled nodes (capped at 100 nodes to keep RAM & prompt size minimal).
     */
    fun dumpCompactUiTree(maxNodes: Int = 100): String {
        val root = rootInActiveWindow ?: return "[]"
        val lines = ArrayList<String>(32)
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || lines.size >= maxNodes || depth > 18) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val isActionable = node.isClickable || node.isEditable || node.isScrollable

            if (isActionable || text.isNotEmpty() || desc.isNotEmpty()) {
                node.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    val label = text.ifEmpty { desc }.take(60).replace("\n", " ")
                    val flags = buildString {
                        if (node.isClickable) append("C")
                        if (node.isEditable) append("E")
                        if (node.isScrollable) append("S")
                    }
                    val cx = rect.centerX()
                    val cy = rect.centerY()
                    val idShort = node.viewIdResourceName?.substringAfterLast("/") ?: ""
                    lines.add("[$flags|($cx,$cy)|$idShort|\"$label\"]")
                }
            }

            for (i in 0 until node.childCount) {
                if (lines.size >= maxNodes) break
                val child = node.getChild(i)
                traverse(child, depth + 1)
                child?.recycle()
            }
        }

        traverse(root, 0)
        root.recycle()
        return lines.joinToString("\n")
    }

    suspend fun tapCoordinates(x: Int, y: Int): Boolean {
        val jitterX = (x + Random.nextInt(-3, 4)).coerceAtLeast(1).toFloat()
        val jitterY = (y + Random.nextInt(-3, 4)).coerceAtLeast(1).toFloat()
        val duration = Random.nextLong(45L, 85L)
        val path = Path().apply { moveTo(jitterX, jitterY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 1200L)))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun scrollDown(): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2
        return swipe(cx, (dm.heightPixels * 0.72f).toInt(), cx, (dm.heightPixels * 0.28f).toInt(), 350L)
    }

    suspend fun scrollUp(): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2
        return swipe(cx, (dm.heightPixels * 0.28f).toInt(), cx, (dm.heightPixels * 0.72f).toInt(), 350L)
    }

    suspend fun tapNodeByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val rect = Rect()
        var targetCenter: Pair<Int, Int>? = null

        val matches = root.findAccessibilityNodeInfosByText(query)
        val node = matches?.firstOrNull()
        if (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                root.recycle()
                return true
            }
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                targetCenter = rect.centerX() to rect.centerY()
            }
        } else {
            // Fallback: scan contentDescription
            targetCenter = findCenterByDescription(root, query, rect)
        }
        root.recycle()
        return if (targetCenter != null) {
            tapCoordinates(targetCenter.first, targetCenter.second)
        } else {
            false
        }
    }

    private fun findCenterByDescription(
        node: AccessibilityNodeInfo?,
        query: String,
        rect: Rect
    ): Pair<Int, Int>? {
        if (node == null) return null
        val desc = node.contentDescription?.toString().orEmpty()
        if (desc.contains(query, ignoreCase = true)) {
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                return rect.centerX() to rect.centerY()
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            val found = findCenterByDescription(child, query, rect)
            child?.recycle()
            if (found != null) return found
        }
        return null
    }

    fun typeText(targetHint: String?, text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val editableNode = findEditableNode(root, targetHint)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

        var success = false
        if (editableNode != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            success = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (!success) {
                // Clipboard paste fallback
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("aether_input", text))
                success = editableNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
            editableNode.recycle()
        }
        root.recycle()
        return success
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?, hint: String?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) {
            if (hint.isNullOrBlank()) return AccessibilityNodeInfo.obtain(node)
            val label = "${node.text ?: ""} ${node.hintText ?: ""} ${node.contentDescription ?: ""}"
            if (label.contains(hint, ignoreCase = true)) {
                return AccessibilityNodeInfo.obtain(node)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            val found = findEditableNode(child, hint)
            child?.recycle()
            if (found != null) return found
        }
        return null
    }

    fun copyCurrentFocusedOrClipboard(textToCopy: String?): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (!textToCopy.isNullOrBlank()) {
            clipboard.setPrimaryClip(ClipData.newPlainText("aether_copy", textToCopy))
            return true
        }
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val ok = focused?.performAction(AccessibilityNodeInfo.ACTION_COPY) ?: false
        focused?.recycle()
        root.recycle()
        return ok
    }

    fun getClipboardText(): String {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val item = clipboard.primaryClip?.getItemAt(0)
        return item?.coerceToText(this)?.toString().orEmpty()
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun launchApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                deferred.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                deferred.complete(false)
            }
        }, null)
        return if (dispatched) deferred.await() else false
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackage = MutableStateFlow("unknown")
        val currentPackage: StateFlow<String> = _currentPackage.asStateFlow()
    }
}
