package com.x1npar1.yasar.llm

import com.x1npar1.yasar.data.db.UsageDao
import com.x1npar1.yasar.data.db.UsageEventEntity
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.llm.gemini.GeminiProvider
import com.x1npar1.yasar.llm.nvidia.NvidiaNimProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LlmModule {
    @Provides
    @Singleton
    fun providers(keys: KeyStore): Map<LlmProviderId, @JvmSuppressWildcards LlmProvider> =
        mapOf(
            LlmProviderId.GEMINI to GeminiProvider(keys),
            LlmProviderId.NVIDIA to NvidiaNimProvider(keys),
        )

    @Provides
    @Singleton
    fun recorder(dao: UsageDao): UsageRecorder =
        UsageRecorder { provider, model, response, error, from ->
            dao.insert(
                UsageEventEntity(
                    provider = provider.name,
                    model = model,
                    inputTokens = response?.inputTokens ?: 0,
                    outputTokens = response?.outputTokens ?: 0,
                    success = error == null,
                    error = error?.kind?.name,
                    failoverFrom = from,
                ),
            )
        }

    @Provides
    @Singleton
    fun router(
        providers: Map<LlmProviderId, @JvmSuppressWildcards LlmProvider>,
        settings: SettingsSource,
        recorder: UsageRecorder,
    ): LlmRouter = LlmRouter(providers, settings, recorder)
}
