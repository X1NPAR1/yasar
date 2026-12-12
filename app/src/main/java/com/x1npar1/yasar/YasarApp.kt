package com.x1npar1.yasar

import android.app.Application
import android.content.Intent
import com.x1npar1.yasar.assistant.AssistantActivity
import com.x1npar1.yasar.automation.service.YasarAccessibilityService
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.data.db.MessageDao
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.update.AppUpdater
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.voice.YasarVoiceService
import com.x1npar1.yasar.voice.session.VoiceSession
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class YasarApp : Application() {
    @Inject lateinit var session: VoiceSession

    @Inject lateinit var settings: SettingsSource

    @Inject lateinit var keys: KeyStore

    @Inject lateinit var messages: MessageDao

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        YasarVoiceService.createChannel(this)
        com.x1npar1.yasar.ui.Permissions.restoreAccessibility(this)
        // Register stored keys with the log masker before anything can log.
        ApiKeyType.entries.forEach { keys.get(it) }

        session.showUi = {
            // The chat window already shows the turn; the overlay is only for wakes from other apps.
            if (!com.x1npar1.yasar.core.EmergencyStop.appVisible.value) startActivity(Intent(this, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
        YasarAccessibilityService.onConnectedHook = { ctx ->
            appScope.launch {
                val s = settings.current()
                if (s.onboardingDone && s.wakeEnabled && !s.stopWhenAppClosed && !YasarVoiceService.running) YasarVoiceService.start(ctx)
            }
        }
        appScope.launch {
            val s = settings.current()
            YasarLog.debugEnabled = s.debugLog || BuildConfig.DEBUG
            // Retention policy (prompt §2.2): drop conversation history older than the configured window.
            messages.deleteOlderThan(System.currentTimeMillis() - s.historyRetentionDays * DAY_MS)
            if (!s.keepHistory) messages.clear()
        }
        // Follow GitHub Releases and self-update (checks every 6 hours while the process lives).
        if (!BuildConfig.DEBUG) appScope.launch { AppUpdater.loop(this@YasarApp) }
    }

    private companion object {
        const val DAY_MS = 24 * 3600_000L
    }
}
