package com.aether.agent.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aether.agent.ai.CloudApiProfile
import com.aether.agent.ai.LocalModelSpec
import com.aether.agent.ai.RoutingPolicy
import com.aether.agent.hardware.HardwareAcceleratorConfig
import com.aether.agent.hardware.InferenceBackend
import com.aether.agent.plugin.ExternalToolPlugin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.agentDataStore by preferencesDataStore(name = "aether_agent_prefs")

data class AgentSettingsState(
    val localModels: List<LocalModelSpec> = emptyList(),
    val activeLocalModelId: String? = null,
    val cloudProfiles: List<CloudApiProfile> = emptyList(),
    val activeCloudProfileId: String? = null,
    val routingPolicy: RoutingPolicy = RoutingPolicy.HYBRID_AUTO,
    val hardwareConfig: HardwareAcceleratorConfig = HardwareAcceleratorConfig(),
    val plugins: List<ExternalToolPlugin> = emptyList(),
    val safetyConfirmSensitiveActions: Boolean = true,
    val voiceFeedbackEnabled: Boolean = true,
    val captureVisionScreenshots: Boolean = true
)

class AgentPreferencesRepository(
    private val context: Context,
    private val json: Json
) {
    private object Keys {
        val LOCAL_MODELS = stringPreferencesKey("local_models_json")
        val ACTIVE_LOCAL_ID = stringPreferencesKey("active_local_model_id")
        val CLOUD_PROFILES = stringPreferencesKey("cloud_profiles_json")
        val ACTIVE_CLOUD_ID = stringPreferencesKey("active_cloud_profile_id")
        val ROUTING_POLICY = stringPreferencesKey("routing_policy")
        val BACKEND = stringPreferencesKey("inference_backend")
        val RAM_BUDGET_MB = intPreferencesKey("ram_budget_mb")
        val CPU_THREADS = intPreferencesKey("cpu_threads")
        val PLUGINS = stringPreferencesKey("plugins_json")
        val SAFETY_CONFIRM = booleanPreferencesKey("safety_confirm_sensitive")
        val VOICE_FEEDBACK = booleanPreferencesKey("voice_feedback_enabled")
        val VISION_SCREENSHOTS = booleanPreferencesKey("vision_screenshots_enabled")
    }

    private val encryptedPrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "aether_secure_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    val settingsFlow: Flow<AgentSettingsState> = context.agentDataStore.data.map { prefs ->
        val localModels = prefs[Keys.LOCAL_MODELS]?.let {
            runCatching { json.decodeFromString<List<LocalModelSpec>>(it) }.getOrNull()
        } ?: emptyList()

        val cloudProfiles = prefs[Keys.CLOUD_PROFILES]?.let {
            runCatching { json.decodeFromString<List<CloudApiProfile>>(it) }.getOrNull()
        } ?: emptyList()

        val plugins = prefs[Keys.PLUGINS]?.let {
            runCatching { json.decodeFromString<List<ExternalToolPlugin>>(it) }.getOrNull()
        } ?: emptyList()

        val routing = prefs[Keys.ROUTING_POLICY]?.let {
            runCatching { RoutingPolicy.valueOf(it) }.getOrNull()
        } ?: RoutingPolicy.HYBRID_AUTO

        val backend = prefs[Keys.BACKEND]?.let {
            runCatching { InferenceBackend.valueOf(it) }.getOrNull()
        } ?: InferenceBackend.VULKAN_GPU

        AgentSettingsState(
            localModels = localModels,
            activeLocalModelId = prefs[Keys.ACTIVE_LOCAL_ID],
            cloudProfiles = cloudProfiles,
            activeCloudProfileId = prefs[Keys.ACTIVE_CLOUD_ID],
            routingPolicy = routing,
            hardwareConfig = HardwareAcceleratorConfig(
                preferredBackend = backend,
                ramBudgetMb = prefs[Keys.RAM_BUDGET_MB] ?: 1536,
                cpuThreads = prefs[Keys.CPU_THREADS] ?: 6
            ),
            plugins = plugins,
            safetyConfirmSensitiveActions = prefs[Keys.SAFETY_CONFIRM] ?: true,
            voiceFeedbackEnabled = prefs[Keys.VOICE_FEEDBACK] ?: true,
            captureVisionScreenshots = prefs[Keys.VISION_SCREENSHOTS] ?: true
        )
    }

    fun getApiKey(profileId: String): String =
        encryptedPrefs.getString("api_key_$profileId", "").orEmpty()

    fun saveApiKey(profileId: String, apiKey: String) {
        encryptedPrefs.edit().putString("api_key_$profileId", apiKey.trim()).apply()
    }

    fun deleteApiKey(profileId: String) {
        encryptedPrefs.edit().remove("api_key_$profileId").apply()
    }

    suspend fun addLocalModel(spec: LocalModelSpec) {
        context.agentDataStore.edit { prefs ->
            val current = prefs[Keys.LOCAL_MODELS]?.let {
                runCatching { json.decodeFromString<List<LocalModelSpec>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = (current.filterNot { it.id == spec.id } + spec)
            prefs[Keys.LOCAL_MODELS] = json.encodeToString(updated)
            prefs[Keys.ACTIVE_LOCAL_ID] = spec.id
        }
    }

    suspend fun selectLocalModel(modelId: String) {
        context.agentDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_LOCAL_ID] = modelId
        }
    }

    suspend fun removeLocalModel(modelId: String) {
        context.agentDataStore.edit { prefs ->
            val current = prefs[Keys.LOCAL_MODELS]?.let {
                runCatching { json.decodeFromString<List<LocalModelSpec>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { it.id == modelId }
            prefs[Keys.LOCAL_MODELS] = json.encodeToString(updated)
            if (prefs[Keys.ACTIVE_LOCAL_ID] == modelId) {
                prefs[Keys.ACTIVE_LOCAL_ID] = updated.firstOrNull()?.id ?: ""
            }
        }
    }

    suspend fun saveCloudProfile(profile: CloudApiProfile, apiKey: String) {
        saveApiKey(profile.id, apiKey)
        context.agentDataStore.edit { prefs ->
            val current = prefs[Keys.CLOUD_PROFILES]?.let {
                runCatching { json.decodeFromString<List<CloudApiProfile>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { it.id == profile.id } + profile
            prefs[Keys.CLOUD_PROFILES] = json.encodeToString(updated)
            prefs[Keys.ACTIVE_CLOUD_ID] = profile.id
        }
    }

    suspend fun selectCloudProfile(profileId: String) {
        context.agentDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_CLOUD_ID] = profileId
        }
    }

    suspend fun removeCloudProfile(profileId: String) {
        deleteApiKey(profileId)
        context.agentDataStore.edit { prefs ->
            val current = prefs[Keys.CLOUD_PROFILES]?.let {
                runCatching { json.decodeFromString<List<CloudApiProfile>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { it.id == profileId }
            prefs[Keys.CLOUD_PROFILES] = json.encodeToString(updated)
            if (prefs[Keys.ACTIVE_CLOUD_ID] == profileId) {
                prefs[Keys.ACTIVE_CLOUD_ID] = updated.firstOrNull()?.id ?: ""
            }
        }
    }

    suspend fun setRoutingPolicy(policy: RoutingPolicy) {
        context.agentDataStore.edit { it[Keys.ROUTING_POLICY] = policy.name }
    }

    suspend fun updateHardwareConfig(
        backend: InferenceBackend? = null,
        ramBudgetMb: Int? = null,
        cpuThreads: Int? = null
    ) {
        context.agentDataStore.edit { prefs ->
            backend?.let { prefs[Keys.BACKEND] = it.name }
            ramBudgetMb?.let { prefs[Keys.RAM_BUDGET_MB] = it.coerceIn(512, 4096) }
            cpuThreads?.let { prefs[Keys.CPU_THREADS] = it.coerceIn(1, 8) }
        }
    }

    suspend fun savePlugin(plugin: ExternalToolPlugin) {
        context.agentDataStore.edit { prefs ->
            val current = prefs[Keys.PLUGINS]?.let {
                runCatching { json.decodeFromString<List<ExternalToolPlugin>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { it.id == plugin.id } + plugin
            prefs[Keys.PLUGINS] = json.encodeToString(updated)
        }
    }

    suspend fun setSafetyConfirm(enabled: Boolean) {
        context.agentDataStore.edit { it[Keys.SAFETY_CONFIRM] = enabled }
    }

    suspend fun setVoiceFeedback(enabled: Boolean) {
        context.agentDataStore.edit { it[Keys.VOICE_FEEDBACK] = enabled }
    }

    suspend fun setVisionScreenshots(enabled: Boolean) {
        context.agentDataStore.edit { it[Keys.VISION_SCREENSHOTS] = enabled }
    }
}
