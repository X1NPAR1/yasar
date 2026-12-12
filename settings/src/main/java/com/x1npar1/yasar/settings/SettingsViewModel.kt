package com.x1npar1.yasar.settings

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.data.db.AliasDao
import com.x1npar1.yasar.data.db.AliasEntity
import com.x1npar1.yasar.data.db.MacroDao
import com.x1npar1.yasar.data.db.MacroEntity
import com.x1npar1.yasar.data.db.MemoryDao
import com.x1npar1.yasar.data.db.MessageDao
import com.x1npar1.yasar.data.db.TaskLogDao
import com.x1npar1.yasar.data.db.UsageDao
import com.x1npar1.yasar.data.db.UsageEventEntity
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.settings.ChainModel
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.llm.ChatMessage
import com.x1npar1.yasar.llm.LlmProvider
import com.x1npar1.yasar.llm.LlmRequest
import com.x1npar1.yasar.llm.LlmRouter
import com.x1npar1.yasar.llm.Role
import com.x1npar1.yasar.llm.nvidia.ModelCapabilities
import com.x1npar1.yasar.voice.YasarVoiceService
import com.x1npar1.yasar.voice.wake.VoskWakeWordEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class KeyStatus(val gemini: Boolean, val nvidia: Boolean)

data class TestState(val running: Boolean = false, val message: String? = null, val ok: Boolean? = null)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val ctx: Context,
        private val source: SettingsSource,
        private val keys: KeyStore,
        private val providers: Map<LlmProviderId, @JvmSuppressWildcards LlmProvider>,
        private val router: LlmRouter,
        private val aliasDao: AliasDao,
        private val macroDao: MacroDao,
        private val messageDao: MessageDao,
        private val memoryDao: MemoryDao,
        private val taskDao: TaskLogDao,
        private val usageDao: UsageDao,
    ) : ViewModel() {
        val settings: StateFlow<YasarSettings> = source.settings.stateIn(viewModelScope, SharingStarted.Eagerly, YasarSettings())
        val aliases = aliasDao.all().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        val macros = macroDao.all().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        val memory = memoryDao.observe().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        val usage = usageDao.since(System.currentTimeMillis() - WEEK_MS).stateIn(viewModelScope, SharingStarted.Lazily, emptyList<UsageEventEntity>())

        private val mutableKeys = MutableStateFlow(keyStatus())
        val keyStatus: StateFlow<KeyStatus> = mutableKeys.asStateFlow()
        private val mutableTest = MutableStateFlow<Map<LlmProviderId, TestState>>(emptyMap())
        val tests: StateFlow<Map<LlmProviderId, TestState>> = mutableTest.asStateFlow()
        private val mutableTraining = MutableStateFlow<String?>(null)
        val training: StateFlow<String?> = mutableTraining.asStateFlow()

        private fun keyStatus() = KeyStatus(keys.get(ApiKeyType.GEMINI) != null, keys.get(ApiKeyType.NVIDIA) != null)

        fun update(t: (YasarSettings) -> YasarSettings) = viewModelScope.launch { source.update(t) }

        fun setKey(
            type: ApiKeyType,
            value: String,
        ) {
            keys.set(type, value)
            mutableKeys.value = keyStatus()
            router.invalidateDiscovery()
        }

        /** "Bağlantıyı test et": lists models and sends a one-word prompt to the first tool-capable one. */
        fun test(provider: LlmProviderId) =
            viewModelScope.launch {
                mutableTest.update { it + (provider to TestState(running = true)) }
                val p = providers.getValue(provider)
                val result =
                    runCatching {
                        val models = ModelCapabilities.recommendedOrder(p.listModels())
                        require(models.isNotEmpty()) { "Model listesi boş" }
                        val pick = settings.value.chain.firstOrNull { it.provider == provider && it.enabled }?.id ?: models.first().id
                        val r = p.complete(pick, LlmRequest(listOf(ChatMessage(Role.USER, "Sadece 'tamam' yaz.")), maxOutputTokens = 16))
                        "${models.size} model bulundu. $pick cevap verdi: \"${r.text?.take(40)}\""
                    }
                val state =
                    result.fold(
                        { TestState(false, it, true) },
                        { TestState(false, it.message ?: it.javaClass.simpleName, false) },
                    )
                YasarLog.i("Settings", "test $provider ok=${state.ok}")
                mutableTest.update { it + (provider to state) }
            }

        /** Pulls the live model list and merges it into the chain, keeping user order/flags for known ids. */
        fun refreshModels(provider: LlmProviderId) =
            viewModelScope.launch {
                mutableTest.update { it + (provider to TestState(running = true)) }
                runCatching { ModelCapabilities.recommendedOrder(providers.getValue(provider).listModels()) }
                    .onSuccess { models ->
                        source.update { s ->
                            val existing = s.chain.filter { it.provider == provider }.associateBy { it.id }
                            val merged =
                                existing.values.filter { e -> models.any { it.id == e.id } } +
                                    models.filter { it.id !in existing }.map { ChainModel(provider, it.id, enabled = it.tools, tools = it.tools, vision = it.vision, contextTokens = it.contextTokens) }
                            s.copy(chain = s.chain.filter { it.provider != provider } + merged)
                        }
                        mutableTest.update { it + (provider to TestState(false, "${models.size} model alındı", true)) }
                    }.onFailure { e -> mutableTest.update { it + (provider to TestState(false, e.message, false)) } }
            }

        fun recommendOrder(provider: LlmProviderId) =
            update { s ->
                val mine = s.chain.filter { it.provider == provider }
                val order = ModelCapabilities.recommendedOrder(mine.map { com.x1npar1.yasar.llm.ModelInfo(it.provider, it.id, it.id, it.tools, it.vision, it.contextTokens) }).map { it.id }
                s.copy(chain = s.chain.filter { it.provider != provider } + order.mapNotNull { id -> mine.firstOrNull { it.id == id } })
            }

        fun moveModel(
            model: ChainModel,
            delta: Int,
        ) = update { s ->
            val list = s.chain.toMutableList()
            val i = list.indexOf(model)
            val j = (i + delta).coerceIn(0, list.lastIndex)
            if (i >= 0 && i != j) list.add(j, list.removeAt(i))
            s.copy(chain = list)
        }

        fun reorderChain(newOrder: List<ChainModel>) = update { it.copy(chain = newOrder) }

        fun editModel(
            model: ChainModel,
            change: (ChainModel) -> ChainModel,
        ) = update { s -> s.copy(chain = s.chain.map { if (it == model) change(it) else it }) }

        fun resetCooldowns() = router.resetCooldowns()

        fun cooldowns() = router.cooldowns()

        fun saveAlias(
            alias: String,
            contact: String,
            phone: String?,
        ) = viewModelScope.launch {
            aliasDao.upsert(AliasEntity(com.x1npar1.yasar.automation.text.TurkishText.normalize(alias), contact.trim(), phone?.trim()?.ifEmpty { null }))
        }

        fun deleteAlias(alias: String) = viewModelScope.launch { aliasDao.delete(alias) }

        fun saveMacro(m: MacroEntity) = viewModelScope.launch { macroDao.upsert(m) }

        fun deleteMacro(id: Long) = viewModelScope.launch { macroDao.delete(id) }

        fun deleteMemory(id: Long) = viewModelScope.launch { memoryDao.delete(id) }

        fun clearHistory() =
            viewModelScope.launch {
                messageDao.clear()
                taskDao.clear()
            }

        fun wipeEverything() =
            viewModelScope.launch {
                messageDao.clear()
                taskDao.clear()
                memoryDao.clear()
                usageDao.clear()
                (keys as? com.x1npar1.yasar.data.secure.SecureKeyStore)?.clearAll()
                source.update { YasarSettings(onboardingDone = true) }
                mutableKeys.value = keyStatus()
            }

        /** JSON export of settings, aliases, macros and memory (never API keys). */
        fun exportIntent(): Intent {
            val json = Json { prettyPrint = true }
            val body =
                buildString {
                    append("{\n\"settings\": ").append(json.encodeToString(YasarSettings.serializer(), settings.value))
                    append(",\n\"aliases\": [").append(aliases.value.joinToString { "{\"alias\":\"${it.alias}\",\"contact\":\"${it.contactName}\"}" }).append(']')
                    append(",\n\"macros\": [").append(macros.value.joinToString { "{\"trigger\":\"${it.trigger}\",\"instructions\":\"${it.instructions.replace("\"", "'")}\"}" }).append(']')
                    append(",\n\"memory\": [").append(memory.value.joinToString { "\"${it.fact.replace("\"", "'")}\"" }).append("]\n}")
                }
            return Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_TEXT, body).putExtra(Intent.EXTRA_SUBJECT, "Yaşar verileri")
        }

        /**
         * Personal wake-word tuning: the user says "Hey Yaşar" three times; phrases the on-device recognizer hears
         * for this voice are added to the wake grammar. The background listener is paused meanwhile.
         */
        fun trainWakeWord() =
            viewModelScope.launch {
                YasarVoiceService.start(ctx, YasarVoiceService.ACTION_TOGGLE_WAKE)
                val engine = VoskWakeWordEngine(ctx)
                val heard = mutableListOf<String>()
                try {
                    mutableTraining.value = "Model yükleniyor…"
                    engine.load()
                    for (i in 1..3) {
                        mutableTraining.value = "$i/3: Şimdi \"Hey Yaşar\" de"
                        engine.transcribeOnce(5000)?.lowercase()?.let { heard += it }
                    }
                    val useful = heard.filter { it.split(' ').size in 2..3 }.distinct()
                    if (useful.isNotEmpty()) update { s -> s.copy(wakeVariants = (s.wakeVariants + useful).distinct().take(MAX_VARIANTS)) }
                    mutableTraining.value =
                        if (useful.isEmpty()) "Net duyamadım (${heard.joinToString().ifEmpty { "sessizlik" }}). Tekrar dene." else "Eklendi: ${useful.joinToString()}"
                } catch (e: Exception) {
                    mutableTraining.value = "Hata: ${e.message}"
                } finally {
                    engine.release()
                    YasarVoiceService.start(ctx, YasarVoiceService.ACTION_TOGGLE_WAKE)
                }
            }

        private companion object {
            const val WEEK_MS = 7 * 24 * 3600_000L
            const val MAX_VARIANTS = 12
        }
    }
