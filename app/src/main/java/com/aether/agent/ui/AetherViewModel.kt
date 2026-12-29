package com.aether.agent.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aether.agent.AetherApplication
import com.aether.agent.ai.CloudApiProfile
import com.aether.agent.ai.CloudApiProvider
import com.aether.agent.ai.CloudProviderType
import com.aether.agent.ai.LocalModelFormat
import com.aether.agent.ai.LocalModelSpec
import com.aether.agent.ai.RoutingPolicy
import com.aether.agent.data.AgentSettingsState
import com.aether.agent.hardware.InferenceBackend
import com.aether.agent.plugin.ExternalToolPlugin
import com.aether.agent.service.AgentAccessibilityService
import com.aether.agent.service.AgentNotificationService
import com.aether.agent.service.ScreenCaptureService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class AetherViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AetherApplication
    private val prefsRepo = app.preferencesRepository
    private val activityRepo = app.activityLogRepository
    private val memoryMgr = app.memoryBudgetManager
    private val voiceMgr = app.voiceCommandManager
    private val engine = app.agentEngine

    val settings: StateFlow<AgentSettingsState> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AgentSettingsState())

    val runtimeState = engine.runtimeState
    val tasks = activityRepo.tasks
    val memoryTelemetry = memoryMgr.telemetry
    val isAccessibilityConnected = AgentAccessibilityService.isConnected
    val isNotificationConnected = AgentNotificationService.isConnected
    val isVisionReady = ScreenCaptureService.isReady
    val isListening = voiceMgr.isListening
    val voiceTranscript = voiceMgr.lastTranscript

    private val _connectionTestMessage = MutableStateFlow<String?>(null)
    val connectionTestMessage: StateFlow<String?> = _connectionTestMessage.asStateFlow()

    init {
        memoryMgr.refreshTelemetry()
    }

    fun startGoal(goal: String) {
        engine.startGoal(goal)
    }

    fun toggleVoiceCommand() {
        if (voiceMgr.isListening.value) {
            voiceMgr.stopListening()
        } else {
            voiceMgr.startListening(
                onResult = { spoken -> engine.startGoal(spoken) },
                onError = { /* handled via transcript/status */ }
            )
        }
    }

    fun togglePause() = engine.togglePause()
    fun emergencyStop() = engine.emergencyStop()

    fun refreshMemory() {
        memoryMgr.refreshTelemetry()
    }

    fun importLocalModel(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            var fileName = "local_model.gguf"
            var fileSize = 0L
            app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                    if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                }
            }
            val lower = fileName.lowercase()
            val format = when {
                lower.endsWith(".gguf") -> LocalModelFormat.GGUF
                lower.endsWith(".onnx") -> LocalModelFormat.ONNX
                lower.endsWith(".tflite") -> LocalModelFormat.TFLITE
                else -> LocalModelFormat.UNKNOWN
            }
            val estRam = ((fileSize / (1024L * 1024L)) + 384L).toInt().coerceAtLeast(512)
            prefsRepo.addLocalModel(
                LocalModelSpec(
                    id = UUID.randomUUID().toString(),
                    displayName = fileName,
                    uriString = uri.toString(),
                    format = format,
                    sizeBytes = fileSize,
                    estimatedRamMb = estRam
                )
            )
        }
    }

    fun selectLocalModel(id: String) = viewModelScope.launch { prefsRepo.selectLocalModel(id) }
    fun removeLocalModel(id: String) = viewModelScope.launch { prefsRepo.removeLocalModel(id) }

    fun saveCloudProfile(
        name: String,
        providerType: CloudProviderType,
        baseUrl: String,
        modelId: String,
        apiKey: String,
        supportsVision: Boolean
    ) {
        viewModelScope.launch {
            val profile = CloudApiProfile(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { providerType.label },
                providerType = providerType,
                baseUrl = baseUrl.ifBlank { providerType.defaultBaseUrl },
                modelId = modelId.ifBlank { providerType.defaultModelPlaceholder },
                supportsVision = supportsVision
            )
            prefsRepo.saveCloudProfile(profile, apiKey)
        }
    }

    fun selectCloudProfile(id: String) = viewModelScope.launch { prefsRepo.selectCloudProfile(id) }
    fun removeCloudProfile(id: String) = viewModelScope.launch { prefsRepo.removeCloudProfile(id) }

    fun getCloudApiKey(profileId: String): String = prefsRepo.getApiKey(profileId)

    fun testCloudConnection(profile: CloudApiProfile) {
        viewModelScope.launch {
            _connectionTestMessage.value = "Testing ${profile.modelId}..."
            val provider = CloudApiProvider(
                profile = profile,
                apiKey = prefsRepo.getApiKey(profile.id),
                httpClient = app.httpClient,
                json = app.json
            )
            val res = provider.testConnection()
            _connectionTestMessage.value = res.fold(
                onSuccess = { "Success: $it" },
                onFailure = { "Failed: ${it.message}" }
            )
        }
    }

    fun clearConnectionTestMessage() {
        _connectionTestMessage.value = null
    }

    fun setRoutingPolicy(policy: RoutingPolicy) = viewModelScope.launch {
        prefsRepo.setRoutingPolicy(policy)
    }

    fun updateHardwareConfig(
        backend: InferenceBackend? = null,
        ramBudgetMb: Int? = null,
        cpuThreads: Int? = null
    ) = viewModelScope.launch {
        ramBudgetMb?.let { memoryMgr.updateBudgetMb(it) }
        prefsRepo.updateHardwareConfig(backend, ramBudgetMb, cpuThreads)
    }

    fun savePlugin(name: String, description: String, packageName: String, action: String) {
        viewModelScope.launch {
            prefsRepo.savePlugin(
                ExternalToolPlugin(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    description = description,
                    packageName = packageName,
                    action = action
                )
            )
        }
    }

    fun setSafetyConfirm(enabled: Boolean) = viewModelScope.launch { prefsRepo.setSafetyConfirm(enabled) }
    fun setVoiceFeedback(enabled: Boolean) = viewModelScope.launch { prefsRepo.setVoiceFeedback(enabled) }
    fun setVisionScreenshots(enabled: Boolean) = viewModelScope.launch { prefsRepo.setVisionScreenshots(enabled) }
    fun clearActivityLogs() = viewModelScope.launch { activityRepo.clearAll() }
}
