package app.daybook.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.data.model.TaskStatus
import app.daybook.ui.theme.Overdue
import app.daybook.ui.theme.listColor
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Callbacks every task row needs. */
data class TaskActions(
    val open: (Task) -> Unit,
    val done: (Task) -> Unit,
    val reopen: (Task) -> Unit,
    val wontDo: (Task) -> Unit,
    val tomorrow: (Task) -> Unit,
    /** Saves a new manual order (drag to reorder); first id = highest priority. */
    val reorder: (List<Long>) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeTaskRow(
    task: Task,
    list: TaskList?,
    today: LocalDate,
    actions: TaskActions,
    modifier: Modifier = Modifier,
    showDate: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var choose by remember { mutableStateOf(false) }
    val state = rememberSwipeToDismissBoxState()

    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = task.isOpen,
        enableDismissFromEndToStart = task.isOpen,
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> actions.done(task)
                SwipeToDismissBoxValue.EndToStart -> choose = true
                else -> Unit
            }
            scope.launch { state.reset() }
        },
        backgroundContent = {
            val dir = state.dismissDirection
            val color by animateColorAsState(
                when (dir) {
                    SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.secondaryContainer
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> Color.Transparent
                },
                label = "swipe",
            )
            Box(
                Modifier.fillMaxSize().padding(vertical = 2.dp).clip(RoundedCornerShape(16.dp)).background(color)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                when (dir) {
                    SwipeToDismissBoxValue.StartToEnd -> Icon(Icons.Rounded.Check, "Done", tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    SwipeToDismissBoxValue.EndToStart -> Icon(Icons.Rounded.Schedule, "Later", tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    else -> Unit
                }
            }
        },
    ) {
        TaskRowContent(task, list, today, actions, showDate)
    }

    if (choose) {
        LaterSheet(
            title = task.title,
            onDismiss = { choose = false },
            onWontDo = { choose = false; actions.wontDo(task) },
            onTomorrow = { choose = false; actions.tomorrow(task) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaterSheet(title: String, onDismiss: () -> Unit, onWontDo: () -> Unit, onTomorrow: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigChoice(Icons.Rounded.Block, "Won't do", Modifier.weight(1f), onWontDo)
                BigChoice(Icons.Rounded.Event, "Tomorrow", Modifier.weight(1f), onTomorrow)
            }
        }
    }
}

@Composable
private fun BigChoice(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(64.dp), shape = RoundedCornerShape(18.dp)) {
        Icon(icon, null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskRowContent(task: Task, list: TaskList?, today: LocalDate, actions: TaskActions, showDate: Boolean) {
    val color = listColor(list?.color ?: 0)
    val overdue = task.isOpen && task.date?.isBefore(today) == true
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { actions.open(task) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckCircle(task.status, color) { if (task.isOpen) actions.done(task) else actions.reopen(task) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.isOpen) null else TextDecoration.LineThrough,
                color = if (task.isOpen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val parts = buildList<@Composable () -> Unit> {
                task.time?.let { t -> add { Meta(Fmt.time(t)) } }
                val d = task.date
                if (d != null && (overdue || showDate)) add {
                    Meta(Fmt.relative(d, today), if (overdue) Overdue else null)
                }
                if (task.repeat.isRepeating) add { MetaIcon(Icons.Rounded.Repeat) }
                if (task.subtasks.isNotEmpty()) add {
                    MetaIcon(Icons.Rounded.Checklist)
                    Meta("${task.subtasks.count { it.done }}/${task.subtasks.size}")
                }
                if (task.notes.isNotBlank()) add { MetaIcon(Icons.AutoMirrored.Rounded.StickyNote2) }
                if (!task.hasReminder && task.time != null) add { MetaIcon(Icons.Rounded.NotificationsOff) }
                // Anything beyond a single at-the-time reminder: early, several, or constant.
                if (task.constant || task.reminders.any { it > 0 }) add { MetaIcon(Icons.Rounded.NotificationsActive) }
                if (list != null && showDate) add { Meta(list.name, color) }
            }
            if (parts.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    parts.forEach { it() }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Dot(color, 8.dp)
    }
}

@Composable
private fun Meta(text: String, color: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

@Composable
private fun MetaIcon(icon: ImageVector) {
    Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun CheckCircle(status: TaskStatus, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .then(
                when (status) {
                    TaskStatus.OPEN -> Modifier.border(2.dp, color, CircleShape)
                    TaskStatus.DONE -> Modifier.background(color, CircleShape)
                    TaskStatus.WONT_DO -> Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            TaskStatus.DONE -> Icon(Icons.Rounded.Check, "Done", Modifier.size(16.dp), tint = Color.White)
            TaskStatus.WONT_DO -> Icon(Icons.Rounded.Close, "Won't do", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            TaskStatus.OPEN -> Unit
        }
    }
}

@Composable
fun EventRow(event: CalendarEvent, modifier: Modifier = Modifier) {
    val color = event.color?.let { Color(it) } ?: MaterialTheme.colorScheme.tertiary
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(32.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(event.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!event.allDay) {
                val s = millisToDateTime(event.startMillis).toLocalTime()
                val e = millisToDateTime(event.endMillis).toLocalTime()
                Text("${Fmt.time(s)} – ${Fmt.time(e)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Items for an agenda: all-day events, then timed tasks and events by time, then untimed tasks. */
sealed interface AgendaItem {
    val key: String
    data class T(val task: Task) : AgendaItem { override val key = "t${task.id}" }
    data class E(val event: CalendarEvent) : AgendaItem { override val key = "e${event.key}" }
}

fun agenda(tasks: List<Task>, events: List<CalendarEvent>, day: LocalDate): List<AgendaItem> {
    val dayEvents = events.filter {
        val s = millisToDateTime(it.startMillis).toLocalDate()
        val e = millisToDateTime(it.endMillis - 1).toLocalDate()
        !day.isBefore(s) && !day.isAfter(e)
    }
    val allDay = dayEvents.filter { it.allDay }.map { AgendaItem.E(it) }
    val timed = (tasks.filter { it.time != null }.map { (it.dueTime!! * 60L) to AgendaItem.T(it) } +
        dayEvents.filter { !it.allDay }.map { ev ->
            val start = millisToDateTime(ev.startMillis)
            val minute = if (start.toLocalDate().isBefore(day)) 0 else start.toLocalTime().toSecondOfDay() / 60
            minute * 60L to AgendaItem.E(ev)
        }).sortedBy { it.first }.map { it.second }
    val untimed = tasks.filter { it.time == null }.map { AgendaItem.T(it) }
    return allDay + timed + untimed
}

@Composable
fun AgendaList(
    items: List<AgendaItem>,
    lists: Map<Long, TaskList>,
    today: LocalDate,
    actions: TaskActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            androidx.compose.runtime.key(item.key) {
                when (item) {
                    is AgendaItem.T -> SwipeTaskRow(item.task, lists[item.task.listId], today, actions)
                    is AgendaItem.E -> EventRow(item.event)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.clickAndLongClick(onClick: () -> Unit, onLongClick: () -> Unit) =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)
