package com.x1npar1.yasar.automation.skills

import android.content.Context
import com.x1npar1.yasar.core.log.YasarLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Verified UI landmarks for popular apps (prompt §5.3 "beceri paketleri"). They are hints, not hard
 * dependencies: if an id disappears after an app update the agent falls back to generic automation.
 */
@Serializable
data class SkillPack(
    val app: String,
    val packages: List<String>,
    val version: Int,
    val aliases: List<String> = emptyList(),
    val landmarks: Map<String, String> = emptyMap(),
    val flows: Map<String, List<String>> = emptyMap(),
    val notes: String = "",
)

@Singleton
class SkillPacks
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val json = Json { ignoreUnknownKeys = true }

        val all: List<SkillPack> by lazy {
            runCatching {
                context.assets.list("skills").orEmpty().filter { it.endsWith(".json") }.map { f ->
                    json.decodeFromString(SkillPack.serializer(), context.assets.open("skills/$f").bufferedReader().readText())
                }
            }.onFailure { YasarLog.w("Skills", "load failed", it) }.getOrDefault(emptyList())
        }

        fun forPackage(pkg: String?): SkillPack? = pkg?.let { p -> all.firstOrNull { p in it.packages } }

        /** Short hint block appended to the prompt when the matching app is in the foreground. */
        fun hintFor(pkg: String?): String? =
            forPackage(pkg)?.let { s ->
                buildString {
                    append("<SKILL app=\"").append(s.app).append("\" v").append(s.version).append(">\n")
                    if (s.landmarks.isNotEmpty()) {
                        append("landmarks: ").append(s.landmarks.entries.joinToString { "${it.key}=${it.value.substringAfter(":id/")}" }).append('\n')
                    }
                    s.flows.forEach { (k, v) -> append(k).append(": ").append(v.joinToString(" → ")).append('\n') }
                    if (s.notes.isNotBlank()) append(s.notes).append('\n')
                    append("</SKILL>")
                }
            }
    }
