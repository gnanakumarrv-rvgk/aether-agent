package com.aether.agent.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aether.agent.ai.CloudProviderType
import com.aether.agent.ai.RoutingPolicy
import com.aether.agent.hardware.DeviceHardwareProfile
import com.aether.agent.hardware.InferenceBackend
import com.aether.agent.ui.AetherViewModel
import com.aether.agent.ui.theme.CyanPrimary
import com.aether.agent.ui.theme.SlateSurface
import com.aether.agent.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun ModelManagerScreen(viewModel: AetherViewModel) {
    val settings by viewModel.settings.collectAsState()
    val testMsg by viewModel.connectionTestMessage.collectAsState()

    var showCloudDialog by remember { mutableStateOf(false) }
    var showPluginDialog by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalModel(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Model & API Manager",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Routing Policy Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("AI Routing Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                RoutingPolicy.entries.forEach { policy ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = settings.routingPolicy == policy,
                            onClick = { viewModel.setRoutingPolicy(policy) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(policy.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(policy.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
        }

        // Local Open-Source Models Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Open-Source Models", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Import .gguf, .onnx, or .tflite from device storage", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Button(onClick = { modelPicker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import")
                    }
                }

                if (settings.localModels.isEmpty()) {
                    Text(
                        text = "No local model imported yet. Built-in On-Device Planner is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    settings.localModels.forEach { model ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = settings.activeLocalModelId == model.id,
                                onClick = { viewModel.selectLocalModel(model.id) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(model.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${model.format.runtimeName} • ${model.sizeMb} MB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            IconButton(onClick = { viewModel.removeLocalModel(model.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // Cloud API Connectors Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cloud API Connectors", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("OpenAI-compatible, Gemini, Claude, OpenRouter", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Button(onClick = { showCloudDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }

                testMsg?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = CyanPrimary)
                }

                settings.cloudProfiles.forEach { profile ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = settings.activeCloudProfileId == profile.id,
                            onClick = { viewModel.selectCloudProfile(profile.id) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${profile.name} (${profile.modelId})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(profile.baseUrl, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        TextButton(onClick = { viewModel.testCloudConnection(profile) }) {
                            Text("Test")
                        }
                        IconButton(onClick = { viewModel.removeCloudProfile(profile.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = TextSecondary)
                        }
                    }
                }
            }
        }

        // POCO F6 Hardware & RAM Allocation Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hardware & Memory (POCO F6 / 8s Gen 3)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${DeviceHardwareProfile.deviceModel} • ${DeviceHardwareProfile.androidVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )

                Text("Acceleration Backend", style = MaterialTheme.typography.labelMedium)
                InferenceBackend.entries.forEach { backend ->
                    FilterChip(
                        selected = settings.hardwareConfig.preferredBackend == backend,
                        onClick = { viewModel.updateHardwareConfig(backend = backend) },
                        label = { Text(backend.displayName) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "RAM Budget Ceiling: ${settings.hardwareConfig.ramBudgetMb} MB",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.hardwareConfig.ramBudgetMb.toFloat(),
                    onValueChange = { viewModel.updateHardwareConfig(ramBudgetMb = it.roundToInt()) },
                    valueRange = 512f..4096f,
                    steps = 6
                )

                Text(
                    text = "CPU Inference Threads: ${settings.hardwareConfig.cpuThreads}",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.hardwareConfig.cpuThreads.toFloat(),
                    onValueChange = { viewModel.updateHardwareConfig(cpuThreads = it.roundToInt()) },
                    valueRange = 1f..8f,
                    steps = 6
                )
            }
        }

        // Safety & Extensibility Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Safety, Voice & Plugins", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Safety Guard Confirmation", modifier = Modifier.weight(1f))
                    Switch(checked = settings.safetyConfirmSensitiveActions, onCheckedChange = { viewModel.setSafetyConfirm(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Voice TTS Feedback", modifier = Modifier.weight(1f))
                    Switch(checked = settings.voiceFeedbackEnabled, onCheckedChange = { viewModel.setVoiceFeedback(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Capture Screen Vision Frames", modifier = Modifier.weight(1f))
                    Switch(checked = settings.captureVisionScreenshots, onCheckedChange = { viewModel.setVisionScreenshots(it) })
                }

                OutlinedButton(
                    onClick = { showPluginDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Register External APK / Intent Plugin (${settings.plugins.size} custom)")
                }
            }
        }
    }

    if (showCloudDialog) {
        AddCloudProfileDialog(
            onDismiss = { showCloudDialog = false },
            onSave = { name, type, url, model, key, vision ->
                viewModel.saveCloudProfile(name, type, url, model, key, vision)
                showCloudDialog = false
            }
        )
    }

    if (showPluginDialog) {
        AddPluginDialog(
            onDismiss = { showPluginDialog = false },
            onSave = { name, desc, pkg, action ->
                viewModel.savePlugin(name, desc, pkg, action)
                showPluginDialog = false
            }
        )
    }
}

@Composable
private fun AddCloudProfileDialog(
    onDismiss: () -> Unit,
    onSave: (String, CloudProviderType, String, String, String, Boolean) -> Unit
) {
    var selectedType by remember { mutableStateOf(CloudProviderType.OPENAI_COMPATIBLE) }
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(selectedType.defaultBaseUrl) }
    var modelId by remember { mutableStateOf(selectedType.defaultModelPlaceholder) }
    var apiKey by remember { mutableStateOf("") }
    var supportsVision by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cloud API Connector") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CloudProviderType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = {
                            selectedType = type
                            baseUrl = type.defaultBaseUrl
                            modelId = type.defaultModelPlaceholder
                        },
                        label = { Text(type.label) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Profile Name") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
                OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("Model ID") }, singleLine = true)
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Supports Vision (Screenshots)", modifier = Modifier.weight(1f))
                    Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, selectedType, baseUrl, modelId, apiKey, supportsVision) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddPluginDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("android.intent.action.VIEW") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Register External Tool Plugin") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tool Name") }, singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Tool Description for AI") })
                OutlinedTextField(value = packageName, onValueChange = { packageName = it }, label = { Text("Target Package Name") }, singleLine = true)
                OutlinedTextField(value = action, onValueChange = { action = it }, label = { Text("Intent Action") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, description, packageName, action) }) {
                Text("Register")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
