package com.x1npar1.yasar.data.settings

import kotlinx.serialization.Serializable

enum class LlmProviderId { GEMINI, NVIDIA }

enum class SttEngine { ANDROID, ANDROID_OFFLINE }

enum class TtsEngine { ANDROID }

enum class Personality { FRIENDLY, FORMAL }

enum class ResponseLength { SHORT, NORMAL, DETAILED }

enum class LockedPolicy { LOW_RISK_ONLY, ASK_UNLOCK, DISABLED }

/** One entry of the user-ordered model chain (prompt §6.2). Capabilities are inferred, then user-editable. */
@Serializable
data class ChainModel(
    val provider: LlmProviderId,
    val id: String,
    val enabled: Boolean = true,
    val tools: Boolean = true,
    val vision: Boolean = false,
    val contextTokens: Int = 32_000,
)

/** Immutable snapshot of every user setting. Defaults are the safe choices. */
@Serializable
data class YasarSettings(
    val onboardingDone: Boolean = false,
    // Wake & voice
    val wakeEnabled: Boolean = true,
    val wakeSensitivity: Float = 0.5f,
    val wakeVariants: List<String> = DEFAULT_WAKE_VARIANTS,
    val followUpSeconds: Int = 8,
    /** Talking over Yaşar stops its voice and listens (ChatGPT-style interruption). */
    val bargeIn: Boolean = true,
    /** How long to wait after the user stops talking before acting (1-10 s); room to add a thought. */
    val endSilenceSeconds: Int = 3,
    /** Closing the app (swiping it away) stops background listening, so it costs no battery. */
    val stopWhenAppClosed: Boolean = true,
    val wakeSound: Boolean = true,
    val wakeVibrate: Boolean = true,
    val sttEngine: SttEngine = SttEngine.ANDROID,
    val ttsEngine: TtsEngine = TtsEngine.ANDROID,
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val showOnLockScreen: Boolean = true,
    // Behaviour
    val personality: Personality = Personality.FRIENDLY,
    val responseLength: ResponseLength = ResponseLength.SHORT,
    val language: String = "tr",
    val lockedPolicy: LockedPolicy = LockedPolicy.ASK_UNLOCK,
    // LLM
    val providerOrder: List<LlmProviderId> = listOf(LlmProviderId.GEMINI, LlmProviderId.NVIDIA),
    val chain: List<ChainModel> = emptyList(),
    val dailyRequestLimit: Int = 500,
    val taskRouting: Boolean = true,
    // Safety
    val trustedTools: Set<String> = emptySet(),
    val blacklistedPackages: Set<String> = DEFAULT_BLACKLIST,
    val blockScreenshotsInSensitiveApps: Boolean = true,
    val stopWords: List<String> = listOf("yaşar dur", "dur", "iptal", "vazgeç"),
    val maxAgentSteps: Int = 20,
    // Privacy
    val keepHistory: Boolean = true,
    val historyRetentionDays: Int = 30,
    // Developer
    val debugLog: Boolean = false,
    val showAgentSteps: Boolean = true,
) {
    companion object {
        /**
         * Wake detection uses a restricted Vosk grammar; "yaşar" is in the bundled Turkish vocabulary and the
         * extra variants absorb common mis-hearings. See docs/ADR/0002-wake-word.md.
         */
        val DEFAULT_WAKE_VARIANTS = listOf("hey yaşar", "hey yaşo", "yaşo", "ey yaşar")

        val DEFAULT_BLACKLIST =
            setOf(
                "com.ziraat.ziraatmobil", "com.garanti.cepsubesi", "com.akbank.android.apps.akbank_direkt",
                "com.ykb.android", "com.vakifbank.mobile", "com.pozitron.iscep", "com.teb", "com.denizbank.mobildeniz",
                "com.qnbfinansbank.mobile", "com.halkbank.mobile", "finansbank.enpara", "com.papara.app",
                "com.paypal.android.p2pmobile", "com.google.android.apps.walletnfcrel", "com.binance.dev",
                "com.btcturk", "com.google.android.apps.authenticator2", "com.azure.authenticator",
                "com.x8bit.bitwarden", "com.lastpass.lpandroid", "com.onepassword.android",
            )
    }
}
