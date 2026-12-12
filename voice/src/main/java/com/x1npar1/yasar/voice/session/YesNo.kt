package com.x1npar1.yasar.voice.session

import java.util.Locale

/** Parses a spoken confirmation. Negations are checked first so "gönderme" is not read as "gönder". */
object YesNo {
    private val tr = Locale.forLanguageTag("tr")
    private val no = listOf("hayır", "hayir", "yok", "iptal", "dur", "vazgeç", "vazgec", "gönderme", "yapma", "arama", "istemiyorum", "olmaz", "sakın", "bekle", "no", "cancel", "değil")
    private val yes = listOf("evet", "gönder", "tamam", "olur", "onayla", "onaylıyorum", "yap", "ara", "tabi", "tabii", "aynen", "he", "hı hı", "doğru", "kesinlikle", "lütfen", "yes", "ok", "okey", "peki")

    fun parse(text: String?): Boolean? {
        val t = text?.lowercase(tr)?.trim() ?: return null
        if (t.isEmpty()) return null
        val words = t.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        if (words.any { w -> no.any { n -> w == n || (n.length > 3 && w.startsWith(n)) } } || "hayır" in t) return false
        if (words.any { it in yes }) return true
        return null
    }
}
