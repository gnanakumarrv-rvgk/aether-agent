package com.aether.agent.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aether.agent.service.MediaProjectionPermissionActivity
import com.aether.agent.ui.AetherViewModel
import com.aether.agent.ui.theme.AmberWarning
import com.aether.agent.ui.theme.EmeraldSuccess
import com.aether.agent.ui.theme.SlateSurface
import com.aether.agent.ui.theme.TextSecondary

@Composable
fun PermissionsWizardScreen(viewModel: AetherViewModel) {
    val context = LocalContext.current
    val a11yConnected by viewModel.isAccessibilityConnected.collectAsState()
    val notifConnected by viewModel.isNotificationConnected.collectAsState()
    val visionReady by viewModel.isVisionReady.collectAsState()
    var refreshTick by remember { mutableIntStateOf(0) }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
    }

    val overlayGranted = remember(refreshTick) { Settings.canDrawOverlays(context) }
    val micGranted = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }
    val mediaGranted = remember(refreshTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Permissions Setup Wizard",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Enable these capabilities step-by-step so Aether can perceive your screen and act hands-free.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        PermissionStepCard(
            stepNumber = 1,
            title = "Autonomous Accessibility Control",
            description = "Lets the agent read UI elements and tap, swipe, or type across apps.",
            granted = a11yConnected,
            buttonLabel = "Open Accessibility"
        ) {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }

        PermissionStepCard(
            stepNumber = 2,
            title = "Display Over Other Apps (Floating Pill)",
            description = "Shows the live status pill, Emergency Stop, and Safety Guard confirmations.",
            granted = overlayGranted,
            buttonLabel = "Allow Overlay"
        ) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }

        PermissionStepCard(
            stepNumber = 3,
            title = "Microphone & Media Storage",
            description = "Required for hands-free voice commands and importing local video/audio files.",
            granted = micGranted && mediaGranted,
            buttonLabel = "Grant Permissions"
        ) {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.READ_MEDIA_VIDEO)
                    add(Manifest.permission.READ_MEDIA_AUDIO)
                    add(Manifest.permission.READ_MEDIA_IMAGES)
                    add(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    add(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            }
            runtimePermLauncher.launch(perms.toTypedArray())
        }

        PermissionStepCard(
            stepNumber = 4,
            title = "Notification Context (Optional)",
            description = "Allows reading incoming WhatsApp/SMS notifications when requested.",
            granted = notifConnected,
            buttonLabel = "Notification Access"
        ) {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }

        PermissionStepCard(
            stepNumber = 5,
            title = "On-Demand Screen Vision (MediaProjection)",
            description = "Captures downscaled frames only when visual reasoning is needed.",
            granted = visionReady,
            buttonLabel = "Enable Screen Vision"
        ) {
            context.startActivity(
                Intent(context, MediaProjectionPermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
private fun PermissionStepCard(
    stepNumber: Int,
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    onAction: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (granted) EmeraldSuccess else AmberWarning,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Step $stepNumber: $title",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            if (!granted) {
                Spacer(Modifier.height(10.dp))
                Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
                    Text(buttonLabel)
                }
            }
        }
    }
}
