package com.rvassistant.android.automation

import android.accessibilityservice.AccessibilityService
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.rvassistant.android.model.ActionOutcome
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.ScreenNodeSnapshot
import com.rvassistant.android.security.RvSecurityPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Real Android AccessibilityService executing on-device automation with strict
 * sensitive-field redaction (Joyride SkydiveEditor.sensitive() mask flags).
 */
class RvAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: RvAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _foregroundPackage = MutableStateFlow("")
        val foregroundPackage: StateFlow<String> = _foregroundPackage.asStateFlow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        rootInActiveWindow?.packageName?.toString()?.let { _foregroundPackage.value = it }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
        // User or OS interrupted service; do not retry gestures silently.
    }

    override fun onDestroy() {
        _isConnected.value = false
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.takeIf { it.isNotBlank() }?.let { pkg ->
                _foregroundPackage.value = pkg
            }
        }
    }

    fun getForegroundAppLabel(): Pair<String, String> {
        val pkg = rootInActiveWindow?.packageName?.toString()
            ?: _foregroundPackage.value
        if (pkg.isBlank()) return "" to "Unknown"
        val label = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
        return pkg to label
    }

    fun collectVisibleNodes(maxNodes: Int = 40): List<ScreenNodeSnapshot> {
        val root = rootInActiveWindow ?: return emptyList()
        val results = mutableListOf<ScreenNodeSnapshot>()
        traverse(root, results, maxNodes)
        return results
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        out: MutableList<ScreenNodeSnapshot>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes) return
        if (!node.isVisibleToUser) return

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = node.hintText?.toString()?.trim().orEmpty()
        val label = listOf(text, desc, hint).firstOrNull { it.isNotEmpty() }.orEmpty()

        val sensitive = RvSecurityPolicy.isSensitiveField(
            label = "$label $hint",
            isPassword = node.isPassword,
            inputType = node.inputType
        )

        if (label.isNotEmpty() || node.isClickable || node.isEditable) {
            out.add(
                ScreenNodeSnapshot(
                    label = if (sensitive && label.isNotEmpty()) "[Sensitive field]" else label.ifBlank { node.className?.toString()?.substringAfterLast('.').orEmpty() },
                    className = node.className?.toString()?.substringAfterLast('.').orEmpty(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    sensitive = sensitive,
                    value = if (sensitive) "[REDACTED]" else text
                )
            )
        }

        for (i in 0 until node.childCount) {
            traverse(node.getChild(i), out, maxNodes)
            if (out.size >= maxNodes) return
        }
    }

    fun readVisibleScreenRedacted(): ActionOutcome {
        val root = rootInActiveWindow
            ?: return ActionOutcome(false, ActionStatus.FAILED, "No active window is accessible right now.")
        val (pkg, appLabel) = getForegroundAppLabel()
        val nodes = collectVisibleNodes(35)
        if (nodes.isEmpty()) {
            return ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Screen in $appLabel ($pkg) exposed no readable text (app may restrict accessibility)."
            )
        }
        val redactedCount = nodes.count { it.sensitive }
        val preview = nodes.take(15).joinToString(" | ") { node ->
            when {
                node.sensitive -> "[REDACTED]"
                node.value.isNotBlank() -> node.value
                else -> node.label
            }
        }
        val note = if (redactedCount > 0) " ($redactedCount sensitive fields masked)" else ""
        return ActionOutcome(
            ok = true,
            status = ActionStatus.EXECUTED,
            summary = "Screen ($appLabel): $preview$note",
            speechText = "$appLabel screen par ye dikh raha hai: ${preview.take(260)}"
        )
    }

    fun clickElementByLabel(target: String): ActionOutcome {
        val cleaned = target.trim()
        if (cleaned.isEmpty()) {
            return ActionOutcome(false, ActionStatus.BLOCKED, "Element label cannot be empty.")
        }
        if (RvSecurityPolicy.isSensitiveField(cleaned)) {
            return ActionOutcome(false, ActionStatus.BLOCKED, "Refused to tap sensitive element \"$cleaned\".")
        }
        val root = rootInActiveWindow
            ?: return ActionOutcome(false, ActionStatus.FAILED, "No active window available to tap.")

        val candidates = root.findAccessibilityNodeInfosByText(cleaned).orEmpty()
        for (candidate in candidates) {
            val sensitive = RvSecurityPolicy.isSensitiveField(
                label = "${candidate.text?.toString().orEmpty()} ${candidate.contentDescription?.toString().orEmpty()} ${candidate.hintText?.toString().orEmpty()}",
                isPassword = candidate.isPassword,
                inputType = candidate.inputType
            )
            if (sensitive) continue

            val clickable = findClickableAncestor(candidate) ?: continue
            val ok = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (ok) {
                return ActionOutcome(
                    ok = true,
                    status = ActionStatus.EXECUTED,
                    summary = "Tapped \"$cleaned\" on device screen.",
                    speechText = "$cleaned par tap kar diya."
                )
            }
        }

        // Fallback: scan contentDescription / hint / text case-insensitively (icons like Send, Search, Menu)
        val fuzzyNode = findClickableByFuzzyLabel(root, cleaned.lowercase())
        if (fuzzyNode != null && fuzzyNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Tapped \"$cleaned\" on device screen.",
                speechText = "$cleaned par tap kar diya."
            )
        }
        return ActionOutcome(
            ok = false,
            status = ActionStatus.FAILED,
            summary = "Could not find a safe clickable element matching \"$cleaned\" on the current screen.",
            speechText = "Boss, screen par $cleaned button nahi mila."
        )
    }

    fun enterText(fieldLabel: String?, text: String): ActionOutcome {
        if (!fieldLabel.isNullOrBlank() && RvSecurityPolicy.isSensitiveField(fieldLabel)) {
            return ActionOutcome(false, ActionStatus.BLOCKED, "Refused to type into sensitive field \"$fieldLabel\".")
        }
        val root = rootInActiveWindow
            ?: return ActionOutcome(false, ActionStatus.FAILED, "No active window available for text entry.")

        val targetNode = findEditableNode(root, fieldLabel?.trim().orEmpty())
            ?: return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = if (fieldLabel.isNullOrBlank()) {
                    "No safe editable input field found on this screen."
                } else {
                    "No safe input field matching \"$fieldLabel\" found."
                }
            )

        val sensitive = RvSecurityPolicy.isSensitiveField(
            label = "${targetNode.text?.toString().orEmpty()} ${targetNode.hintText?.toString().orEmpty()} ${targetNode.contentDescription?.toString().orEmpty()}",
            isPassword = targetNode.isPassword,
            inputType = targetNode.inputType
        )
        if (sensitive) {
            return ActionOutcome(false, ActionStatus.BLOCKED, "Blocked typing into a password/OTP field.")
        }

        runCatching { targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Entered text into field on active screen.",
                speechText = "Text type kar diya hai."
            )
        } else {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Android app rejected ACTION_SET_TEXT on this input field."
            )
        }
    }

    fun scroll(direction: String): ActionOutcome {
        return when (direction.lowercase().trim()) {
            "back" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_BACK)
                ActionOutcome(
                    ok = ok,
                    status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (ok) "Navigated back." else "Back action failed."
                )
            }
            "home" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                ActionOutcome(
                    ok = ok,
                    status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (ok) "Navigated to Android Home screen." else "Home action failed."
                )
            }
            "up", "down" -> {
                val root = rootInActiveWindow
                    ?: return ActionOutcome(false, ActionStatus.FAILED, "No active window to scroll.")
                val scrollable = findScrollableNode(root)
                    ?: return ActionOutcome(false, ActionStatus.FAILED, "Current screen has no scrollable container.")
                val action = if (direction == "up") {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
                val ok = scrollable.performAction(action)
                ActionOutcome(
                    ok = ok,
                    status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (ok) "Scrolled $direction." else "Could not scroll $direction (may be at edge)."
                )
            }
            else -> ActionOutcome(false, ActionStatus.BLOCKED, "Unsupported scroll direction \"$direction\".")
        }
    }

    fun lockScreen(): ActionOutcome {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            ActionOutcome(
                ok = ok,
                status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                summary = if (ok) "Phone screen locked." else "Android could not lock the screen.",
                speechText = if (ok) "Phone lock kar diya hai." else "Screen lock nahi ho payi."
            )
        } else {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Screen locking via Accessibility requires Android 9 (API 28) or newer."
            )
        }
    }

    fun openQuickSettings(): ActionOutcome {
        val ok = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        return ActionOutcome(
            ok = ok,
            status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
            summary = if (ok) "Opened Quick Settings panel." else "Could not open Quick Settings.",
            speechText = if (ok) "Quick Settings panel khol diya hai." else "Quick Settings nahi khul paya."
        )
    }

    fun openNotifications(): ActionOutcome {
        val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        return ActionOutcome(
            ok = ok,
            status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
            summary = if (ok) "Opened Notification shade." else "Could not open Notifications.",
            speechText = if (ok) "Notification panel khol diya hai." else "Notification panel nahi khul paya."
        )
    }

    fun openRecents(): ActionOutcome {
        val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
        return ActionOutcome(
            ok = ok,
            status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
            summary = if (ok) "Opened Recent apps." else "Could not open Recent apps.",
            speechText = if (ok) "Recent apps khol diye." else "Recent apps nahi khul paye."
        )
    }

    fun takeScreenshot(): ActionOutcome {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            ActionOutcome(
                ok = ok,
                status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                summary = if (ok) "Screenshot captured." else "Could not take screenshot.",
                speechText = if (ok) "Ho gaya Boss, screenshot le liya." else "Screenshot nahi ho paya."
            )
        } else {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Screenshot via Accessibility requires Android 9 (API 28) or newer.",
                speechText = "Boss, is Android version mein auto screenshot support nahi hai."
            )
        }
    }

    fun openPowerMenu(): ActionOutcome {
        val ok = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        return ActionOutcome(
            ok = ok,
            status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
            summary = if (ok) "Opened Power menu." else "Could not open Power menu.",
            speechText = if (ok) "Power menu khol diya hai." else "Power menu nahi khul paya."
        )
    }

    private fun findClickableByFuzzyLabel(node: AccessibilityNodeInfo?, queryLower: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val hint = node.hintText?.toString().orEmpty()
        val combined = "$text $desc $hint".trim()
        if (combined.isNotEmpty() && !RvSecurityPolicy.isSensitiveField(combined, node.isPassword, node.inputType)) {
            if (combined.lowercase().contains(queryLower)) {
                findClickableAncestor(node)?.let { return it }
            }
        }
        for (i in 0 until node.childCount) {
            val hit = findClickableByFuzzyLabel(node.getChild(i), queryLower)
            if (hit != null) return hit
        }
        return null
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && !current.isPassword) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?, targetHint: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.isEditable) {
            val combined = "${node.hintText?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()} ${node.text?.toString().orEmpty()}".lowercase()
            if (targetHint.isEmpty() || combined.contains(targetHint.lowercase())) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val hit = findEditableNode(node.getChild(i), targetHint)
            if (hit != null) return hit
        }
        return null
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val hit = findScrollableNode(node.getChild(i))
            if (hit != null) return hit
        }
        return null
    }
}
