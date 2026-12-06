package app.daybook.google

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.daybook.container
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.Task
import app.daybook.data.model.TaskStatus
import app.daybook.data.prefs.SettingsStore
import app.daybook.data.repo.EventRepository
import app.daybook.data.repo.TaskRepository
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Pushes timed tasks to a "Tasks" Google calendar and caches events from the chosen calendars. */
class CalendarSync(
    private val context: Context,
    private val settings: SettingsStore,
    private val tasks: TaskRepository,
    private val events: EventRepository,
    private val auth: GoogleAuth,
    private val api: CalendarApi,
) {
    private val wm get() = WorkManager.getInstance(context)
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun enqueuePush(taskId: Long) {
        val req = OneTimeWorkRequestBuilder<CalendarWorker>()
            .setConstraints(net)
            .setInputData(workDataOf(CalendarWorker.MODE to "push", CalendarWorker.TASK_ID to taskId))
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork("gcal-push-$taskId", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    fun enqueueDelete(eventId: String) {
        val req = OneTimeWorkRequestBuilder<CalendarWorker>()
            .setConstraints(net)
            .setInputData(workDataOf(CalendarWorker.MODE to "delete", CalendarWorker.EVENT_ID to eventId))
            .build()
        wm.enqueueUniqueWork("gcal-del-$eventId", ExistingWorkPolicy.KEEP, req)
    }

    fun enqueueRefresh() {
        val req = OneTimeWorkRequestBuilder<CalendarWorker>()
            .setConstraints(net)
            .setInputData(workDataOf(CalendarWorker.MODE to "refresh"))
            .build()
        wm.enqueueUniqueWork("gcal-refresh", ExistingWorkPolicy.REPLACE, req)
    }

    fun setPeriodic(enabled: Boolean) {
        if (!enabled) { wm.cancelUniqueWork("gcal-periodic"); return }
        val req = PeriodicWorkRequestBuilder<CalendarWorker>(1, TimeUnit.HOURS)
            .setConstraints(net)
            .setInputData(workDataOf(CalendarWorker.MODE to "refresh"))
            .build()
        wm.enqueueUniquePeriodicWork("gcal-periodic", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Pushes every open timed task, e.g. right after sync is turned on. */
    suspend fun pushAll() {
        tasks.openWithReminders().forEach { enqueuePush(it.id) }
    }

    suspend fun calendars(): List<GCalendar> {
        val token = auth.token() ?: error("Google access not granted")
        return api.calendars(token)
    }

    // --- worker bodies -------------------------------------------------------------------

    private suspend fun tasksCalendar(token: String): String {
        settings.current().googleTasksCalendarId?.let { return it }
        val existing = api.calendars(token).firstOrNull { it.name == TASKS_CALENDAR }?.id
        val id = existing ?: api.createCalendar(token, TASKS_CALENDAR, ZoneId.systemDefault().id)
        settings.setGoogleTasksCalendar(id)
        return id
    }

    internal suspend fun push(taskId: Long) {
        if (!settings.current().googleSync) return
        val task = tasks.get(taskId) ?: return
        val token = auth.token() ?: error("Google access not granted")
        val cal = tasksCalendar(token)
        val wanted = task.dueDate != null && task.dueTime != null && task.status != TaskStatus.WONT_DO
        val existing = task.googleEventId
        if (!wanted) {
            if (existing != null) {
                api.deleteEvent(token, cal, existing)
                tasks.setGoogleEventId(task.id, null)
            }
            return
        }
        val body = eventBody(task)
        if (existing == null) {
            tasks.setGoogleEventId(task.id, api.insertEvent(token, cal, body))
        } else {
            try {
                api.patchEvent(token, cal, existing, body)
            } catch (e: HttpException) {
                if (e.code == 404 || e.code == 410) tasks.setGoogleEventId(task.id, api.insertEvent(token, cal, body)) else throw e
            }
        }
    }

    internal suspend fun delete(eventId: String) {
        val s = settings.current()
        if (!s.googleSync) return
        val cal = s.googleTasksCalendarId ?: return
        val token = auth.token() ?: error("Google access not granted")
        api.deleteEvent(token, cal, eventId)
    }

    internal suspend fun refresh() {
        val s = settings.current()
        if (!s.googleSync) { events.clear(); return }
        val token = auth.token() ?: error("Google access not granted")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        val min = today.minusDays(62).atStartOfDay(zone).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val max = today.plusDays(400).atStartOfDay(zone).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val calendars = api.calendars(token).associateBy { it.id }
        val shown = s.googleShownCalendars.filter { it != s.googleTasksCalendarId && it in calendars }
        val all = mutableListOf<CalendarEvent>()
        for (calId in shown) {
            val color = calendars[calId]?.color?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
            api.events(token, calId, min, max).forEach { e ->
                val start = parse(e.start, e.allDay, zone)
                val end = parse(e.end, e.allDay, zone)
                all += CalendarEvent(
                    key = "$calId/${e.id}", calendarId = calId, eventId = e.id, title = e.title,
                    startMillis = start, endMillis = end, allDay = e.allDay, color = color,
                )
            }
        }
        events.replaceAll(all)
    }

    private fun parse(value: String, allDay: Boolean, zone: ZoneId): Long =
        if (allDay) LocalDate.parse(value).atStartOfDay(zone).toInstant().toEpochMilli()
        else OffsetDateTime.parse(value).toInstant().toEpochMilli()

    private fun eventBody(task: Task): String {
        val zone = ZoneId.systemDefault()
        val start = task.startDateTime()!!
        val end = start.plusMinutes(task.durationMinutes.toLong().coerceAtLeast(5))
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME
        val obj = buildJsonObject {
            put("summary", (if (task.status == TaskStatus.DONE) "✓ " else "") + task.title)
            put("description", task.notes)
            putJsonObject("start") { put("dateTime", start.format(fmt)); put("timeZone", zone.id) }
            putJsonObject("end") { put("dateTime", end.format(fmt)); put("timeZone", zone.id) }
            putJsonObject("reminders") { put("useDefault", false) }
            putJsonObject("extendedProperties") {
                putJsonObject("private") { put("daybookTaskId", task.id.toString()) }
            }
        }
        return obj.toString()
    }

    companion object {
        const val TASKS_CALENDAR = "Tasks"
    }
}

class CalendarWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = applicationContext.container.calendarSync
        return try {
            when (inputData.getString(MODE)) {
                "push" -> sync.push(inputData.getLong(TASK_ID, -1))
                "delete" -> sync.delete(inputData.getString(EVENT_ID) ?: return Result.success())
                "refresh" -> sync.refresh()
            }
            Result.success()
        } catch (e: HttpException) {
            if (e.code in 500..599 || e.code == 429) Result.retry() else Result.failure()
        } catch (e: java.io.IOException) {
            Result.retry()
        } catch (e: IllegalStateException) {
            Result.failure()
        }
    }

    companion object {
        const val MODE = "mode"
        const val TASK_ID = "task_id"
        const val EVENT_ID = "event_id"
    }
}
