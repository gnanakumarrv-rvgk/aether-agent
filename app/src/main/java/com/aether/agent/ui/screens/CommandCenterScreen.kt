package com.aether.agent.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aether.agent.ai.RoutingPolicy
import com.aether.agent.ui.AetherViewModel
import com.aether.agent.ui.theme.AmberWarning
import com.aether.agent.ui.theme.CrimsonDanger
import com.aether.agent.ui.theme.CyanPrimary
import com.aether.agent.ui.theme.EmeraldSuccess
import com.aether.agent.ui.theme.SlateSurface
import com.aether.agent.ui.theme.SlateSurfaceVariant
import com.aether.agent.ui.theme.TextSecondary
import com.aether.agent.ui.theme.VioletSecondary

@Composable
fun CommandCenterScreen(
    viewModel: AetherViewModel,
    onOpenPermissionsWizard: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val runtime by viewModel.runtimeState.collectAsState()
    val telemetry by viewModel.memoryTelemetry.collectAsState()
    val a11yEnabled by viewModel.isAccessibilityConnected.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    var commandText by remember { mutableStateOf("") }

    val activeModelBadge = remember(settings) {
        val local = settings.localModels.firstOrNull { it.id == settings.activeLocalModelId }?.displayName
        val cloud = settings.cloudProfiles.firstOrNull { it.id == settings.activeCloudProfileId }
        when (settings.routingPolicy) {
            RoutingPolicy.LOCAL_ONLY -> "Local: ${local ?: "On-Device Planner"}"
            RoutingPolicy.CLOUD_ONLY -> "Cloud: ${cloud?.modelId ?: "Not Configured"}"
            RoutingPolicy.HYBRID_AUTO -> "Hybrid: ${local ?: "Local"} + ${cloud?.modelId ?: "Cloud"}"
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "voicePulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening || runtime.isRunning) 1.14f else 1.04f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "pulseScale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Active Model Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Aether Agent",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SlateSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = activeModelBadge,
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SlateSurface,
                modifier = Modifier.clickable { viewModel.refreshMemory() }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = if (telemetry.isLowMemoryPressure) AmberWarning else EmeraldSuccess,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${telemetry.agentProcessPssMb}/${telemetry.configuredBudgetMb} MB",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Autonomous Accessibility Service Quick Toggle Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.AccessibilityNew,
                    contentDescription = null,
                    tint = if (a11yEnabled) EmeraldSuccess else AmberWarning,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Autonomous Accessibility Service",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (a11yEnabled) {
                            "Connected • Ready for hands-free control"
                        } else {
                            "Disabled • Tap to enable in Android Settings"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = a11yEnabled,
                    onCheckedChange = {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                )
            }
        }

        // Live Status Card when running or recently errored
        if (runtime.isRunning || runtime.currentStepText != "Ready") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CyanPrimary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = if (runtime.isRunning) "AUTONOMOUS EXECUTION" else "LAST STATUS",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = runtime.currentStepText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (runtime.isRunning) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp)
                        ) {
                            AssistChip(
                                onClick = { viewModel.togglePause() },
                                label = { Text(if (runtime.isPaused) "Resume" else "Pause") },
                                leadingIcon = {
                                    Icon(
                                        if (runtime.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                            AssistChip(
                                onClick = { viewModel.emergencyStop() },
                                label = { Text("Emergency Stop", color = CrimsonDanger) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Stop,
                                        contentDescription = null,
                                        tint = CrimsonDanger,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // Quick Multi-Step Workflows
        Text(
            text = "Quick Workflows",
            style = MaterialTheme.typography.titleSmall,
            color = TextSecondary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val presets = listOf(
                "WhatsApp Message" to "Open WhatsApp, search for Mom, and type I am on my way",
                "Video Edit (CapCut)" to "Open CapCut and import my latest video clip",
                "Play Store Install" to "Search Play Store for VLC media player",
                "YouTube to Notes" to "Open YouTube, find trending AI news, and summarize into Notes"
            )
            presets.forEach { (title, prompt) ->
                AssistChip(
                    onClick = { viewModel.startGoal(prompt) },
                    label = { Text(title) }
                )
            }
        }

        // Text Command Input (One-handed friendly)
        OutlinedTextField(
            value = commandText,
            onValueChange = { commandText = it },
            placeholder = { Text("Type a hands-free task or tap Mic...") },
            trailingIcon = {
                IconButton(
                    onClick = {
                        if (commandText.isNotBlank()) {
                            viewModel.startGoal(commandText.trim())
                            commandText = ""
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Run Task", tint = CyanPrimary)
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(6.dp))

        // Central Pulsing Voice / Start Agent Button (Thumb-zone)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                (if (runtime.isRunning) CrimsonDanger else CyanPrimary).copy(alpha = 0.25f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = if (runtime.isRunning) {
                                listOf(CrimsonDanger, Color(0xFFB91C1C))
                            } else {
                                listOf(CyanPrimary, VioletSecondary)
                            }
                        )
                    )
                    .clickable {
                        if (runtime.isRunning) {
                            viewModel.emergencyStop()
                        } else {
                            viewModel.toggleVoiceCommand()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (runtime.isRunning) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = if (runtime.isRunning) "Emergency Stop" else "Voice Command",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        Text(
            text = when {
                runtime.isRunning -> "Tap to Emergency Stop"
                isListening -> "Listening... Speak your command"
                else -> "Tap to speak a hands-free command"
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )

        if (!a11yEnabled) {
            AssistChip(
                onClick = onOpenPermissionsWizard,
                label = { Text("Open Permissions Setup Wizard") },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}
