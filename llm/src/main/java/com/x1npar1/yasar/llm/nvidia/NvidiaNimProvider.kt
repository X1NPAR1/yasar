package com.x1npar1.yasar.llm.nvidia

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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/** NVIDIA NIM (build.nvidia.com) through its OpenAI-compatible /v1 endpoints. Model names are never hard-coded. */
class NvidiaNimProvider(
    private val keys: KeyStore,
    private val http: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = "https://integrate.api.nvidia.com/v1",
) : LlmProvider {
    override val id = LlmProviderId.NVIDIA
    private val json = Json { ignoreUnknownKeys = true }

    override fun isConfigured() = keys.get(ApiKeyType.NVIDIA) != null

    private fun key() = keys.get(ApiKeyType.NVIDIA) ?: throw LlmException(LlmErrorKind.AUTH, "NVIDIA API anahtarı yok")

    override suspend fun listModels(): List<ModelInfo> {
        val req = Request.Builder().url("$baseUrl/models").header("Authorization", "Bearer ${key()}").get().build()
        val res = http.await(req)
        if (res.code !in 200..299) throw classifyHttpError(res)
        val data = json.parseToJsonElement(res.body).jsonObject["data"]?.jsonArray ?: return emptyList()
        return data
            .map { it.jsonObject["id"]!!.jsonPrimitive.content }
            .filter { ModelCapabilities.isChatModel(it) }
            .map { ModelCapabilities.infer(id, it) }
    }

    override suspend fun complete(
        model: String,
        request: LlmRequest,
    ): LlmResponse {
        val streaming = request.onTextDelta != null
        val body = buildBody(model, request, streaming).toString().toRequestBody("application/json".toMediaType())
        val req =
            Request.Builder()
                .url("$baseUrl/chat/completions")
                .header("Authorization", "Bearer ${key()}")
                .header("Accept", "application/json")
                .post(body)
                .build()
        if (streaming) return stream(model, req, request.onTextDelta!!)
        val res = http.await(req)
        if (res.code !in 200..299) throw classifyHttpError(res)
        return parse(model, res.body)
    }

    /** OpenAI-style deltas: content pieces plus tool calls assembled by index; <think> blocks are never shown. */
    private suspend fun stream(
        model: String,
        req: Request,
        onDelta: (String) -> Unit,
    ): LlmResponse {
        val content = StringBuilder()
        var shown = 0
        val names = sortedMapOf<Int, String>()
        val ids = mutableMapOf<Int, String>()
        val args = mutableMapOf<Int, StringBuilder>()
        var inTok = 0
        var outTok = 0
        val err =
            http.sse(req) { data ->
                val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return@sse
                (root["usage"] as? JsonObject)?.let {
                    inTok = it["prompt_tokens"]?.jsonPrimitive?.intOrNull ?: inTok
                    outTok = it["completion_tokens"]?.jsonPrimitive?.intOrNull ?: outTok
                }
                val delta = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta") as? JsonObject ?: return@sse
                (delta["content"] as? JsonPrimitive)?.contentOrNull?.let { piece ->
                    content.append(piece)
                    val visible = visibleText(content.toString())
                    if (visible.length > shown) {
                        onDelta(visible.substring(shown))
                        shown = visible.length
                    }
                }
                (delta["tool_calls"] as? JsonArray)?.forEach { tc ->
                    val o = tc.jsonObject
                    val i = o["index"]?.jsonPrimitive?.intOrNull ?: 0
                    o["id"]?.jsonPrimitive?.contentOrNull?.let { ids[i] = it }
                    (o["function"] as? JsonObject)?.let { fn ->
                        fn["name"]?.jsonPrimitive?.contentOrNull?.let { names[i] = it }
                        fn["arguments"]?.jsonPrimitive?.contentOrNull?.let { args.getOrPut(i) { StringBuilder() }.append(it) }
                    }
                }
            }
        if (err != null) throw classifyHttpError(err)
        val calls =
            names.map { (i, name) ->
                ToolCall(
                    id = ids[i] ?: UUID.randomUUID().toString(),
                    name = name,
                    arguments = runCatching { json.parseToJsonElement(args[i]?.toString().orEmpty()).jsonObject }.getOrDefault(JsonObject(emptyMap())),
                )
            }
        val text = stripThinking(content.toString()).ifBlank { null }
        if (text == null && calls.isEmpty()) throw LlmException(LlmErrorKind.BAD_REQUEST, "NIM boş akış yanıtı")
        return LlmResponse(text, calls, inTok, outTok, id, model)
    }

    /** Text safe to show while streaming: completed <think> blocks removed, an unfinished one hidden. */
    private fun visibleText(s: String): String {
        val closed = s.replace(Regex("(?s)<think>.*?</think>"), "")
        val open = closed.indexOf("<think>")
        return (if (open >= 0) closed.substring(0, open) else closed).trimStart()
    }

    internal fun buildBody(
        model: String,
        request: LlmRequest,
        stream: Boolean = false,
    ): JsonObject =
        buildJsonObject {
            put("model", model)
            put("temperature", request.temperature)
            put("max_tokens", request.maxOutputTokens)
            put("stream", stream)
            if (stream) put("stream_options", buildJsonObject { put("include_usage", true) })
            put("messages", JsonArray(request.messages.map(::message)))
            if (request.tools.isNotEmpty()) {
                put(
                    "tools",
                    JsonArray(
                        request.tools.map { t ->
                            buildJsonObject {
                                put("type", "function")
                                put(
                                    "function",
                                    buildJsonObject {
                                        put("name", t.name)
                                        put("description", t.description)
                                        put("parameters", t.parameters)
                                    },
                                )
                            }
                        },
                    ),
                )
                put("tool_choice", "auto")
            }
        }

    private fun message(m: ChatMessage): JsonObject =
        buildJsonObject {
            put(
                "role",
                when (m.role) {
                    Role.SYSTEM -> "system"
                    Role.USER -> "user"
                    Role.ASSISTANT -> "assistant"
                    Role.TOOL -> "tool"
                },
            )
            if (m.role == Role.TOOL) {
                put("tool_call_id", m.toolCallId ?: "call")
                put("content", m.text.orEmpty())
                return@buildJsonObject
            }
            if (m.imagePngBase64 != null) {
                put(
                    "content",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "text")
                                put("text", m.text.orEmpty())
                            },
                        )
                        add(
                            buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject { put("url", "data:image/png;base64,${m.imagePngBase64}") })
                            },
                        )
                    },
                )
            } else {
                put("content", m.text.orEmpty())
            }
            if (m.toolCalls.isNotEmpty()) {
                put(
                    "tool_calls",
                    JsonArray(
                        m.toolCalls.map { c ->
                            buildJsonObject {
                                put("id", c.id)
                                put("type", "function")
                                put(
                                    "function",
                                    buildJsonObject {
                                        put("name", c.name)
                                        put("arguments", c.arguments.toString())
                                    },
                                )
                            }
                        },
                    ),
                )
            }
        }

    internal fun parse(
        model: String,
        raw: String,
    ): LlmResponse {
        val root = json.parseToJsonElement(raw).jsonObject
        val msg =
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                ?: throw LlmException(LlmErrorKind.BAD_REQUEST, "NIM boş yanıt: ${raw.take(200)}")
        val calls =
            msg["tool_calls"]?.jsonArray.orEmpty().map { tc ->
                val o = tc.jsonObject
                val fn = o["function"]!!.jsonObject
                val argsRaw = fn["arguments"]?.jsonPrimitive?.contentOrNull.orEmpty()
                ToolCall(
                    id = o["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString(),
                    name = fn["name"]!!.jsonPrimitive.content,
                    arguments = runCatching { json.parseToJsonElement(argsRaw).jsonObject }.getOrDefault(JsonObject(emptyMap())),
                )
            }
        val usage = root["usage"]?.jsonObject
        return LlmResponse(
            text = msg["content"]?.jsonPrimitive?.contentOrNull?.let(::stripThinking)?.ifBlank { null },
            toolCalls = calls,
            inputTokens = usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            outputTokens = usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            provider = id,
            model = model,
        )
    }

    /** Reasoning models prepend <think>…</think>; never speak that aloud. */
    private fun stripThinking(s: String) = s.replace(Regex("(?s)<think>.*?</think>"), "").trim()
}
