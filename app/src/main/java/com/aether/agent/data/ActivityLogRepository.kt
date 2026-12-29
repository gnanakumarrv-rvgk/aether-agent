package com.aether.agent.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class TaskStatus {
    RUNNING,
    COMPLETED,
    PAUSED,
    CANCELLED,
    FAILED
}

@Serializable
data class AgentStepLog(
    val stepIndex: Int,
    val timestampMs: Long,
    val actionType: String,
    val summary: String,
    val modelUsed: String,
    val latencyMs: Long,
    val error: String? = null
)

@Serializable
data class AgentTaskRecord(
    val id: String = UUID.randomUUID().toString(),
    val goal: String,
    val startedAtMs: Long = System.currentTimeMillis(),
    val finishedAtMs: Long? = null,
    val status: TaskStatus = TaskStatus.RUNNING,
    val steps: List<AgentStepLog> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Lightweight, zero-overhead JSON-backed activity timeline repository.
 * Caps stored history to the latest 100 tasks to keep RAM & disk footprint minimal.
 */
class ActivityLogRepository(
    context: Context,
    private val json: Json
) {
    private val logFile = File(context.filesDir, "agent_activity_log.json")

    private val _tasks = MutableStateFlow<List<AgentTaskRecord>>(loadInitial())
    val tasks: StateFlow<List<AgentTaskRecord>> = _tasks.asStateFlow()

    private fun loadInitial(): List<AgentTaskRecord> = runCatching {
        if (!logFile.exists()) return emptyList()
        json.decodeFromString<List<AgentTaskRecord>>(logFile.readText())
    }.getOrElse { emptyList() }

    suspend fun startTask(goal: String): AgentTaskRecord {
        val record = AgentTaskRecord(goal = goal)
        updateAndPersist { listOf(record) + it.take(99) }
        return record
    }

    suspend fun appendStep(taskId: String, step: AgentStepLog) {
        updateAndPersist { list ->
            list.map { task ->
                if (task.id == taskId) task.copy(steps = task.steps + step) else task
            }
        }
    }

    suspend fun finishTask(taskId: String, status: TaskStatus, errorMessage: String? = null) {
        updateAndPersist { list ->
            list.map { task ->
                if (task.id == taskId) {
                    task.copy(
                        status = status,
                        finishedAtMs = System.currentTimeMillis(),
                        errorMessage = errorMessage
                    )
                } else task
            }
        }
    }

    suspend fun clearAll() {
        updateAndPersist { emptyList() }
    }

    private suspend fun updateAndPersist(transform: (List<AgentTaskRecord>) -> List<AgentTaskRecord>) {
        val updated = transform(_tasks.value)
        _tasks.value = updated
        withContext(Dispatchers.IO) {
            runCatching {
                logFile.writeText(json.encodeToString(updated))
            }
        }
    }
}
