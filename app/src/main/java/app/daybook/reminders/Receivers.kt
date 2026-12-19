package app.daybook.reminders

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.daybook.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** Runs suspend work from a receiver while keeping the process alive. */
fun BroadcastReceiver.goAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    receiverScope.launch {
        try { block() } finally { pending.finish() }
    }
}

/** Lets an open alarm screen close itself when the reminder is handled elsewhere. */
object AlarmEvents {
    val handled = MutableSharedFlow<Long>(extraBufferCapacity = 8)
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_TASK_ID, -1)
        if (id < 0) return
        goAsync {
            val c = context.container
            val task = c.tasks.get(id) ?: return@goAsync
            if (!task.isOpen) return@goAsync
            val settings = c.settings.current()
            c.notifier.show(task, settings)
            // Set the next one: a later reminder, or the next nudge of a constant reminder.
            c.alarms.schedule(task, settings.nag)
            kotlinx.coroutines.delay(3_000) // let the sound finish and the card's fallback check run before the receiver ends
        }
    }

    companion object {
        const val ACTION_FIRE = "app.daybook.REMINDER"
        const val EXTRA_TASK_ID = "task_id"
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(AlarmReceiver.EXTRA_TASK_ID, -1)
        if (id < 0) return
        val action = intent.action
        goAsync {
            val c = context.container
            c.notifier.cancel(id)
            AlarmEvents.handled.tryEmit(id)
            when (action) {
                DONE -> c.taskService.complete(id)
                SNOOZE -> {
                    val until = intent.getLongExtra(EXTRA_UNTIL, 0)
                    if (until > System.currentTimeMillis()) c.taskService.snoozeUntil(id, until)
                    else c.taskService.snooze(id, intent.getIntExtra(EXTRA_MINUTES, 10))
                }
                TOMORROW -> c.taskService.moveToTomorrow(id)
                // GOT_IT: an early heads-up was seen; the next reminder is already scheduled.
            }
        }
    }

    companion object {
        const val DONE = "app.daybook.DONE"
        const val SNOOZE = "app.daybook.SNOOZE"
        const val TOMORROW = "app.daybook.TOMORROW"
        const val GOT_IT = "app.daybook.GOT_IT"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_UNTIL = "until"

        fun pending(context: Context, taskId: Long, action: String): PendingIntent {
            val code = (taskId.toInt() * 4) + when (action) { GOT_IT -> 0; DONE -> 1; SNOOZE -> 2; else -> 3 }
            return PendingIntent.getBroadcast(
                context, code,
                Intent(context, ReminderActionReceiver::class.java).setAction(action)
                    .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}

/** Restores every alarm after a reboot, an app update, or a clock change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        goAsync {
            val c = context.container
            c.rescheduleAll()
            c.focusTimer.restoreAlarm()
        }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}
