package app.daybook

import android.app.Application
import android.content.Context
import app.daybook.ai.AiCaptureService
import app.daybook.data.backup.BackupManager
import app.daybook.data.db.DaybookDatabase
import app.daybook.data.model.Task
import app.daybook.data.prefs.SecretStore
import app.daybook.data.prefs.SettingsStore
import app.daybook.data.repo.EventRepository
import app.daybook.data.repo.FocusRepository
import app.daybook.data.repo.RoomEventRepository
import app.daybook.data.repo.RoomFocusRepository
import app.daybook.data.repo.RoomTaskRepository
import app.daybook.data.repo.TaskRepository
import app.daybook.domain.TaskEffects
import app.daybook.domain.TaskService
import app.daybook.focus.FocusTimer
import app.daybook.google.CalendarApi
import app.daybook.google.CalendarSync
import app.daybook.google.GoogleAuth
import app.daybook.reminders.AlarmScheduler
import app.daybook.reminders.Channels
import app.daybook.reminders.ReminderNotifier
import app.daybook.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class DaybookApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Channels.create(this)
        app.daybook.ui.ai.restoreNotificationSounds(this)
        container.scope.launch {
            container.rescheduleAll()
            if (container.settings.current().googleSync) container.calendarSync.enqueueRefresh()
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as DaybookApp).container

/** Hand-wired dependencies. Swap implementations here (e.g. a remote TaskRepository). */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val db = DaybookDatabase.build(context)
    val tasks: TaskRepository = RoomTaskRepository(db)
    val focusRepo: FocusRepository = RoomFocusRepository(db)
    val events: EventRepository = RoomEventRepository(db)

    val settings = SettingsStore(context)
    val secrets by lazy { SecretStore(context) }
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.MINUTES)
        .build()

    val alarms = AlarmScheduler(context)
    val notifier = ReminderNotifier(context)
    val googleAuth = GoogleAuth(context)
    val calendarSync = CalendarSync(context, settings, tasks, events, googleAuth, CalendarApi(http))
    val focusTimer = FocusTimer(context, focusRepo, settings, alarms)
    val backup = BackupManager(tasks, focusRepo)
    val ai by lazy { AiCaptureService(settings, secrets, http) }
    val updater = app.daybook.update.Updater(context, http)

    private val effects = object : TaskEffects {
        override suspend fun onChanged(task: Task) {
            if (task.isOpen) alarms.schedule(task, settings.current().nag) else {
                alarms.cancel(task.id)
                notifier.cancel(task.id)
            }
            if (task.isOpen && task.snoozedUntil == null) notifier.cancel(task.id)
            if (settings.current().googleSync) calendarSync.enqueuePush(task.id)
            TodayWidget.refresh(context)
        }

        override suspend fun onReordered() = TodayWidget.refresh(context)

        override suspend fun onDeleted(task: Task) {
            alarms.cancel(task.id)
            notifier.cancel(task.id)
            val eventId = task.googleEventId
            if (eventId != null && settings.current().googleSync) calendarSync.enqueueDelete(eventId)
            TodayWidget.refresh(context)
        }
    }

    val taskService = TaskService(tasks, effects)

    suspend fun rescheduleAll() {
        val nag = settings.current().nag
        tasks.openWithReminders().forEach { alarms.schedule(it, nag) }
        TodayWidget.refresh(context)
    }
}
