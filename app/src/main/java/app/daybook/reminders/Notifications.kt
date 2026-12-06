package app.daybook.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.daybook.MainActivity
import app.daybook.R
import app.daybook.data.model.Task
import app.daybook.data.prefs.Settings
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Channels {
    const val FOCUS = "focus_ongoing"
    const val FOCUS_DONE = "focus_done"

    fun reminder(sound: Boolean, vibrate: Boolean) = "reminders_" + (if (sound) "s" else "") + (if (vibrate) "v" else "") + "_1"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val alarmAudio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val channels = mutableListOf<NotificationChannel>()
        for (s in listOf(true, false)) for (v in listOf(true, false)) {
            val name = when {
                s && v -> "Reminders"
                s -> "Reminders · sound only"
                v -> "Reminders · vibrate only"
                else -> "Reminders · silent"
            }
            channels += NotificationChannel(reminder(s, v), name, NotificationManager.IMPORTANCE_HIGH).apply {
                if (s) setSound(sound, alarmAudio) else setSound(null, null)
                enableVibration(v)
                if (v) vibrationPattern = longArrayOf(0, 400, 250, 400)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setBypassDnd(false)
            }
        }
        channels += NotificationChannel(FOCUS, "Focus timer", NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
        }
        channels += NotificationChannel(FOCUS_DONE, "Focus finished", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannels(channels)
    }

    fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canDrawOverApps(context: Context): Boolean = android.provider.Settings.canDrawOverlays(context)

    fun canUseFullScreen(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 34) context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() else true
}

class ReminderNotifier(private val context: Context) {
    fun notificationId(taskId: Long) = 10_000 + (taskId % 1_000_000).toInt()

    fun show(task: Task, settings: Settings) {
        if (!Channels.canPost(context)) return
        val fullScreen = settings.fullScreenAlarms && Channels.canUseFullScreen(context)
        val today = java.time.LocalDate.now()
        val whenText = listOfNotNull(
            task.date?.takeIf { it != today }?.let { app.daybook.ui.common.Fmt.relative(it, today) },
            task.time?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
        ).joinToString(" · ")

        val open = PendingIntent.getActivity(
            context, notificationId(task.id),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TASK_ID, task.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, Channels.reminder(settings.alarmSound, settings.alarmVibrate))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title)
            .setContentText(whenText)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    listOf(whenText, task.notes.trim()).filter { it.isNotBlank() }.joinToString("\n"),
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            // Stays until Done / Snooze / Tomorrow; alerts once (one sound, no ringing loop).
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .addAction(0, "Done", ReminderActionReceiver.pending(context, task.id, ReminderActionReceiver.DONE))
            // Snooze opens the reminder card with the snooze choices (10 min … pick a time).
            .addAction(
                0, "Snooze",
                PendingIntent.getActivity(
                    context, notificationId(task.id) + 500_000,
                    AlarmActivity.intent(context, task.id, showSnooze = true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .addAction(0, "Tomorrow", ReminderActionReceiver.pending(context, task.id, ReminderActionReceiver.TOMORROW))

        if (fullScreen) {
            val alarm = PendingIntent.getActivity(
                context, notificationId(task.id),
                AlarmActivity.intent(context, task.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            // Locked: the big card. In use: a pop-up banner that stays until answered.
            builder.setFullScreenIntent(alarm, true)
        }
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(notificationId(task.id), builder.build())

        // Phone in use: Android only shows a short banner, so open our own card over the current app
        // (allowed once the user grants "Display over other apps"). Locked: the full-screen intent does it.
        if (settings.popupOverApps && Channels.canDrawOverApps(context) && isInUse()) {
            runCatching { context.startActivity(AlarmActivity.intent(context, task.id)) }
        }
    }

    private fun isInUse(): Boolean {
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    fun cancel(taskId: Long) = NotificationManagerCompat.from(context).cancel(notificationId(taskId))
}
