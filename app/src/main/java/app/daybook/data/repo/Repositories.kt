package app.daybook.data.repo

import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.DayTotal
import app.daybook.data.model.FocusSession
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.data.model.TaskTotal
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * The only way screens and services touch task data. Room implements it today; a sync server
 * or an MCP-backed implementation can be dropped in later without changing the UI.
 */
interface TaskRepository {
    fun observeOn(date: LocalDate): Flow<List<Task>>
    fun observeOverdue(today: LocalDate): Flow<List<Task>>
    fun observeRange(start: LocalDate, endInclusive: LocalDate): Flow<List<Task>>
    fun observeByList(listId: Long): Flow<List<Task>>
    fun observeOpen(): Flow<List<Task>>
    fun observe(id: Long): Flow<Task?>
    suspend fun get(id: Long): Task?
    suspend fun openWithReminders(): List<Task>
    suspend fun openTimed(): List<Task>
    suspend fun openUpTo(today: LocalDate): List<Task>
    suspend fun upsert(task: Task): Long
    suspend fun setGoogleEventId(id: Long, eventId: String?)
    /** Saves a manual order: tasks get positions 0..n in the given order. */
    suspend fun setOrder(ids: List<Long>)
    suspend fun delete(id: Long)

    fun observeLists(): Flow<List<TaskList>>
    suspend fun lists(): List<TaskList>
    suspend fun setListOrder(ids: List<Long>)
    suspend fun upsertList(list: TaskList): Long
    /** Deletes a list and moves its tasks to [moveTasksTo]. */
    suspend fun deleteList(id: Long, moveTasksTo: Long)

    suspend fun allTasks(): List<Task>
    suspend fun replaceAll(lists: List<TaskList>, tasks: List<Task>)
}

interface FocusRepository {
    suspend fun record(session: FocusSession)
    fun observeDayTotals(fromDay: LocalDate): Flow<List<DayTotal>>
    fun observeTaskTotals(fromDay: LocalDate): Flow<List<TaskTotal>>
    suspend fun all(): List<FocusSession>
    suspend fun replaceAll(sessions: List<FocusSession>)
}

/** Read-only external calendar events (Google Calendar today). */
interface EventRepository {
    fun observeRange(startMillis: Long, endMillis: Long): Flow<List<CalendarEvent>>
    suspend fun replaceAll(events: List<CalendarEvent>)
    suspend fun clear()
}
