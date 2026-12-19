package app.daybook.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import app.daybook.update.UpdateState
import app.daybook.AppContainer
import app.daybook.ai.CaptureInput
import app.daybook.ui.common.Fmt
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.key
import androidx.compose.material3.SnackbarResult
import app.daybook.data.model.Task
import app.daybook.data.prefs.Settings
import app.daybook.ui.ai.CaptureChatSheet
import app.daybook.ui.ai.CaptureController
import app.daybook.ui.ai.CaptureReview
import app.daybook.ui.ai.loadJpeg
import app.daybook.ui.calendar.CalendarScreen
import app.daybook.ui.common.TaskActions
import app.daybook.ui.common.rememberToday
import app.daybook.ui.editor.TaskEditorSheet
import app.daybook.ui.focus.FocusScreen
import app.daybook.ui.lists.ListsScreen
import app.daybook.ui.settings.SettingsScreen
import app.daybook.ui.today.TodayScreen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/** Something the activity was asked to show (from a notification or the widget). */
data class LaunchRequest(val taskId: Long? = null, val tab: Int? = null, val nonce: Long = System.nanoTime())

private data class Dest(val label: String, val icon: ImageVector)

private val DESTS = listOf(
    Dest("Today", Icons.Rounded.WbSunny),
    Dest("Calendar", Icons.Rounded.CalendarMonth),
    Dest("Lists", Icons.Rounded.Checklist),
    Dest("Focus", Icons.Rounded.Timer),
    Dest("Settings", Icons.Rounded.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaybookRoot(c: AppContainer, settings: Settings, requests: StateFlow<LaunchRequest?>) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val today = rememberToday()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Task?>(null) }
    var currentList by rememberSaveable { mutableLongStateOf(1L) }
    var fabOpen by remember { mutableStateOf(false) }
    var photoChoice by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val lists by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    val capture = remember { CaptureController(c, scope) }

    val request by requests.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        r.tab?.let { tab = it }
        r.taskId?.let { id -> c.tasks.get(id)?.let { editing = it; tab = 0 } }
    }

    val actions = remember {
        TaskActions(
            open = { editing = it },
            done = { t -> scope.launch { c.taskService.complete(t.id) } },
            reopen = { t -> scope.launch { c.taskService.reopen(t.id) } },
            wontDo = { t -> scope.launch { c.taskService.wontDo(t.id) } },
            tomorrow = { t -> scope.launch { c.taskService.moveToTomorrow(t.id) } },
            reorder = { ids -> scope.launch { c.taskService.reorder(ids) } },
        )
    }

    fun newTask(date: LocalDate? = today, time: LocalTime? = null, listId: Long = lists.firstOrNull()?.id ?: 1L) {
        editing = Task(
            title = "",
            dueDate = date?.toEpochDay(),
            dueTime = time?.let { it.hour * 60 + it.minute },
            listId = listId,
        )
    }

    // --- AI capture launchers ---
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capture.startVoice()
        else scope.launch { snackbar.showSnackbar("Daybook needs the microphone to hear you") }
    }
    // Voice tasks are added straight away; offer Undo.
    capture.onSaved = { ids, tasks ->
        scope.launch {
            val msg = if (tasks.size == 1) {
                val d = tasks[0]
                listOfNotNull("Added “${d.title}”", d.date?.let { Fmt.relative(it, today) }, d.time?.let(Fmt::time)).joinToString(" · ")
            } else "Added ${tasks.size} tasks"
            val res = snackbar.showSnackbar(msg, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (res == SnackbarResult.ActionPerformed) ids.forEach { c.taskService.delete(it) }
        }
    }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    fun sendPhoto(uri: Uri) {
        scope.launch {
            runCatching { loadJpeg(context.contentResolver, uri) }
                .onSuccess { capture.start(CaptureInput.Image(it), "📷 Photo") }
                .onFailure { snackbar.showSnackbar("Couldn't read the photo") }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) photoUri?.let(::sendPhoto)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::sendPhoto)
    }

    fun startSpeech() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) capture.startVoice() else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    fun startCamera() {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "capture-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        photoUri = uri
        runCatching { camera.launch(uri) }.onFailure { scope.launch { snackbar.showSnackbar("No camera app") } }
    }

    // Look for a new version whenever the app comes to the front (at most every few hours).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { c.updater.check() } }
    val update by c.updater.state.collectAsStateWithLifecycle()
    val updateReady = update is UpdateState.Available || update is UpdateState.Downloading

    Scaffold(
        snackbarHost = {
            // Swipe sideways to dismiss.
            SnackbarHost(snackbar) { data ->
                key(data) {
                    val swipe = rememberSwipeToDismissBoxState()
                    LaunchedEffect(swipe.currentValue) {
                        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) data.dismiss()
                    }
                    SwipeToDismissBox(swipe, backgroundContent = {}) { Snackbar(data) }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                DESTS.forEachIndexed { i, d ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {
                            if (i == DESTS.lastIndex && updateReady) {
                                BadgedBox(badge = { Badge() }) { Icon(d.icon, d.label) }
                            } else Icon(d.icon, d.label)
                        },
                        alwaysShowLabel = false,
                        label = { Text(d.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab in 0..2) {
                SpeedDial(
                    open = fabOpen,
                    onToggle = { fabOpen = !fabOpen },
                    actions = listOf(
                        DialAction(Icons.Rounded.CameraAlt, "Camera") { fabOpen = false; photoChoice = true },
                        DialAction(Icons.Rounded.Mic, "Voice") { fabOpen = false; startSpeech() },
                        DialAction(Icons.Rounded.Edit, "Type") {
                            fabOpen = false
                            if (tab == 2) newTask(null, null, currentList) else newTask()
                        },
                    ),
                )
            }
        },
    ) { padding ->
        LaunchedEffect(tab) { fabOpen = false }
        androidx.activity.compose.BackHandler(enabled = fabOpen) { fabOpen = false }
        Box(Modifier.fillMaxSize()) {
        when (tab) {
            0 -> TodayScreen(c, today, settings, actions, padding)
            1 -> CalendarScreen(c, today, settings.lastCalendarView, actions, { d, t -> newTask(d, t) }, padding)
            2 -> ListsScreen(c, today, actions, { currentList = it }, padding)
            3 -> FocusScreen(c, today, settings, padding)
            else -> SettingsScreen(c, settings, padding)
        }
        // Dim the screen behind the open speed dial; tapping it closes the dial.
        AnimatedVisibility(fabOpen, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { fabOpen = false },
            )
        }
        }
    }

    editing?.let { t ->
        TaskEditorSheet(
            initial = t,
            lists = lists,
            today = today,
            settings = settings,
            onSave = { saved -> editing = null; scope.launch { c.taskService.save(saved) } },
            onDelete = if (t.id != 0L) { task -> editing = null; scope.launch { c.taskService.delete(task.id) } } else null,
            onDismiss = { editing = null },
            onChecklistChange = if (t.id != 0L) { subs -> scope.launch { c.taskService.setSubtasks(t.id, subs) } } else null,
        )
    }

    if (photoChoice) {
        ModalBottomSheet(onDismissRequest = { photoChoice = false }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp).navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddOption(Icons.Rounded.CameraAlt, "Camera", Modifier.weight(1f)) { photoChoice = false; startCamera() }
                AddOption(Icons.Rounded.PhotoLibrary, "Photos", Modifier.weight(1f)) {
                    photoChoice = false
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
    }

    CaptureChatSheet(capture)
    CaptureReview(capture, lists, today, scope)
}


@Composable
private fun AddOption(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(88.dp), shape = RoundedCornerShape(20.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text(label)
        }
    }
}

private data class DialAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** + button that fans out labelled mini buttons above it; the + turns into ×. */
@Composable
private fun SpeedDial(open: Boolean, onToggle: () -> Unit, actions: List<DialAction>) {
    val rotation by animateFloatAsState(if (open) 135f else 0f, tween(220), label = "fab")
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        actions.forEachIndexed { i, a ->
            // Bottom items appear first, top items last.
            val delay = (actions.size - 1 - i) * 40
            AnimatedVisibility(
                visible = open,
                enter = fadeIn(tween(160, delay)) + slideInVertically(tween(220, delay)) { it / 2 } + scaleIn(tween(220, delay), 0.8f),
                exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 2 },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Surface(
                        onClick = a.onClick,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 2.dp,
                    ) {
                        Text(a.label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(12.dp))
                    SmallFloatingActionButton(
                        onClick = a.onClick,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) { Icon(a.icon, a.label) }
                }
            }
        }
        FloatingActionButton(onClick = onToggle, shape = RoundedCornerShape(18.dp)) {
            Icon(Icons.Rounded.Add, if (open) "Close" else "Add task", Modifier.rotate(rotation))
        }
    }
}
