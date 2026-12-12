package com.x1npar1.yasar.automation

import com.x1npar1.yasar.automation.screen.ScreenState
import com.x1npar1.yasar.core.model.Outcome

enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

enum class GlobalAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK_SCREEN }

sealed interface DeviceAction {
    data class Tap(val elementId: Int) : DeviceAction

    data class TapXY(val x: Int, val y: Int) : DeviceAction

    data class LongPress(val elementId: Int) : DeviceAction

    data class TypeText(val elementId: Int?, val text: String, val append: Boolean = false) : DeviceAction

    data class Scroll(val direction: ScrollDirection, val elementId: Int? = null) : DeviceAction

    data class Swipe(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val durationMs: Long = 300) : DeviceAction

    data class Global(val action: GlobalAction) : DeviceAction

    data object PressEnter : DeviceAction
}

data class AppInfo(val label: String, val packageName: String)

/**
 * Everything the agent can do to the UI. Implemented by the AccessibilityService on device and by a
 * scripted fake in the eval runner, so agent logic is testable without a phone.
 */
interface DeviceController {
    val isReady: Boolean

    suspend fun screen(): ScreenState

    /** PNG base64 of the current screen, optionally with Set-of-Mark numbered boxes. Null if unavailable or blocked. */
    suspend fun screenshotForModel(marked: Boolean): String?

    /** Saves a screenshot to the gallery (user-requested). Returns the saved location. */
    suspend fun saveScreenshot(): Outcome<String>

    suspend fun perform(action: DeviceAction): Outcome<String>

    fun installedApps(): List<AppInfo>

    suspend fun openApp(packageName: String): Outcome<String>
}
