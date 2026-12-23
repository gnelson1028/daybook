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
import app.daybook.data.prefs.Settings
import app.daybook.data.prefs.SettingsStore
import app.daybook.data.repo.FocusRepository
import app.daybook.reminders.AlarmScheduler
import app.daybook.reminders.Channels
import app.daybook.reminders.OverApps
import app.daybook.reminders.ReminderSound
import app.daybook.reminders.goAsync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

/** ENDED: a pomo phase reached zero and is waiting for the person to start the next one. */
enum class RunState { IDLE, RUNNING, PAUSED, ENDED }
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
        RunState.ENDED -> 0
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

    /** An end-of-phase alert is up and not yet answered (the focus card closes when this turns false). */
    private val _alerting = MutableStateFlow(false)
    val alerting: StateFlow<Boolean> = _alerting.asStateFlow()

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
            RunState.ENDED -> return startNext()
            RunState.RUNNING -> return
        }
        answered()
        set(next)
        alarms.setExact(next.endAt, phaseEndIntent())
    }

    /** After a phase ended: focus → start the break; break → start the next focus. */
    suspend fun startNext() {
        val s = _state.value
        if (s.pomo != RunState.ENDED) return
        answered()
        val now = System.currentTimeMillis()
        val cfg = settings.current()
        val next = if (s.phase == Phase.FOCUS) {
            val brk = cfg.pomoBreakMin * 60_000L
            s.copy(pomo = RunState.RUNNING, phase = Phase.BREAK, phaseTotalMs = brk, endAt = now + brk)
        } else {
            val total = cfg.pomoFocusMin * 60_000L
            s.copy(pomo = RunState.RUNNING, phase = Phase.FOCUS, phaseTotalMs = total, endAt = now + total, sessionStart = now)
        }
        set(next)
        alarms.setExact(next.endAt, phaseEndIntent())
    }

    /** After a phase ended: a few more minutes of the same phase. */
    fun extend(minutes: Int = EXTEND_MIN) {
        val s = _state.value
        if (s.pomo != RunState.ENDED) return
        answered()
        val now = System.currentTimeMillis()
        val ms = minutes * 60_000L
        // The finished focus was already recorded; the extra minutes count as a short session of their own.
        val next = s.copy(
            pomo = RunState.RUNNING, phaseTotalMs = ms, endAt = now + ms,
            sessionStart = if (s.phase == Phase.FOCUS) now else s.sessionStart,
        )
        set(next)
        alarms.setExact(next.endAt, phaseEndIntent())
    }

    /** "Got it" / closing the card: stop ringing, but leave the timer as it is. */
    fun dismissAlert() {
        FocusRinger.stop()
        _alerting.value = false
        if (_state.value.pomo != RunState.ENDED) NotificationManagerCompat.from(context).cancel(NOTIF_ALERT)
    }

    /** The person answered the alert (or changed the timer): stop ringing and take the alert away. */
    private fun answered() {
        FocusRinger.stop()
        _alerting.value = false
        NotificationManagerCompat.from(context).cancel(NOTIF_ALERT)
    }

    fun pausePomo() {
        val s = _state.value
        if (s.pomo != RunState.RUNNING) return
        answered()
        context.getSystemService(android.app.AlarmManager::class.java).cancel(phaseEndIntent())
        set(s.copy(pomo = RunState.PAUSED, remainingMs = s.pomoRemaining()))
    }

    suspend fun stopPomo() {
        val s = _state.value
        answered()
        context.getSystemService(android.app.AlarmManager::class.java).cancel(phaseEndIntent())
        // A focus that ENDED was already recorded when it ended.
        if (s.phase == Phase.FOCUS && (s.pomo == RunState.RUNNING || s.pomo == RunState.PAUSED)) {
            record(s.taskId, "POMO", s.sessionStart, s.phaseTotalMs - s.pomoRemaining())
        }
        val total = settings.current().pomoFocusMin * 60_000L
        set(s.copy(pomo = RunState.IDLE, phase = Phase.FOCUS, phaseTotalMs = total, remainingMs = total))
    }

    /**
     * Called by the exact alarm when a focus or break phase reaches zero. Normally the timer then waits
     * (ENDED) until the person starts the next phase; with "Start the break by itself" on, it moves on
     * as before. Either way it alerts: ringing with the focus card, or a notification (Settings).
     */
    suspend fun onPhaseEnd() {
        val s = _state.value
        if (s.pomo != RunState.RUNNING) return
        val now = System.currentTimeMillis()
        if (s.endAt - now > 2_000) { alarms.setExact(s.endAt, phaseEndIntent()); return }
        val cfg = settings.current()
        if (s.phase == Phase.FOCUS) record(s.taskId, "POMO", s.sessionStart, s.phaseTotalMs)
        val next = when {
            !cfg.focusAutoNext -> s.copy(pomo = RunState.ENDED, remainingMs = 0)
            s.phase == Phase.FOCUS -> {
                val brk = cfg.pomoBreakMin * 60_000L
                s.copy(phase = Phase.BREAK, phaseTotalMs = brk, endAt = now + brk)
            }
            else -> {
                val total = cfg.pomoFocusMin * 60_000L
                s.copy(pomo = RunState.IDLE, phase = Phase.FOCUS, phaseTotalMs = total, remainingMs = total)
            }
        }
        set(next)
        if (next.pomo == RunState.RUNNING) alarms.setExact(next.endAt, phaseEndIntent())
        alert(ended = s.phase, focusedMin = (s.phaseTotalMs / 60_000L).toInt(), ring = true)
    }

    fun startStopwatch() {
        val s = _state.value
        val now = System.currentTimeMillis()
        when (s.stopwatch) {
            RunState.IDLE -> set(s.copy(stopwatch = RunState.RUNNING, swAnchor = now, swAccumMs = 0, swStart = now))
            RunState.PAUSED -> set(s.copy(stopwatch = RunState.RUNNING, swAnchor = now - s.swAccumMs))
            RunState.RUNNING, RunState.ENDED -> Unit // the stopwatch never ends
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
    suspend fun restoreAlarm() {
        val s = _state.value
        if (s.pomo == RunState.RUNNING) alarms.setExact(s.endAt.coerceAtLeast(System.currentTimeMillis() + 1000), phaseEndIntent())
        render(s)
        // Still waiting for an answer: put the (quiet) alert back.
        if (s.pomo == RunState.ENDED) alert(ended = s.phase, focusedMin = (s.phaseTotalMs / 60_000L).toInt(), ring = false)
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
        // While a phase has ENDED the alert notification (with its buttons) stands in for this one.
        if (s.pomo == RunState.IDLE || s.pomo == RunState.ENDED) nm.cancel(NOTIF_POMO) else {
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
        .setContentIntent(openFocusTab())

    private fun openFocusTab() = PendingIntent.getActivity(
        context, 7,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 3)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openCard(ended: Phase, focusedMin: Int) = PendingIntent.getActivity(
        context, 8, FocusAlarmActivity.intent(context, ended, focusedMin),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Tells the person a phase ended. With the alarm on: rings until answered and opens the focus card
     * (over other apps while the phone is in use, over the lock screen otherwise). With it off: one
     * notification. Either way the notification has the buttons and opens Daybook when tapped.
     */
    private suspend fun alert(ended: Phase, focusedMin: Int, ring: Boolean) {
        val cfg = settings.current()
        val alarm = cfg.focusAlarm
        _alerting.value = ring
        if (ring && alarm) FocusRinger.start(context, ReminderSound.of(cfg.reminderSound), cfg.alarmVibrate)
        if (!Channels.canPost(context)) {
            if (ring && alarm) launchCard(ended, focusedMin)
            return
        }
        if (ring && alarm && canOpenCardDirectly(cfg)) {
            // The card goes straight on screen; the notification waits quietly in the shade so no banner covers it.
            postAlert(ended, focusedMin, cfg, loud = false)
            launchCard(ended, focusedMin)
            main.postDelayed({
                // Android may refuse the launch without saying so: fall back to a pop-up notification.
                if (!FocusAlarmActivity.visible && _alerting.value) postAlert(ended, focusedMin, cfg, loud = true)
            }, 2_000)
        } else {
            postAlert(ended, focusedMin, cfg, loud = ring)
        }
    }

    private fun postAlert(ended: Phase, focusedMin: Int, cfg: Settings, loud: Boolean) {
        val s = _state.value
        val waiting = s.pomo == RunState.ENDED
        val title = if (ended == Phase.FOCUS) "Focus done" else "Break over"
        val text = when {
            waiting && ended == Phase.FOCUS -> "$focusedMin min focused · start your ${cfg.pomoBreakMin} min break?"
            waiting -> "Ready for the next ${cfg.pomoFocusMin} min focus?"
            s.pomo == RunState.RUNNING -> "Break started · ${cfg.pomoBreakMin} min"
            else -> "Ready for the next focus"
        }
        // The alarm rings by itself, so its channel is silent; the plain notification uses its channel's sound.
        val channel = when {
            !loud -> Channels.FOCUS
            cfg.focusAlarm -> Channels.FOCUS_ALARM
            else -> Channels.FOCUS_DONE
        }
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(if (cfg.focusAlarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(!loud)
            .setOnlyAlertOnce(true)
            // Tapping it always opens Daybook: the focus card while it waits for an answer (alarm on), else the Focus tab.
            .setContentIntent(if (waiting && cfg.focusAlarm) openCard(ended, focusedMin) else openFocusTab())
            .setDeleteIntent(action(ACTION_DISMISS))
        if (waiting) {
            // Stays until answered.
            b.setOngoing(true).setAutoCancel(false)
            b.addAction(0, if (ended == Phase.FOCUS) "Start break" else "Start focus", action(ACTION_NEXT))
            b.addAction(0, "+$EXTEND_MIN min", action(ACTION_EXTEND))
            b.addAction(0, "Stop", action(ACTION_STOP))
        } else {
            b.setAutoCancel(true)
            if (s.pomo == RunState.IDLE) b.addAction(0, "Start focus", action(ACTION_RESUME))
            else b.addAction(0, "Stop", action(ACTION_STOP))
        }
        if (loud && cfg.focusAlarm && Channels.canUseFullScreen(context)) b.setFullScreenIntent(openCard(ended, focusedMin), true)
        @Suppress("MissingPermission") NotificationManagerCompat.from(context).notify(NOTIF_ALERT, b.build())
    }

    private fun canOpenCardDirectly(cfg: Settings): Boolean {
        if (FocusAlarmActivity.visible || MainActivity.inForeground) return true
        if (!cfg.popupOverApps || !Channels.canDrawOverApps(context)) return false
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    private fun launchCard(ended: Phase, focusedMin: Int) {
        val intent = FocusAlarmActivity.intent(context, ended, focusedMin)
        if (FocusAlarmActivity.visible || MainActivity.inForeground) runCatching { context.startActivity(intent) }
        else OverApps.start(context, intent)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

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
        const val ACTION_NEXT = "app.daybook.focus.NEXT"
        const val ACTION_EXTEND = "app.daybook.focus.EXTEND"
        const val ACTION_DISMISS = "app.daybook.focus.DISMISS"
        const val EXTEND_MIN = 5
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
                FocusTimer.ACTION_NEXT -> t.startNext()
                FocusTimer.ACTION_EXTEND -> t.extend()
                FocusTimer.ACTION_DISMISS -> t.dismissAlert()
            }
        }
    }
}
