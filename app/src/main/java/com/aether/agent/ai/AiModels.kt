package com.aether.agent.ai

import kotlinx.serialization.Serializable

@Serializable
enum class LocalModelFormat(val extension: String, val runtimeName: String) {
    GGUF("gguf", "llama.cpp (Vulkan/OpenCL/CPU)"),
    ONNX("onnx", "ONNX Runtime (NNAPI/CPU)"),
    TFLITE("tflite", "LiteRT / TFLite (Hexagon NPU/GPU)"),
    UNKNOWN("bin", "Generic Runtime")
}

@Serializable
data class LocalModelSpec(
    val id: String,
    val displayName: String,
    val uriString: String,
    val format: LocalModelFormat,
    val sizeBytes: Long,
    val estimatedRamMb: Int,
    val supportsVision: Boolean = false
) {
    val sizeMb: Long get() = sizeBytes / (1024L * 1024L)
}

@Serializable
enum class CloudProviderType(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModelPlaceholder: String
) {
    OPENAI_COMPATIBLE(
        label = "OpenAI-Compatible",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelPlaceholder = "gpt-4o-mini"
    ),
    OPENROUTER(
        label = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModelPlaceholder = "google/gemini-2.5-flash"
    ),
    GEMINI(
        label = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModelPlaceholder = "gemini-2.5-flash"
    ),
    ANTHROPIC(
        label = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModelPlaceholder = "claude-3-7-sonnet-latest"
    ),
    CUSTOM_ENDPOINT(
        label = "Custom Self-Hosted / LAN",
        defaultBaseUrl = "http://192.168.1.100:11434/v1",
        defaultModelPlaceholder = "custom-model"
    )
}

@Serializable
data class CloudApiProfile(
    val id: String,
    val name: String,
    val providerType: CloudProviderType,
    val baseUrl: String,
    val modelId: String,
    val supportsVision: Boolean = true
)

@Serializable
enum class RoutingPolicy(val title: String, val subtitle: String) {
    HYBRID_AUTO(
        title = "Hybrid (Local Fast + Cloud Vision)",
        subtitle = "Runs quick UI actions locally; escalates complex visual reasoning to Cloud API"
    ),
    LOCAL_ONLY(
        title = "Local Only (Private & Offline)",
        subtitle = "Uses imported .gguf / .onnx / .tflite model on Snapdragon NPU/GPU"
    ),
    CLOUD_ONLY(
        title = "Cloud API Only",
        subtitle = "Routes all planning and vision steps to your configured Cloud endpoint"
    )
}

@Serializable
data class AgentPromptContext(
    val goal: String,
    val currentPackage: String,
    val screenTreeCompact: String,
    val screenshotBase64Jpeg: String? = null,
    val recentNotifications: List<String> = emptyList(),
    val scratchpad: Map<String, String> = emptyMap(),
    val previousSteps: List<String> = emptyList(),
    val registeredPluginsSummary: List<String> = emptyList(),
    val stepIndex: Int = 0
)

@Serializable
enum class AgentActionType {
    TAP_COORDINATES,
    TAP_NODE_TEXT,
    SWIPE,
    SCROLL_DOWN,
    SCROLL_UP,
    TYPE_TEXT,
    COPY_TEXT,
    PASTE_FROM_SCRATCHPAD,
    SAVE_TO_SCRATCHPAD,
    PRESS_BACK,
    PRESS_HOME,
    OPEN_APP,
    OPEN_URL,
    PLAY_STORE_SEARCH,
    SHARE_MEDIA_TO_APP,
    INVOKE_PLUGIN,
    WAIT,
    DONE,
    FAIL
}

@Serializable
data class AgentActionDecision(
    val thought: String,
    val action: AgentActionType,
    val humanSummary: String,
    val targetText: String? = null,
    val x: Int? = null,
    val y: Int? = null,
    val x2: Int? = null,
    val y2: Int? = null,
    val inputText: String? = null,
    val packageName: String? = null,
    val url: String? = null,
    val scratchpadKey: String? = null,
    val scratchpadValue: String? = null,
    val pluginId: String? = null,
    val pluginExtras: Map<String, String> = emptyMap(),
    val isSensitiveOrDestructive: Boolean = false,
    val safetyReason: String? = null
)

data class InferenceResult(
    val decision: AgentActionDecision,
    val modelUsedLabel: String,
    val latencyMs: Long
)
