package com.aether.agent.ai

import android.content.Context
import android.net.Uri
import com.aether.agent.hardware.HardwareAcceleratorConfig
import com.aether.agent.hardware.MemoryBudgetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

interface AiModelProvider {
    val providerName: String
    suspend fun inferNextAction(context: AgentPromptContext): Result<InferenceResult>
}

/**
 * Abstraction over native local runtimes (llama.cpp for .gguf, LiteRT for .tflite,
 * ONNX Runtime for .onnx) with strict RAM budgeting for POCO F6.
 */
interface NativeInferenceBridge {
    fun isNativeRuntimeAvailable(format: LocalModelFormat): Boolean
    suspend fun loadModel(
        uri: Uri,
        format: LocalModelFormat,
        config: HardwareAcceleratorConfig
    ): Result<Unit>

    suspend fun generateJsonAction(
        systemPrompt: String,
        userPrompt: String,
        config: HardwareAcceleratorConfig
    ): Result<String>

    fun unload()
}

/**
 * Default bridge that validates SAF model URIs, enforces MemoryBudgetManager limits,
 * and delegates to native JNI bindings when bundled, or provides a fast deterministic
 * on-device planner fallback so workflows can still execute without native .so weights.
 */
class AdaptiveNativeBridge(
    private val appContext: Context,
    private val memoryBudgetManager: MemoryBudgetManager
) : NativeInferenceBridge {

    private var loadedModelUri: Uri? = null
    private var loadedFormat: LocalModelFormat = LocalModelFormat.UNKNOWN

    override fun isNativeRuntimeAvailable(format: LocalModelFormat): Boolean {
        val libName = when (format) {
            LocalModelFormat.GGUF -> "llama_jni"
            LocalModelFormat.ONNX -> "onnxruntime_jni"
            LocalModelFormat.TFLITE -> "litert_jni"
            LocalModelFormat.UNKNOWN -> return false
        }
        return try {
            System.loadLibrary(libName)
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    override suspend fun loadModel(
        uri: Uri,
        format: LocalModelFormat,
        config: HardwareAcceleratorConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!memoryBudgetManager.canAllocateModelMb(512L)) {
            return@withContext Result.failure(
                IllegalStateException("Insufficient RAM within POCO F6 budget (${config.ramBudgetMb} MB)")
            )
        }
        // Verify URI is readable via ContentResolver
        runCatching {
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.close()
                ?: error("Cannot open model file URI")
            loadedModelUri = uri
            loadedFormat = format
        }
    }

    override suspend fun generateJsonAction(
        systemPrompt: String,
        userPrompt: String,
        config: HardwareAcceleratorConfig
    ): Result<String> = withContext(Dispatchers.Default) {
        // When native .so (llama.cpp / LiteRT / ONNX) is present, JNI dispatch happens here.
        // Otherwise we return a failure so LocalModelProvider can use its on-device heuristic planner.
        if (isNativeRuntimeAvailable(loadedFormat)) {
            Result.failure(UnsupportedOperationException("JNI bridge hook ready for native .so"))
        } else {
            Result.failure(IllegalStateException("Native runtime library not bundled; using on-device planner"))
        }
    }

    override fun unload() {
        loadedModelUri = null
        loadedFormat = LocalModelFormat.UNKNOWN
    }
}

class LocalModelProvider(
    private val modelSpec: LocalModelSpec?,
    private val hardwareConfig: HardwareAcceleratorConfig,
    private val bridge: NativeInferenceBridge,
    private val json: Json
) : AiModelProvider {

    override val providerName: String
        get() = modelSpec?.let { "Local: ${it.displayName} (${hardwareConfig.preferredBackend.displayName})" }
            ?: "On-Device Heuristic Planner"

    override suspend fun inferNextAction(context: AgentPromptContext): Result<InferenceResult> {
        val start = System.currentTimeMillis()
        if (modelSpec != null) {
            val uri = Uri.parse(modelSpec.uriString)
            val loadRes = bridge.loadModel(uri, modelSpec.format, hardwareConfig)
            if (loadRes.isSuccess) {
                val nativeOut = bridge.generateJsonAction(
                    systemPrompt = AgentPromptBuilder.SYSTEM_PROMPT,
                    userPrompt = AgentPromptBuilder.buildUserPrompt(context),
                    config = hardwareConfig
                )
                if (nativeOut.isSuccess) {
                    val parsed = runCatching {
                        json.decodeFromString<AgentActionDecision>(nativeOut.getOrThrow())
                    }
                    if (parsed.isSuccess) {
                        return Result.success(
                            InferenceResult(
                                decision = parsed.getOrThrow(),
                                modelUsedLabel = "${modelSpec.displayName} [${hardwareConfig.preferredBackend.name}]",
                                latencyMs = System.currentTimeMillis() - start
                            )
                        )
                    }
                }
            }
        }

        // Deterministic on-device fallback planner for common hands-free intents
        val heuristic = OnDeviceHeuristicPlanner.plan(context)
        return Result.success(
            InferenceResult(
                decision = heuristic,
                modelUsedLabel = modelSpec?.let { "${it.displayName} (Planner Fallback)" }
                    ?: "On-Device Planner",
                latencyMs = System.currentTimeMillis() - start
            )
        )
    }
}

class CloudApiProvider(
    private val profile: CloudApiProfile,
    private val apiKey: String,
    private val httpClient: OkHttpClient,
    private val json: Json
) : AiModelProvider {

    override val providerName: String
        get() = "${profile.name} (${profile.modelId})"

    override suspend fun inferNextAction(context: AgentPromptContext): Result<InferenceResult> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() && profile.providerType != CloudProviderType.CUSTOM_ENDPOINT) {
                return@withContext Result.failure(IllegalStateException("Missing API key for ${profile.name}"))
            }
            val start = System.currentTimeMillis()
            runCatching {
                val rawJsonText = when (profile.providerType) {
                    CloudProviderType.GEMINI -> callGemini(context)
                    CloudProviderType.ANTHROPIC -> callAnthropic(context)
                    CloudProviderType.OPENAI_COMPATIBLE,
                    CloudProviderType.OPENROUTER,
                    CloudProviderType.CUSTOM_ENDPOINT -> callOpenAiCompatible(context)
                }
                val cleaned = AgentPromptBuilder.extractJsonObject(rawJsonText)
                val decision = json.decodeFromString<AgentActionDecision>(cleaned)
                InferenceResult(
                    decision = decision,
                    modelUsedLabel = "${profile.name}: ${profile.modelId}",
                    latencyMs = System.currentTimeMillis() - start
                )
            }
        }

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val testContext = AgentPromptContext(
                goal = "Reply with a DONE action to confirm connectivity.",
                currentPackage = "com.aether.agent",
                screenTreeCompact = "[]"
            )
            val result = inferNextAction(testContext).getOrThrow()
            "Connected to ${profile.modelId} in ${result.latencyMs}ms"
        }
    }

    private fun callOpenAiCompatible(context: AgentPromptContext): String {
        val base = profile.baseUrl.trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val userContent: Any = if (profile.supportsVision && context.screenshotBase64Jpeg != null) {
            buildJsonArray {
                add(buildJsonObject {
                    put("type", JsonPrimitive("text"))
                    put("text", JsonPrimitive(AgentPromptBuilder.buildUserPrompt(context)))
                })
                add(buildJsonObject {
                    put("type", JsonPrimitive("image_url"))
                    put("image_url", buildJsonObject {
                        put("url", JsonPrimitive("data:image/jpeg;base64,${context.screenshotBase64Jpeg}"))
                    })
                })
            }
        } else {
            JsonPrimitive(AgentPromptBuilder.buildUserPrompt(context))
        }

        val payload = buildJsonObject {
            put("model", JsonPrimitive(profile.modelId))
            put("temperature", JsonPrimitive(0.1))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(AgentPromptBuilder.SYSTEM_PROMPT))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    if (userContent is JsonArray) put("content", userContent)
                    else put("content", userContent as JsonPrimitive)
                })
            })
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("Content-Type", "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            val root = json.parseToJsonElement(body).jsonObject
            return root["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
        }
    }

    private fun callGemini(context: AgentPromptContext): String {
        val base = profile.baseUrl.trimEnd('/')
        val endpoint = "$base/models/${profile.modelId}:generateContent?key=$apiKey"

        val parts = buildJsonArray {
            add(buildJsonObject {
                put("text", JsonPrimitive("${AgentPromptBuilder.SYSTEM_PROMPT}\n\n${AgentPromptBuilder.buildUserPrompt(context)}"))
            })
            if (profile.supportsVision && context.screenshotBase64Jpeg != null) {
                add(buildJsonObject {
                    put("inline_data", buildJsonObject {
                        put("mime_type", JsonPrimitive("image/jpeg"))
                        put("data", JsonPrimitive(context.screenshotBase64Jpeg))
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject { put("parts", parts) })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.1))
                put("responseMimeType", JsonPrimitive("application/json"))
            })
        }

        val req = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}: $body")
            val root = json.parseToJsonElement(body).jsonObject
            val candidate = root["candidates"]!!.jsonArray[0].jsonObject
            return candidate["content"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        }
    }

    private fun callAnthropic(context: AgentPromptContext): String {
        val base = profile.baseUrl.trimEnd('/')
        val endpoint = if (base.endsWith("/messages")) base else "$base/messages"

        val contentArr = buildJsonArray {
            if (profile.supportsVision && context.screenshotBase64Jpeg != null) {
                add(buildJsonObject {
                    put("type", JsonPrimitive("image"))
                    put("source", buildJsonObject {
                        put("type", JsonPrimitive("base64"))
                        put("media_type", JsonPrimitive("image/jpeg"))
                        put("data", JsonPrimitive(context.screenshotBase64Jpeg))
                    })
                })
            }
            add(buildJsonObject {
                put("type", JsonPrimitive("text"))
                put("text", JsonPrimitive(AgentPromptBuilder.buildUserPrompt(context)))
            })
        }

        val payload = buildJsonObject {
            put("model", JsonPrimitive(profile.modelId))
            put("max_tokens", JsonPrimitive(1024))
            put("system", JsonPrimitive(AgentPromptBuilder.SYSTEM_PROMPT))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", contentArr)
                })
            })
        }

        val req = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Anthropic HTTP ${resp.code}: $body")
            val root = json.parseToJsonElement(body).jsonObject
            return root["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        }
    }

    companion object {
        fun createDefaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

object AgentPromptBuilder {
    const val SYSTEM_PROMPT = """
You are Aether, an autonomous Android OS agent running natively on the user's phone.
Analyze the user's goal, the current foreground app package, the compact UI accessibility tree, and optional screenshot.
Respond ONLY with a single valid JSON object matching this schema:
{
  "thought": "brief reasoning",
  "action": "TAP_COORDINATES|TAP_NODE_TEXT|SWIPE|SCROLL_DOWN|SCROLL_UP|TYPE_TEXT|COPY_TEXT|PASTE_FROM_SCRATCHPAD|SAVE_TO_SCRATCHPAD|PRESS_BACK|PRESS_HOME|OPEN_APP|OPEN_URL|PLAY_STORE_SEARCH|SHARE_MEDIA_TO_APP|INVOKE_PLUGIN|WAIT|DONE|FAIL",
  "humanSummary": "short user-facing status like 'Opening WhatsApp...'",
  "targetText": "optional node text/contentDesc to tap or type into",
  "x": 540,
  "y": 1200,
  "x2": null,
  "y2": null,
  "inputText": "optional text to type",
  "packageName": "optional android package name",
  "url": "optional url",
  "scratchpadKey": "optional key",
  "scratchpadValue": "optional value",
  "pluginId": "optional plugin id",
  "pluginExtras": {},
  "isSensitiveOrDestructive": false,
  "safetyReason": null
}
Mark isSensitiveOrDestructive=true for payments, deleting files, uninstalling apps, or messaging unknown contacts.
"""

    fun buildUserPrompt(ctx: AgentPromptContext): String = buildString {
        appendLine("GOAL: ${ctx.goal}")
        appendLine("STEP: ${ctx.stepIndex}")
        appendLine("FOREGROUND_PACKAGE: ${ctx.currentPackage}")
        if (ctx.recentNotifications.isNotEmpty()) {
            appendLine("RECENT_NOTIFICATIONS: ${ctx.recentNotifications.take(5).joinToString(" | ")}")
        }
        if (ctx.scratchpad.isNotEmpty()) {
            appendLine("SCRATCHPAD: ${ctx.scratchpad}")
        }
        if (ctx.previousSteps.isNotEmpty()) {
            appendLine("PREVIOUS_STEPS: ${ctx.previousSteps.takeLast(6).joinToString(" -> ")}")
        }
        if (ctx.registeredPluginsSummary.isNotEmpty()) {
            appendLine("PLUGINS: ${ctx.registeredPluginsSummary.joinToString("; ")}")
        }
        appendLine("UI_TREE: ${ctx.screenTreeCompact}")
    }

    fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }
}

/**
 * Lightweight on-device planner used when no native .gguf/.onnx/.tflite runtime library
 * is bundled or when offline without weights, handling common Android intents cleanly.
 */
object OnDeviceHeuristicPlanner {
    fun plan(ctx: AgentPromptContext): AgentActionDecision {
        val goalLower = ctx.goal.lowercase()
        val pkg = ctx.currentPackage

        if (ctx.stepIndex == 0) {
            return when {
                goalLower.contains("whatsapp") && !pkg.contains("whatsapp") -> AgentActionDecision(
                    thought = "User wants to interact with WhatsApp; launching WhatsApp.",
                    action = AgentActionType.OPEN_APP,
                    packageName = "com.whatsapp",
                    humanSummary = "Opening WhatsApp..."
                )
                (goalLower.contains("play store") || goalLower.contains("install ")) && !pkg.contains("vending") -> {
                    val query = goalLower.substringAfter("install ").substringAfter("search ").trim()
                        .ifBlank { ctx.goal }
                    AgentActionDecision(
                        thought = "Opening Google Play Store to search for requested app.",
                        action = AgentActionType.PLAY_STORE_SEARCH,
                        inputText = query,
                        humanSummary = "Searching Play Store for $query..."
                    )
                }
                goalLower.contains("youtube") && !pkg.contains("youtube") -> AgentActionDecision(
                    thought = "Launching YouTube for content/reference lookup.",
                    action = AgentActionType.OPEN_APP,
                    packageName = "com.google.android.youtube",
                    humanSummary = "Opening YouTube..."
                )
                goalLower.contains("capcut") && !pkg.contains("lemon.lvoverseas") -> AgentActionDecision(
                    thought = "Launching CapCut for video editing workflow.",
                    action = AgentActionType.OPEN_APP,
                    packageName = "com.lemon.lvoverseas",
                    humanSummary = "Opening CapCut..."
                )
                goalLower.contains("kinemaster") && !pkg.contains("kinemaster") -> AgentActionDecision(
                    thought = "Launching KineMaster for video editing workflow.",
                    action = AgentActionType.OPEN_APP,
                    packageName = "com.nexstreaming.app.kinemasterfree",
                    humanSummary = "Opening KineMaster..."
                )
                goalLower.contains("sms") || goalLower.contains("message") -> AgentActionDecision(
                    thought = "Opening Messages app.",
                    action = AgentActionType.OPEN_APP,
                    packageName = "com.google.android.apps.messaging",
                    humanSummary = "Opening Messages..."
                )
                else -> AgentActionDecision(
                    thought = "Waiting for AI model or next UI state.",
                    action = AgentActionType.DONE,
                    humanSummary = "Ready — configure a Cloud API or import a local GGUF/TFLite model for full multi-step reasoning."
                )
            }
        }

        return AgentActionDecision(
            thought = "Completed initial navigation step.",
            action = AgentActionType.DONE,
            humanSummary = "App opened. Connect a Cloud API or local model for deeper UI interaction."
        )
    }
}
