package com.x1npar1.yasar.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts listening after reboot/update. On Android 14+ a microphone FGS cannot start from BOOT_COMPLETED,
 * so the accessibility service (re-bound by the system after boot) is the primary restart path; this
 * receiver covers older versions and otherwise posts a "tap to start" hint.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (!YasarVoiceService.running) YasarVoiceService.start(context)
        }
    }
}
