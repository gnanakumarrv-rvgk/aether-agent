package com.aether.agent

import android.app.Application
import com.aether.agent.agent.AutonomousAgentEngine
import com.aether.agent.agent.VoiceCommandManager
import com.aether.agent.ai.CloudApiProvider
import com.aether.agent.data.ActivityLogRepository
import com.aether.agent.data.AgentPreferencesRepository
import com.aether.agent.hardware.MemoryBudgetManager
import com.aether.agent.plugin.PluginRegistry
import kotlinx.serialization.json.Json

class AetherApplication : Application() {

    val json: Json by lazy {
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }
    }

    val httpClient by lazy { CloudApiProvider.createDefaultHttpClient() }
    val memoryBudgetManager by lazy { MemoryBudgetManager(this) }
    val preferencesRepository by lazy { AgentPreferencesRepository(this, json) }
    val activityLogRepository by lazy { ActivityLogRepository(this, json) }
    val pluginRegistry by lazy { PluginRegistry(this) }
    val voiceCommandManager by lazy { VoiceCommandManager(this) }

    val agentEngine by lazy {
        AutonomousAgentEngine(
            context = this,
            prefsRepo = preferencesRepository,
            activityRepo = activityLogRepository,
            memoryBudgetManager = memoryBudgetManager,
            pluginRegistry = pluginRegistry,
            voiceManager = voiceCommandManager,
            httpClient = httpClient,
            json = json
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryBudgetManager.onSystemTrimMemory(level)
    }
}
