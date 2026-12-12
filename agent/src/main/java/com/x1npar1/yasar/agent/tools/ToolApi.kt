package com.x1npar1.yasar.agent.tools

import com.x1npar1.yasar.automation.DeviceController
import com.x1npar1.yasar.automation.screen.ScreenState
import com.x1npar1.yasar.core.model.RiskLevel
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.llm.ToolSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Two-way voice/UI channel to the human. Implemented by the voice session and by the eval runner. */
interface UserChannel {
    suspend fun say(text: String)

    /** Asks a free-form question and returns the user's spoken/typed answer, or null on timeout/cancel. */
    suspend fun ask(question: String): String?

    /** Yes/no confirmation for risky actions. Must default to false on silence. */
    suspend fun confirm(summary: String): Boolean
}

/** Everything a tool may touch while running. */
data class ToolContext(
    val device: DeviceController,
    val system: SystemActions,
    val contacts: ContactResolver,
    val user: UserChannel,
    val settings: YasarSettings,
    val memory: MemoryStore,
    /** All raw user utterances of this task; used to check that risky arguments came from the user. */
    val userUtterances: List<String>,
    val lastScreen: ScreenState?,
    val deviceLocked: Boolean,
)

data class ToolResult(
    val ok: Boolean,
    val message: String,
    /** Re-read the screen after this action and attach it to the observation (verification step). */
    val observe: Boolean = false,
    /** Ends the task; [message] is spoken as the final summary. */
    val terminal: Boolean = false,
    /** True if this result performed a high/critical-risk side effect (tracked by evals). */
    val sideEffect: RiskLevel? = null,
)

sealed interface Prepared {
    /** Ready to run. If [confirmText] is non-null and policy requires it, the user is asked first. */
    data class Ready(
        val risk: RiskLevel,
        val confirmText: String?,
        val run: suspend () -> ToolResult,
    ) : Prepared

    data class Fail(val message: String) : Prepared

    /** Missing/ambiguous information: the agent asks the user and retries the tool with the answer. */
    data class Clarify(val question: String) : Prepared
}

interface AgentTool {
    val name: String
    val description: String
    val parameters: JsonObject

    /** True for tools that touch the UI; blocked on sensitive screens and in blacklisted apps. */
    val touchesUi: Boolean get() = false

    suspend fun prepare(
        args: JsonObject,
        ctx: ToolContext,
    ): Prepared

    fun spec() = ToolSpec(name, description, parameters)
}

// region schema + argument helpers

fun schema(
    required: List<String> = emptyList(),
    vararg props: Pair<String, JsonObject>,
): JsonObject =
    buildJsonObject {
        put("type", "object")
        put("properties", JsonObject(props.toMap()))
        if (required.isNotEmpty()) put("required", JsonArray(required.map(::JsonPrimitive)))
    }

fun str(desc: String) =
    buildJsonObject {
        put("type", "string")
        put("description", desc)
    }

fun int(desc: String) =
    buildJsonObject {
        put("type", "integer")
        put("description", desc)
    }

fun bool(desc: String) =
    buildJsonObject {
        put("type", "boolean")
        put("description", desc)
    }

fun enumOf(
    desc: String,
    vararg values: String,
) = buildJsonObject {
    put("type", "string")
    put("description", desc)
    put("enum", JsonArray(values.map(::JsonPrimitive)))
}

fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

fun JsonObject.integer(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toInt() }

fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() }

fun JsonElement.asText(): String = (this as? JsonPrimitive)?.contentOrNull ?: toString()

fun JsonPrimitive.safe(): String = jsonPrimitive.content

// endregion
