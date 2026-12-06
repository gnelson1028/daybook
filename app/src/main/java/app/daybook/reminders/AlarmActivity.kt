package app.daybook.reminders

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Today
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.daybook.container
import app.daybook.ui.theme.DaybookTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Alarm-clock style reminder shown over the lock screen via a full-screen intent. */
class AlarmActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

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
        val themeFlow = container.settings.settings.map { it.theme }
        enableEdgeToEdge()
        val taskId = intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1)
        val c = container

        lifecycleScope.launch {
            val s = c.settings.current()
            if (s.alarmSound) startSound()
            if (s.alarmVibrate) startVibration()
            delay(60_000)
            stopAlerts()
        }
        lifecycleScope.launch {
            AlarmEvents.handled.filter { it == taskId }.collect { finish() }
        }

        setContent {
            val theme by themeFlow.collectAsState(initial = null)
            val task by c.tasks.observe(taskId).collectAsState(initial = null)
            DaybookTheme(theme) {
                AlarmScreen(
                    title = task?.title.orEmpty(),
                    time = task?.time,
                    notes = task?.notes.orEmpty(),
                    onAction = { action -> act(taskId, action) },
                )
            }
            LaunchedEffect(task) { if (task != null && task?.isOpen == false) finish() }
        }
    }

    private fun act(taskId: Long, action: String) {
        stopAlerts()
        sendBroadcast(
            Intent(this, ReminderActionReceiver::class.java).setAction(action)
                .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId),
        )
        finish()
    }

    private fun startSound() {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            play()
        }
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 1200), 0))
    }

    private fun stopAlerts() {
        ringtone?.stop(); ringtone = null
        vibrator?.cancel(); vibrator = null
    }

    override fun onDestroy() {
        stopAlerts()
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context, taskId: Long) = Intent(context, AlarmActivity::class.java)
            .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun AlarmScreen(title: String, time: LocalTime?, notes: String, onAction: (String) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(Modifier.height(48.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    (time ?: LocalTime.now()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(24.dp))
                Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                if (notes.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        notes, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4,
                    )
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { onAction(ReminderActionReceiver.DONE) },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { ActionLabel(Icons.Rounded.Check, "Done") }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(
                        onClick = { onAction(ReminderActionReceiver.SNOOZE) },
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { ActionLabel(Icons.Rounded.Snooze, "Snooze 10 min") }
                    FilledTonalButton(
                        onClick = { onAction(ReminderActionReceiver.TOMORROW) },
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { ActionLabel(Icons.Rounded.Today, "Tomorrow") }
                }
            }
        }
    }
}

@Composable
private fun ActionLabel(icon: ImageVector, text: String) {
    Icon(icon, null)
    Spacer(Modifier.padding(4.dp))
    Text(text)
}
