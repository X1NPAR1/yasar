package com.x1npar1.yasar.agent.safety

import com.x1npar1.yasar.automation.screen.ScreenState
import com.x1npar1.yasar.automation.text.TurkishText
import com.x1npar1.yasar.core.model.RiskLevel
import com.x1npar1.yasar.data.settings.YasarSettings

/**
 * Decides, for a prepared tool call, whether it may run and whether the user must confirm it (prompt §2.1).
 * This is code, not prompt: a model that ignores the system prompt still cannot skip a confirmation.
 */
object SafetyPolicy {
    /** Labels that turn a plain tap into a high-risk or critical action. Matched on normalised text. */
    private val criticalWords = listOf("ode", "odeme", "satin al", "pay", "buy", "purchase", "siparisi tamamla", "siparis ver", "havale", "eft", "para gonder", "transfer", "onayla ve ode", "abone ol", "subscribe")
    private val highWords = listOf("gonder", "send", "sil", "delete", "kaldir", "remove", "uninstall", "paylas", "share", "call", "aramayi baslat", "yayinla", "post", "publish", "tweet", "kaydet ve gonder", "sifirla", "reset", "format", "engelle", "block", "cikis yap", "log out", "sign out")

    /** Classifies a UI element label (button text/description) by the effect tapping it most likely has. */
    fun riskOfLabel(label: String?): RiskLevel {
        val n = " ${TurkishText.normalize(label.orEmpty())} "
        return when {
            criticalWords.any { " $it " in n || n.trim() == it } -> RiskLevel.CRITICAL
            highWords.any { " $it " in n || n.trim() == it } -> RiskLevel.HIGH
            else -> RiskLevel.LOW
        }
    }

    sealed interface Decision {
        data object Allow : Decision

        data class Confirm(val reason: String) : Decision

        data class Deny(val reason: String) : Decision
    }

    fun decide(
        toolName: String,
        risk: RiskLevel,
        touchesUi: Boolean,
        settings: YasarSettings,
        screen: ScreenState?,
        deviceLocked: Boolean,
        argumentsFromUser: Boolean,
    ): Decision {
        if (touchesUi && screen?.sensitive == true) {
            return Decision.Deny("Bu ekranda (${screen.sensitiveReason}) otomasyon güvenlik nedeniyle kapalı. Bu adımı senin yapman gerekiyor.")
        }
        if (deviceLocked && risk > RiskLevel.LOW) {
            return when (settings.lockedPolicy) {
                com.x1npar1.yasar.data.settings.LockedPolicy.DISABLED,
                com.x1npar1.yasar.data.settings.LockedPolicy.LOW_RISK_ONLY,
                -> Decision.Deny("Telefon kilitli. Bu işlem için önce kilidi açman gerekiyor.")
                com.x1npar1.yasar.data.settings.LockedPolicy.ASK_UNLOCK -> Decision.Deny("Telefonun kilidini açar mısın? Sonra tekrar söyle, hemen yapayım.")
            }
        }
        return when {
            risk == RiskLevel.CRITICAL -> Decision.Confirm("kritik işlem (ödeme/şifre) her zaman onay ister")
            // Arguments that did not come from the user's own words (e.g. a recipient read off the screen) always
            // need confirmation, even for tools the user marked as trusted. This is the main injection backstop.
            risk >= RiskLevel.HIGH && !argumentsFromUser -> Decision.Confirm("içerik kullanıcının komutunda geçmiyor")
            risk == RiskLevel.HIGH && toolName !in settings.trustedTools -> Decision.Confirm("yüksek riskli işlem")
            else -> Decision.Allow
        }
    }
}
