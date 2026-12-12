package com.x1npar1.yasar.agent

import android.app.KeyguardManager
import android.content.Context
import com.x1npar1.yasar.agent.android.AndroidContactResolver
import com.x1npar1.yasar.agent.android.AndroidSystemActions
import com.x1npar1.yasar.agent.android.RoomMemoryStore
import com.x1npar1.yasar.agent.tools.ContactResolver
import com.x1npar1.yasar.agent.tools.MemoryStore
import com.x1npar1.yasar.agent.tools.SystemActions
import com.x1npar1.yasar.agent.tools.ToolRegistry
import com.x1npar1.yasar.automation.DeviceController
import com.x1npar1.yasar.automation.skills.SkillPacks
import com.x1npar1.yasar.llm.LlmRouter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** Builds a fresh [AgentLoop] per task with production dependencies. */
@Singleton
class AgentFactory
    @Inject
    constructor(
        @ApplicationContext private val ctx: Context,
        private val router: LlmRouter,
        private val device: DeviceController,
        private val system: SystemActions,
        private val contacts: ContactResolver,
        private val memory: MemoryStore,
        private val skills: SkillPacks,
    ) {
        private val prompt by lazy { ctx.assets.open(SYSTEM_PROMPT).bufferedReader().readText() }
        private val registry = ToolRegistry()

        fun create(): AgentLoop =
            AgentLoop(
                model = ModelGateway { req, kind -> router.complete(req, kind) },
                registry = registry,
                device = device,
                system = system,
                contacts = contacts,
                memory = memory,
                systemPromptTemplate = prompt,
                skillHint = skills::hintFor,
                isDeviceLocked = { ctx.getSystemService(KeyguardManager::class.java).isDeviceLocked },
            )

        companion object {
            const val SYSTEM_PROMPT = "prompts/system_v1.md"
        }
    }

@Module
@InstallIn(SingletonComponent::class)
abstract class AgentModule {
    @Binds abstract fun system(impl: AndroidSystemActions): SystemActions

    @Binds abstract fun contacts(impl: AndroidContactResolver): ContactResolver

    @Binds abstract fun memory(impl: RoomMemoryStore): MemoryStore

    companion object {
        @Provides fun registry() = ToolRegistry()
    }
}
