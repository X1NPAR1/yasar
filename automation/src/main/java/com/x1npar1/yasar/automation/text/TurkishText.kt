package com.x1npar1.yasar.automation.text

import java.util.Locale

/** Turkish-aware normalisation and fuzzy matching used for app names, contacts and wake/stop phrases. */
object TurkishText {
    private val tr = Locale.forLanguageTag("tr-TR")
    private val fold = mapOf('ç' to 'c', 'ğ' to 'g', 'ı' to 'i', 'ö' to 'o', 'ş' to 's', 'ü' to 'u', 'â' to 'a', 'î' to 'i', 'û' to 'u')

    fun normalize(s: String): String =
        s.lowercase(tr)
            .map { fold[it] ?: it }
            .joinToString("")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun levenshtein(
        a: String,
        b: String,
    ): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    /** 0..1 similarity; substring/prefix matches score high so "whatsap" finds "WhatsApp Business" too. */
    fun similarity(
        query: String,
        candidate: String,
    ): Double {
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (q == c) return 1.0
        if (c.startsWith(q) || q.startsWith(c)) return 0.92 - 0.01 * kotlin.math.abs(c.length - q.length).coerceAtMost(10)
        if (c.contains(q) || q.contains(c)) return 0.82
        val d = levenshtein(q, c)
        return 1.0 - d.toDouble() / maxOf(q.length, c.length)
    }

    /** Returns candidates scoring >= [threshold], best first. */
    fun <T> rank(
        query: String,
        items: List<T>,
        threshold: Double = 0.6,
        key: (T) -> String,
    ): List<Pair<T, Double>> =
        items.map { it to similarity(query, key(it)) }
            .filter { it.second >= threshold }
            .sortedByDescending { it.second }
}
