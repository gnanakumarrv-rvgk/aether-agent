package com.aether.agent.plugin

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.Serializable

@Serializable
enum class PluginInvocationType {
    START_ACTIVITY,
    SEND_BROADCAST,
    START_SERVICE
}

/**
 * Represents an external helper APK, Termux/Tasker-style action, or custom Android Intent
 * that the autonomous agent can invoke as a tool.
 */
@Serializable
data class ExternalToolPlugin(
    val id: String,
    val name: String,
    val description: String,
    val packageName: String,
    val action: String,
    val invocationType: PluginInvocationType = PluginInvocationType.START_ACTIVITY,
    val mimeType: String? = null,
    val defaultExtras: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)

class PluginRegistry(private val context: Context) {

    fun defaultBuiltInPlugins(): List<ExternalToolPlugin> = listOf(
        ExternalToolPlugin(
            id = "dialer_call",
            name = "Phone Dialer",
            description = "Opens the system dialer with a phone number",
            packageName = "",
            action = Intent.ACTION_DIAL,
            invocationType = PluginInvocationType.START_ACTIVITY
        ),
        ExternalToolPlugin(
            id = "play_store_search",
            name = "Google Play Store",
            description = "Searches Google Play Store for an app name",
            packageName = "com.android.vending",
            action = Intent.ACTION_VIEW,
            invocationType = PluginInvocationType.START_ACTIVITY
        )
    )

    fun invokePlugin(
        plugin: ExternalToolPlugin,
        runtimeExtras: Map<String, String> = emptyMap(),
        dataUri: String? = null
    ): Result<String> = runCatching {
        val intent = Intent(plugin.action).apply {
            if (plugin.packageName.isNotBlank()) {
                setPackage(plugin.packageName)
            }
            if (!dataUri.isNullOrBlank()) {
                if (plugin.mimeType != null) {
                    setDataAndType(Uri.parse(dataUri), plugin.mimeType)
                } else {
                    data = Uri.parse(dataUri)
                }
            }
            (plugin.defaultExtras + runtimeExtras).forEach { (k, v) ->
                putExtra(k, v)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        when (plugin.invocationType) {
            PluginInvocationType.START_ACTIVITY -> context.startActivity(intent)
            PluginInvocationType.SEND_BROADCAST -> context.sendBroadcast(intent)
            PluginInvocationType.START_SERVICE -> context.startService(intent)
        }
        "Invoked plugin '${plugin.name}'"
    }
}
