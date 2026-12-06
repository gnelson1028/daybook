package app.daybook.data.backup

import android.content.ContentResolver
import android.net.Uri
import app.daybook.data.model.FocusSession
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.data.repo.FocusRepository
import app.daybook.data.repo.TaskRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Backup(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val lists: List<TaskList>,
    val tasks: List<Task>,
    val focusSessions: List<FocusSession> = emptyList(),
)

class BackupManager(
    private val tasks: TaskRepository,
    private val focus: FocusRepository,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(resolver: ContentResolver, uri: Uri) = withContext(Dispatchers.IO) {
        val backup = Backup(lists = tasks.lists(), tasks = tasks.allTasks(), focusSessions = focus.all())
        resolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(json.encodeToString(backup)) }
        backup.tasks.size
    }

    /** Replaces all local tasks, lists and focus sessions with the backup's contents. */
    suspend fun import(resolver: ContentResolver, uri: Uri): Int = withContext(Dispatchers.IO) {
        val text = resolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        val backup = json.decodeFromString<Backup>(text)
        require(backup.lists.isNotEmpty()) { "Backup has no lists" }
        tasks.replaceAll(backup.lists, backup.tasks)
        focus.replaceAll(backup.focusSessions)
        backup.tasks.size
    }
}
