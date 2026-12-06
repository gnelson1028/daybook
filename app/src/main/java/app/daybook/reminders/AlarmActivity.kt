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
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TimeInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.flow.first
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
 * Alerts once (the notification's sound, or its own when opened directly) and then waits for an answer.
 * While it is showing, the notification is quiet in the shade so nothing else pops up on top of it.
 */
class AlarmActivity : ComponentActivity() {
    private data class Request(val taskId: Long, val showSnooze: Boolean, val nonce: Long = System.nanoTime())
    private val request = MutableStateFlow(Request(-1, false))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request.value = Request(intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1), intent.getBooleanExtra(EXTRA_SHOW_SNOOZE, false))
        onShown(intent)
    }

    /** Quiets the notification (no banner over the card) and plays the single alert if asked to. */
    private fun onShown(intent: Intent) {
        val taskId = intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1)
        val alert = intent.getBooleanExtra(EXTRA_ALERT, false)
        intent.removeExtra(EXTRA_ALERT)
        val c = container
        lifecycleScope.launch {
            val task = c.tasks.get(taskId) ?: return@launch
            if (!task.isOpen) return@launch
            val settings = c.settings.settings.first()
            c.notifier.quiet(task, settings)
            if (alert) alertOnce(settings.alarmSound, settings.alarmVibrate)
        }
    }

    private fun alertOnce(sound: Boolean, vibrate: Boolean) {
        if (sound) runCatching {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            android.media.RingtoneManager.getRingtone(this, uri)?.apply {
                audioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = false
                play()
            }
        }
        if (vibrate) runCatching {
            val effect = android.os.VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400), -1)
            if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(android.os.VibratorManager::class.java).defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                getSystemService(android.os.Vibrator::class.java).vibrate(effect)
            }
        }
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
        if (savedInstanceState == null) onShown(intent)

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
        private const val EXTRA_ALERT = "alert"

        fun intent(context: Context, taskId: Long, showSnooze: Boolean = false, alert: Boolean = false) =
            Intent(context, AlarmActivity::class.java)
            .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            .putExtra(EXTRA_SHOW_SNOOZE, showSnooze)
            .putExtra(EXTRA_ALERT, alert)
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
    // 0 = main buttons, 1 = snooze choices, 2 = pick a time (all inside this one card).
    var mode by remember { mutableStateOf(if (startWithSnooze) 1 else 0) }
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
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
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
                AnimatedContent(mode, label = "actions") { m ->
                    if (m == 0) {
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
                                    onClick = { mode = 1 },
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
                    } else if (m == 1) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { mode = 0 }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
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
                                onClick = { mode = 2 },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pick a time")
                            }
                        }
                    } else {
                        PickTime(
                            onBack = { mode = 1 },
                            onSet = { millis -> onAction(ReminderActionReceiver.SNOOZE) { putExtra(ReminderActionReceiver.EXTRA_UNTIL, millis) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTime(onBack: () -> Unit, onSet: (Long) -> Unit) {
    val start = remember { LocalTime.now().plusHours(1).withMinute(0) }
    val state = rememberTimePickerState(start.hour, start.minute)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Remind me at", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        TimeInput(state = state)
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val now = LocalDateTime.now()
                var at = now.toLocalDate().atTime(state.hour, state.minute)
                if (!at.isAfter(now)) at = at.plusDays(1)
                onSet(at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Set reminder") }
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
