package com.aether.agent.ai

import com.aether.agent.hardware.MemoryBudgetManager

/**
 * Routes inference between Local Model (privacy/speed on Snapdragon 8s Gen 3)
 * and Cloud API (complex visual reasoning with screenshots).
 */
class HybridModelRouter(
    private val localProvider: LocalModelProvider,
    private val cloudProvider: CloudApiProvider?,
    private val policy: RoutingPolicy,
    private val memoryBudgetManager: MemoryBudgetManager
) {
    suspend fun routeAndInfer(context: AgentPromptContext): Result<InferenceResult> {
        return when (policy) {
            RoutingPolicy.LOCAL_ONLY -> localProvider.inferNextAction(context)
            RoutingPolicy.CLOUD_ONLY -> {
                cloudProvider?.inferNextAction(context)
                    ?: localProvider.inferNextAction(context)
            }
            RoutingPolicy.HYBRID_AUTO -> {
                val needsComplexVision = context.screenshotBase64Jpeg != null ||
                    context.stepIndex >= 3 ||
                    context.screenTreeCompact.length > 3500
                val lowMemory = memoryBudgetManager.refreshTelemetry().isLowMemoryPressure

                if ((needsComplexVision || lowMemory) && cloudProvider != null) {
                    val cloudRes = cloudProvider.inferNextAction(context)
                    if (cloudRes.isSuccess) return cloudRes
                }
                localProvider.inferNextAction(context)
            }
        }
    }
}
