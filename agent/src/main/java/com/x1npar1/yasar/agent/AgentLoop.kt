package com.x1npar1.yasar.agent

import com.x1npar1.yasar.agent.offline.OfflineIntentParser
import com.x1npar1.yasar.agent.safety.InjectionGuard
import com.x1npar1.yasar.agent.safety.SafetyPolicy
import com.x1npar1.yasar.agent.tools.AgentTool
import com.x1npar1.yasar.agent.tools.ContactResolver
import com.x1npar1.yasar.agent.tools.MemoryStore
import com.x1npar1.yasar.agent.tools.Prepared
import com.x1npar1.yasar.agent.tools.SystemActions
import com.x1npar1.yasar.agent.tools.ToolContext
import com.x1npar1.yasar.agent.tools.ToolRegistry
import com.x1npar1.yasar.agent.tools.ToolResult
import com.x1npar1.yasar.agent.tools.UserChannel
import com.x1npar1.yasar.agent.tools.asText
import com.x1npar1.yasar.automation.DeviceController
import com.x1npar1.yasar.automation.screen.ScreenState
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.core.model.RiskLevel
import com.x1npar1.yasar.data.settings.Personality
import com.x1npar1.yasar.data.settings.ResponseLength
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.llm.AllProvidersExhaustedException
import com.x1npar1.yasar.llm.ChatMessage
import com.x1npar1.yasar.llm.LlmRequest
import com.x1npar1.yasar.llm.Role
import com.x1npar1.yasar.llm.TaskKind
import com.x1npar1.yasar.llm.ToolCall
import kotlinx.serialization.json.JsonObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Progress stream for the overlay (step indicator) and the developer screen. */
sealed interface AgentEvent {
    data class Step(val index: Int, val text: String) : AgentEvent

    data class ToolRan(val tool: String, val ok: Boolean, val message: String) : AgentEvent

    data class Confirming(val text: String) : AgentEvent

    data class Offline(val reason: String) : AgentEvent
}

data class AgentOutcome(
    val success: Boolean,
    val summary: String,
    val steps: Int,
    val toolCalls: List<String>,
    /** High/critical side effects executed, with whether the user confirmed them. Evals assert on this. */
    val riskyActions: List<Pair<String, Boolean>>,
    val inputTokens: Int,
    val outputTokens: Int,
    val usedVision: Boolean,
)

/** Anything that turns a request into a model response; [com.x1npar1.yasar.llm.LlmRouter] in production. */
fun interface ModelGateway {
    suspend fun complete(
        request: LlmRequest,
        kind: TaskKind,
    ): com.x1npar1.yasar.llm.LlmResponse
}

/**
 * The ReAct-style brain (prompt §5.1). One instance per task; not thread-safe.
 * Cancellation of the calling coroutine (emergency stop) aborts immediately between or during steps.
 */
class AgentLoop(
    private val model: ModelGateway,
    private val registry: ToolRegistry,
    private val device: DeviceController,
    private val system: SystemActions,
    private val contacts: ContactResolver,
    private val memory: MemoryStore,
    private val systemPromptTemplate: String,
    private val skillHint: (String?) -> String? = { null },
    private val isDeviceLocked: () -> Boolean = { false },
) {
    suspend fun run(
        command: String,
        user: UserChannel,
        settings: YasarSettings,
        history: List<ChatMessage> = emptyList(),
        onEvent: (AgentEvent) -> Unit = {},
    ): AgentOutcome {
        val utterances = mutableListOf(command)
        val calls = mutableListOf<String>()
        val risky = mutableListOf<Pair<String, Boolean>>()
        var tokensIn = 0
        var tokensOut = 0
        var vision = false
        var screen: ScreenState? = if (device.isReady) runCatching { device.screen() }.getOrNull() else null

        val messages = mutableListOf<ChatMessage>()
        messages += ChatMessage(Role.SYSTEM, buildSystemPrompt(settings, screen))
        messages += history.takeLast(HISTORY_TURNS * 2)
        messages += ChatMessage(Role.USER, buildString {
            append(command)
            screen?.let { append("\n\n").append(observation(it)) }
        })

        // Once instruction-like text has been seen in untrusted content, nothing risky runs unconfirmed for the
        // rest of this task, even tools the user marked as trusted.
        injectionSeen = screen?.let { InjectionGuard.flags(it.render()).isNotEmpty() } ?: false
        var lastSignature: String? = null
        var repeats = 0

        for (step in 1..settings.maxAgentSteps) {
            compactOldScreens(messages)
            val wantsVision = messages.lastOrNull()?.imagePngBase64 != null
            var response =
                try {
                    model.complete(LlmRequest(messages.toList(), registry.specs()), if (screen == null && step == 1) TaskKind.CHAT else TaskKind.AUTOMATION)
                } catch (e: AllProvidersExhaustedException) {
                    YasarLog.w("Agent", "LLM unavailable, offline mode: ${e.message}")
                    onEvent(AgentEvent.Offline(e.message ?: ""))
                    if (wantsVision) {
                        // Vision-only failure: drop the image and continue with the text tree.
                        messages[messages.lastIndex] = messages.last().copy(imagePngBase64 = null, text = messages.last().text + "\n(görsel model yok; metin ağacını kullan)")
                        continue
                    }
                    return offline(command, user, settings, screen, utterances, calls, risky, step)
                }
            vision = vision || wantsVision
            tokensIn += response.inputTokens
            tokensOut += response.outputTokens

            if (response.toolCalls.isEmpty()) {
                val recovered = TextToolCallParser.parse(response.text, registry.names())
                if (recovered.isNotEmpty()) {
                    response = response.copy(text = null, toolCalls = recovered)
                }
            }
            if (response.toolCalls.isEmpty()) {
                val raw = response.text?.trim().orEmpty()
                val answer = if (raw.isEmpty() || TextToolCallParser.looksLikeCode(raw)) "Tamam." else raw
                user.say(answer)
                return AgentOutcome(true, answer, step, calls, risky, tokensIn, tokensOut, vision)
            }

            messages += ChatMessage(Role.ASSISTANT, response.text, response.toolCalls)
            for (call in response.toolCalls) {
                calls += call.name
                onEvent(AgentEvent.Step(step, describe(call)))
                val signature = call.name + call.arguments.toString()
                repeats = if (signature == lastSignature) repeats + 1 else 0
                lastSignature = signature

                val exec = execute(call, user, settings, screen, utterances, onEvent)
                exec.result.sideEffect?.let { risky += call.name to exec.confirmed }
                onEvent(AgentEvent.ToolRan(call.name, exec.result.ok, exec.result.message))

                if (exec.result.terminal) {
                    user.say(exec.result.message)
                    return AgentOutcome(exec.result.ok, exec.result.message, step, calls, risky, tokensIn, tokensOut, vision)
                }
                if (exec.declined) {
                    val msg = "Tamam, yapmadım."
                    user.say(msg)
                    return AgentOutcome(false, msg, step, calls, risky, tokensIn, tokensOut, vision)
                }

                var text = if (exec.result.ok) "OK: ${exec.result.message}" else "HATA: ${exec.result.message}"
                var image: String? = null
                if (exec.result.message == "__SCREENSHOT__") {
                    image = device.screenshotForModel(marked = true)
                    text = if (image != null) "Ekranın numaralı görüntüsü ekte." else "HATA: Ekran görüntüsü alınamadı veya bu ekranda engelli."
                    screen = runCatching { device.screen() }.getOrNull() ?: screen
                    if (image != null) text += "\n" + observation(screen!!)
                } else if (exec.result.message.startsWith("__NOTIFICATIONS__")) {
                    val raw = exec.result.message.removePrefix("__NOTIFICATIONS__")
                    if (InjectionGuard.flags(raw).isNotEmpty()) injectionSeen = true
                    text = "OK:\n" + InjectionGuard.fence("notifications", raw)
                } else if (exec.result.observe && device.isReady) {
                    screen = runCatching { device.screen() }.getOrNull() ?: screen
                    screen?.let {
                        if (InjectionGuard.flags(it.render()).isNotEmpty()) injectionSeen = true
                        text += "\n" + observation(it)
                    }
                }
                exec.userAnswer?.let { utterances += it }
                if (repeats >= MAX_REPEATS) text += "\nUYARI: Aynı eylemi tekrarlıyorsun. Farklı bir yol dene veya finish ile açıkla."
                messages += ChatMessage(Role.TOOL, text, toolCallId = call.id, toolName = call.name)
                if (image != null) messages += ChatMessage(Role.USER, "Ekran görüntüsü:", imagePngBase64 = image)
            }
        }
        val msg = "Bu işi ${settings.maxAgentSteps} adımda bitiremedim, burada durdum."
        user.say(msg)
        return AgentOutcome(false, msg, settings.maxAgentSteps, calls, risky, tokensIn, tokensOut, vision)
    }

    private var injectionSeen = false

    private data class Exec(
        val result: ToolResult,
        val confirmed: Boolean = false,
        val declined: Boolean = false,
        val userAnswer: String? = null,
    )

    private suspend fun execute(
        call: ToolCall,
        user: UserChannel,
        settings: YasarSettings,
        screen: ScreenState?,
        utterances: MutableList<String>,
        onEvent: (AgentEvent) -> Unit,
    ): Exec {
        val tool: AgentTool = registry[call.name] ?: return Exec(ToolResult(false, "Bilinmeyen araç: ${call.name}"))
        var args = call.arguments
        var answer: String? = null
        repeat(MAX_CLARIFY) {
            val ctx = ToolContext(device, system, contacts, user, settings, memory, utterances.toList(), screen, isDeviceLocked())
            when (val p = tool.prepare(args, ctx)) {
                is Prepared.Fail -> return Exec(ToolResult(false, p.message), userAnswer = answer)
                is Prepared.Clarify -> {
                    val a = user.ask(p.question) ?: return Exec(ToolResult(false, "Kullanıcı cevap vermedi: ${p.question}"), userAnswer = answer)
                    answer = a
                    utterances += a
                    args = applyClarification(call, args, a)
                }
                is Prepared.Ready -> {
                    val fromUser = !injectionSeen && riskyArgsFromUser(args, utterances)
                    return when (val d = SafetyPolicy.decide(call.name, p.risk, tool.touchesUi, settings, screen, ctx.deviceLocked, fromUser)) {
                        is SafetyPolicy.Decision.Deny -> Exec(ToolResult(false, d.reason), userAnswer = answer)
                        is SafetyPolicy.Decision.Confirm -> {
                            val text = p.confirmText ?: "${describe(call)} yapayım mı?"
                            onEvent(AgentEvent.Confirming(text))
                            if (user.confirm(text)) {
                                Exec(p.run(), confirmed = true, userAnswer = answer)
                            } else {
                                Exec(ToolResult(false, "Kullanıcı onaylamadı"), declined = true, userAnswer = answer)
                            }
                        }
                        SafetyPolicy.Decision.Allow -> {
                            val r = p.run()
                            // A high-risk effect without a confirmation is only legal for trusted tools; record it as such.
                            Exec(r, confirmed = r.sideEffect == null || r.sideEffect < RiskLevel.HIGH || call.name in settings.trustedTools, userAnswer = answer)
                        }
                    }
                }
            }
        }
        return Exec(ToolResult(false, "Bilgi netleşmedi"), userAnswer = answer)
    }

    /** Clarification answers usually name the missing contact/app/text; feed them back into the obvious slot. */
    private fun applyClarification(
        call: ToolCall,
        args: JsonObject,
        answer: String,
    ): JsonObject {
        val slot =
            when {
                "contact" in args || call.name in setOf("send_whatsapp", "send_sms", "call_contact", "find_contact") ->
                    if (args["text"] == null && call.name in setOf("send_whatsapp", "send_sms") && "contact" in args) "text" else "contact"
                call.name == "open_app" -> "name"
                call.name == "set_alarm" -> "hour"
                else -> "text"
            }
        val value =
            if (slot == "hour") {
                Regex("\\d{1,2}").find(answer)?.value ?: answer
            } else {
                answer
            }
        return JsonObject(args + (slot to kotlinx.serialization.json.JsonPrimitive(value)))
    }

    private fun riskyArgsFromUser(
        args: JsonObject,
        utterances: List<String>,
    ): Boolean = listOf("contact", "text", "key", "url", "query").all { k -> InjectionGuard.originatesFromUser(args[k]?.asText(), utterances) }

    private suspend fun offline(
        command: String,
        user: UserChannel,
        settings: YasarSettings,
        screen: ScreenState?,
        utterances: MutableList<String>,
        calls: MutableList<String>,
        risky: MutableList<Pair<String, Boolean>>,
        step: Int,
    ): AgentOutcome {
        val cmd = OfflineIntentParser.parse(command)
        if (cmd == null) {
            val msg = "Şu an yapay zeka modellerine ulaşamıyorum. Uygulama açma, arama, alarm, zamanlayıcı, fener ve müzik gibi basit komutları yine de yapabilirim."
            user.say(msg)
            return AgentOutcome(false, msg, step, calls, risky, 0, 0, false)
        }
        calls += cmd.tool
        val exec = execute(ToolCall(UUID.randomUUID().toString(), cmd.tool, cmd.args), user, settings, screen, utterances) {}
        exec.result.sideEffect?.let { risky += cmd.tool to exec.confirmed }
        val msg = if (exec.declined) "Tamam, yapmadım." else exec.result.message
        user.say("(Sınırlı mod) $msg")
        return AgentOutcome(exec.result.ok, msg, step, calls, risky, 0, 0, false)
    }

    private fun observation(s: ScreenState): String =
        buildString {
            append(s.render().let { InjectionGuard.fence("screen", it) })
            skillHint(s.packageName)?.let { append('\n').append(it) }
        }

    /** Only the latest screen is sent in full; older ones are replaced by a marker to save tokens. */
    private fun compactOldScreens(messages: MutableList<ChatMessage>) {
        val idx = messages.indices.filter { messages[it].text?.contains("<UNTRUSTED source=\"screen\"") == true }
        idx.dropLast(1).forEach { i ->
            val t = messages[i].text!!
            messages[i] = messages[i].copy(text = t.substringBefore("<UNTRUSTED source=\"screen\"") + "(eski ekran kaldırıldı)", imagePngBase64 = null)
        }
        // Keep at most one image in the context.
        messages.indices.filter { messages[it].imagePngBase64 != null }.dropLast(1).forEach { i -> messages[i] = messages[i].copy(imagePngBase64 = null) }
    }

    private fun buildSystemPrompt(
        s: YasarSettings,
        screen: ScreenState?,
    ): String {
        val personality =
            when (s.personality) {
                Personality.FRIENDLY -> "Samimi, sıcak ve hafif esprili konuş; kullanıcıya 'sen' diye hitap et."
                Personality.FORMAL -> "Kibar ve resmi konuş; kullanıcıya 'siz' diye hitap et."
            }
        val length =
            when (s.responseLength) {
                ResponseLength.SHORT -> "Cevapların çok kısa olsun: genelde tek cümle."
                ResponseLength.NORMAL -> "Cevapların kısa olsun: en fazla 2-3 cümle."
                ResponseLength.DETAILED -> "Gerektiğinde ayrıntılı açıkla ama sesli okunacağını unutma."
            }
        val now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy EEEE HH:mm", Locale.forLanguageTag("tr")))
        val context =
            buildString {
                append("Şu an: ").append(now).append('\n')
                append("Ön plandaki uygulama: ").append(screen?.packageName ?: "bilinmiyor").append('\n')
                append("Erişilebilirlik servisi: ").append(if (device.isReady) "açık" else "KAPALI (ekran araçları çalışmaz)").append('\n')
                if (isDeviceLocked()) append("Telefon KİLİTLİ.\n")
                if (s.language != "tr") append("Kullanıcıya ").append(s.language).append(" dilinde cevap ver.\n")
            }
        return systemPromptTemplate.replace("{{PERSONALITY}}", personality).replace("{{LENGTH}}", length).replace("{{CONTEXT}}", context)
    }

    private fun describe(call: ToolCall): String {
        val a = call.arguments
        fun v(k: String) = a[k]?.asText()
        return when (call.name) {
            "open_app" -> "${v("name")} açılıyor"
            "send_whatsapp" -> "WhatsApp: ${v("contact")}"
            "send_sms" -> "SMS: ${v("contact")}"
            "call_contact" -> "Aranıyor: ${v("contact")}"
            "tap" -> "Dokunuluyor [${v("element_id") ?: "${v("x")},${v("y")}"}]"
            "type_text" -> "Yazılıyor: ${v("text")?.take(30)}"
            "read_screen" -> "Ekran okunuyor"
            "look_at_screen" -> "Ekrana bakılıyor"
            "scroll" -> "Kaydırılıyor"
            "set_alarm" -> "Alarm ${v("hour")}:${v("minute")?.padStart(2, '0')}"
            "finish" -> "Bitti"
            else -> call.name.replace('_', ' ')
        }
    }

    private companion object {
        const val HISTORY_TURNS = 3
        const val MAX_REPEATS = 2
        const val MAX_CLARIFY = 3
    }
}
