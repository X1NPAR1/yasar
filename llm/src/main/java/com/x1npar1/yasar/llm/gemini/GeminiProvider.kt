package com.x1npar1.yasar.llm.gemini

import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.llm.ChatMessage
import com.x1npar1.yasar.llm.LlmErrorKind
import com.x1npar1.yasar.llm.LlmException
import com.x1npar1.yasar.llm.LlmProvider
import com.x1npar1.yasar.llm.LlmRequest
import com.x1npar1.yasar.llm.LlmResponse
import com.x1npar1.yasar.llm.ModelInfo
import com.x1npar1.yasar.llm.Role
import com.x1npar1.yasar.llm.ToolCall
import com.x1npar1.yasar.llm.await
import com.x1npar1.yasar.llm.sse
import com.x1npar1.yasar.llm.classifyHttpError
import com.x1npar1.yasar.llm.defaultHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

/** Google Gemini REST (v1beta generateContent) with function calling and inline image input. */
class GeminiProvider(
    private val keys: KeyStore,
    private val http: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
) : LlmProvider {
    override val id = LlmProviderId.GEMINI
    private val json = Json { ignoreUnknownKeys = true }

    override fun isConfigured() = keys.get(ApiKeyType.GEMINI) != null

    private fun key() = keys.get(ApiKeyType.GEMINI) ?: throw LlmException(LlmErrorKind.AUTH, "Gemini API anahtarı yok")

    override suspend fun listModels(): List<ModelInfo> {
        val req = Request.Builder().url("$baseUrl/models?pageSize=200").header("x-goog-api-key", key()).get().build()
        val res = http.await(req)
        if (res.code !in 200..299) throw classifyHttpError(res)
        val models = json.parseToJsonElement(res.body).jsonObject["models"]?.jsonArray ?: return emptyList()
        return models.mapNotNull { el ->
            val o = el.jsonObject
            val methods = o["supportedGenerationMethods"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            if ("generateContent" !in methods) return@mapNotNull null
            val name = o["name"]!!.jsonPrimitive.content.removePrefix("models/")
            if (listOf("embedding", "aqa", "imagen", "tts", "image-generation").any { it in name }) return@mapNotNull null
            ModelInfo(
                provider = id,
                id = name,
                displayName = o["displayName"]?.jsonPrimitive?.contentOrNull ?: name,
                tools = true,
                vision = true,
                contextTokens = o["inputTokenLimit"]?.jsonPrimitive?.intOrNull ?: 32_000,
            )
        }
    }

    override suspend fun complete(
        model: String,
        request: LlmRequest,
    ): LlmResponse {
        val body = buildBody(request, model).toString().toRequestBody("application/json".toMediaType())
        request.onTextDelta?.let { onDelta -> return stream(model, body, onDelta) }
        val req =
            Request.Builder()
                .url("$baseUrl/models/$model:generateContent")
                .header("x-goog-api-key", key())
                .post(body)
                .build()
        val res = http.await(req)
        if (res.code !in 200..299) throw classifyHttpError(res)
        return parse(model, res.body)
    }

    /** streamGenerateContent: each SSE chunk is a partial response; text parts are deltas, calls arrive whole. */
    private suspend fun stream(
        model: String,
        body: okhttp3.RequestBody,
        onDelta: (String) -> Unit,
    ): LlmResponse {
        val req =
            Request.Builder()
                .url("$baseUrl/models/$model:streamGenerateContent?alt=sse")
                .header("x-goog-api-key", key())
                .post(body)
                .build()
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        var inTok = 0
        var outTok = 0
        val err =
            http.sse(req) { data ->
                val chunk = runCatching { parse(model, data) }.getOrNull() ?: return@sse
                chunk.text?.let {
                    text.append(it)
                    onDelta(it)
                }
                calls += chunk.toolCalls
                if (chunk.inputTokens > 0) inTok = chunk.inputTokens
                if (chunk.outputTokens > 0) outTok = chunk.outputTokens
            }
        if (err != null) throw classifyHttpError(err)
        if (text.isEmpty() && calls.isEmpty()) throw LlmException(LlmErrorKind.BAD_REQUEST, "Gemini boş akış yanıtı")
        return LlmResponse(text.toString().ifBlank { null }, calls, inTok, outTok, id, model)
    }

    internal fun buildBody(
        request: LlmRequest,
        model: String = "",
    ): JsonObject =
        buildJsonObject {
            request.messages.firstOrNull { it.role == Role.SYSTEM }?.let { sys ->
                put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(textPart(sys.text.orEmpty())) }) })
            }
            put("contents", JsonArray(request.messages.filter { it.role != Role.SYSTEM }.map(::content)))
            if (request.tools.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "functionDeclarations",
                                    JsonArray(
                                        request.tools.map { t ->
                                            buildJsonObject {
                                                put("name", t.name)
                                                put("description", t.description)
                                                put("parameters", t.parameters)
                                            }
                                        },
                                    ),
                                )
                            },
                        )
                    },
                )
            }
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", request.temperature)
                    put("maxOutputTokens", request.maxOutputTokens)
                    // Voice assistant latency: no hidden "thinking" on Flash models (2.5+ accept a zero budget).
                    if ("flash" in model && "2.0" !in model && "1.5" !in model) put("thinkingConfig", buildJsonObject { put("thinkingBudget", 0) })
                },
            )
        }

    private fun textPart(t: String) = buildJsonObject { put("text", t) }

    private fun content(m: ChatMessage): JsonObject =
        buildJsonObject {
            put("role", if (m.role == Role.ASSISTANT) "model" else "user")
            put(
                "parts",
                buildJsonArray {
                    when (m.role) {
                        Role.TOOL ->
                            add(
                                buildJsonObject {
                                    put(
                                        "functionResponse",
                                        buildJsonObject {
                                            put("name", m.toolName ?: "tool")
                                            put("response", buildJsonObject { put("result", m.text.orEmpty()) })
                                        },
                                    )
                                },
                            )
                        else -> {
                            m.text?.takeIf { it.isNotEmpty() }?.let { add(textPart(it)) }
                            m.imagePngBase64?.let {
                                add(
                                    buildJsonObject {
                                        put(
                                            "inlineData",
                                            buildJsonObject {
                                                put("mimeType", "image/png")
                                                put("data", it)
                                            },
                                        )
                                    },
                                )
                            }
                            m.toolCalls.forEach { c ->
                                add(
                                    buildJsonObject {
                                        put(
                                            "functionCall",
                                            buildJsonObject {
                                                put("name", c.name)
                                                put("args", c.arguments)
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                },
            )
        }

    internal fun parse(
        model: String,
        raw: String,
    ): LlmResponse {
        val root = json.parseToJsonElement(raw).jsonObject
        val candidate =
            root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw LlmException(LlmErrorKind.BAD_REQUEST, "Gemini boş yanıt: ${raw.take(200)}")
        val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }.joinToString("").ifBlank { null }
        val calls =
            parts.mapNotNull { p ->
                p.jsonObject["functionCall"]?.jsonObject?.let { fc ->
                    ToolCall(
                        id = UUID.randomUUID().toString(),
                        name = fc["name"]!!.jsonPrimitive.content,
                        arguments = (fc["args"] as? JsonObject) ?: JsonObject(emptyMap()),
                    )
                }
            }
        val usage = root["usageMetadata"]?.jsonObject
        return LlmResponse(
            text = text,
            toolCalls = calls,
            inputTokens = usage.intField("promptTokenCount"),
            outputTokens = usage.intField("candidatesTokenCount"),
            provider = id,
            model = model,
        )
    }

    private fun JsonObject?.intField(name: String): Int = (this?.get(name) as? JsonElement)?.jsonPrimitive?.intOrNull ?: 0
}
