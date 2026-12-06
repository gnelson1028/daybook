package app.daybook.ui.ai

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.daybook.AppContainer
import app.daybook.ai.AiCaptureSession
import app.daybook.ai.AiException
import app.daybook.ai.AiTurn
import app.daybook.ai.CaptureInput
import app.daybook.ai.DraftTask
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.domain.Recurrence
import app.daybook.ui.common.Dot
import app.daybook.ui.common.Fmt
import app.daybook.ui.editor.TaskEditorSheet
import app.daybook.ui.theme.listColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDate

data class ChatLine(val fromUser: Boolean, val text: String)

/** State holder for one AI capture: conversation, follow-up questions, and the draft review. */
class CaptureController(private val c: AppContainer, private val scope: CoroutineScope) {
    var lines by mutableStateOf(listOf<ChatLine>()); private set
    var working by mutableStateOf(false); private set
    var awaitingAnswer by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var drafts by mutableStateOf<List<DraftTask>?>(null)
    var active by mutableStateOf(false); private set

    private var session: AiCaptureSession? = null
    private var job: Job? = null

    fun start(input: CaptureInput, preview: String) {
        reset()
        active = true
        lines = listOf(ChatLine(true, preview))
        launchTurn {
            val lists = c.tasks.lists().map { it.name }
            val s = c.ai.newSession(lists)
            session = s
            s.start(input)
        }
    }

    fun answer(text: String) {
        val s = session ?: return
        lines = lines + ChatLine(true, text)
        awaitingAnswer = false
        launchTurn { s.answer(text) }
    }

    private fun launchTurn(block: suspend () -> AiTurn) {
        error = null
        working = true
        job = scope.launch {
            try {
                when (val turn = withContext(Dispatchers.IO) { block() }) {
                    is AiTurn.Question -> { lines = lines + ChatLine(false, turn.text); awaitingAnswer = true }
                    is AiTurn.Tasks -> {
                        if (turn.tasks.isEmpty()) {
                            lines = lines + ChatLine(false, "No tasks found.")
                        } else drafts = turn.tasks
                    }
                }
            } catch (e: AiException) {
                error = e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                working = false
            }
        }
    }

    fun close() { job?.cancel(); reset() }

    private fun reset() {
        session = null; lines = emptyList(); working = false; awaitingAnswer = false
        error = null; drafts = null; active = false
    }

    suspend fun saveAll(tasks: List<DraftTask>, lists: List<TaskList>) {
        val default = lists.firstOrNull()?.id ?: 1L
        tasks.forEach { d ->
            c.taskService.save(d.toTask(lists, default))
        }
        close()
    }
}

fun DraftTask.toTask(lists: List<TaskList>, default: Long) = Task(
    title = title,
    dueDate = date?.toEpochDay(),
    dueTime = time?.let { it.hour * 60 + it.minute },
    notes = notes,
    listId = list?.let { n -> lists.firstOrNull { it.name.equals(n, true) }?.id } ?: default,
    subtasks = subtasks.map { app.daybook.data.model.Subtask(it) },
    reminderDays = if (time != null) 0 else null,
).withRepeat(repeat)

fun Task.toDraft(lists: List<TaskList>) = DraftTask(
    title = title, date = date, time = time, notes = notes,
    list = lists.firstOrNull { it.id == listId }?.name, repeat = repeat, subtasks = subtasks.map { it.text },
)

/** Small chat sheet shown while Claude/Gemini works and asks follow-up questions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureChatSheet(ctrl: CaptureController) {
    if (!ctrl.active || ctrl.drafts != null) return
    var reply by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = { ctrl.close() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Capture", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { ctrl.close() }) { Icon(Icons.Rounded.Close, "Close") }
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ctrl.lines.forEach { line -> Bubble(line) }
            }
            if (ctrl.working) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ctrl.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (ctrl.awaitingAnswer) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = reply, onValueChange = { reply = it },
                        modifier = Modifier.weight(1f), placeholder = { Text("Reply") }, maxLines = 4,
                    )
                    IconButton(onClick = { if (reply.isNotBlank()) { ctrl.answer(reply.trim()); reply = "" } }) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Bubble(line: ChatLine) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
        Text(
            line.text,
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp))
                .background(if (line.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 8, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Every task the model found, editable and removable, before anything is saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureReview(ctrl: CaptureController, lists: List<TaskList>, today: LocalDate, scope: CoroutineScope) {
    val drafts = ctrl.drafts ?: return
    var editing by remember { mutableStateOf<Int?>(null) }
    Dialog(onDismissRequest = { ctrl.close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { ctrl.close() }) { Icon(Icons.Rounded.Close, "Discard") }
                    Text("${drafts.size} tasks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                LazyColumn(
                    Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(drafts) { i, d ->
                        val l = lists.firstOrNull { it.name.equals(d.list, true) } ?: lists.firstOrNull()
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable { editing = i }
                                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(d.title, style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.height(4.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Meta(Icons.Rounded.Event, d.date?.let { Fmt.relative(it, today) } ?: "No date", warn = d.date == null)
                                    d.time?.let { Meta(Icons.Rounded.Schedule, Fmt.time(it)) }
                                    if (d.repeat.isRepeating) Meta(Icons.Rounded.Repeat, Recurrence.label(d.repeat))
                                    if (l != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                        Dot(listColor(l.color), 7.dp); Spacer(Modifier.width(4.dp))
                                        Text(l.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (d.subtasks.isNotEmpty()) Text("☐ ${d.subtasks.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (d.notes.isNotBlank()) {
                                    Text(d.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = { ctrl.drafts = drafts.filterIndexed { j, _ -> j != i }.ifEmpty { null }.also { if (it == null) ctrl.close() } }) {
                                Icon(Icons.Rounded.Close, "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { ctrl.close() }) { Text("Discard") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { scope.launch { ctrl.saveAll(drafts, lists) } }) { Text("Save ${drafts.size}") }
                }
            }
        }
        editing?.let { i ->
            val d = drafts.getOrNull(i)
            if (d != null) {
                TaskEditorSheet(
                    initial = d.toTask(lists, lists.firstOrNull()?.id ?: 1),
                    lists = lists,
                    today = today,
                    onSave = { t ->
                        ctrl.drafts = drafts.toMutableList().also { it[i] = t.toDraft(lists) }
                        editing = null
                    },
                    onDelete = null,
                    onDismiss = { editing = null },
                )
            }
        }
    }
}

@Composable
private fun Meta(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, warn: Boolean = false) {
    val color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Spacer(Modifier.width(3.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** Loads a photo, downsizes it to at most 1568px on the long edge, and encodes it as JPEG. */
suspend fun loadJpeg(resolver: ContentResolver, uri: Uri, maxEdge: Int = 1568): ByteArray = withContext(Dispatchers.IO) {
    val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = maxEdge.toFloat() / maxOf(w, h)
            if (scale < 1f) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val raw = resolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
        }
        val scale = maxEdge.toFloat() / maxOf(raw.width, raw.height)
        if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true) else raw
    }
    ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        out.toByteArray()
    }
}
