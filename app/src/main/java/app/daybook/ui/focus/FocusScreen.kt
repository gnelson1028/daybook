package app.daybook.ui.focus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.AppContainer
import app.daybook.data.model.Task
import app.daybook.data.prefs.Settings
import app.daybook.focus.FocusState
import app.daybook.focus.FocusTimer
import app.daybook.focus.Phase
import app.daybook.focus.RunState
import app.daybook.ui.common.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(c: AppContainer, today: LocalDate, settings: Settings, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    val timer = c.focusTimer
    val state by timer.state.collectAsStateWithLifecycle()
    val pager = rememberPagerState { 2 }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var picking by remember { mutableStateOf(false) }
    val running = state.pomo == RunState.RUNNING || state.stopwatch == RunState.RUNNING
    LaunchedEffect(running) {
        while (running) { now = System.currentTimeMillis(); delay(250) }
        now = System.currentTimeMillis()
    }
    LaunchedEffect(settings.pomoFocusMin) { timer.setIdleLengths() }

    val openTasks by c.tasks.observeOpen().collectAsStateWithLifecycle(emptyList())
    val linked = openTasks.firstOrNull { it.id == state.taskId }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        PrimaryTabRow(selectedTabIndex = pager.currentPage, containerColor = MaterialTheme.colorScheme.background) {
            listOf("Pomo", "Stopwatch").forEachIndexed { i, t ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }, text = { Text(t) })
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(24.dp))
                if (page == 0) Pomo(state, now, settings, c, scope) else Stopwatch(state, now, timer, scope)
                Spacer(Modifier.height(20.dp))
                AssistChip(
                    onClick = { picking = true },
                    label = { Text(linked?.title ?: "Link a task", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Rounded.Link, null, Modifier.size(18.dp)) },
                )
                Spacer(Modifier.height(28.dp))
                Stats(c, today)
            }
        }
    }

    if (picking) {
        ModalBottomSheet(onDismissRequest = { picking = false }) {
            LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                item {
                    PickRow("None", state.taskId == null) { timer.linkTask(null); picking = false }
                }
                items(openTasks.filter { it.date == null || !it.date!!.isAfter(today.plusDays(7)) }, key = { it.id }) { t ->
                    PickRow(t.title, t.id == state.taskId) { timer.linkTask(t.id); picking = false }
                }
            }
        }
    }
}

@Composable
private fun PickRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
    )
}

@Composable
private fun Pomo(s: FocusState, now: Long, settings: Settings, c: AppContainer, scope: kotlinx.coroutines.CoroutineScope) {
    val remaining = s.pomoRemaining(now)
    val progress = if (s.phaseTotalMs > 0) 1f - remaining.toFloat() / s.phaseTotalMs else 0f
    val ringColor = if (s.phase == Phase.FOCUS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    Ring(progress, ringColor) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    s.pomo == RunState.IDLE -> "Focus"
                    s.pomo == RunState.ENDED -> if (s.phase == Phase.FOCUS) "Focus done" else "Break over"
                    s.phase == Phase.FOCUS -> "Focus"
                    else -> "Break"
                },
                style = MaterialTheme.typography.titleMedium,
                color = ringColor,
            )
            Text(FocusTimer.format(remaining), fontSize = 60.sp, fontWeight = FontWeight.Light)
        }
    }
    Spacer(Modifier.height(24.dp))
    Controls(
        running = s.pomo == RunState.RUNNING,
        active = s.pomo != RunState.IDLE,
        onPlayPause = { scope.launch { if (s.pomo == RunState.RUNNING) c.focusTimer.pausePomo() else c.focusTimer.startPomo() } },
        onStop = { scope.launch { c.focusTimer.stopPomo() } },
    )
    if (s.pomo == RunState.ENDED) {
        // The phase ended and the timer waits: ▶ starts the next one.
        Spacer(Modifier.height(16.dp))
        Text(
            if (s.phase == Phase.FOCUS) "Tap ▶ to start your ${settings.pomoBreakMin} min break" else "Tap ▶ to start the next focus",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        AssistChip(onClick = { c.focusTimer.extend() }, label = { Text("+${FocusTimer.EXTEND_MIN} min") })
    }
    if (s.pomo == RunState.IDLE) {
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Stepper("Focus", settings.pomoFocusMin, 5) { scope.launch { c.settings.setPomo(it, settings.pomoBreakMin) } }
            Stepper("Break", settings.pomoBreakMin, 1) { scope.launch { c.settings.setPomo(settings.pomoFocusMin, it) } }
        }
    }
}

@Composable
private fun Stopwatch(s: FocusState, now: Long, timer: FocusTimer, scope: kotlinx.coroutines.CoroutineScope) {
    val elapsed = s.stopwatchElapsed(now)
    val progress = (elapsed % 3_600_000L) / 3_600_000f
    Ring(progress, MaterialTheme.colorScheme.tertiary) {
        Text(FocusTimer.format(elapsed), fontSize = 56.sp, fontWeight = FontWeight.Light)
    }
    Spacer(Modifier.height(24.dp))
    Controls(
        running = s.stopwatch == RunState.RUNNING,
        active = s.stopwatch != RunState.IDLE,
        onPlayPause = { if (s.stopwatch == RunState.RUNNING) timer.pauseStopwatch() else timer.startStopwatch() },
        onStop = { scope.launch { timer.stopStopwatch() } },
    )
}

@Composable
private fun Ring(progress: Float, color: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
private fun Controls(running: Boolean, active: Boolean, onPlayPause: () -> Unit, onStop: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(76.dp)) {
            Icon(if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (running) "Pause" else "Start", Modifier.size(38.dp))
        }
        if (active) {
            FilledTonalIconButton(onClick = onStop, modifier = Modifier.size(60.dp)) {
                Icon(Icons.Rounded.Stop, "Stop", Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: Int, step: Int, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange((value - step).coerceAtLeast(1)) }, colors = IconButtonDefaults.iconButtonColors()) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            Text("$value", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(36.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { onChange(value + step) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun Stats(c: AppContainer, today: LocalDate) {
    val from = today.minusDays(6)
    val days by remember(today) { c.focusRepo.observeDayTotals(from) }.collectAsStateWithLifecycle(emptyList())
    val perTask by remember(today) { c.focusRepo.observeTaskTotals(from) }.collectAsStateWithLifecycle(emptyList())
    val byDay = days.associate { it.day to it.seconds }
    val todaySec = byDay[today.toEpochDay()] ?: 0
    val max = (byDay.values.maxOrNull() ?: 0).coerceAtLeast(1)

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(Fmt.duration(todaySec), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..6).forEach { i ->
                val d = from.plusDays(i.toLong())
                val sec = byDay[d.toEpochDay()] ?: 0
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    if (sec > 0) Text(Fmt.duration(sec), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Box(
                        Modifier.fillMaxWidth().height((70f * sec / max).dp.coerceAtLeast(3.dp))
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(Fmt.weekdayLetter(d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (perTask.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            perTask.take(8).forEach { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(t.title ?: "—", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Fmt.duration(t.seconds), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

