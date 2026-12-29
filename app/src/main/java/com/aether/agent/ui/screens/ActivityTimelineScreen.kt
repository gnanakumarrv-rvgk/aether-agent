package com.aether.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aether.agent.data.AgentTaskRecord
import com.aether.agent.data.TaskStatus
import com.aether.agent.ui.AetherViewModel
import com.aether.agent.ui.theme.AmberWarning
import com.aether.agent.ui.theme.CrimsonDanger
import com.aether.agent.ui.theme.CyanPrimary
import com.aether.agent.ui.theme.EmeraldSuccess
import com.aether.agent.ui.theme.SlateSurface
import com.aether.agent.ui.theme.SlateSurfaceVariant
import com.aether.agent.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityTimelineScreen(viewModel: AetherViewModel) {
    val tasks by viewModel.tasks.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Activity & Step Log",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${tasks.size} recorded tasks",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (tasks.isNotEmpty()) {
                IconButton(onClick = { viewModel.clearActivityLogs() }) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Clear Logs",
                        tint = TextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (tasks.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No autonomous tasks executed yet. Start a voice or text task from Command Center.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(20.dp)
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tasks, key = { it.id }) { task ->
                    TaskTimelineCard(task)
                }
            }
        }
    }
}

@Composable
private fun TaskTimelineCard(task: AgentTaskRecord) {
    var expanded by remember { mutableStateOf(task.status == TaskStatus.RUNNING || task.status == TaskStatus.FAILED) }
    val timeStr = remember(task.startedAtMs) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(task.startedAtMs))
    }
    val statusColor = when (task.status) {
        TaskStatus.COMPLETED -> EmeraldSuccess
        TaskStatus.RUNNING -> CyanPrimary
        TaskStatus.PAUSED -> AmberWarning
        TaskStatus.CANCELLED -> AmberWarning
        TaskStatus.FAILED -> CrimsonDanger
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (task.status) {
                        TaskStatus.COMPLETED -> Icons.Default.CheckCircle
                        TaskStatus.FAILED -> Icons.Default.Error
                        else -> Icons.Default.Schedule
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.goal,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$timeStr • ${task.status.name} • ${task.steps.size} steps",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }

            task.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CrimsonDanger.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(
                        text = err,
                        color = CrimsonDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded && task.steps.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = SlateSurfaceVariant)
                    task.steps.forEach { step ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "${step.stepIndex + 1}. ${step.summary}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${step.actionType} • ${step.modelUsed} • ${step.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            step.error?.let { stepErr ->
                                Text(
                                    text = "Note: $stepErr",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberWarning
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
