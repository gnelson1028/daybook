package app.daybook.ui.ai

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.material3.SuggestionChip
import androidx.compose.runtime.collectAsState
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
import app.daybook.data.model.ReminderDefaults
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

data class ChatLine(val fromUser: Boolean, val text: String, val options: List<String> = emptyList())

/** State holder for one AI capture: listening, the conversation, follow-up questions, and the result. */
class CaptureController(private val c: AppContainer, private val scope: CoroutineScope) {
    var lines by mutableStateOf(listOf<ChatLine>()); private set
    var working by mutableStateOf(false); private set
    var awaitingAnswer by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var drafts by mutableStateOf<List<DraftTask>?>(null)
    var active by mutableStateOf(false); private set
    /** Voice capture: recording the first message, before anything is sent. */
    var listening by mutableStateOf(false); private set

    /** Called after voice tasks were added directly, with their ids (for Undo). */
    var onSaved: (ids: List<Long>, tasks: List<DraftTask>) -> Unit = { _, _ -> }

    /** The user's settings (default reminders, times of day) for the review screen's editor. */
    val settings = c.settings.settings

    private var session: AiCaptureSession? = null
    private var job: Job? = null
    private var autoSave = false

    /** Opens the voice sheet; [send] is called with what was said. */
    fun startVoice() {
        reset()
        active = true
        listening = true
        autoSave = true
    }

    fun send(text: String) {
        listening = false
        if (text.isBlank()) { close(); return }
        begin(CaptureInput.Text(text), text, autoSave = true)
    }

    fun start(input: CaptureInput, preview: String) {
        reset()
        begin(input, preview, autoSave = false)
    }

    private fun begin(input: CaptureInput, preview: String, autoSave: Boolean) {
        active = true
        this.autoSave = autoSave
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
                    is AiTurn.Question -> { lines = lines + ChatLine(false, turn.text, turn.options); awaitingAnswer = true }
                    is AiTurn.Tasks -> when {
                        turn.tasks.isEmpty() -> {
                            lines = lines + ChatLine(false, "I didn't catch a task. What should I add?")
                            awaitingAnswer = true
                        }
                        autoSave -> {
                            val lists = c.tasks.lists()
                            val ids = save(turn.tasks, lists, c.settings.current().reminderDefaults)
                            val tasks = turn.tasks
                            close()
                            onSaved(ids, tasks)
                        }
                        else -> drafts = turn.tasks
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
        error = null; drafts = null; active = false; listening = false
    }

    private suspend fun save(tasks: List<DraftTask>, lists: List<TaskList>, defaults: ReminderDefaults): List<Long> {
        val default = lists.firstOrNull()?.id ?: 1L
        return tasks.map { d -> c.taskService.save(d.toTask(lists, default, defaults)) }
    }

    suspend fun saveAll(tasks: List<DraftTask>, lists: List<TaskList>) {
        save(tasks, lists, c.settings.current().reminderDefaults)
        close()
    }
}

/**
 * The user's words win for this task; anything they didn't mention comes from their default
 * reminders for the task's list. Like a task typed by hand, only a task with a time gets the
 * defaults; one with just a date is reminded only when asked.
 */
fun DraftTask.toTask(lists: List<TaskList>, default: Long, defaults: ReminderDefaults): Task {
    val listId = list?.let { n -> lists.firstOrNull { it.name.equals(n, true) }?.id } ?: default
    val preset = defaults.forList(listId)
    val off = noReminder || date == null
    return Task(
        title = title,
        dueDate = date?.toEpochDay(),
        dueTime = time?.let { it.hour * 60 + it.minute },
        notes = notes,
        listId = listId,
        subtasks = subtasks.map { app.daybook.data.model.Subtask(it) },
        reminders = when {
            off -> emptyList()
            reminders != null -> reminders
            time != null -> preset.reminders
            else -> emptyList()
        },
        constant = when {
            off -> false
            constant != null -> constant
            time != null -> preset.constant
            else -> false
        },
    ).withRepeat(repeat)
}

fun Task.toDraft(lists: List<TaskList>) = DraftTask(
    title = title, date = date, time = time, notes = notes,
    list = lists.firstOrNull { it.id == listId }?.name, repeat = repeat, subtasks = subtasks.map { it.text },
    reminders = reminders, constant = constant, noReminder = !hasReminder,
)

/**
 * The capture sheet: records your voice with a live transcript, then adds the tasks.
 * It only turns into a chat when the AI needs to ask something; you can answer by voice or typing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureChatSheet(ctrl: CaptureController) {
    if (!ctrl.active || ctrl.drafts != null) return
    val context = LocalContext.current
    val recorder = remember { SpeechRecorder(context) }
    DisposableEffect(Unit) { onDispose { recorder.stop() } }
    var reply by remember { mutableStateOf("") }
    var replyMic by remember { mutableStateOf(false) }
    // If the phone's speech service gives up after hearing something, carry on with what it heard.
    recorder.onGaveUp = { heard ->
        if (ctrl.listening) ctrl.send(heard) else if (replyMic) { reply = heard; replyMic = false }
    }
    // Keep the screen awake while listening.
    val view = LocalView.current
    DisposableEffect(recorder.listening) {
        view.keepScreenOn = recorder.listening
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(ctrl.listening) {
        if (!ctrl.listening) return@LaunchedEffect
        recorder.start()
        // Stop by itself after 30 seconds without speech.
        while (ctrl.listening) {
            kotlinx.coroutines.delay(1000)
            if (System.currentTimeMillis() - recorder.lastHeardAt > SILENCE_LIMIT_MS) {
                ctrl.send(recorder.stop())
            }
        }
    }
    fun close() { recorder.stop(); ctrl.close() }

    ModalBottomSheet(onDismissRequest = ::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        ctrl.listening -> "Listening"
                        ctrl.working -> "Adding to Daybook"
                        else -> "Daybook"
                    },
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = ::close) { Icon(Icons.Rounded.Close, "Close") }
            }

            if (ctrl.listening) {
                // --- Recording the first message. Tap anywhere here when you're done. ---
                val finish = { if (recorder.text.isNotBlank()) ctrl.send(recorder.stop()) }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .clickable(interactionSource = null, indication = null) { finish() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                VoiceOrb(level = recorder.level, active = recorder.listening, modifier = Modifier.padding(vertical = 20.dp))
                Text(
                    when {
                        recorder.unavailable -> "Speech recognition isn't available on this phone."
                        recorder.text.isBlank() -> "Say what to add, and when to remind you…"
                        else -> recorder.text
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (recorder.text.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
                    textAlign = TextAlign.Center,
                )
                if (recorder.text.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Tap when you're done", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = ::close, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cancel") }
                    Button(
                        onClick = { ctrl.send(recorder.stop()) },
                        enabled = recorder.text.isNotBlank(),
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        Icon(Icons.Rounded.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Done")
                    }
                }
            } else {
                // --- Sent: working, or a short chat when the AI needs to ask ---
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ctrl.lines.forEachIndexed { i, line ->
                        Bubble(line)
                        // Tappable answers under the AI's latest question.
                        if (!line.fromUser && line.options.isNotEmpty() && ctrl.awaitingAnswer && i == ctrl.lines.lastIndex) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                line.options.forEach { option ->
                                    SuggestionChip(
                                        onClick = {
                                            if (replyMic) { recorder.stop(); replyMic = false }
                                            reply = ""
                                            ctrl.answer(option)
                                        },
                                        label = { Text(option) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (ctrl.working) {
                    VoiceOrb(level = 0f, active = false, thinking = true, modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp))
                }
                ctrl.error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                if (ctrl.awaitingAnswer) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = if (replyMic) recorder.text else reply,
                            onValueChange = { reply = it },
                            readOnly = replyMic,
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(if (replyMic) "Listening…" else "Reply") },
                            maxLines = 4,
                        )
                        Spacer(Modifier.width(6.dp))
                        FilledIconButton(
                            onClick = {
                                if (replyMic) { reply = recorder.stop(); replyMic = false }
                                else { recorder.start(reply); replyMic = true }
                            },
                            colors = if (replyMic) IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                            else IconButtonDefaults.filledIconButtonColors(),
                        ) { Icon(if (replyMic) Icons.Rounded.Stop else Icons.Rounded.Mic, if (replyMic) "Stop" else "Speak") }
                        IconButton(onClick = {
                            val text = (if (replyMic) recorder.stop() else reply).trim()
                            replyMic = false
                            if (text.isNotBlank()) { ctrl.answer(text); reply = "" }
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private const val SILENCE_LIMIT_MS = 30_000L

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

/** A soft glowing circle: breathes while waiting, swells with your voice, ripples while thinking. */
@Composable
fun VoiceOrb(level: Float, active: Boolean, modifier: Modifier = Modifier, thinking: Boolean = false) {
    val primary = MaterialTheme.colorScheme.primary
    val container = MaterialTheme.colorScheme.primaryContainer
    val t = rememberInfiniteTransition(label = "orb")
    val breathe by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val ripple by t.animateFloat(0f, 1f, infiniteRepeatable(tween(if (thinking) 1100 else 1800, easing = LinearEasing)), label = "ripple")
    val voice by animateFloatAsState(level, spring(stiffness = Spring.StiffnessMediumLow), label = "voice")
    Canvas(modifier.size(if (thinking) 72.dp else 150.dp)) {
        val r = size.minDimension / 2
        // Ripples
        for (k in 0..2) {
            val p = (ripple + k / 3f) % 1f
            drawCircle(primary.copy(alpha = (1f - p) * if (active || thinking) 0.22f else 0.08f), radius = r * (0.45f + 0.55f * p))
        }
        val core = r * (0.42f + 0.05f * breathe + (if (active) 0.22f * voice else 0f))
        drawCircle(container, radius = core * 1.18f)
        drawCircle(
            Brush.radialGradient(listOf(primary.copy(alpha = 0.85f), primary), center = center, radius = core),
            radius = core,
        )
    }
}

/** Every task the model found, editable and removable, before anything is saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureReview(ctrl: CaptureController, lists: List<TaskList>, today: LocalDate, scope: CoroutineScope) {
    val settings by ctrl.settings.collectAsState(initial = app.daybook.data.prefs.Settings())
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
                    initial = d.toTask(lists, lists.firstOrNull()?.id ?: 1, settings.reminderDefaults),
                    lists = lists,
                    today = today,
                    settings = settings,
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
