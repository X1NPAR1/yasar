package com.x1npar1.yasar.voice.session

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.VibratorManager
import com.x1npar1.yasar.agent.AgentEvent
import com.x1npar1.yasar.agent.AgentFactory
import com.x1npar1.yasar.agent.tools.UserChannel
import com.x1npar1.yasar.core.EmergencyStop
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.core.model.AssistantState
import com.x1npar1.yasar.data.db.MacroDao
import com.x1npar1.yasar.data.db.MessageDao
import com.x1npar1.yasar.data.db.MessageEntity
import com.x1npar1.yasar.data.db.TaskLogDao
import com.x1npar1.yasar.data.db.TaskLogEntity
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.data.settings.SttEngine
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.llm.ChatMessage
import com.x1npar1.yasar.llm.Role
import com.x1npar1.yasar.llm.RouterEvent
import com.x1npar1.yasar.llm.LlmRouter
import com.x1npar1.yasar.voice.stt.SpeechInput
import com.x1npar1.yasar.voice.tts.SpeechOutput
import com.x1npar1.yasar.voice.wake.WakeHit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class SessionUi(
    val active: Boolean = false,
    val state: AssistantState = AssistantState.IDLE,
    val partial: String = "",
    val userText: String = "",
    val reply: String = "",
    val steps: List<String> = emptyList(),
    val level: Float = 0f,
    val confirmText: String? = null,
    val notice: String? = null,
    /** Answer text as it streams from the model, before it is final. */
    val streaming: String = "",
)

/** Hooks the voice service installs so the session can pause/resume the wake engine around mic use. */
interface MicArbiter {
    /** Release the mic for SpeechRecognizer. */
    fun releaseForStt()

    /** Listen for stop/wake phrases while TTS plays (barge-in). */
    fun listenForBargeIn(onHit: (WakeHit) -> Unit)

    /** Back to idle wake-word listening. */
    fun resumeWake()

    /** The wake engine's open recorder, or null when it is not capturing (then STT opens the mic itself). */
    val frames: com.x1npar1.yasar.voice.stt.FrameSource?

    /** Pauses the wake decoder while a command is captured from the same recorder. */
    fun setWakeDecoding(on: Boolean)
}

/**
 * Orchestrates one conversation: wake → listen → agent → speak → follow-up (prompt §4).
 * Owns the [UserChannel] the agent talks through, so confirmations can come from voice or the overlay buttons.
 */
@Singleton
class VoiceSession
    @Inject
    constructor(
        @ApplicationContext private val ctx: Context,
        private val agents: AgentFactory,
        private val settingsSource: SettingsSource,
        private val messages: MessageDao,
        private val tasks: TaskLogDao,
        private val macros: MacroDao,
        router: LlmRouter,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val stt = SpeechInput(ctx)
        private val streamStt = com.x1npar1.yasar.voice.stt.StreamRecognizer(ctx)

        /** Set once the platform recognizer refuses our audio stream; then we fall back to its own mic. */
        private var streamUnsupported = false

        /** Start of the user's sentence captured while they talked over Yaşar; fed to the next listen. */
        private var bargeAudio: List<ShortArray> = emptyList()
        private val tts by lazy { SpeechOutput(ctx) }
        private val mutableUi = MutableStateFlow(SessionUi())
        val ui: StateFlow<SessionUi> = mutableUi.asStateFlow()

        var mic: MicArbiter? = null

        /** Set by the app to bring up the assistant panel (works from background thanks to the a11y exemption). */
        var showUi: (() -> Unit)? = null

        private var sessionJob: Job? = null
        private var agentJob: Job? = null
        private var uiConfirm: CompletableDeferred<Boolean>? = null
        private var bargedIn = false
        private val mutableConversation = MutableStateFlow(0L)

        /** Conversation new messages go to; the home screen shows it and the agent gets its recent turns. */
        val conversation: StateFlow<Long> = mutableConversation.asStateFlow()
        private var focus: AudioFocusRequest? = null

        init {
            scope.launch { ensureFreshConversation() }
            scope.launch { EmergencyStop.requests.collect { stopAll("acil durdurma: $it") } }
            scope.launch {
                router.events.collect { e ->
                    when (e) {
                        is RouterEvent.Switched -> notice("Model değişti: ${e.to.substringAfterLast('/')} (${e.reason.name.lowercase()})")
                        is RouterEvent.Exhausted -> notice("Tüm modeller meşgul; sınırlı moddayım")
                    }
                }
            }
        }

        val isActive get() = sessionJob?.isActive == true

        /** Starts an empty conversation; earlier ones stay in the history list. */
        fun newConversation() {
            mutableConversation.value = System.currentTimeMillis()
            mutableUi.update { it.copy(userText = "", reply = "", steps = emptyList()) }
        }

        /**
         * Time-based continuity: a conversation idle for more than 30 minutes is closed and the next message starts
         * a new one; anything sooner continues where the user left off (also across app restarts).
         */
        suspend fun ensureFreshConversation() {
            val current = mutableConversation.value.takeIf { it != 0L } ?: messages.latestConversation()
            val last = current?.let { messages.lastOf(it, 1).firstOrNull()?.timestamp }
            val now = System.currentTimeMillis()
            mutableConversation.value = ConversationPolicy.choose(current, last, now)
        }

        fun speakAgain(text: String) {
            scope.launch { runCatching { tts.speak(SpeechText.clean(text)) } }
        }

        fun openConversation(id: Long) {
            mutableConversation.value = id
            mutableUi.update { it.copy(userText = "", reply = "", steps = emptyList()) }
        }

        /** Called by the wake engine or the notification "Dinle" action. */
        fun onWake() {
            if (isActive) return
            startEarlyCapture()
            sessionJob =
                scope.launch {
                    val s = settingsSource.current()
                    begin(s)
                    try {
                        var first = true
                        while (true) {
                            val heard = listen(s, if (first) null else s.followUpSeconds * 1000L) ?: break
                            first = false
                            YasarLog.d("Session", "command: $heard")
            if (isStopPhrase(heard, s)) break
                            handle(heard, s)
                            if (s.followUpSeconds <= 0) break
                        }
                    } finally {
                        end()
                    }
                }
        }

        /** Typed command from the app's text box; skips STT but uses the same pipeline and spoken replies. */
        fun submitText(text: String) {
            if (text.isBlank()) return
            sessionJob?.cancel()
            sessionJob =
                scope.launch {
                    val s = settingsSource.current()
                    begin(s, chime = false)
                    try {
                        handle(text.trim(), s)
                    } finally {
                        end()
                    }
                }
        }

        fun confirmFromUi(ok: Boolean) {
            uiConfirm?.complete(ok)
        }

        fun stopAll(reason: String) {
            YasarLog.i("Session", "stop: $reason")
            uiConfirm?.complete(false)
            agentJob?.cancel()
            speechQueue?.close()
            speechJob?.cancel()
            speechQueue = null
            speechJob = null
            resetStream()
            runCatching { tts.stop() }
            stt.destroy()
            sessionJob?.cancel()
        }

        private suspend fun handle(
            command: String,
            s: YasarSettings,
        ) {
            bargedIn = false
            mutableUi.update { it.copy(userText = command, partial = "", reply = "", steps = emptyList(), state = AssistantState.THINKING) }
            if (NEW_CHAT.matches(command.lowercase(java.util.Locale.forLanguageTag("tr")).trim().trimEnd('.', '!'))) {
                newConversation()
                channel.say("Yeni bir sohbet açtım.")
                return
            }
            ensureFreshConversation()
            val convo = conversation.value
            // Recent turns of this conversation, oldest first, so "ona da yaz", "az önceki" can be resolved.
            val history =
                messages.lastOf(convo, HISTORY_TURNS).reversed().map {
                    ChatMessage(if (it.role == "user") Role.USER else Role.ASSISTANT, it.text)
                }
            if (s.keepHistory) messages.insert(MessageEntity(role = "user", text = command, conversationId = convo))

            val expanded = expandMacro(command)
            val started = System.currentTimeMillis()
            EmergencyStop.setAgentRunning(true)
            agentJob =
                scope.launch {
                    val outcome =
                        agents.create().run(expanded, channel, s, history) { e -> onAgentEvent(e) }
                    if (s.keepHistory) messages.insert(MessageEntity(role = "assistant", text = outcome.summary, conversationId = convo))
                    tasks.insert(TaskLogEntity(command = command, steps = outcome.steps, success = outcome.success, summary = outcome.summary, durationMs = System.currentTimeMillis() - started))
                }
            agentJob?.join()
            EmergencyStop.setAgentRunning(false)
            if (agentJob?.isCancelled == true && !bargedIn) {
                mutableUi.update { it.copy(reply = "Durdurdum.", state = AssistantState.IDLE) }
                runCatching { tts.speak("Durdurdum.") }
            }
        }

        private suspend fun expandMacro(command: String): String {
            val n = command.lowercase().trim()
            val m = macros.enabled().firstOrNull { n == it.trigger.lowercase().trim() || n.startsWith(it.trigger.lowercase().trim()) }
            return m?.let { "Rutin \"${it.trigger}\": ${it.instructions}" } ?: command
        }

        private fun onAgentEvent(e: AgentEvent) {
            when (e) {
                is AgentEvent.Step -> mutableUi.update { it.copy(state = AssistantState.ACTING, steps = (it.steps + e.text).takeLast(8)) }
                is AgentEvent.Confirming -> Unit
                is AgentEvent.ToolRan -> if (!e.ok) YasarLog.d("Session", "tool ${e.tool} failed: ${e.message}")
                is AgentEvent.Offline -> notice("Çevrimdışı/sınırlı mod")
                is AgentEvent.Delta -> onDelta(e.text)
                AgentEvent.DeltaReset -> resetStream()
            }
        }

        // --- Streaming speech: whole sentences are spoken while the rest of the answer is still arriving. ---
        private val streamBuf = StringBuilder()
        private var streamSpoken = 0
        private var speechQueue: kotlinx.coroutines.channels.Channel<String>? = null
        private var speechJob: Job? = null

        private fun onDelta(piece: String) {
            streamBuf.append(piece)
            val text = streamBuf.toString()
            mutableUi.update { it.copy(streaming = text, state = AssistantState.SPEAKING) }
            if (com.x1npar1.yasar.agent.TextToolCallParser.looksLikeCode(text)) return
            val end = lastSentenceEnd(text)
            if (end > streamSpoken) {
                val sentence = text.substring(streamSpoken, end)
                streamSpoken = end
                enqueueSpeech(sentence)
            }
        }

        private fun enqueueSpeech(sentence: String) {
            val clean = SpeechText.clean(sentence)
            if (clean.isBlank()) return
            val q = speechQueue ?: kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED).also { ch ->
                speechQueue = ch
                speechJob = scope.launch { for (s in ch) if (!bargedIn) runCatching { tts.speak(s) } }
                armBargeIn()
            }
            q.trySend(clean)
        }

        private fun resetStream() {
            streamBuf.clear()
            streamSpoken = 0
            mutableUi.update { it.copy(streaming = "") }
        }

        /** Waits until streamed sentences are spoken; returns what of [final] is still unspoken. */
        private suspend fun finishStream(final: String): String {
            val spokenPrefix = streamBuf.substring(0, streamSpoken)
            speechQueue?.close()
            speechJob?.join()
            speechQueue = null
            speechJob = null
            val rest =
                when {
                    streamSpoken == 0 -> final
                    final.startsWith(spokenPrefix) -> final.substring(spokenPrefix.length)
                    else -> ""
                }
            resetStream()
            return rest
        }

        private fun lastSentenceEnd(t: String): Int {
            var idx = -1
            for (i in t.indices) {
                if (t[i] in ".!?\n" && (i + 1 == t.length || t[i + 1].isWhitespace())) {
                    // Skip decimals/abbreviations like "3.5" (next char is a digit) — handled by the whitespace check.
                    idx = i + 1
                }
            }
            return if (idx > 0 && t.substring(0, idx).trim().isNotEmpty()) idx else -1
        }

        /**
         * Talking over Yaşar (like ChatGPT voice): sustained speech on the echo-cancelled mic stops the voice at once,
         * and the start of what the user said is kept for the next listen. "Yaşar dur" still stops everything.
         */
        private fun armBargeIn() {
            val m = mic ?: return
            m.listenForBargeIn { hit ->
                when (hit) {
                    WakeHit.STOP -> EmergencyStop.stop("voice")
                    WakeHit.WAKE -> bargeIn(emptyList())
                    WakeHit.NONE -> Unit
                }
            }
            if (!settingsBargeIn) return
            val source = m.frames ?: return
            val detector = BargeInDetector()
            source.setTap { frame, n ->
                if (!tts.speaking) {
                    detector.reset()
                    return@setTap
                }
                detector.process(frame, n)?.let { audio ->
                    source.setTap(null)
                    android.os.Handler(ctx.mainLooper).post { bargeIn(audio) }
                }
            }
        }

        /**
         * Starts recording the instant the wake word is heard; showing the panel and starting the recognizer can
         * take a moment on slow phones, and "Hey Yaşar, alarm kur" said in one breath must not lose its start.
         */
        private fun startEarlyCapture() {
            val source = mic?.frames ?: return
            val buf = java.util.Collections.synchronizedList(mutableListOf<ShortArray>())
            mic?.setWakeDecoding(false)
            source.setTap { frame, n -> if (buf.size < EARLY_CAPTURE_FRAMES) buf += frame.copyOf(n) }
            earlyAudio = buf
        }

        private var earlyAudio: MutableList<ShortArray>? = null

        private fun bargeIn(audio: List<ShortArray>) {
            if (bargedIn) return
            YasarLog.i("Session", "barge-in")
            bargedIn = true
            bargeAudio = audio
            speechQueue?.close()
            runCatching { tts.stop() }
            // Mid-answer interruption: the user wants to say something else, so drop the rest of this answer.
            if (uiConfirm == null && mutableUi.value.state != AssistantState.AWAITING_CONFIRMATION) agentJob?.cancel()
        }

        @Volatile private var settingsBargeIn = true

        private fun notice(text: String) = mutableUi.update { it.copy(notice = text) }

        private val channel =
            object : UserChannel {
                override suspend fun say(text: String) {
                    val rest = finishStream(text)
                    mutableUi.update { it.copy(reply = text, streaming = "", state = AssistantState.SPEAKING) }
                    armBargeIn()
                    if (rest.isNotBlank() && !bargedIn) tts.speak(SpeechText.clean(rest))
                    mutableUi.update { it.copy(state = AssistantState.THINKING) }
                }

                override suspend fun ask(question: String): String? {
                    showUi?.invoke()
                    bargedIn = false
                    try {
                        say(question)
                        val s = settingsSource.current()
                        return listen(s, null)?.also { a -> mutableUi.update { it.copy(userText = a) } }
                    } finally {
                        yieldScreenToAgent()
                    }
                }

                override suspend fun confirm(summary: String): Boolean {
                    val deferred = CompletableDeferred<Boolean>()
                    uiConfirm = deferred
                    showUi?.invoke()
                    mutableUi.update { it.copy(confirmText = summary, state = AssistantState.AWAITING_CONFIRMATION) }
                    bargedIn = false
                    try {
                        // Long messages: only the description is spoken; the full text stays on screen.
                        say(summary.substringBefore(com.x1npar1.yasar.agent.tools.CONFIRM_DETAIL))
                        val s = settingsSource.current()
                        repeat(2) { attempt ->
                            mutableUi.update { it.copy(state = AssistantState.AWAITING_CONFIRMATION) }
                            val voice = scope.async { listen(s, CONFIRM_TIMEOUT_MS) }
                            val answer: Boolean? =
                                select {
                                    deferred.onAwait { it }
                                    voice.onAwait { YesNo.parse(it) }
                                }
                            voice.cancel()
                            stt.destroy()
                            if (answer != null) return answer
                            if (deferred.isCompleted) return deferred.getCompleted()
                            if (attempt == 0) say("Evet mi hayır mı?")
                        }
                        return false
                    } finally {
                        uiConfirm = null
                        mutableUi.update { it.copy(confirmText = null) }
                        yieldScreenToAgent()
                    }
                }
            }

        /** Lets the panel slide away (it reacts to ACTING) before the agent touches the app underneath. */
        private suspend fun yieldScreenToAgent() {
            mutableUi.update { it.copy(state = AssistantState.ACTING) }
            kotlinx.coroutines.delay(PANEL_YIELD_MS)
        }

        private suspend fun listen(
            s: YasarSettings,
            timeoutMs: Long?,
        ): String? {
            mutableUi.update { it.copy(state = AssistantState.LISTENING, partial = "") }
            val source = mic?.frames
            if (source != null && !streamUnsupported) {
                val initial = earlyAudio?.let { synchronized(it) { it.toList() } } ?: bargeAudio
                earlyAudio = null
                bargeAudio = emptyList()
                mic?.setWakeDecoding(false)
                val r =
                    try {
                        streamStt.listen(
                            source = source,
                            preferOffline = s.sttEngine == SttEngine.ANDROID_OFFLINE,
                            language = if (s.language == "tr") "tr-TR" else s.language,
                            noSpeechTimeoutMs = timeoutMs ?: FIRST_LISTEN_MS,
                            endSilenceMs = s.endSilenceSeconds.coerceIn(1, 10) * 1000L,
                            onPartial = { p -> mutableUi.update { it.copy(partial = p) } },
                            onLevel = { l -> mutableUi.update { it.copy(level = l) } },
                            initial = initial,
                        )
                    } finally {
                        mic?.setWakeDecoding(true)
                    }
                mutableUi.update { it.copy(level = 0f, state = AssistantState.THINKING) }
                YasarLog.d("Session", "stream result: $r (early=${initial.size} frames)")
                when (r) {
                    is com.x1npar1.yasar.voice.stt.StreamResult.Text -> return continueUtterance(r.text, source, s)
                    com.x1npar1.yasar.voice.stt.StreamResult.NoSpeech -> return null
                    com.x1npar1.yasar.voice.stt.StreamResult.Unsupported -> {
                        YasarLog.w("Session", "recognizer cannot read our audio; using its own mic")
                        streamUnsupported = true
                    }
                }
                mutableUi.update { it.copy(state = AssistantState.LISTENING) }
            }
            mic?.releaseForStt()
            val block: suspend () -> String? = {
                stt.listen(
                    preferOffline = s.sttEngine == SttEngine.ANDROID_OFFLINE,
                    language = if (s.language == "tr") "tr-TR" else s.language,
                    silenceMs = s.endSilenceSeconds.coerceIn(1, 10) * 1000L,
                    onPartial = { p -> mutableUi.update { it.copy(partial = p) } },
                    onLevel = { l -> mutableUi.update { it.copy(level = l) } },
                )
            }
            val text = if (timeoutMs != null) withTimeoutOrNull(timeoutMs + STT_GRACE_MS) { block() } else block()
            if (text == null) stt.destroy()
            mic?.resumeWake()
            mutableUi.update { it.copy(level = 0f, state = AssistantState.THINKING) }
            return text
        }

        /**
         * The user may pause to think ("…bir de şunu ekle"): keep listening for the configured wait after each
         * recognised sentence and append what follows, so we only act after a real end of speech.
         */
        private suspend fun continueUtterance(
            first: String,
            source: com.x1npar1.yasar.voice.stt.FrameSource,
            s: YasarSettings,
        ): String {
            var text = first
            YasarLog.d("Session", "heard: $first")
            val waitMs = (s.endSilenceSeconds.coerceIn(1, 10) * 1000L - RECOGNIZER_ENDPOINT_MS).coerceAtLeast(400L)
            repeat(MAX_CONTINUATIONS) {
                mutableUi.update { it.copy(state = AssistantState.LISTENING, partial = text) }
                mic?.setWakeDecoding(false)
                val more =
                    try {
                        streamStt.listen(
                            source = source,
                            preferOffline = s.sttEngine == SttEngine.ANDROID_OFFLINE,
                            language = if (s.language == "tr") "tr-TR" else s.language,
                            noSpeechTimeoutMs = waitMs,
                            endSilenceMs = s.endSilenceSeconds.coerceIn(1, 10) * 1000L,
                            onPartial = { p -> mutableUi.update { it.copy(partial = "$text $p") } },
                            onLevel = { l -> mutableUi.update { it.copy(level = l) } },
                        )
                    } finally {
                        mic?.setWakeDecoding(true)
                    }
                if (more !is com.x1npar1.yasar.voice.stt.StreamResult.Text) return text
                text = "$text ${more.text}"
                YasarLog.d("Session", "continued: $text")
            }
            return text
        }

        private fun isStopPhrase(
            text: String,
            s: YasarSettings,
        ): Boolean {
            val t = text.lowercase().trim()
            return s.stopWords.any { t == it || t == "tamam $it" } || t in setOf("teşekkürler", "sağ ol", "sağol", "bu kadar")
        }

        private suspend fun begin(
            s: YasarSettings,
            chime: Boolean = true,
        ) {
            mutableUi.value = SessionUi(active = true, state = if (chime) AssistantState.LISTENING else AssistantState.THINKING)
            settingsBargeIn = s.bargeIn
            showUi?.invoke()
            tts.init(s.language, s.ttsRate, s.ttsPitch)
            requestFocus()
            if (chime && s.wakeSound) runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60).startTone(ToneGenerator.TONE_PROP_ACK, 120) }
            if (chime && s.wakeVibrate) vibrate()
        }

        private fun end() {
            EmergencyStop.setAgentRunning(false)
            stt.destroy()
            abandonFocus()
            mutableUi.update { it.copy(active = false, state = AssistantState.IDLE, level = 0f, confirmText = null) }
            mic?.resumeWake()
        }

        private fun requestFocus() {
            val am = ctx.getSystemService(AudioManager::class.java)
            val req =
                AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build())
                    .build()
            am.requestAudioFocus(req)
            focus = req
        }

        private fun abandonFocus() {
            focus?.let { ctx.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
            focus = null
        }

        private fun vibrate() {
            runCatching {
                ctx.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            }
        }

        private companion object {
            const val HISTORY_TURNS = 12
            val NEW_CHAT = Regex("^(yeni sohbet( aç| başlat)?|sohbeti (sıfırla|temizle)|yeni konuşma( başlat)?)$")
            const val CONFIRM_TIMEOUT_MS = 7_000L
            const val STT_GRACE_MS = 1_500L
            const val FIRST_LISTEN_MS = 7_000L
            const val EARLY_CAPTURE_FRAMES = 500 // 15 s
            const val RECOGNIZER_ENDPOINT_MS = 1_000L
            const val MAX_CONTINUATIONS = 4
            const val PANEL_YIELD_MS = 450L
        }
    }
