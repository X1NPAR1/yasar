package com.x1npar1.yasar.llm.nvidia

import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.llm.ModelInfo

/**
 * Heuristics that label models returned by /v1/models. The catalog changes constantly, so nothing here
 * names a specific model: we read signals from the id (size, "vision", "instruct", family) and the user
 * can override every flag in the chain editor.
 */
object ModelCapabilities {
    private val nonChat = listOf("embed", "rerank", "retriever", "guard", "safety", "reward", "parse", "clip", "nv-dinov", "ocdrnet", "tts", "asr", "whisper", "riva", "flux", "stable", "sdxl", "bge", "arctic-embed")
    private val visionHints = listOf("vision", "-vl", "vl-", "llava", "vila", "pixtral", "neva", "kosmos", "paligemma", "multimodal", "omni", "maverick", "scout", "gemma-3")
    private val toolFamilies = listOf("llama-3.1", "llama-3.2", "llama-3.3", "llama-4", "llama3", "nemotron", "mistral", "mixtral", "qwen", "deepseek", "kimi", "glm", "gpt-oss", "granite", "command", "hermes", "phi-4", "gemma-3")
    private val reasoningHints = listOf("reason", "r1", "thinking", "ultra", "super", "large", "maverick", "kimi", "gpt-oss-120b")

    fun isChatModel(id: String): Boolean {
        val l = id.lowercase()
        return nonChat.none { it in l }
    }

    fun infer(
        provider: LlmProviderId,
        id: String,
    ): ModelInfo {
        val l = id.lowercase()
        return ModelInfo(
            provider = provider,
            id = id,
            tools = toolFamilies.any { it in l },
            vision = visionHints.any { it in l },
            contextTokens = if (listOf("128k", "llama-3.1", "llama-3.3", "llama-4", "qwen", "deepseek", "mistral-large").any { it in l }) 128_000 else 32_000,
        )
    }

    /** Parameter count in billions parsed from ids like "llama-3.1-405b-instruct" or "mixtral-8x22b". */
    fun sizeB(id: String): Double {
        val l = id.lowercase()
        Regex("(\\d+)x(\\d+(?:\\.\\d+)?)b").find(l)?.let { return it.groupValues[1].toDouble() * it.groupValues[2].toDouble() }
        return Regex("(\\d+(?:\\.\\d+)?)b(?![a-z])").findAll(l).map { it.groupValues[1].toDouble() }.maxOrNull() ?: 0.0
    }

    /**
     * Recommended order, strongest first: reasoning/flagship hints, then parameter count, vision as tie-break.
     * Models without tool support sink to the bottom because the agent needs function calling.
     */
    fun recommendedOrder(models: List<ModelInfo>): List<ModelInfo> =
        models.sortedWith(
            compareByDescending<ModelInfo> { it.tools }
                .thenByDescending { m -> reasoningHints.count { it in m.id.lowercase() } > 0 }
                .thenByDescending { sizeB(it.id) }
                .thenByDescending { it.vision },
        )
}
