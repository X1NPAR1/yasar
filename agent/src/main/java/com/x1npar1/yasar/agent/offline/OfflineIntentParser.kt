package com.x1npar1.yasar.agent.offline

import com.x1npar1.yasar.automation.text.TurkishText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A tool invocation produced without an LLM. Runs through the exact same safety pipeline as model calls. */
data class OfflineCommand(val tool: String, val args: JsonObject)

/**
 * Rule-based Turkish command parser for the limited mode used when every LLM provider is exhausted or offline
 * (prompt §6.3). Covers the most common phone commands; anything else returns null.
 */
object OfflineIntentParser {
    private fun obj(vararg p: Pair<String, Any>) =
        JsonObject(
            p.associate { (k, v) ->
                k to
                    when (v) {
                        is Number -> JsonPrimitive(v)
                        is Boolean -> JsonPrimitive(v)
                        else -> JsonPrimitive(v.toString())
                    }
            },
        )

    private val numberWords =
        mapOf(
            "bir" to 1, "iki" to 2, "uc" to 3, "dort" to 4, "bes" to 5, "alti" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9,
            "on" to 10, "onbes" to 15, "yirmi" to 20, "otuz" to 30, "kirk" to 40, "elli" to 50, "yarim" to 30,
        )

    private fun num(s: String?): Int? = s?.let { it.toIntOrNull() ?: numberWords[it] }

    /** Strips Turkish case suffixes joined with or without apostrophe: "whatsapp'ı" → "whatsapp", "anneme" stays. */
    private fun stem(s: String): String =
        s.trim().replace(Regex("['’](y?[ıiuü]|[ae]|y[ae]|n[ıiuü]n|[dt][ae])$"), "").trim()

    private val messageRegex =
        Regex(
            "^(.+?)['’]?y?[aeAE]\\s+(?:(whatsapp|wp|vatsap|sms)\\S*\\s+)?(?:şunu\\s+|sunu\\s+)?(?:yaz|gönder|gonder|mesaj at|de ki|söyle|soyle)\\s*:?\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )

    /** Text-first order: "Ahmet'e WhatsApp'tan geliyorum yaz". The channel word is required to stay unambiguous. */
    private val messageTextFirstRegex =
        Regex(
            "^(.+?)['’]?y?[aeAE]\\s+(whatsapp|wp|vatsap|sms)\\S*\\s+(.+?)\\s+(?:diye\\s+)?(?:yaz|gönder|gonder|mesaj at|at)$",
            RegexOption.IGNORE_CASE,
        )

    /** "şu filmi", "Şımarık'ı" → the bare title. */
    private fun cleanVideoQuery(q: String): String =
        q.trim().replace(Regex("^(şu|su|bu|bir)\\s+"), "").replace(Regex("\\s+(filmini|filmi|şarkısını|sarkisini|şarkıyı|videosunu|videoyu|klibini|dizisini)$"), "")
            .replace(Regex("['’](y?[ıiuü]|n[ıiuü])$"), "").trim()

    fun parse(raw: String): OfflineCommand? {
        val n = TurkishText.normalize(raw)
        val lower = raw.lowercase(java.util.Locale.forLanguageTag("tr")).trim().trimEnd('.', '!', '?')

        // "Kocacım'a WhatsApp'tan şunu yaz: Mehmet bana on lira gönder": recipient = leading dative word(s), rest = text.
        messageRegex.find(raw.trim())?.let { m ->
            val who = m.groupValues[1].trim()
            if (who.split(' ').size <= 3) {
                val tool = if (m.groupValues[2].equals("sms", ignoreCase = true)) "send_sms" else "send_whatsapp"
                return OfflineCommand(tool, obj("contact" to who, "text" to m.groupValues[3].trim()))
            }
        }

        messageTextFirstRegex.find(raw.trim().trimEnd('.', '!'))?.let { m ->
            val who = m.groupValues[1].trim()
            val text = m.groupValues[3].trim()
            if (who.split(' ').size <= 3 && !Regex("^(şunu|sunu|mesaj)$", RegexOption.IGNORE_CASE).matches(text)) {
                val tool = if (m.groupValues[2].equals("sms", ignoreCase = true)) "send_sms" else "send_whatsapp"
                return OfflineCommand(tool, obj("contact" to who, "text" to text))
            }
        }

        // "YouTube'dan Kurtlar Vadisi aç", "youtubede tarkan şımarık çal", "Şımarık'ı YouTube'dan aç"
        Regex("^(?:youtube|yutup|yutub)\\S*\\s+(.+?)\\s+(?:aç|ac|izle|oynat|çal|cal|dinle|başlat|baslat)\\S*$", RegexOption.IGNORE_CASE).find(lower)
            ?.let { return OfflineCommand("play_youtube", obj("query" to cleanVideoQuery(it.groupValues[1]))) }
        Regex("^(.+?)\\s+(?:youtube|yutup|yutub)\\S*\\s+(?:aç|ac|izle|oynat|çal|cal|dinle|başlat|baslat)\\S*$", RegexOption.IGNORE_CASE).find(lower)
            ?.let { return OfflineCommand("play_youtube", obj("query" to cleanVideoQuery(it.groupValues[1]))) }

        if (Regex("\\bekran ?(goruntusu|resmi)\\b").containsMatchIn(n)) return OfflineCommand("save_screenshot", obj())
        if (Regex("\\bfener\\w*\\b.*\\b(kapat|sondur)").containsMatchIn(n)) return OfflineCommand("flashlight", obj("on" to false))
        if (Regex("\\bfener\\w*\\b").containsMatchIn(n)) return OfflineCommand("flashlight", obj("on" to true))
        if (Regex("\\b(ana ekran|ana sayfa)").containsMatchIn(n)) return OfflineCommand("go_home", obj())
        if (Regex("^(geri|geri git|geri don)$").matches(n)) return OfflineCommand("go_back", obj())
        if (Regex("\\b(muzigi|sarkiyi|medyayi)? ?(durdur|duraklat)\\b").containsMatchIn(n) && !n.contains("yasar dur")) {
            if (n.contains("muzi") || n.contains("sarki")) return OfflineCommand("media_control", obj("command" to "pause"))
        }
        if (Regex("\\b(sonraki|siradaki) (sarki|parca)").containsMatchIn(n)) return OfflineCommand("media_control", obj("command" to "next"))
        if (Regex("\\b(onceki) (sarki|parca)").containsMatchIn(n)) return OfflineCommand("media_control", obj("command" to "previous"))
        if (Regex("\\b(muzik|muzigi|sarki) (cal|baslat|ac)").containsMatchIn(n)) return OfflineCommand("media_control", obj("command" to "play"))
        Regex("\\bsesi? (yuzde )?(\\d{1,3})").find(n)?.let { return OfflineCommand("set_volume", obj("percent" to it.groupValues[2].toInt().coerceIn(0, 100))) }
        if (Regex("\\bsesi (kapat|kis|sustur)").containsMatchIn(n)) return OfflineCommand("set_volume", obj("percent" to 0))
        if (Regex("\\bsesi (ac|yukselt|artir)").containsMatchIn(n)) return OfflineCommand("set_volume", obj("percent" to 70))

        // Timer: "5 dakikalık zamanlayıcı kur", "on dakika sayaç"
        Regex("\\b(\\d+|[a-z]+) (saniye|dakika|saat)\\w* ?(lik|luk)? (zamanlayici|sayac|geri sayim)").find(n)?.let { m ->
            val v = num(m.groupValues[1]) ?: return@let
            val mult =
                when (m.groupValues[2]) {
                    "saniye" -> 1
                    "dakika" -> 60
                    else -> 3600
                }
            return OfflineCommand("set_timer", obj("seconds" to v * mult))
        }
        // Alarm: "sabah 7'ye alarm kur", "saat 7.30'a alarm", "alarm kur 06:45"
        if (n.contains("alarm")) {
            val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(lower.substringAfter("saat", lower))
            if (m != null) {
                var h = m.groupValues[1].toInt()
                // "7 buçuğa" = 7:30, "7 çeyrek geçe" = 7:15
                val min = m.groupValues[2].toIntOrNull() ?: if (n.contains("bucu")) 30 else if (n.contains("ceyrek gece")) 15 else 0
                if ((n.contains("aksam") || n.contains("ogleden sonra") || n.contains("gece")) && h in 1..11) h += 12
                if (h in 0..23 && min in 0..59) return OfflineCommand("set_alarm", obj("hour" to h, "minute" to min))
            }
        }
        // Call: "annemi ara", "Ahmet'i ara", "ara Ahmet"
        Regex("^(.+?) ?(['’]?y?[ıiuü])? ara$").find(lower)?.let { m ->
            val who = stem(m.groupValues[1]).removeSuffix("'").trim()
            if (who.isNotEmpty() && who.split(' ').size <= 3) return OfflineCommand("call_contact", obj("contact" to who))
        }
        // Open app: "WhatsApp'ı aç", "spotify aç", "kamerayı aç"
        val trimmed = raw.trim().trimEnd('.', '!', '?')
        Regex("^(.+?) ?(['’]?y?[ıiuüIİUÜ])? (aç|başlat|çalıştır)$", RegexOption.IGNORE_CASE).find(trimmed)?.let { m ->
            val app = stem(m.groupValues[1])
            if (TurkishText.normalize(app) == "kamera") return OfflineCommand("open_camera", obj())
            if (app.isNotEmpty()) return OfflineCommand("open_app", obj("name" to app))
        }
        return null
    }
}
