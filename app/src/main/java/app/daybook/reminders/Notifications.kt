package app.daybook.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.daybook.MainActivity
import app.daybook.R
import app.daybook.data.model.ReminderPlan
import app.daybook.data.model.ReminderStage
import app.daybook.data.model.Task
import app.daybook.data.prefs.Settings
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Channels {
    const val FOCUS = "focus_ongoing"
    /** Quiet copy of a reminder that sits in the shade while the reminder card is (or was) on screen. */
    const val WAITING = "reminders_waiting"
    const val FOCUS_DONE = "focus_done"

    /** Pops up on screen but stays silent itself: Daybook plays the chosen sound once ([ReminderAlert]). */
    const val REMINDER = "reminders_2"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        // Older versions had one channel per sound/vibrate combination; the sound now comes from Daybook.
        nm.notificationChannels.filter { it.id.startsWith("reminders_") && it.id.endsWith("_1") }
            .forEach { nm.deleteNotificationChannel(it.id) }
        val channels = mutableListOf<NotificationChannel>()
        channels += NotificationChannel(REMINDER, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        channels += NotificationChannel(WAITING, "Reminders · waiting", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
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

    /** The task a reminder notification belongs to (ids under a million, which covers any real use). */
    fun taskIdOf(notificationId: Int): Long? = (notificationId - 10_000).takeIf { it in 0 until 1_000_000 }?.toLong()

    /**
     * Shows one reminder at a time:
     *  - phone in use (with "Display over other apps"): our card opens directly; the notification goes
     *    in the shade quietly, so no banner sits on top of the card.
     *  - phone locked with full-screen on: the notification opens the card; the card
     *    then calls [quiet] so the notification stops popping up while the card is showing.
     *  - otherwise: a normal notification that stays until answered.
     * Either way the chosen sound plays once.
     */
    fun show(task: Task, settings: Settings) {
        if (!Channels.canPost(context)) return
        // While the card is already on screen, a new reminder joins it ("1 of 2") rather than popping up on top.
        val cardDirect = AlarmActivity.visible || (settings.popupOverApps && Channels.canDrawOverApps(context) && isInUse())
        if (cardDirect) {
            post(task, quiet = true, settings = settings)
            runCatching { context.startActivity(AlarmActivity.intent(context, task.id)) }
                .onFailure { post(task, quiet = false, settings = settings) }
        } else {
            // Post it fresh, so a repeat (constant reminder) pops up and opens the card again.
            cancel(task.id)
            post(task, quiet = false, settings = settings)
        }
        ReminderAlert.alert(context, ReminderSound.of(settings.reminderSound), settings.alarmVibrate)
    }

    /** Re-posts the reminder silently (no banner) while the card is on screen. */
    fun quiet(task: Task, settings: Settings) {
        if (!Channels.canPost(context)) return
        post(task, quiet = true, settings = settings)
    }

    private fun post(task: Task, quiet: Boolean, settings: Settings) {
        val fullScreen = !quiet && settings.fullScreenAlarms && Channels.canUseFullScreen(context)
        val today = java.time.LocalDate.now()
        val now = System.currentTimeMillis()
        val stage = ReminderPlan.stage(task, now)
        val whenText = listOfNotNull(
            ReminderPlan.startsIn(task, now),
            task.date?.takeIf { it != today }?.let { app.daybook.ui.common.Fmt.relative(it, today) },
            task.time?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
        ).joinToString(" · ")

        val open = PendingIntent.getActivity(
            context, notificationId(task.id),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TASK_ID, task.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val channel = if (quiet) Channels.WAITING else Channels.REMINDER
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title)
            .setContentText(whenText)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    listOf(whenText, task.notes.trim()).filter { it.isNotBlank() }.joinToString("\n"),
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            // Stays until Done / Snooze (or Got it) / Tomorrow; alerts once (one sound, no ringing loop).
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(quiet)
            .addAction(0, "Done", ReminderActionReceiver.pending(context, task.id, ReminderActionReceiver.DONE))
        if (stage == ReminderStage.EARLY_MORE_COMING) {
            // An early heads-up with another reminder still to come: nothing to snooze.
            builder.addAction(0, "Got it", ReminderActionReceiver.pending(context, task.id, ReminderActionReceiver.GOT_IT))
        } else {
            // Snooze opens the reminder card with the snooze choices (10 min … pick a time).
            builder.addAction(
                0, "Snooze",
                PendingIntent.getActivity(
                    context, notificationId(task.id) + 500_000,
                    AlarmActivity.intent(context, task.id, showSnooze = true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        builder.addAction(0, "Tomorrow", ReminderActionReceiver.pending(context, task.id, ReminderActionReceiver.TOMORROW))

        if (fullScreen) {
            val alarm = PendingIntent.getActivity(
                context, notificationId(task.id),
                AlarmActivity.intent(context, task.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.setFullScreenIntent(alarm, true)
        }
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(notificationId(task.id), builder.build())
    }

    private fun isInUse(): Boolean {
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    fun cancel(taskId: Long) = NotificationManagerCompat.from(context).cancel(notificationId(taskId))
}
