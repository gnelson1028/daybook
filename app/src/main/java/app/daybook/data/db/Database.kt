package app.daybook.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.DayTotal
import app.daybook.data.model.FocusSession
import app.daybook.data.model.Subtask
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.data.model.TaskTotal
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun subtasksToString(list: List<Subtask>): String = json.encodeToString(list)

    @TypeConverter
    fun stringToSubtasks(value: String): List<Subtask> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)

    @TypeConverter
    fun intsToString(list: List<Int>): String = json.encodeToString(list)

    @TypeConverter
    fun stringToInts(value: String): List<Int> =
        if (value.isBlank()) emptyList() else runCatching { json.decodeFromString<List<Int>>(value) }.getOrDefault(emptyList())
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE dueDate = :day ORDER BY position IS NULL, position, dueTime IS NULL, dueTime, id")
    fun observeOn(day: Long): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE status = 'OPEN' AND dueDate < :today ORDER BY position IS NULL, position, dueDate, dueTime")
    fun observeOverdue(today: Long): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE dueDate BETWEEN :start AND :end ORDER BY dueDate, dueTime IS NULL, dueTime")
    fun observeRange(start: Long, end: Long): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE listId = :listId ORDER BY status, dueDate IS NULL, dueDate, position IS NULL, position, dueTime")
    fun observeByList(listId: Long): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE status = 'OPEN' ORDER BY dueDate IS NULL, dueDate, dueTime")
    fun observeOpen(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observe(id: Long): Flow<Task?>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): Task?

    @Query("SELECT * FROM tasks WHERE status = 'OPEN' AND (reminders != '[]' OR constant = 1 OR snoozedUntil IS NOT NULL)")
    suspend fun openWithReminders(): List<Task>

    @Query("SELECT * FROM tasks WHERE status = 'OPEN' AND dueDate IS NOT NULL AND dueTime IS NOT NULL")
    suspend fun openTimed(): List<Task>

    @Query("SELECT * FROM tasks WHERE status = 'OPEN' AND (dueDate <= :today) ORDER BY dueDate < :today DESC, position IS NULL, position, dueTime IS NULL, dueTime")
    suspend fun openUpTo(today: Long): List<Task>

    @Query("SELECT * FROM tasks")
    suspend fun all(): List<Task>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: Task): Long

    @Upsert
    suspend fun upsert(task: Task): Long

    @Query("UPDATE tasks SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Long)

    @Transaction
    suspend fun setOrder(ids: List<Long>) {
        ids.forEachIndexed { i, id -> setPosition(id, i.toLong()) }
    }

    @Query("UPDATE tasks SET googleEventId = :eventId WHERE id = :id")
    suspend fun setEventId(id: Long, eventId: String?)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE tasks SET listId = :to WHERE listId = :from")
    suspend fun moveList(from: Long, to: Long)

    @Query("DELETE FROM tasks")
    suspend fun clear()
}

@Dao
interface ListDao {
    @Query("SELECT * FROM lists ORDER BY sortOrder, id")
    fun observe(): Flow<List<TaskList>>

    @Query("SELECT * FROM lists ORDER BY sortOrder, id")
    suspend fun all(): List<TaskList>

    @Upsert
    suspend fun upsert(list: TaskList): Long

    @Query("UPDATE lists SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Int)

    @Transaction
    suspend fun setOrder(ids: List<Long>) {
        ids.forEachIndexed { i, id -> setSortOrder(id, i) }
    }

    @Query("DELETE FROM lists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM lists")
    suspend fun clear()
}

@Dao
interface FocusDao {
    @Insert
    suspend fun insert(session: FocusSession): Long

    @Query("SELECT * FROM focus_sessions")
    suspend fun all(): List<FocusSession>

    @Query("SELECT day, SUM(seconds) AS seconds FROM focus_sessions WHERE day >= :fromDay GROUP BY day ORDER BY day")
    fun observeDayTotals(fromDay: Long): Flow<List<DayTotal>>

    @Query(
        """SELECT f.taskId AS taskId, t.title AS title, SUM(f.seconds) AS seconds
           FROM focus_sessions f LEFT JOIN tasks t ON t.id = f.taskId
           WHERE f.day >= :fromDay GROUP BY f.taskId ORDER BY seconds DESC""",
    )
    fun observeTaskTotals(fromDay: Long): Flow<List<TaskTotal>>

    @Query("DELETE FROM focus_sessions")
    suspend fun clear()
}

@Dao
interface EventDao {
    @Query("SELECT * FROM calendar_events WHERE endMillis > :start AND startMillis < :end ORDER BY allDay DESC, startMillis")
    fun observeRange(start: Long, end: Long): Flow<List<CalendarEvent>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<CalendarEvent>)

    @Query("DELETE FROM calendar_events")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(events: List<CalendarEvent>) {
        clear()
        insertAll(events)
    }
}

@Database(
    entities = [Task::class, TaskList::class, FocusSession::class, CalendarEvent::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@TypeConverters(Converters::class)
abstract class DaybookDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun lists(): ListDao
    abstract fun focus(): FocusDao
    abstract fun events(): EventDao

    companion object {
        /** v3: per-task reminder offset; existing timed tasks with reminders keep an on-the-day reminder. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderDays INTEGER")
                db.execSQL("UPDATE tasks SET reminderDays = 0 WHERE reminder = 1 AND dueTime IS NOT NULL")
            }
        }

        /** v4: several reminders per task (minutes before), constant reminders, and where a snooze moved it from. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminders TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE tasks ADD COLUMN constant INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN originalDate INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN originalTime INTEGER")
                // "On the day" was "at the task's time"; "N days early" becomes N × 1440 minutes.
                db.execSQL("UPDATE tasks SET reminders = '[' || (reminderDays * 1440) || ']' WHERE reminderDays IS NOT NULL")
            }
        }

        fun build(context: Context): DaybookDatabase =
            Room.databaseBuilder(context, DaybookDatabase::class.java, "daybook.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("INSERT INTO lists (id, name, color, sortOrder) VALUES (1, 'Personal', 0, 0)")
                        db.execSQL("INSERT INTO lists (id, name, color, sortOrder) VALUES (2, 'Work', 1, 1)")
                        db.execSQL("INSERT INTO lists (id, name, color, sortOrder) VALUES (3, 'Projects', 2, 2)")
                    }
                })
                .build()
    }
}
