package app.daybook.reminders

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDateTime
import java.time.ZoneId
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.daybook.container
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.ui.common.Dot
import app.daybook.ui.common.Fmt
import app.daybook.ui.theme.DaybookTheme
import app.daybook.ui.theme.Palette
import app.daybook.ui.theme.listColor
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * Daybook's own reminder pop-up: a card floating over the lock screen (via a full-screen intent).
 * It makes no sound itself; the notification alerts once, and the card waits for an answer.
 */
class AlarmActivity : ComponentActivity() {
    private data class Request(val taskId: Long, val showSnooze: Boolean, val nonce: Long = System.nanoTime())
    private val request = MutableStateFlow(Request(-1, false))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request.value = Request(intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1), intent.getBooleanExtra(EXTRA_SHOW_SNOOZE, false))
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
        request.value = Request(intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1), intent.getBooleanExtra(EXTRA_SHOW_SNOOZE, false))
        val themeFlow = c.settings.settings.map { it.theme to it.palette }

        lifecycleScope.launch {
            AlarmEvents.handled.filter { it == request.value.taskId }.collect { finish() }
        }

        setContent {
            val theme by themeFlow.collectAsState(initial = null)
            val req by request.collectAsState()
            val taskId = req.taskId
            val task by remember(taskId) { c.tasks.observe(taskId) }.collectAsState(initial = null)
            val lists by c.tasks.observeLists().collectAsState(initial = emptyList())
            DaybookTheme(theme?.first, Palette.of(theme?.second)) {
                key(req.nonce) {
                    ReminderCard(
                        task = task,
                        list = lists.firstOrNull { it.id == task?.listId },
                        startWithSnooze = req.showSnooze,
                        onAction = { action, extras -> act(taskId, action, extras) },
                    )
                }
            }
            LaunchedEffect(task) { if (task != null && task?.isOpen == false) finish() }
        }
    }

    private fun act(taskId: Long, action: String, extras: Intent.() -> Unit = {}) {
        sendBroadcast(
            Intent(this, ReminderActionReceiver::class.java).setAction(action)
                .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
                .apply(extras),
        )
        finish()
    }

    companion object {
        const val EXTRA_SHOW_SNOOZE = "show_snooze"

        fun intent(context: Context, taskId: Long, showSnooze: Boolean = false) = Intent(context, AlarmActivity::class.java)
            .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            .putExtra(EXTRA_SHOW_SNOOZE, showSnooze)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun ReminderCard(
    task: Task?,
    list: TaskList?,
    startWithSnooze: Boolean,
    onAction: (String, Intent.() -> Unit) -> Unit,
) {
    var snoozing by remember { mutableStateOf(startWithSnooze) }
    var pickTime by remember { mutableStateOf(false) }
    // Pop in with a gentle spring.
    val scale = remember { Animatable(0.92f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }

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
                // Brand row
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.EventAvailable, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                    Spacer(Modifier.width(10.dp))
                    Text("Daybook", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    Text(Fmt.time(LocalTime.now()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    task?.title.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                // When + list
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val today = LocalDate.now()
                    val whenText = listOfNotNull(
                        task?.date?.let { Fmt.relative(it, today) },
                        task?.time?.let(Fmt::time),
                    ).joinToString(" · ")
                    if (whenText.isNotEmpty()) Meta(Icons.Rounded.Schedule, whenText)
                    if (list != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(listColor(list.color), 8.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(list.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val subs = task?.subtasks.orEmpty()
                    if (subs.isNotEmpty()) Meta(Icons.Rounded.Checklist, "${subs.count { it.done }}/${subs.size}")
                }

                val notes = task?.notes.orEmpty().trim()
                if (notes.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
                    )
                }

                Spacer(Modifier.height(24.dp))
                AnimatedContent(snoozing, label = "actions") { showSnooze ->
                    if (!showSnooze) {
                        Column {
                            Button(
                                onClick = { onAction(ReminderActionReceiver.DONE) {} },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) {
                                Icon(Icons.Rounded.Check, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Done")
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(
                                    onClick = { snoozing = true },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Snooze, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Snooze", maxLines = 1)
                                }
                                FilledTonalButton(
                                    onClick = { onAction(ReminderActionReceiver.TOMORROW) {} },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("Tomorrow", maxLines = 1) }
                            }
                        }
                    } else {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { snoozing = false }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                                Text("Remind me again", style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(Modifier.height(8.dp))
                            val minutes = listOf(10 to "10 min", 30 to "30 min", 60 to "1 hour", 180 to "3 hours")
                            minutes.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                                    row.forEach { (m, label) ->
                                        FilledTonalButton(
                                            onClick = { onAction(ReminderActionReceiver.SNOOZE) { putExtra(ReminderActionReceiver.EXTRA_MINUTES, m) } },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) { Text(label, maxLines = 1) }
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = { pickTime = true },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pick a time")
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickTime) {
        val start = LocalTime.now().plusHours(1).withMinute(0)
        val state = rememberTimePickerState(start.hour, start.minute)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    val now = LocalDateTime.now()
                    var at = now.toLocalDate().atTime(state.hour, state.minute)
                    if (!at.isAfter(now)) at = at.plusDays(1)
                    val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    onAction(ReminderActionReceiver.SNOOZE) { putExtra(ReminderActionReceiver.EXTRA_UNTIL, millis) }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun Meta(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
