package com.wispflow.app.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

class WispAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "WispAccess"
        private const val MAX_TREE_NODES = 350

        private var instanceRef: WeakReference<WispAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _isEditableFocused = MutableStateFlow(false)
        val isEditableFocused: StateFlow<Boolean> = _isEditableFocused.asStateFlow()

        fun insertText(text: String): Boolean {
            return instanceRef?.get()?.insertTextIntoFocusedField(text) ?: false
        }

        fun isEnabledInSettings(context: Context): Boolean {
            if (_isConnected.value) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = "${context.packageName}/${WispAccessibilityService::class.java.name}"
            val shortExpected = "${context.packageName}/.overlay.WispAccessibilityService"
            return enabled.contains(expected) || enabled.contains(shortExpected)
        }
    }

    private var lastFocusedEditable: AccessibilityNodeInfo? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
        Log.i(TAG, "AccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (pkg == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                val src = event.source
                if (src != null) {
                    if (isUsableEditable(src)) {
                        lastFocusedEditable?.recycleSafely()
                        lastFocusedEditable = cloneNode(src)
                        _isEditableFocused.value = true
                    } else if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                        _isEditableFocused.value = false
                    }
                    src.recycleSafely()
                }
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val active = findFocusedEditableFast()
                if (active != null) {
                    lastFocusedEditable?.recycleSafely()
                    lastFocusedEditable = active
                    _isEditableFocused.value = true
                } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                    // Also check if the newly opened chat window already has a visible editable box
                    val visible = findVisibleEditableInForeground()
                    if (visible != null) {
                        lastFocusedEditable?.recycleSafely()
                        lastFocusedEditable = visible
                        _isEditableFocused.value = true
                    } else {
                        _isEditableFocused.value = false
                    }
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        lastFocusedEditable?.recycleSafely()
        lastFocusedEditable = null
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        _isEditableFocused.value = false
        _isConnected.value = false
        super.onDestroy()
    }

    private fun isUsableEditable(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.packageName?.toString() == packageName) return false
        if (node.isPassword || !node.isEnabled) return false
        if (node.isEditable) return true
        val cls = node.className?.toString().orEmpty()
        return cls.contains("EditText", ignoreCase = true)
    }

    private fun cloneNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AccessibilityNodeInfo(node)
        } else {
            @Suppress("DEPRECATION")
            AccessibilityNodeInfo.obtain(node)
        }
    }

    private fun findFocusedEditableFast(): AccessibilityNodeInfo? {
        try {
            rootInActiveWindow?.let { root ->
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (isUsableEditable(focused)) {
                    return focused
                }
                focused?.recycleSafely()
            }
        } catch (_: Exception) {
        }

        try {
            for (window in windows) {
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = window.root ?: continue
                if (root.packageName?.toString() == packageName) {
                    root.recycleSafely()
                    continue
                }
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (isUsableEditable(focused)) {
                    root.recycleSafely()
                    return focused
                }
                focused?.recycleSafely()
                root.recycleSafely()
            }
        } catch (_: Exception) {
        }
        return null
    }

    /**
     * Scans the foreground application window for the best visible editable input field
     * (e.g. Telegram's EditTextCaption at the bottom of a chat even when focus was not yet set).
     */
    private fun findVisibleEditableInForeground(): AccessibilityNodeInfo? {
        val candidates = mutableListOf<AccessibilityNodeInfo>()

        fun scanRoot(root: AccessibilityNodeInfo?) {
            if (root == null) return
            if (root.packageName?.toString() == packageName) return
            val stack = ArrayDeque<AccessibilityNodeInfo>()
            val bounds = Rect()
            stack.add(root)
            var visited = 0
            while (stack.isNotEmpty() && visited < MAX_TREE_NODES) {
                val cur = stack.removeLast()
                visited++
                if (isUsableEditable(cur) && cur.isVisibleToUser) {
                    cur.getBoundsInScreen(bounds)
                    if (bounds.width() > 40 && bounds.height() > 20 && bounds.top >= 0 && bounds.bottom > bounds.top) {
                        candidates.add(cloneNode(cur))
                    }
                }
                val count = cur.childCount
                for (i in 0 until count) {
                    val child = cur.getChild(i) ?: continue
                    stack.add(child)
                }
            }
        }

        try {
            scanRoot(rootInActiveWindow)
            if (candidates.isEmpty()) {
                for (window in windows) {
                    if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    val root = window.root ?: continue
                    scanRoot(root)
                    root.recycleSafely()
                    if (candidates.isNotEmpty()) break
                }
            }
        } catch (_: Exception) {
        }

        if (candidates.isEmpty()) return null

        // Prefer focused node; otherwise pick the bottom-most visible EditText (chat compose box
        // sits at the bottom in Telegram, WhatsApp, Discord, Slack, while search bars sit at top).
        val rect = Rect()
        val best = candidates.maxWithOrNull(
            compareBy<AccessibilityNodeInfo> { it.isFocused }
                .thenBy {
                    it.getBoundsInScreen(rect)
                    rect.bottom
                }
                .thenBy {
                    it.getBoundsInScreen(rect)
                    rect.width()
                }
        )

        for (c in candidates) {
            if (c !== best) c.recycleSafely()
        }
        return best
    }

    private fun findTargetEditableNode(): AccessibilityNodeInfo? {
        // 1 & 2: Live focused editable in active or interactive app windows
        findFocusedEditableFast()?.let { return it }

        // 3: Last focused editable if still live, visible, and focused
        val cached = lastFocusedEditable
        if (cached != null && cached.refresh() && isUsableEditable(cached) && cached.isVisibleToUser && cached.isFocused) {
            return cloneNode(cached)
        }

        // 4: Foreground app visible editable fallback (handles Telegram chats when input wasn't focused)
        findVisibleEditableInForeground()?.let { return it }

        // 5: Last resort cached visible editable
        if (cached != null && cached.refresh() && isUsableEditable(cached) && cached.isVisibleToUser) {
            return cloneNode(cached)
        }
        return null
    }

    fun insertTextIntoFocusedField(text: String): Boolean {
        if (text.isBlank()) return false
        val node = findTargetEditableNode()
        if (node == null) {
            Log.w(TAG, "insertText: no editable node found in foreground app")
            return false
        }

        try {
            val pkg = node.packageName?.toString().orEmpty()
            val cls = node.className?.toString().orEmpty()
            val wasFocused = node.isFocused
            if (!wasFocused) {
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                node.refresh()
            }

            val selStart = node.textSelectionStart
            val selEnd = node.textSelectionEnd
            val existing = PlaceholderDetector.extractRealText(
                rawText = node.text?.toString(),
                hintText = node.hintText?.toString(),
                contentDescription = node.contentDescription?.toString(),
                isShowingHintText = node.isShowingHintText,
                selectionStart = selStart,
                selectionEnd = selEnd
            )

            val newText = if (existing.isEmpty()) {
                text
            } else if (selStart >= 0 && selEnd >= selStart && selEnd <= existing.length) {
                val before = existing.substring(0, selStart)
                val after = existing.substring(selEnd)
                val leadSpace = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
                val trailSpace = if (after.isNotEmpty() && !after.first().isWhitespace()) " " else ""
                before + leadSpace + text + trailSpace + after
            } else {
                val sep = if (existing.last().isWhitespace()) "" else " "
                existing + sep + text
            }

            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                val cursorEnd = if (existing.isEmpty()) {
                    newText.length
                } else if (selStart >= 0 && selEnd >= selStart && selEnd <= existing.length) {
                    val before = existing.substring(0, selStart)
                    val leadSpaceLen = if (before.isNotEmpty() && !before.last().isWhitespace()) 1 else 0
                    selStart + leadSpaceLen + text.length
                } else {
                    newText.length
                }
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursorEnd)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursorEnd)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                Log.i(
                    TAG,
                    "Inserted via SET_TEXT into $pkg ($cls, focused=$wasFocused, existingLen=${existing.length}, insertedLen=${text.length})"
                )
                return true
            }

            // Fallback: focus + paste from clipboard
            if (!node.isFocused) {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("WispFlow", text))
            val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            Log.i(TAG, "Inserted via PASTE fallback into $pkg ($cls): ok=$pasted")
            return pasted
        } catch (e: Exception) {
            Log.e(TAG, "insertText failed", e)
            return false
        } finally {
            node.recycleSafely()
        }
    }

    private fun AccessibilityNodeInfo.recycleSafely() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                @Suppress("DEPRECATION")
                recycle()
            } catch (_: Exception) {
            }
        }
    }
}
