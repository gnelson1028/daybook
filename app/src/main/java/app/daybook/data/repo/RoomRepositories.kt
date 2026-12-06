package app.daybook.data.repo

import androidx.room.withTransaction
import app.daybook.data.db.DaybookDatabase
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.FocusSession
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import java.time.LocalDate

class RoomTaskRepository(private val db: DaybookDatabase) : TaskRepository {
    private val tasks = db.tasks()
    private val lists = db.lists()

    override fun observeOn(date: LocalDate) = tasks.observeOn(date.toEpochDay())
    override fun observeOverdue(today: LocalDate) = tasks.observeOverdue(today.toEpochDay())
    override fun observeRange(start: LocalDate, endInclusive: LocalDate) =
        tasks.observeRange(start.toEpochDay(), endInclusive.toEpochDay())
    override fun observeByList(listId: Long) = tasks.observeByList(listId)
    override fun observeOpen() = tasks.observeOpen()
    override fun observe(id: Long) = tasks.observe(id)
    override suspend fun get(id: Long) = tasks.get(id)
    override suspend fun openWithReminders() = tasks.openWithReminders()
    override suspend fun openTimed() = tasks.openTimed()
    override suspend fun openUpTo(today: LocalDate) = tasks.openUpTo(today.toEpochDay())
    override suspend fun upsert(task: Task): Long {
        val stamped = task.copy(updatedAt = System.currentTimeMillis())
        return if (task.id == 0L) tasks.insert(stamped) else { tasks.upsert(stamped); task.id }
    }
    override suspend fun setGoogleEventId(id: Long, eventId: String?) = tasks.setEventId(id, eventId)
    override suspend fun setOrder(ids: List<Long>) = tasks.setOrder(ids)
    override suspend fun delete(id: Long) = tasks.delete(id)

    override fun observeLists() = lists.observe()
    override suspend fun lists() = lists.all()
    override suspend fun setListOrder(ids: List<Long>) = lists.setOrder(ids)
    override suspend fun upsertList(list: TaskList) = lists.upsert(list)
    override suspend fun deleteList(id: Long, moveTasksTo: Long) {
        db.withTransaction {
            tasks.moveList(id, moveTasksTo)
            lists.delete(id)
        }
    }

    override suspend fun allTasks() = tasks.all()
    override suspend fun replaceAll(lists: List<TaskList>, tasks: List<Task>) {
        db.withTransaction {
            this.tasks.clear()
            this.lists.clear()
            lists.forEach { this.lists.upsert(it) }
            tasks.forEach { this.tasks.insert(it) }
        }
    }
}

class RoomFocusRepository(private val db: DaybookDatabase) : FocusRepository {
    override suspend fun record(session: FocusSession) { db.focus().insert(session) }
    override fun observeDayTotals(fromDay: LocalDate) = db.focus().observeDayTotals(fromDay.toEpochDay())
    override fun observeTaskTotals(fromDay: LocalDate) = db.focus().observeTaskTotals(fromDay.toEpochDay())
    override suspend fun all() = db.focus().all()
    override suspend fun replaceAll(sessions: List<FocusSession>) {
        db.withTransaction {
            db.focus().clear()
            sessions.forEach { db.focus().insert(it) }
        }
    }
}

class RoomEventRepository(private val db: DaybookDatabase) : EventRepository {
    override fun observeRange(startMillis: Long, endMillis: Long) = db.events().observeRange(startMillis, endMillis)
    override suspend fun replaceAll(events: List<CalendarEvent>) = db.events().replaceAll(events)
    override suspend fun clear() = db.events().clear()
}
