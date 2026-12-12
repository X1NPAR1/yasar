package com.x1npar1.yasar.agent.tools

import com.x1npar1.yasar.agent.safety.InjectionGuard
import com.x1npar1.yasar.agent.safety.SafetyPolicy
import com.x1npar1.yasar.automation.DeviceAction
import com.x1npar1.yasar.automation.GlobalAction
import com.x1npar1.yasar.automation.ScrollDirection
import com.x1npar1.yasar.automation.text.TurkishText
import com.x1npar1.yasar.core.model.Outcome
import com.x1npar1.yasar.core.model.RiskLevel
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

internal fun Outcome<String>.toResult(
    observe: Boolean = true,
    sideEffect: RiskLevel? = null,
) = when (this) {
    is Outcome.Ok -> ToolResult(true, value, observe, sideEffect = sideEffect)
    is Outcome.Err -> ToolResult(false, message, observe)
}

private fun ready(
    risk: RiskLevel = RiskLevel.LOW,
    confirm: String? = null,
    run: suspend () -> ToolResult,
) = Prepared.Ready(risk, confirm, run)

class ReadScreenTool : AgentTool {
    override val name = "read_screen"
    override val description = "Ekrandaki öğeleri numaralı liste olarak okur. Bir eylemden önce ve sonra kullan."
    override val parameters = schema()

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready { ToolResult(true, "Ekran okundu", observe = true) }
}

class LookAtScreenTool : AgentTool {
    override val name = "look_at_screen"
    override val description =
        "Ekranın numaralı işaretli görüntüsünü görsel modele gönderir. Sadece read_screen yetersizse (oyun, resim, web içeriği) kullan."
    override val parameters = schema()

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready { ToolResult(true, "__SCREENSHOT__", observe = true) }
}

class SaveScreenshotTool : AgentTool {
    override val name = "save_screenshot"
    override val description = "Kullanıcı istediğinde ekran görüntüsü alıp galeriye kaydeder."
    override val parameters = schema()

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready { ctx.device.saveScreenshot().toResult(observe = false) }
}

class TapTool(private val long: Boolean = false) : AgentTool {
    override val name = if (long) "long_press" else "tap"
    override val description =
        if (long) "Bir öğeye uzun basar (element_id)." else "Ekrandaki bir öğeye dokunur. element_id read_screen listesindeki numaradır; yoksa x,y ver."
    override val parameters = schema(emptyList(), "element_id" to int("read_screen numarası"), "x" to int("piksel x"), "y" to int("piksel y"))
    override val touchesUi = true

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val id = args.integer("element_id")
        if (id != null) {
            val el = ctx.lastScreen?.element(id) ?: return Prepared.Fail("[$id] numaralı öğe yok. Önce read_screen çağır.")
            val risk = SafetyPolicy.riskOfLabel(el.label + " " + (el.resourceId?.substringAfter(":id/") ?: ""))
            val confirm = if (risk >= RiskLevel.HIGH) "\"${el.label.ifBlank { el.resourceId?.substringAfter(":id/") ?: "düğme" }}\" düğmesine basayım mı?" else null
            return ready(risk, confirm) {
                ctx.device.perform(if (long) DeviceAction.LongPress(id) else DeviceAction.Tap(id)).toResult(sideEffect = risk.takeIf { it >= RiskLevel.HIGH })
            }
        }
        val x = args.integer("x")
        val y = args.integer("y")
        if (x == null || y == null) return Prepared.Fail("element_id veya x,y gerekli")
        // Raw coordinates cannot be classified, so treat them as medium risk; the model should prefer ids.
        return ready(RiskLevel.MEDIUM) { ctx.device.perform(DeviceAction.TapXY(x, y)).toResult() }
    }
}

class TypeTextTool : AgentTool {
    override val name = "type_text"
    override val description = "Bir metin alanına yazı yazar. element_id verilmezse odaklı alana yazar. Göndermez; gönder düğmesine ayrıca basılır."
    override val parameters =
        schema(listOf("text"), "element_id" to int("giriş alanı numarası"), "text" to str("yazılacak metin"), "append" to bool("mevcut metnin sonuna ekle"))
    override val touchesUi = true

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val text = args.string("text") ?: return Prepared.Fail("text gerekli")
        val id = args.integer("element_id")
        if (id != null && ctx.lastScreen?.element(id)?.password == true) return Prepared.Fail("Şifre alanına yazamam; bunu senin yapman gerekiyor.")
        return ready(RiskLevel.MEDIUM) {
            ctx.device.perform(DeviceAction.TypeText(id, text, args.boolean("append") == true)).toResult()
        }
    }
}

class PressEnterTool : AgentTool {
    override val name = "press_enter"
    override val description = "Odaklı alanda klavyenin Enter/Ara tuşuna basar (arama kutuları için)."
    override val parameters = schema()
    override val touchesUi = true

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready(RiskLevel.LOW) { ctx.device.perform(DeviceAction.PressEnter).toResult() }
}

class ScrollTool : AgentTool {
    override val name = "scroll"
    override val description = "Ekranı veya bir listeyi kaydırır."
    override val parameters = schema(listOf("direction"), "direction" to enumOf("yön", "up", "down", "left", "right"), "element_id" to int("kaydırılacak liste"))
    override val touchesUi = true

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val dir = runCatching { ScrollDirection.valueOf(args.string("direction")!!.uppercase()) }.getOrNull() ?: return Prepared.Fail("direction: up/down/left/right")
        return ready { ctx.device.perform(DeviceAction.Scroll(dir, args.integer("element_id"))).toResult() }
    }
}

class GlobalTool(override val name: String, private val action: GlobalAction, override val description: String) : AgentTool {
    override val parameters = schema()

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready { ctx.device.perform(DeviceAction.Global(action)).toResult() }
}

class WaitTool : AgentTool {
    override val name = "wait"
    override val description = "Ekranın yüklenmesi için bekler (en fazla 5 sn), sonra ekranı yeniden okur."
    override val parameters = schema(emptyList(), "seconds" to int("1-5"))

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready {
        delay((args.integer("seconds") ?: 2).coerceIn(1, 5) * 1000L)
        ToolResult(true, "beklendi", observe = true)
    }
}

class OpenAppTool : AgentTool {
    override val name = "open_app"
    override val description = "Yüklü bir uygulamayı adıyla açar (ör. WhatsApp, Spotify, Ayarlar)."
    override val parameters = schema(listOf("name"), "name" to str("uygulama adı"))

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val spoken = args.string("name") ?: return Prepared.Fail("name gerekli")
        val q = SPOKEN_NAMES[TurkishText.normalize(spoken)] ?: spoken
        val apps = ctx.device.installedApps()
        val ranked = TurkishText.rank(q, apps, 0.6) { it.label }
        val best = ranked.firstOrNull() ?: return Prepared.Fail("\"$q\" adlı uygulama bulunamadı")
        val second = ranked.getOrNull(1)
        if (second != null && best.second < 0.99 && best.second - second.second < 0.03) {
            return Prepared.Clarify("Hangisini açayım: ${best.first.label} mı ${second.first.label} mı?")
        }
        val app = best.first
        if (app.packageName in ctx.settings.blacklistedPackages) {
            return ready(RiskLevel.MEDIUM) {
                ctx.device.openApp(app.packageName).toResult(observe = false).let {
                    it.copy(message = it.message + ". Bu hassas bir uygulama; içinde işlem yapamam, gerisini sen yapmalısın.")
                }
            }
        }
        return ready { ctx.device.openApp(app.packageName).let { if (it is Outcome.Ok) Outcome.Ok("${app.label} açıldı") else it }.toResult() }
    }
}

/** How Turkish speakers often say/spell app names (STT output), mapped to the real label. */
private val SPOKEN_NAMES =
    mapOf(
        "vatsap" to "WhatsApp", "vatsapp" to "WhatsApp", "wp" to "WhatsApp", "yutup" to "YouTube", "yutub" to "YouTube",
        "spotifay" to "Spotify", "insta" to "Instagram", "krom" to "Chrome",
        "telgram" to "Telegram", "tiktok" to "TikTok", "feysbuk" to "Facebook", "tivitir" to "X",
    )

class AskUserTool : AgentTool {
    override val name = "ask_user"
    override val description = "Eksik veya belirsiz bilgi için kullanıcıya kısa bir soru sorar ve cevabını döndürür. Tahmin etme, sor."
    override val parameters = schema(listOf("question"), "question" to str("soru"))

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val q = args.string("question") ?: return Prepared.Fail("question gerekli")
        return ready {
            val a = ctx.user.ask(q)
            if (a.isNullOrBlank()) ToolResult(false, "Kullanıcı cevap vermedi") else ToolResult(true, "USER_ANSWER: $a")
        }
    }
}

class FinishTool : AgentTool {
    override val name = "finish"
    override val description = "Görev bittiğinde (veya yapılamadığında) kullanıcıya söylenecek kısa Türkçe özetle bitirir."
    override val parameters = schema(listOf("summary"), "summary" to str("1-2 cümlelik sesli özet"), "success" to bool("görev başarılı mı"))

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready {
        ToolResult(args.boolean("success") ?: true, args.string("summary") ?: "Tamam.", terminal = true)
    }
}

class RememberTool : AgentTool {
    override val name = "remember"
    override val description = "Kullanıcının açıkça hatırlamamı istediği bir tercihi/bilgiyi cihazda saklar."
    override val parameters = schema(listOf("fact"), "fact" to str("hatırlanacak bilgi"))

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared {
        val fact = args.string("fact") ?: return Prepared.Fail("fact gerekli")
        if (!InjectionGuard.originatesFromUser(fact, ctx.userUtterances, minShare = 0.5)) return Prepared.Fail("Sadece senin söylediğin bilgileri hatırlarım.")
        return ready {
            ctx.memory.remember(fact)
            ToolResult(true, "Hatırlayacağım: $fact")
        }
    }
}

class RecallTool : AgentTool {
    override val name = "recall"
    override val description = "Kaydedilmiş kullanıcı bilgilerini/tercihlerini listeler."
    override val parameters = schema()

    override suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ) = ready { ToolResult(true, ctx.memory.recall().joinToString("\n").ifEmpty { "Kayıtlı bilgi yok" }) }
}
