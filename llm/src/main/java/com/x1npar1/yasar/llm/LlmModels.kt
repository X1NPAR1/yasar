package com.x1npar1.yasar.llm

import com.x1npar1.yasar.data.settings.LlmProviderId
import kotlinx.serialization.json.JsonObject

enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

/** Provider-neutral chat message. Tool results carry [toolCallId] + [toolName]; screenshots go in [imagePngBase64]. */
data class ChatMessage(
    val role: Role,
    val text: String? = null,
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val imagePngBase64: String? = null,
)

data class ToolSpec(
    val name: String,
    val description: String,
    /** JSON schema of the arguments object (OpenAPI subset understood by both Gemini and OpenAI-style APIs). */
    val parameters: JsonObject,
)

data class ToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject,
)

data class LlmRequest(
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec> = emptyList(),
    val temperature: Double = 0.2,
    val maxOutputTokens: Int = 1024,
    /** When set, providers stream and report visible answer text as it arrives (tool calls are still collected). */
    val onTextDelta: ((String) -> Unit)? = null,
) {
    val needsVision: Boolean get() = messages.any { it.imagePngBase64 != null }
    val needsTools: Boolean get() = tools.isNotEmpty()
}

data class LlmResponse(
    val text: String?,
    val toolCalls: List<ToolCall>,
    val inputTokens: Int,
    val outputTokens: Int,
    val provider: LlmProviderId,
    val model: String,
)

data class ModelInfo(
    val provider: LlmProviderId,
    val id: String,
    val displayName: String = id,
    val tools: Boolean,
    val vision: Boolean,
    val contextTokens: Int,
)

enum class LlmErrorKind {
    /** HTTP 429, exhausted credits, rate limit. Triggers failover + cooldown. */
    QUOTA,

    /** HTTP 5xx. Triggers failover + cooldown. */
    SERVER,
    TIMEOUT,
    NETWORK,

    /** Model rejects tools/vision/the request shape. Failover without long cooldown. */
    UNSUPPORTED,

    /** Bad or missing key. Whole provider is skipped. */
    AUTH,
    BAD_REQUEST,
}

class LlmException(
    val kind: LlmErrorKind,
    message: String,
    val retryAfterMs: Long? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

interface LlmProvider {
    val id: LlmProviderId

    fun isConfigured(): Boolean

    suspend fun listModels(): List<ModelInfo>

    suspend fun complete(
        model: String,
        request: LlmRequest,
    ): LlmResponse
}
