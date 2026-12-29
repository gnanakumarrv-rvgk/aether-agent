package com.aether.agent.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.aether.agent.ai.AdaptiveNativeBridge
import com.aether.agent.ai.AgentActionDecision
import com.aether.agent.ai.AgentActionType
import com.aether.agent.ai.AgentPromptContext
import com.aether.agent.ai.CloudApiProvider
import com.aether.agent.ai.HybridModelRouter
import com.aether.agent.ai.LocalModelProvider
import com.aether.agent.data.ActivityLogRepository
import com.aether.agent.data.AgentPreferencesRepository
import com.aether.agent.data.AgentSettingsState
import com.aether.agent.data.AgentStepLog
import com.aether.agent.data.TaskStatus
import com.aether.agent.hardware.MemoryBudgetManager
import com.aether.agent.plugin.PluginRegistry
import com.aether.agent.service.AgentAccessibilityService
import com.aether.agent.service.AgentNotificationService
import com.aether.agent.service.AgentOverlayService
import com.aether.agent.service.ScreenCaptureService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

data class AgentRuntimeState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val currentGoal: String = "",
    val currentStepText: String = "Ready",
    val activeModelBadge: String = "On-Device Planner",
    val lastError: String? = null
)

class AutonomousAgentEngine(
    private val context: Context,
    private val prefsRepo: AgentPreferencesRepository,
    private val activityRepo: ActivityLogRepository,
    private val memoryBudgetManager: MemoryBudgetManager,
    private val pluginRegistry: PluginRegistry,
    private val voiceManager: VoiceCommandManager,
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val nativeBridge = AdaptiveNativeBridge(context, memoryBudgetManager)

    private val _runtimeState = MutableStateFlow(AgentRuntimeState())
    val runtimeState: StateFlow<AgentRuntimeState> = _runtimeState.asStateFlow()

    private val scratchpad = mutableMapOf<String, String>()
    private var activeJob: Job? = null
    private var activeTaskId: String? = null

    init {
        AgentOverlayService.onPauseToggleCallback = { togglePause() }
        AgentOverlayService.onEmergencyStopCallback = { emergencyStop() }
        memoryBudgetManager.registerTrimListener {
            // Proactively release native weights under LMK pressure
            nativeBridge.unload()
        }
    }

    fun startGoal(goal: String) {
        if (goal.isBlank()) return
        emergencyStop()

        activeJob = scope.launch {
            val settings = prefsRepo.settingsFlow.first()
            val task = activityRepo.startTask(goal)
            activeTaskId = task.id
            scratchpad.clear()

            val router = buildRouter(settings)
            val modelBadge = computeActiveBadge(settings)

            _runtimeState.value = AgentRuntimeState(
                isRunning = true,
                isPaused = false,
                currentGoal = goal,
                currentStepText = "Analyzing goal...",
                activeModelBadge = modelBadge
            )
            startOverlayIfPermitted("Starting: $goal", running = true, paused = false)
            if (settings.voiceFeedbackEnabled) {
                voiceManager.speak("Starting task: $goal")
            }

            val previousSteps = mutableListOf<String>()
            var stepIndex = 0
            val maxSteps = 20

            try {
                while (stepIndex < maxSteps) {
                    while (_runtimeState.value.isPaused) {
                        delay(250)
                    }

                    val a11y = AgentAccessibilityService.instance
                    val currentPkg = AgentAccessibilityService.currentPackage.value
                    val uiTree = a11y?.dumpCompactUiTree() ?: "[]"
                    val screenshot = if (settings.captureVisionScreenshots) {
                        ScreenCaptureService.instance?.captureFrameBase64Jpeg()
                    } else null

                    val notifications = AgentNotificationService.recentNotifications.value
                        .take(5)
                        .map { "${it.packageName}: ${it.title} - ${it.text}" }

                    val pluginsSummary = (pluginRegistry.defaultBuiltInPlugins() + settings.plugins)
                        .filter { it.enabled }
                        .map { "${it.id}(${it.name}): ${it.description}" }

                    val promptCtx = AgentPromptContext(
                        goal = goal,
                        currentPackage = currentPkg,
                        screenTreeCompact = uiTree,
                        screenshotBase64Jpeg = screenshot,
                        recentNotifications = notifications,
                        scratchpad = scratchpad.toMap(),
                        previousSteps = previousSteps.toList(),
                        registeredPluginsSummary = pluginsSummary,
                        stepIndex = stepIndex
                    )

                    val inferenceRes = router.routeAndInfer(promptCtx)
                    if (inferenceRes.isFailure) {
                        val err = inferenceRes.exceptionOrNull()?.message ?: "Inference failed"
                        failTask(task.id, err)
                        break
                    }

                    val result = inferenceRes.getOrThrow()
                    val decision = result.decision

                    updateStatusText(decision.humanSummary, running = true, paused = false)

                    // Safety Guard Check
                    if (settings.safetyConfirmSensitiveActions) {
                        val safety = SafetyGuardEngine.evaluate(decision, currentPkg, uiTree)
                        if (safety.requiresConfirmation) {
                            val reason = safety.reason ?: "Confirm sensitive action"
                            if (settings.voiceFeedbackEnabled) {
                                voiceManager.speak("Safety confirmation required: $reason")
                            }
                            val approved = if (Settings.canDrawOverlays(context)) {
                                AgentOverlayService.requestSafetyConfirmation(reason)
                            } else {
                                false
                            }
                            if (!approved) {
                                activityRepo.appendStep(
                                    task.id,
                                    AgentStepLog(
                                        stepIndex = stepIndex,
                                        timestampMs = System.currentTimeMillis(),
                                        actionType = decision.action.name,
                                        summary = "Blocked by Safety Guard: $reason",
                                        modelUsed = result.modelUsedLabel,
                                        latencyMs = result.latencyMs
                                    )
                                )
                                failTask(task.id, "Action blocked by user via Safety Guard")
                                break
                            }
                        }
                    }

                    // Execute action
                    val execOk = executeDecision(decision, settings)
                    activityRepo.appendStep(
                        task.id,
                        AgentStepLog(
                            stepIndex = stepIndex,
                            timestampMs = System.currentTimeMillis(),
                            actionType = decision.action.name,
                            summary = decision.humanSummary,
                            modelUsed = result.modelUsedLabel,
                            latencyMs = result.latencyMs,
                            error = if (execOk) null else "Action execution returned false"
                        )
                    )
                    previousSteps.add("${decision.action.name}: ${decision.humanSummary}")

                    if (decision.action == AgentActionType.DONE) {
                        activityRepo.finishTask(task.id, TaskStatus.COMPLETED)
                        updateStatusText("Completed: ${decision.humanSummary}", running = false, paused = false)
                        if (settings.voiceFeedbackEnabled) {
                            voiceManager.speak("Done. ${decision.humanSummary}")
                        }
                        break
                    }
                    if (decision.action == AgentActionType.FAIL) {
                        failTask(task.id, decision.humanSummary)
                        break
                    }

                    stepIndex++
                    delay(850)
                }

                if (stepIndex >= maxSteps) {
                    failTask(task.id, "Reached maximum step limit ($maxSteps)")
                }
            } catch (_: CancellationException) {
                activityRepo.finishTask(task.id, TaskStatus.CANCELLED, "Stopped by user")
            } catch (t: Throwable) {
                failTask(task.id, t.message ?: "Unexpected agent error")
            } finally {
                _runtimeState.value = _runtimeState.value.copy(isRunning = false, isPaused = false)
            }
        }
    }

    fun togglePause() {
        val current = _runtimeState.value
        if (!current.isRunning) return
        val nextPaused = !current.isPaused
        _runtimeState.value = current.copy(isPaused = nextPaused)
        val label = if (nextPaused) "Paused" else current.currentStepText
        AgentOverlayService.updateStatus(visible = true, text = label, running = true, paused = nextPaused)
    }

    fun emergencyStop() {
        activeJob?.cancel()
        activeJob = null
        activeTaskId?.let { id ->
            scope.launch { activityRepo.finishTask(id, TaskStatus.CANCELLED, "Emergency Stop pressed") }
        }
        activeTaskId = null
        _runtimeState.value = _runtimeState.value.copy(
            isRunning = false,
            isPaused = false,
            currentStepText = "Stopped"
        )
        AgentOverlayService.updateStatus(visible = false, text = "Stopped", running = false, paused = false)
    }

    private suspend fun executeDecision(
        decision: AgentActionDecision,
        settings: AgentSettingsState
    ): Boolean {
        val a11y = AgentAccessibilityService.instance
        return when (decision.action) {
            AgentActionType.TAP_COORDINATES -> {
                val x = decision.x ?: return false
                val y = decision.y ?: return false
                a11y?.tapCoordinates(x, y) ?: false
            }
            AgentActionType.TAP_NODE_TEXT -> {
                val target = decision.targetText ?: return false
                a11y?.tapNodeByText(target) ?: false
            }
            AgentActionType.SWIPE -> {
                val x1 = decision.x ?: return false
                val y1 = decision.y ?: return false
                val x2 = decision.x2 ?: x1
                val y2 = decision.y2 ?: (y1 - 400)
                a11y?.swipe(x1, y1, x2, y2) ?: false
            }
            AgentActionType.SCROLL_DOWN -> a11y?.scrollDown() ?: false
            AgentActionType.SCROLL_UP -> a11y?.scrollUp() ?: false
            AgentActionType.TYPE_TEXT -> {
                val txt = decision.inputText ?: return false
                a11y?.typeText(decision.targetText, txt) ?: false
            }
            AgentActionType.COPY_TEXT -> a11y?.copyCurrentFocusedOrClipboard(decision.inputText) ?: false
            AgentActionType.PASTE_FROM_SCRATCHPAD -> {
                val value = decision.scratchpadKey?.let { scratchpad[it] } ?: a11y?.getClipboardText().orEmpty()
                if (value.isBlank()) false else a11y?.typeText(decision.targetText, value) ?: false
            }
            AgentActionType.SAVE_TO_SCRATCHPAD -> {
                val key = decision.scratchpadKey ?: "default"
                val value = decision.scratchpadValue ?: a11y?.getClipboardText().orEmpty()
                scratchpad[key] = value
                true
            }
            AgentActionType.PRESS_BACK -> a11y?.pressBack() ?: false
            AgentActionType.PRESS_HOME -> a11y?.pressHome() ?: false
            AgentActionType.OPEN_APP -> {
                val pkg = decision.packageName ?: return false
                a11y?.launchApp(pkg) ?: run {
                    val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    true
                }
            }
            AgentActionType.OPEN_URL -> {
                val url = decision.url ?: return false
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                    true
                }.getOrDefault(false)
            }
            AgentActionType.PLAY_STORE_SEARCH -> {
                val query = decision.inputText ?: decision.targetText ?: return false
                MediaWorkflowHelper.openPlayStoreSearch(context, query)
            }
            AgentActionType.SHARE_MEDIA_TO_APP -> {
                val recent = MediaWorkflowHelper.findRecentVideos(context, limit = 1).firstOrNull() ?: return false
                MediaWorkflowHelper.shareMediaToEditor(context, recent.uri, recent.mimeType, decision.packageName)
            }
            AgentActionType.INVOKE_PLUGIN -> {
                val plugin = (pluginRegistry.defaultBuiltInPlugins() + settings.plugins)
                    .firstOrNull { it.id == decision.pluginId } ?: return false
                pluginRegistry.invokePlugin(plugin, decision.pluginExtras, decision.url).isSuccess
            }
            AgentActionType.WAIT -> {
                delay(1200)
                true
            }
            AgentActionType.DONE, AgentActionType.FAIL -> true
        }
    }

    private fun buildRouter(settings: AgentSettingsState): HybridModelRouter {
        val localSpec = settings.localModels.firstOrNull { it.id == settings.activeLocalModelId }
            ?: settings.localModels.firstOrNull()
        val localProvider = LocalModelProvider(localSpec, settings.hardwareConfig, nativeBridge, json)

        val cloudProfile = settings.cloudProfiles.firstOrNull { it.id == settings.activeCloudProfileId }
            ?: settings.cloudProfiles.firstOrNull()
        val cloudProvider = cloudProfile?.let {
            CloudApiProvider(it, prefsRepo.getApiKey(it.id), httpClient, json)
        }

        return HybridModelRouter(
            localProvider = localProvider,
            cloudProvider = cloudProvider,
            policy = settings.routingPolicy,
            memoryBudgetManager = memoryBudgetManager
        )
    }

    private fun computeActiveBadge(settings: AgentSettingsState): String {
        val localName = settings.localModels.firstOrNull { it.id == settings.activeLocalModelId }?.displayName
        val cloudName = settings.cloudProfiles.firstOrNull { it.id == settings.activeCloudProfileId }?.let {
            "${it.name} (${it.modelId})"
        }
        return when (settings.routingPolicy) {
            com.aether.agent.ai.RoutingPolicy.LOCAL_ONLY -> localName ?: "On-Device Planner"
            com.aether.agent.ai.RoutingPolicy.CLOUD_ONLY -> cloudName ?: "Cloud (Unconfigured)"
            com.aether.agent.ai.RoutingPolicy.HYBRID_AUTO -> "Hybrid • ${localName ?: "Local"} + ${cloudName ?: "Cloud"}"
        }
    }

    private fun startOverlayIfPermitted(text: String, running: Boolean, paused: Boolean) {
        if (Settings.canDrawOverlays(context)) {
            context.startForegroundService(Intent(context, AgentOverlayService::class.java))
            AgentOverlayService.updateStatus(visible = true, text = text, running = running, paused = paused)
        }
    }

    private fun updateStatusText(text: String, running: Boolean, paused: Boolean) {
        _runtimeState.value = _runtimeState.value.copy(currentStepText = text)
        AgentOverlayService.updateStatus(visible = true, text = text, running = running, paused = paused)
    }

    private suspend fun failTask(taskId: String, reason: String) {
        activityRepo.finishTask(taskId, TaskStatus.FAILED, reason)
        _runtimeState.value = _runtimeState.value.copy(
            isRunning = false,
            isPaused = false,
            currentStepText = "Error: $reason",
            lastError = reason
        )
        AgentOverlayService.updateStatus(visible = false, text = reason, running = false, paused = false)
    }
}
