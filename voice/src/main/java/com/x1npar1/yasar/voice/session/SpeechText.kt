package com.x1npar1.yasar.voice.session

/** The screen shows light markdown; the voice must not read asterisks, hashes or code fences aloud. */
object SpeechText {
    fun clean(s: String): String =
        s.replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])"), "$1")
            .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
            .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
            .replace(Regex("(?m)^\\s*(\\d+)[.)]\\s+"), "$1. ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("[ \\t]+"), " ")
            .trim()
}
