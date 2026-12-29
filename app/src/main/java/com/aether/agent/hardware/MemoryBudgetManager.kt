package com.aether.agent.hardware

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Debug
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

data class MemoryTelemetry(
    val totalDeviceRamMb: Long = 8192L,
    val availableDeviceRamMb: Long = 0L,
    val agentProcessPssMb: Long = 0L,
    val nativeHeapMb: Long = 0L,
    val configuredBudgetMb: Int = 1536,
    val isLowMemoryPressure: Boolean = false,
    val pressureLevel: String = "NOMINAL"
)

/**
 * Enforces strict RAM budgeting on 8GB devices (like POCO F6) so the autonomous
 * background service avoids Android's Low Memory Killer (LMK) when heavy apps
 * (CapCut, KineMaster, Chrome, YouTube) are open in the foreground.
 */
class MemoryBudgetManager(private val context: Context) {

    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val _telemetry = MutableStateFlow(MemoryTelemetry())
    val telemetry: StateFlow<MemoryTelemetry> = _telemetry.asStateFlow()

    private val trimListeners = CopyOnWriteArrayList<(Int) -> Unit>()

    @Volatile
    private var configuredBudgetMb: Int = 1536

    fun updateBudgetMb(budgetMb: Int) {
        configuredBudgetMb = budgetMb.coerceIn(512, 4096)
        refreshTelemetry()
    }

    fun registerTrimListener(listener: (Int) -> Unit) {
        trimListeners.add(listener)
    }

    fun unregisterTrimListener(listener: (Int) -> Unit) {
        trimListeners.remove(listener)
    }

    fun refreshTelemetry(): MemoryTelemetry {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)

        val runtime = Runtime.getRuntime()
        val jvmUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val approxPssMb = nativeMb + jvmUsedMb

        val pressure = when {
            memInfo.lowMemory || availMb < 900L -> "CRITICAL"
            approxPssMb > configuredBudgetMb || availMb < 1600L -> "ELEVATED"
            else -> "NOMINAL"
        }

        val snapshot = MemoryTelemetry(
            totalDeviceRamMb = totalMb,
            availableDeviceRamMb = availMb,
            agentProcessPssMb = approxPssMb,
            nativeHeapMb = nativeMb,
            configuredBudgetMb = configuredBudgetMb,
            isLowMemoryPressure = pressure != "NOMINAL",
            pressureLevel = pressure
        )
        _telemetry.value = snapshot
        return snapshot
    }

    fun canAllocateModelMb(estimatedModelMb: Long): Boolean {
        val current = refreshTelemetry()
        val projected = current.agentProcessPssMb + estimatedModelMb
        return !current.isLowMemoryPressure &&
            projected <= configuredBudgetMb &&
            current.availableDeviceRamMb > (estimatedModelMb + 768L)
    }

    fun onSystemTrimMemory(level: Int) {
        refreshTelemetry()
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            System.gc()
        }
        trimListeners.forEach { it(level) }
    }
}
