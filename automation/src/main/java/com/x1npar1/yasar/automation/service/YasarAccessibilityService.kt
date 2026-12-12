package com.x1npar1.yasar.automation.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import com.x1npar1.yasar.automation.screen.Bounds
import com.x1npar1.yasar.automation.screen.UiNode
import com.x1npar1.yasar.core.EmergencyStop
import com.x1npar1.yasar.core.log.YasarLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The hands and eyes of Yaşar. It exposes the window tree as [UiNode]s, performs node actions and gestures,
 * takes screenshots (API 30+) and shows a floating STOP button while the agent runs. The service holds no
 * policy: every decision about *whether* to act is made by the agent's safety layer before calling it.
 */
class YasarAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stopButton: TextView? = null

    @Volatile
    var foregroundPackage: String? = null
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        mutableInstance.value = this
        YasarLog.i("A11y", "service connected")
        // The system re-binds accessibility services after boot, which makes this the reliable place to bring the
        // microphone service back on Android 14+ (where BOOT_COMPLETED may not start a mic FGS).
        onConnectedHook?.invoke(this)
        scope.launch { kotlinx.coroutines.flow.combine(EmergencyStop.agentRunning, EmergencyStop.appVisible) { r, v -> r && !v }.collect { showStopButton(it) } }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { if (it != packageName) foregroundPackage = it }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        showStopButton(false)
        mutableInstance.value = null
        scope.cancel()
        super.onDestroy()
    }

    // region tree

    private var lastRoot: AccessibilityNodeInfo? = null

    /**
     * Root of the top-most application window that is not Yaşar itself, so the assistant panel never hides the
     * app being operated from the agent. Falls back to the active window (e.g. launcher, system dialogs).
     */
    private fun targetRoot(): AccessibilityNodeInfo? =
        runCatching {
            windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .firstNotNullOfOrNull { w -> w.root?.takeIf { it.packageName?.toString() != packageName } }
        }.getOrNull() ?: rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName }

    fun snapshotTree(): Pair<UiNode?, String?> {
        val root = targetRoot() ?: return null to foregroundPackage
        lastRoot = root
        return convert(root, emptyList(), 0) to (root.packageName?.toString() ?: foregroundPackage)
    }

    private fun convert(
        n: AccessibilityNodeInfo,
        path: List<Int>,
        depth: Int,
    ): UiNode {
        val r = Rect().also(n::getBoundsInScreen)
        val kids =
            if (depth > MAX_DEPTH) {
                emptyList()
            } else {
                (0 until n.childCount).mapNotNull { i -> n.getChild(i)?.let { convert(it, path + i, depth + 1) } }
            }
        return UiNode(
            className = n.className?.toString(),
            text = if (n.isPassword) null else n.text?.toString(),
            contentDescription = n.contentDescription?.toString(),
            hint = n.hintText?.toString(),
            resourceId = n.viewIdResourceName,
            bounds = Bounds(r.left, r.top, r.right, r.bottom),
            visible = n.isVisibleToUser,
            clickable = n.isClickable,
            longClickable = n.isLongClickable,
            editable = n.isEditable,
            scrollable = n.isScrollable,
            checkable = n.isCheckable,
            checked = n.isChecked,
            enabled = n.isEnabled,
            focused = n.isFocused,
            password = n.isPassword,
            selected = n.isSelected,
            children = kids,
            path = path,
        )
    }

    fun nodeAt(path: List<Int>): AccessibilityNodeInfo? {
        var node = lastRoot ?: targetRoot() ?: return null
        for (i in path) node = node.getChild(i) ?: return null
        return node
    }

    fun focusedInput(): AccessibilityNodeInfo? = (targetRoot() ?: rootInActiveWindow)?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    // endregion

    // region gestures

    suspend fun gesture(
        path: Path,
        durationMs: Long,
    ): Boolean =
        suspendCancellableCoroutine { cont ->
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(1))
            val ok =
                dispatchGesture(
                    GestureDescription.Builder().addStroke(stroke).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(g: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(g: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null,
                )
            if (!ok && cont.isActive) cont.resume(false)
        }

    suspend fun tap(
        x: Int,
        y: Int,
        longPress: Boolean = false,
    ) = gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, if (longPress) LONG_PRESS_MS else TAP_MS)

    suspend fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        ms: Long,
    ) = gesture(
        Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        },
        ms,
    )

    // endregion

    suspend fun capture(): Bitmap? =
        suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        result.hardwareBuffer.close()
                        if (cont.isActive) cont.resume(soft)
                    }

                    override fun onFailure(errorCode: Int) {
                        YasarLog.w("A11y", "screenshot failed code=$errorCode")
                        if (cont.isActive) cont.resume(null)
                    }
                },
            )
        }

    private fun showStopButton(show: Boolean) {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (!show) {
            stopButton?.let { runCatching { wm.removeView(it) } }
            stopButton = null
            return
        }
        if (stopButton != null) return
        val density = resources.displayMetrics.density
        val view =
            TextView(this).apply {
                text = "■  DURDUR"
                textSize = 15f
                setTextColor(0xFFFFFFFF.toInt())
                setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
                background =
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 40 * density
                        setColor(0xEEE5484D.toInt())
                    }
                contentDescription = "Yaşar işlemini durdur"
                setOnClickListener { EmergencyStop.stop("overlay") }
            }
        val lp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (16 * density).toInt()
                y = (96 * density).toInt()
            }
        runCatching { wm.addView(view, lp) }.onSuccess { stopButton = view }.onFailure { YasarLog.w("A11y", "overlay failed", it) }
    }

    companion object {
        private const val MAX_DEPTH = 40
        private const val TAP_MS = 60L
        private const val LONG_PRESS_MS = 700L
        private val mutableInstance = MutableStateFlow<YasarAccessibilityService?>(null)
        val instance: StateFlow<YasarAccessibilityService?> = mutableInstance.asStateFlow()

        /** Installed by the app module (which knows the voice service); automation stays decoupled from voice. */
        @Volatile
        var onConnectedHook: ((android.content.Context) -> Unit)? = null
    }
}
