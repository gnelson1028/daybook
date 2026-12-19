package app.daybook.domain

import app.daybook.data.model.Subtask
import app.daybook.data.model.Task
import app.daybook.data.model.TaskStatus
import app.daybook.data.repo.TaskRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Side effects that follow every task change: alarms, calendar push, widget refresh. */
interface TaskEffects {
    suspend fun onChanged(task: Task)
    suspend fun onDeleted(task: Task)
    suspend fun onReordered() {}
}

/** All task mutations go through here so reminders, sync and the widget stay consistent. */
class TaskService(
    private val repo: TaskRepository,
    private val effects: TaskEffects,
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    suspend fun save(task: Task): Long {
        val prev = if (task.id != 0L) repo.get(task.id) else null
        // A date or time changed by hand clears any snooze (and forgets where a snooze moved it from).
        val clean = (
            if (prev != null && (prev.dueDate != task.dueDate || prev.dueTime != task.dueTime)) {
                task.copy(snoozedUntil = null, originalDate = null, originalTime = null)
            } else task
        ).copy(googleEventId = task.googleEventId ?: prev?.googleEventId)
        val id = repo.upsert(clean)
        repo.get(id)?.let { effects.onChanged(it) }
        return id
    }

    suspend fun complete(id: Long) = finish(id, TaskStatus.DONE)

    suspend fun wontDo(id: Long) = finish(id, TaskStatus.WONT_DO)

    private suspend fun finish(id: Long, status: TaskStatus) {
        val task = repo.get(id) ?: return
        if (!task.isOpen) return
        spawnNext(task)
        val done = task.copy(status = status, completedAt = System.currentTimeMillis(), snoozedUntil = null)
        repo.upsert(done)
        effects.onChanged(done)
    }

    private suspend fun spawnNext(task: Task) {
        // A snoozed repeat goes back to its usual day and time.
        val date = task.originalDate?.let(LocalDate::ofEpochDay) ?: task.date ?: return
        val next = Recurrence.nextAfter(date, task.repeat, today().minusDays(1)) ?: return
        val copy = task.copy(
            id = 0,
            dueDate = next.toEpochDay(),
            dueTime = if (task.originalDate != null || task.originalTime != null) task.originalTime else task.dueTime,
            originalDate = null,
            originalTime = null,
            status = TaskStatus.OPEN,
            completedAt = null,
            snoozedUntil = null,
            googleEventId = null,
            subtasks = task.subtasks.map { it.copy(done = false) },
            createdAt = System.currentTimeMillis(),
        )
        val newId = repo.upsert(copy)
        repo.get(newId)?.let { effects.onChanged(it) }
    }

    suspend fun reopen(id: Long) {
        val task = repo.get(id) ?: return
        val open = task.copy(status = TaskStatus.OPEN, completedAt = null)
        repo.upsert(open)
        effects.onChanged(open)
    }

    suspend fun moveToTomorrow(id: Long) = moveTo(id, today().plusDays(1))

    suspend fun moveTo(id: Long, date: LocalDate) {
        val task = repo.get(id) ?: return
        // After a snooze moved it, "Tomorrow" means tomorrow at its usual time.
        val time = if (task.originalDate != null || task.originalTime != null) task.originalTime else task.dueTime
        save(task.copy(dueDate = date.toEpochDay(), dueTime = time, snoozedUntil = null, status = TaskStatus.OPEN, completedAt = null))
    }

    suspend fun snooze(id: Long, minutes: Int = 10) = snoozeUntil(id, System.currentTimeMillis() + minutes * 60_000L)

    /**
     * Remind again at [at] (epoch millis), e.g. "remind me at 2 PM". Snoozing past the task's start
     * moves the task itself to that time (so the calendar shows it there); snoozing an early heads-up
     * reminder (still before the start) only reminds again.
     */
    suspend fun snoozeUntil(id: Long, at: Long, zone: ZoneId = ZoneId.systemDefault()) {
        val task = repo.get(id) ?: return
        val snoozed = snoozedTask(task, at, zone)
        repo.upsert(snoozed)
        effects.onChanged(snoozed)
    }

    companion object {
        fun snoozedTask(task: Task, at: Long, zone: ZoneId = ZoneId.systemDefault()): Task {
            val start = task.startMillis(zone)
            if (start == null || at <= start) return task.copy(snoozedUntil = at)
            val moved = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()
            val first = task.originalDate == null && task.originalTime == null
            return task.copy(
                dueDate = moved.toLocalDate().toEpochDay(),
                dueTime = moved.hour * 60 + moved.minute,
                originalDate = if (first) task.dueDate else task.originalDate,
                originalTime = if (first) task.dueTime else task.originalTime,
                snoozedUntil = at,
            )
        }
    }

    suspend fun toggleSubtask(id: Long, index: Int) {
        val task = repo.get(id) ?: return
        val subs = task.subtasks.toMutableList()
        if (index !in subs.indices) return
        subs[index] = subs[index].copy(done = !subs[index].done)
        repo.upsert(task.copy(subtasks = subs))
    }

    /** The editor's checklist, saved as soon as an item is ticked (no Save needed). */
    suspend fun setSubtasks(id: Long, subtasks: List<Subtask>) {
        val task = repo.get(id) ?: return
        if (task.subtasks == subtasks) return
        repo.upsert(task.copy(subtasks = subtasks))
        repo.get(id)?.let { effects.onChanged(it) }
    }

    /** Drag-to-reorder: the first id is the highest priority. */
    suspend fun reorder(ids: List<Long>) {
        repo.setOrder(ids)
        effects.onReordered()
    }

    suspend fun delete(id: Long) {
        val task = repo.get(id) ?: return
        repo.delete(id)
        effects.onDeleted(task)
    }
}
