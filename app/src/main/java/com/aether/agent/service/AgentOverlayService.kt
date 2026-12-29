package com.aether.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OverlayUiState(
    val isVisible: Boolean = false,
    val statusText: String = "Idle",
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val safetyPromptReason: String? = null
)

class AgentOverlayService : LifecycleService(), SavedStateRegistryOwner {

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private lateinit var windowManager: WindowManager
    private var composeView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        ensureNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (Settings.canDrawOverlays(this) && composeView == null) {
            attachOverlayPill()
        }
        return START_NOT_STICKY
    }

    private fun attachOverlayPill() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 110
        }
        layoutParams = params

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@AgentOverlayService)
            setViewTreeSavedStateRegistryOwner(this@AgentOverlayService)
            setContent {
                val state by _uiState.collectAsState()
                if (state.isVisible) {
                    FloatingAgentPill(
                        state = state,
                        onDrag = { dx, dy ->
                            params.x += dx.toInt()
                            params.y += dy.toInt()
                            runCatching { windowManager.updateViewLayout(this, params) }
                        },
                        onTogglePause = { onPauseToggleCallback?.invoke() },
                        onEmergencyStop = { onEmergencyStopCallback?.invoke() },
                        onSafetyConfirm = { approved ->
                            pendingSafetyDeferred?.complete(approved)
                            pendingSafetyDeferred = null
                            _uiState.value = _uiState.value.copy(safetyPromptReason = null)
                        }
                    )
                }
            }
        }
        composeView = view
        runCatching { windowManager.addView(view, params) }
    }

    override fun onDestroy() {
        super.onDestroy()
        composeView?.let { runCatching { windowManager.removeView(it) } }
        composeView = null
        if (instance === this) instance = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Aether Floating Control",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Aether Autonomous Agent")
            .setContentText("Floating control pill active")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

    companion object {
        private const val CHANNEL_ID = "aether_overlay_channel"
        private const val NOTIF_ID = 4001

        @Volatile
        var instance: AgentOverlayService? = null
            private set

        private val _uiState = MutableStateFlow(OverlayUiState())
        val uiState: StateFlow<OverlayUiState> = _uiState.asStateFlow()

        var onPauseToggleCallback: (() -> Unit)? = null
        var onEmergencyStopCallback: (() -> Unit)? = null

        @Volatile
        private var pendingSafetyDeferred: CompletableDeferred<Boolean>? = null

        fun updateStatus(visible: Boolean, text: String, running: Boolean, paused: Boolean) {
            _uiState.value = _uiState.value.copy(
                isVisible = visible,
                statusText = text,
                isRunning = running,
                isPaused = paused
            )
        }

        suspend fun requestSafetyConfirmation(reason: String): Boolean {
            val deferred = CompletableDeferred<Boolean>()
            pendingSafetyDeferred = deferred
            _uiState.value = _uiState.value.copy(
                isVisible = true,
                safetyPromptReason = reason
            )
            return deferred.await()
        }
    }
}

@Composable
private fun FloatingAgentPill(
    state: OverlayUiState,
    onDrag: (Float, Float) -> Unit,
    onTogglePause: () -> Unit,
    onEmergencyStop: () -> Unit,
    onSafetyConfirm: (Boolean) -> Unit
) {
    val dotColor by animateColorAsState(
        targetValue = when {
            state.safetyPromptReason != null -> Color(0xFFF59E0B)
            state.isPaused -> Color(0xFFFBBF24)
            state.isRunning -> Color(0xFF38BDF8)
            else -> Color(0xFF94A3B8)
        },
        label = "statusDot"
    )

    MaterialTheme {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .widthIn(min = 240.dp, max = 350.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Translucent Floating Pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xE60F172A),
                shadowElevation = 10.dp,
                modifier = Modifier.border(1.dp, Color(0x4038BDF8), RoundedCornerShape(999.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = state.statusText,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = onTogglePause,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (state.isPaused) "Resume" else "Pause",
                            tint = Color(0xFFE2E8F0),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onEmergencyStop,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Emergency Stop",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Safety Guard Confirmation Card (shown when sensitive/destructive action is intercepted)
            state.safetyPromptReason?.let { reason ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF51E293B),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Safety Confirmation Required",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Text(
                            text = reason,
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { onSafetyConfirm(false) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Block", color = Color(0xFFF87171))
                            }
                            Button(
                                onClick = { onSafetyConfirm(true) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Approve", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
