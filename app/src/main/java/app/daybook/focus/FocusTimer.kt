package app.daybook.focus

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.daybook.MainActivity
import app.daybook.R
import app.daybook.container
import app.daybook.data.model.FocusSession
import app.daybook.data.prefs.SettingsStore
import app.daybook.data.repo.FocusRepository
import app.daybook.reminders.AlarmScheduler
import app.daybook.reminders.Channels
import app.daybook.reminders.goAsync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

enum class RunState { IDLE, RUNNING, PAUSED }
enum class Phase { FOCUS, BREAK }

@Serializable
data class FocusState(
    val pomo: RunState = RunState.IDLE,
    val phase: Phase = Phase.FOCUS,
    val phaseTotalMs: Long = 25 * 60_000L,
    val endAt: Long = 0,
    val remainingMs: Long = 25 * 60_000L,
    val sessionStart: Long = 0,
    val taskId: Long? = null,
    val stopwatch: RunState = RunState.IDLE,
    val swAnchor: Long = 0,
    val swAccumMs: Long = 0,
    val swStart: Long = 0,
) {
    fun pomoRemaining(now: Long = System.currentTimeMillis()) = when (pomo) {
        RunState.RUNNING -> (endAt - now).coerceAtLeast(0)
        RunState.PAUSED -> remainingMs
        RunState.IDLE -> phaseTotalMs
    }

    fun stopwatchElapsed(now: Long = System.currentTimeMillis()) = when (stopwatch) {
        RunState.RUNNING -> now - swAnchor
        else -> swAccumMs
    }
}

/**
 * Timestamp-based focus timer. Survives process death: state lives in SharedPreferences, phase
 * ends are exact alarms, and the ongoing notification uses a system chronometer.
 */
class FocusTimer(
    private val context: Context,
    private val repo: FocusRepository,
    private val settings: SettingsStore,
    private val alarms: AlarmScheduler,
) {
    private val prefs = context.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FocusState> = _state.asStateFlow()

    private fun load(): FocusState =
        prefs.getString("state", null)?.let { runCatching { json.decodeFromString<FocusState>(it) }.getOrNull() } ?: FocusState()

    private fun set(s: FocusState) {
        _state.value = s
        prefs.edit().putString("state", json.encodeToString(s)).apply()
        render(s)
    }

    suspend fun setIdleLengths() {
        val s = _state.value
        if (s.pomo != RunState.IDLE) return
        val total = settings.current().pomoFocusMin * 60_000L
        set(s.copy(phase = Phase.FOCUS, phaseTotalMs = total, remainingMs = total))
    }

    fun linkTask(taskId: Long?) = set(_state.value.copy(taskId = taskId))

    suspend fun startPomo() {
        val s = _state.value
        val now = System.currentTimeMillis()
        val next = when (s.pomo) {
            RunState.IDLE -> {
                val total = settings.current().pomoFocusMin * 60_000L
                s.copy(pomo = RunState.RUNNING, phase = Phase.FOCUS, phaseTotalMs = total, endAt = now + total, sessionStart = now)
            }
            RunState.PAUSED -> s.copy(pomo = RunState.RUNNING, endAt = now + s.remainingMs)
            RunState.RUNNING -> return
        }
        set(next)
        alarms.setExact(next.endAt, phaseEndIntent())
    }

    fun pausePomo() {
        val s = _state.value
        if (s.pomo != RunState.RUNNING) return
        context.getSystemService(android.app.AlarmManager::class.java).cancel(phaseEndIntent())
        set(s.copy(pomo = RunState.PAUSED, remainingMs = s.pomoRemaining()))
    }

    suspend fun stopPomo() {
        val s = _state.value
        context.getSystemService(android.app.AlarmManager::class.java).cancel(phaseEndIntent())
        if (s.phase == Phase.FOCUS && s.pomo != RunState.IDLE) {
            record(s.taskId, "POMO", s.sessionStart, s.phaseTotalMs - s.pomoRemaining())
        }
        val total = settings.current().pomoFocusMin * 60_000L
        set(s.copy(pomo = RunState.IDLE, phase = Phase.FOCUS, phaseTotalMs = total, remainingMs = total))
    }

    /** Called by the exact alarm when a focus or break phase reaches zero. */
    suspend fun onPhaseEnd() {
        val s = _state.value
        if (s.pomo != RunState.RUNNING) return
        val now = System.currentTimeMillis()
        if (s.endAt - now > 2_000) { alarms.setExact(s.endAt, phaseEndIntent()); return }
        val cfg = settings.current()
        if (s.phase == Phase.FOCUS) {
            record(s.taskId, "POMO", s.sessionStart, s.phaseTotalMs)
            val brk = cfg.pomoBreakMin * 60_000L
            val next = s.copy(phase = Phase.BREAK, phaseTotalMs = brk, endAt = now + brk)
            set(next)
            alarms.setExact(next.endAt, phaseEndIntent())
            alert("Focus done", "Break · ${cfg.pomoBreakMin} min")
        } else {
            val total = cfg.pomoFocusMin * 60_000L
            set(s.copy(pomo = RunState.IDLE, phase = Phase.FOCUS, phaseTotalMs = total, remainingMs = total))
            alert("Break over", "Ready for the next focus")
        }
    }

    fun startStopwatch() {
        val s = _state.value
        val now = System.currentTimeMillis()
        when (s.stopwatch) {
            RunState.IDLE -> set(s.copy(stopwatch = RunState.RUNNING, swAnchor = now, swAccumMs = 0, swStart = now))
            RunState.PAUSED -> set(s.copy(stopwatch = RunState.RUNNING, swAnchor = now - s.swAccumMs))
            RunState.RUNNING -> Unit
        }
    }

    fun pauseStopwatch() {
        val s = _state.value
        if (s.stopwatch == RunState.RUNNING) set(s.copy(stopwatch = RunState.PAUSED, swAccumMs = s.stopwatchElapsed()))
    }

    suspend fun stopStopwatch() {
        val s = _state.value
        if (s.stopwatch != RunState.IDLE) record(s.taskId, "STOPWATCH", s.swStart, s.stopwatchElapsed())
        set(s.copy(stopwatch = RunState.IDLE, swAccumMs = 0, swAnchor = 0))
    }

    /** After a reboot the phase-end alarm is gone; put it back. */
    fun restoreAlarm() {
        val s = _state.value
        if (s.pomo == RunState.RUNNING) alarms.setExact(s.endAt.coerceAtLeast(System.currentTimeMillis() + 1000), phaseEndIntent())
        render(s)
    }

    private suspend fun record(taskId: Long?, kind: String, start: Long, ms: Long) {
        if (ms < 60_000) return
        val day = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        repo.record(FocusSession(taskId = taskId, kind = kind, startedAt = start, seconds = ms / 1000, day = day))
    }

    // --- notifications -------------------------------------------------------------------

    private fun render(s: FocusState) {
        val nm = NotificationManagerCompat.from(context)
        if (!Channels.canPost(context)) return
        if (s.pomo == RunState.IDLE) nm.cancel(NOTIF_POMO) else {
            val label = if (s.phase == Phase.FOCUS) "Focus" else "Break"
            val b = base()
            if (s.pomo == RunState.RUNNING) {
                b.setContentTitle(label).setUsesChronometer(true).setChronometerCountDown(true).setWhen(s.endAt)
                    .addAction(0, "Pause", action(ACTION_PAUSE))
            } else {
                b.setContentTitle("$label · paused").setContentText(format(s.remainingMs)).setShowWhen(false)
                    .addAction(0, "Resume", action(ACTION_RESUME))
            }
            b.addAction(0, "Stop", action(ACTION_STOP))
            @Suppress("MissingPermission") nm.notify(NOTIF_POMO, b.build())
        }
        if (s.stopwatch == RunState.IDLE) nm.cancel(NOTIF_SW) else {
            val b = base()
            if (s.stopwatch == RunState.RUNNING) {
                b.setContentTitle("Stopwatch").setUsesChronometer(true).setWhen(s.swAnchor)
                    .addAction(0, "Pause", action(ACTION_SW_PAUSE))
            } else {
                b.setContentTitle("Stopwatch · paused").setContentText(format(s.swAccumMs)).setShowWhen(false)
                    .addAction(0, "Resume", action(ACTION_SW_RESUME))
            }
            b.addAction(0, "Stop", action(ACTION_SW_STOP))
            @Suppress("MissingPermission") nm.notify(NOTIF_SW, b.build())
        }
    }

    private fun base() = NotificationCompat.Builder(context, Channels.FOCUS)
        .setSmallIcon(R.drawable.ic_notification)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setContentIntent(
            PendingIntent.getActivity(
                context, 7,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 3)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

    private fun alert(title: String, text: String) {
        if (!Channels.canPost(context)) return
        val n = NotificationCompat.Builder(context, Channels.FOCUS_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        @Suppress("MissingPermission") NotificationManagerCompat.from(context).notify(NOTIF_ALERT, n)
    }

    private fun action(a: String) = PendingIntent.getBroadcast(
        context, a.hashCode(), Intent(context, FocusReceiver::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun phaseEndIntent() = action(ACTION_PHASE_END)

    companion object {
        const val ACTION_PHASE_END = "app.daybook.focus.END"
        const val ACTION_PAUSE = "app.daybook.focus.PAUSE"
        const val ACTION_RESUME = "app.daybook.focus.RESUME"
        const val ACTION_STOP = "app.daybook.focus.STOP"
        const val ACTION_SW_PAUSE = "app.daybook.focus.SW_PAUSE"
        const val ACTION_SW_RESUME = "app.daybook.focus.SW_RESUME"
        const val ACTION_SW_STOP = "app.daybook.focus.SW_STOP"
        private const val NOTIF_POMO = 501
        private const val NOTIF_SW = 502
        private const val NOTIF_ALERT = 503

        fun format(ms: Long): String {
            val total = (ms + 999) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
        }
    }
}

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val t = context.container.focusTimer
        goAsync {
            when (intent.action) {
                FocusTimer.ACTION_PHASE_END -> t.onPhaseEnd()
                FocusTimer.ACTION_PAUSE -> t.pausePomo()
                FocusTimer.ACTION_RESUME -> t.startPomo()
                FocusTimer.ACTION_STOP -> t.stopPomo()
                FocusTimer.ACTION_SW_PAUSE -> t.pauseStopwatch()
                FocusTimer.ACTION_SW_RESUME -> t.startStopwatch()
                FocusTimer.ACTION_SW_STOP -> t.stopStopwatch()
            }
        }
    }
}
