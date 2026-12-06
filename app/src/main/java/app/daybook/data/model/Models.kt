package app.daybook.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

enum class TaskStatus { OPEN, DONE, WONT_DO }

enum class RepeatType { NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY, CUSTOM }

enum class RepeatUnit { DAY, WEEK, MONTH, YEAR }

@Serializable
data class Subtask(val text: String, val done: Boolean = false)

@Serializable
data class Repeat(
    val type: RepeatType = RepeatType.NONE,
    val interval: Int = 1,
    val unit: RepeatUnit = RepeatUnit.WEEK,
    /** Bit mask, Monday = bit 0 ... Sunday = bit 6. Used by CUSTOM weekly repeats. */
    val weekdays: Int = 0,
) {
    val isRepeating get() = type != RepeatType.NONE
}

@Serializable
@Entity(
    tableName = "tasks",
    indices = [Index("dueDate"), Index("listId"), Index("status")],
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    /** Epoch day. */
    val dueDate: Long? = null,
    /** Minute of day. */
    val dueTime: Int? = null,
    val durationMinutes: Int = 30,
    val listId: Long = 1,
    val status: TaskStatus = TaskStatus.OPEN,
    val completedAt: Long? = null,
    val repeatType: RepeatType = RepeatType.NONE,
    val repeatInterval: Int = 1,
    val repeatUnit: RepeatUnit = RepeatUnit.WEEK,
    val repeatWeekdays: Int = 0,
    val subtasks: List<Subtask> = emptyList(),
    /** Legacy on/off flag from schema v1–2; [reminderDays] replaces it. */
    val reminder: Boolean = true,
    /** Days before the due date to remind; 0 = on the day, null = no reminder. */
    val reminderDays: Int? = null,
    val snoozedUntil: Long? = null,
    val googleEventId: String? = null,
    /** Manual order (priority) set by dragging; null = after ordered tasks, by time. */
    val position: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val date: LocalDate? get() = dueDate?.let(LocalDate::ofEpochDay)
    val time: LocalTime? get() = dueTime?.let { LocalTime.of(it / 60, it % 60) }
    val repeat: Repeat get() = Repeat(repeatType, repeatInterval, repeatUnit, repeatWeekdays)
    val isOpen get() = status == TaskStatus.OPEN

    /** When the reminder fires: the task's time (or 9:00 without one), [reminderDays] days early. */
    fun reminderMillis(zone: ZoneId = ZoneId.systemDefault()): Long? {
        val days = reminderDays ?: return null
        val d = date ?: return null
        return d.minusDays(days.toLong()).atTime(time ?: DEFAULT_REMINDER_TIME).atZone(zone).toInstant().toEpochMilli()
    }

    companion object {
        val DEFAULT_REMINDER_TIME: LocalTime = LocalTime.of(9, 0)
    }

    fun startDateTime(): LocalDateTime? {
        val d = date ?: return null
        val t = time ?: return null
        return d.atTime(t)
    }

    fun startMillis(zone: ZoneId = ZoneId.systemDefault()): Long? =
        startDateTime()?.atZone(zone)?.toInstant()?.toEpochMilli()

    fun withRepeat(r: Repeat) = copy(
        repeatType = r.type, repeatInterval = r.interval, repeatUnit = r.unit, repeatWeekdays = r.weekdays,
    )
}

@Serializable
@Entity(tableName = "lists")
data class TaskList(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int = 0,
    val sortOrder: Int = 0,
)

@Serializable
@Entity(tableName = "focus_sessions", indices = [Index("day"), Index("taskId")])
data class FocusSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long? = null,
    val kind: String = "POMO",
    val startedAt: Long,
    val seconds: Long,
    /** Epoch day the session started on. */
    val day: Long,
)

/** A read-only Google Calendar event cached on the device. */
@Entity(tableName = "calendar_events", indices = [Index("startMillis")])
data class CalendarEvent(
    @PrimaryKey val key: String,
    val calendarId: String,
    val eventId: String,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val color: Int? = null,
)

/** Per-day totals used by the focus screen. */
data class DayTotal(val day: Long, val seconds: Long)

data class TaskTotal(val taskId: Long?, val title: String?, val seconds: Long)
