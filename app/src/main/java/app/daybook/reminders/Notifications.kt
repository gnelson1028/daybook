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
import android.graphics.PixelFormat
import android.os.Handler
import android.util.Log
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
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
    /** Focus card alert: pops up (and opens the card over the lock screen) but is silent; [app.daybook.focus.FocusRinger] rings. */
    const val FOCUS_ALARM = "focus_alarm"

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
        channels += NotificationChannel(FOCUS_ALARM, "Focus finished · alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannels(channels)
    }

    fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canDrawOverApps(context: Context): Boolean = android.provider.Settings.canDrawOverlays(context)

    fun canUseFullScreen(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 34) context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() else true

    /** The Reminders category can pop up (and so open the card over the lock screen). */
    fun reminderChannelOk(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        val ch = nm.getNotificationChannel(REMINDER) ?: return true
        return ch.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    /** Why the reminder card can't open over the lock screen, or null if nothing is in the way. */
    fun lockScreenProblem(context: Context, settings: Settings): LockScreenProblem? = when {
        !settings.fullScreenAlarms -> null
        !canPost(context) -> LockScreenProblem.NOTIFICATIONS_OFF
        !reminderChannelOk(context) -> LockScreenProblem.CHANNEL_TURNED_DOWN
        !canUseFullScreen(context) -> LockScreenProblem.FULL_SCREEN_NOT_ALLOWED
        else -> null
    }

    /** The system screen where [problem] is fixed. */
    fun fixIntent(context: Context, problem: LockScreenProblem): Intent = when (problem) {
        LockScreenProblem.NOTIFICATIONS_OFF ->
            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        LockScreenProblem.CHANNEL_TURNED_DOWN ->
            Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, REMINDER)
        LockScreenProblem.FULL_SCREEN_NOT_ALLOWED ->
            if (Build.VERSION.SDK_INT >= 34) {
                Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${context.packageName}"))
            } else Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

enum class LockScreenProblem(val message: String, val action: String) {
    NOTIFICATIONS_OFF("Notifications are off, so reminders can't show up.", "Turn on"),
    CHANNEL_TURNED_DOWN("The Reminders notification category isn't set to pop on screen, so the reminder card can't open over the lock screen.", "Fix"),
    FULL_SCREEN_NOT_ALLOWED("Android isn't letting Daybook open the reminder card over the lock screen. Allow full-screen notifications for Daybook.", "Allow"),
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
            val alreadyOpen = AlarmActivity.visible
            val intent = AlarmActivity.intent(context, task.id)
            if (alreadyOpen) runCatching { context.startActivity(intent) } else OverApps.start(context, intent)
            // Android can refuse the launch without any error (it just doesn't open). If the card
            // isn't up shortly, fall back to a normal pop-up notification so the reminder isn't missed.
            main.postDelayed({
                if (!AlarmActivity.visible) {
                    cancel(task.id)
                    post(task, quiet = false, settings = settings)
                }
            }, 2_000)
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
        if (!quiet) {
            // One line per reminder, so `adb logcat -s Daybook` shows why the card did or didn't open.
            Log.i(
                "Daybook",
                "reminder ${task.id}: fullScreen=$fullScreen (setting=${settings.fullScreenAlarms}, " +
                    "allowed=${Channels.canUseFullScreen(context)}, channelOk=${Channels.reminderChannelOk(context)})",
            )
        }
        val today = java.time.LocalDate.now()
        val now = System.currentTimeMillis()
        val stage = ReminderPlan.stage(task, now)
        val whenText = listOfNotNull(
            ReminderPlan.startsIn(task, now),
            task.date?.takeIf { it != today }?.let { app.daybook.ui.common.Fmt.relative(it, today) },
            task.time?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
        ).joinToString(" · ")

        // Tapping the notification shows the reminder card (read-only, with Done / Snooze / Tomorrow),
        // not the task editor. The same intent is the full-screen intent below.
        val open = PendingIntent.getActivity(
            context, notificationId(task.id),
            AlarmActivity.intent(context, task.id),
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

        if (fullScreen) builder.setFullScreenIntent(open, true)
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(notificationId(task.id), builder.build())
    }

    private fun isInUse(): Boolean {
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    private val main = Handler(Looper.getMainLooper())

    fun cancel(taskId: Long) = NotificationManagerCompat.from(context).cancel(notificationId(taskId))
}

/**
 * Opens the reminder card (or the focus card) over whatever app is in use. Since Android 15, "Display over other apps"
 * only allows starting a screen from the background while one of the app's overlay windows is
 * visible, so a 1-pixel invisible window is shown for a moment around the launch.
 */
internal object OverApps {
    private val main = Handler(Looper.getMainLooper())

    fun start(context: Context, intent: Intent) = main.post {
        val app = context.applicationContext
        val wm = app.getSystemService(WindowManager::class.java)
        val view = View(app)
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        // Give the window a moment to be on screen before launching.
        main.postDelayed({
            runCatching { app.startActivity(intent) }
            if (added) main.postDelayed({ runCatching { wm.removeView(view) } }, 1_500)
        }, if (added) 250 else 0)
    }
}
