package com.x1npar1.yasar.agent

import com.x1npar1.yasar.llm.ToolCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * Some models (several NIM models, Gemini under load) answer with the tool call written out as text instead of a
 * native function call, e.g. `send_whatsapp(contact="Ali", text="geliyorum")`, a JSON object or a
 * `<tool_call>` block. Such text must never be spoken; it is recovered as a real call or dropped.
 */
object TextToolCallParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pyCall = Regex("""\b([a-z_][a-z0-9_]*)\s*\((.*?)\)\s*$""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val pyArg = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)\s*=\s*(?:"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'|([^,\s)]+))""")

    fun parse(
        text: String?,
        toolNames: Set<String>,
    ): List<ToolCall> {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return emptyList()
        val body =
            t.substringAfter("<tool_call>", t).substringBefore("</tool_call>")
                .replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("```\\s*$"), "").trim()
        fromJson(body, toolNames)?.let { return listOf(it) }
        // Python/Kotlin-like call syntax; allow several on separate lines.
        return body.lines().mapNotNull { line ->
            val m = pyCall.find(line.trim()) ?: return@mapNotNull null
            val name = m.groupValues[1]
            if (name !in toolNames) return@mapNotNull null
            val args =
                buildJsonObject {
                    pyArg.findAll(m.groupValues[2]).forEach { a ->
                        val raw = a.groupValues[2].ifEmpty { a.groupValues[3] }.ifEmpty { a.groupValues[4] }
                        val v = raw.replace("\\\"", "\"").replace("\\'", "'")
                        put(a.groupValues[1], v.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(v))
                    }
                }
            ToolCall("txt-" + UUID.randomUUID().toString().take(8), name, args)
        }
    }

    private fun fromJson(
        body: String,
        toolNames: Set<String>,
    ): ToolCall? {
        if (!body.startsWith("{")) return null
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val fn = (o["function"] as? JsonObject) ?: o
        val name = (fn["name"] ?: o["tool"])?.jsonPrimitive?.contentOrNull ?: return null
        if (name !in toolNames) return null
        val argsEl = fn["arguments"] ?: fn["args"] ?: fn["parameters"]
        val args =
            when (argsEl) {
                is JsonObject -> argsEl
                is JsonPrimitive -> runCatching { json.parseToJsonElement(argsEl.content).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
                else -> JsonObject(emptyMap())
            }
        return ToolCall("txt-" + UUID.randomUUID().toString().take(8), name, args)
    }

    /** True when the text looks like code/markup rather than a sentence meant for the user. */
    fun looksLikeCode(text: String): Boolean =
        text.contains(Regex("""\b[a-z]+_[a-z_]+\s*\(""")) || text.trimStart().startsWith("{") ||
            text.contains("<tool_call>") || text.contains("```")
}
