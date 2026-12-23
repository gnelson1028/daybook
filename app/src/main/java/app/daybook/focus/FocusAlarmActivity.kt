package app.daybook.focus

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.daybook.MainActivity
import app.daybook.R
import app.daybook.container
import app.daybook.ui.common.Fmt
import app.daybook.ui.theme.DaybookTheme
import app.daybook.ui.theme.Palette
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * The focus card: pops up over the lock screen or other apps when a focus or break ends, while
 * [FocusRinger] rings. It asks what's next (start the break / next focus, a few more minutes, or
 * stop) and closes once that's answered here or from the notification.
 */
class FocusAlarmActivity : ComponentActivity() {

    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { super.onStop(); visible = false }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        val c = container
        val timer = c.focusTimer
        val ended = runCatching { Phase.valueOf(intent.getStringExtra(EXTRA_ENDED) ?: "") }.getOrDefault(Phase.FOCUS)
        val focusedMin = intent.getIntExtra(EXTRA_MINUTES, 0)
        val waiting = timer.state.value.pomo == RunState.ENDED
        // Nothing left to answer (e.g. opened from an old notification): just close.
        if (!waiting && !timer.alerting.value) { finish(); return }

        // Answered somewhere else (notification buttons, the Focus tab): close.
        lifecycleScope.launch {
            if (waiting) timer.state.first { it.pomo != RunState.ENDED } else timer.alerting.drop(1).filter { !it }.first()
            finish()
        }

        val themeFlow = c.settings.settings.map { it.theme to it.palette }
        setContent {
            val theme by themeFlow.collectAsState(initial = null)
            val settings by c.settings.settings.collectAsState(initial = null)
            val state by timer.state.collectAsState()
            val task by remember(state.taskId) { c.tasks.observe(state.taskId ?: -1) }.collectAsState(initial = null)
            DaybookTheme(theme?.first, Palette.of(theme?.second)) {
                BackHandler { timer.dismissAlert(); finish() }
                FocusCard(
                    ended = ended,
                    focusedMin = focusedMin,
                    taskTitle = task?.title,
                    state = state,
                    breakMin = settings?.pomoBreakMin ?: 5,
                    focusMin = settings?.pomoFocusMin ?: 25,
                    onNext = { act { timer.startPomo() } },
                    onExtend = { act { timer.extend() } },
                    onStop = { act { timer.stopPomo() } },
                    onGotIt = { timer.dismissAlert(); finish() },
                    onOpen = {
                        timer.dismissAlert()
                        startActivity(
                            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 3)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        )
                        finish()
                    },
                )
            }
        }
    }

    private fun act(block: suspend () -> Unit) {
        lifecycleScope.launch { block(); finish() }
    }

    companion object {
        private const val EXTRA_ENDED = "ended"
        private const val EXTRA_MINUTES = "minutes"

        /** The card is on screen. */
        @Volatile var visible = false
            private set

        fun intent(context: Context, ended: Phase, focusedMin: Int) =
            Intent(context, FocusAlarmActivity::class.java)
                .putExtra(EXTRA_ENDED, ended.name)
                .putExtra(EXTRA_MINUTES, focusedMin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun FocusCard(
    ended: Phase,
    focusedMin: Int,
    taskTitle: String?,
    state: FocusState,
    breakMin: Int,
    focusMin: Int,
    onNext: () -> Unit,
    onExtend: () -> Unit,
    onStop: () -> Unit,
    onGotIt: () -> Unit,
    onOpen: () -> Unit,
) {
    val scale = remember { Animatable(0.92f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }
    val accent = if (ended == Phase.FOCUS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).safeDrawingPadding().padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 12.dp,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        ) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_notification), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("Daybook · Focus", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    Text(Fmt.time(LocalTime.now()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    if (ended == Phase.FOCUS) "Focus done" else "Break over",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        ended == Phase.FOCUS && focusedMin > 0 -> "$focusedMin min focused. Nice work."
                        ended == Phase.FOCUS -> "Nice work."
                        else -> "Ready to get back to it?"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (taskTitle != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        taskTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
                    )
                }

                Spacer(Modifier.height(24.dp))
                when (state.pomo) {
                    RunState.ENDED -> {
                        // Waiting for an answer.
                        val startBreak = ended == Phase.FOCUS
                        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Icon(if (startBreak) Icons.Rounded.Coffee else Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (startBreak) "Start break · $breakMin min" else "Start focus · $focusMin min")
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Tonal(Icons.Rounded.Add, "${FocusTimer.EXTEND_MIN} more min", Modifier.weight(1f), onExtend)
                            Tonal(Icons.Rounded.Stop, "Stop", Modifier.weight(1f), onStop)
                        }
                    }
                    RunState.IDLE -> {
                        // "Start the break by itself" is on and the break is over: offer the next focus.
                        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Start focus · $focusMin min")
                        }
                        Spacer(Modifier.height(10.dp))
                        Tonal(Icons.Rounded.Check, "Not now", Modifier.fillMaxWidth(), onGotIt)
                    }
                    else -> {
                        // The break already started by itself.
                        Button(onClick = onGotIt, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Icon(Icons.Rounded.Check, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Got it · break started")
                        }
                        Spacer(Modifier.height(10.dp))
                        Tonal(Icons.Rounded.Stop, "Stop", Modifier.fillMaxWidth(), onStop)
                    }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onOpen, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Open Daybook") }
            }
        }
    }
}

@Composable
private fun Tonal(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(48.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1)
    }
}
