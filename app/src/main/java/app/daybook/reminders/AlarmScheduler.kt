package app.daybook.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.daybook.data.model.Task

/** Exact alarms for task reminders. One alarm per task, keyed by task id. */
class AlarmScheduler(private val context: Context) {
    private val am = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    fun triggerAt(task: Task): Long? {
        if (!task.isOpen || !task.reminder) return null
        return task.snoozedUntil ?: task.startMillis()
    }

    fun schedule(task: Task) {
        val at = triggerAt(task)
        val pi = pending(task.id, create = true)!!
        am.cancel(pi)
        if (at == null || at <= System.currentTimeMillis()) return
        setExact(at, pi)
    }

    fun cancel(taskId: Long) {
        pending(taskId, create = false)?.let { am.cancel(it); it.cancel() }
    }

    fun setExact(at: Long, pi: PendingIntent) {
        if (canScheduleExact()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun pending(taskId: Long, create: Boolean): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            .putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
        val flags = PendingIntent.FLAG_IMMUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, taskId.toInt(), intent, flags)
    }
}
