package com.aether.agent.hardware

import android.os.Build
import kotlinx.serialization.Serializable

/**
 * Hardware acceleration backends available on Snapdragon 8s Gen 3 (SM8635)
 * and modern Android 14/15 devices.
 */
@Serializable
enum class InferenceBackend(
    val displayName: String,
    val description: String
) {
    NNAPI_NPU(
        displayName = "Hexagon NPU (NNAPI)",
        description = "Offloads quantized TFLite/ONNX ops to Qualcomm Hexagon NPU for lowest battery draw"
    ),
    VULKAN_GPU(
        displayName = "Adreno GPU (Vulkan)",
        description = "High-throughput GGUF/llama.cpp GPU layer offload via Vulkan compute shaders"
    ),
    OPENCL_GPU(
        displayName = "Adreno GPU (OpenCL)",
        description = "OpenCL matrix-multiply acceleration for local LLM token generation"
    ),
    CPU_NEON(
        displayName = "ARMv9 CPU (NEON/DotProd)",
        description = "Pinned Cortex-X4 + A720 big.LITTLE execution with low memory overhead"
    )
}

@Serializable
data class HardwareAcceleratorConfig(
    val preferredBackend: InferenceBackend = InferenceBackend.VULKAN_GPU,
    val ramBudgetMb: Int = 1536, // Conservative default for 8GB POCO F6 alongside heavy apps
    val cpuThreads: Int = 6,     // 1x Cortex-X4 + 4x A720 + 1x A520 sweet spot
    val contextWindowTokens: Int = 4096,
    val gpuOffloadLayers: Int = 24,
    val unloadModelWhenBackgroundHeavyApp: Boolean = true
)

object DeviceHardwareProfile {
    val deviceModel: String get() = "${Build.MANUFACTURER} ${Build.MODEL}"
    val androidVersion: String get() = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    val socHardware: String get() = Build.HARDWARE

    val isSnapdragon8sGen3Class: Boolean
        get() = Build.SOC_MODEL.contains("SM8635", ignoreCase = true) ||
            Build.HARDWARE.contains("qcom", ignoreCase = true) ||
            Build.BOARD.contains("pineapple", ignoreCase = true) ||
            Build.BOARD.contains("peridot", ignoreCase = true) // POCO F6 codename: peridot
}
