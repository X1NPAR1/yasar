package com.x1npar1.yasar.agent.tools

import com.x1npar1.yasar.automation.GlobalAction

/** The full, ordered tool set handed to the model. Keep descriptions short: they are sent on every request. */
class ToolRegistry(val tools: List<AgentTool> = defaultTools()) {
    private val byName = tools.associateBy { it.name }

    operator fun get(name: String): AgentTool? = byName[name]

    fun specs() = tools.map { it.spec() }

    fun names(): Set<String> = byName.keys

    companion object {
        fun defaultTools(): List<AgentTool> =
            listOf(
                // Fast paths first: models tend to pick earlier tools when several fit.
                SendWhatsAppTool(), SendSmsTool(), CallTool(), FindContactTool(),
                OpenAppTool(), SetAlarmTool(), SetTimerTool(), CalendarTool(),
                MediaTool(), VolumeTool(), FlashlightTool(), SettingsPanelTool(), CameraTool(),
                NavigateTool(), WebSearchTool(), OpenUrlTool(), PlayYouTubeTool(),
                ReadNotificationsTool(), ReplyNotificationTool(),
                SaveScreenshotTool(), ReadScreenTool(), LookAtScreenTool(),
                TapTool(), TapTool(long = true), TypeTextTool(), PressEnterTool(), ScrollTool(), WaitTool(),
                GlobalTool("go_back", GlobalAction.BACK, "Geri tuşu."),
                GlobalTool("go_home", GlobalAction.HOME, "Ana ekrana döner."),
                GlobalTool("recent_apps", GlobalAction.RECENTS, "Son uygulamaları gösterir."),
                GlobalTool("open_notification_shade", GlobalAction.NOTIFICATIONS, "Bildirim panelini açar."),
                GlobalTool("lock_screen", GlobalAction.LOCK_SCREEN, "Ekranı kilitler."),
                RememberTool(), RecallTool(), TimeTool(), AskUserTool(), FinishTool(),
            )
    }
}
