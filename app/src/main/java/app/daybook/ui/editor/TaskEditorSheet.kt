package app.daybook.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import app.daybook.data.model.Subtask
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.domain.QuickAddParser
import app.daybook.domain.Recurrence
import app.daybook.ui.common.Fmt
import app.daybook.ui.theme.listColor
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle

/**
 * Create or edit a task. New tasks parse their title ("dentist tomorrow 3pm") unless the user has
 * picked a date or time by hand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    initial: Task,
    lists: List<TaskList>,
    today: LocalDate,
    onSave: (Task) -> Unit,
    onDelete: ((Task) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val isNew = initial.id == 0L && initial.title.isBlank()
    var title by remember { mutableStateOf(initial.title) }
    var date by remember { mutableStateOf(initial.date) }
    var time by remember { mutableStateOf(initial.time) }
    // For a new task, typed dates ("tomorrow 3pm") win over the prefilled day until a date is picked by hand.
    var dateTouched by remember { mutableStateOf(!isNew && initial.date != null) }
    var timeTouched by remember { mutableStateOf(!isNew && initial.time != null) }
    var listId by remember { mutableStateOf(initial.listId) }
    var repeat by remember { mutableStateOf(initial.repeat) }
    var notes by remember { mutableStateOf(initial.notes) }
    var reminder by remember { mutableStateOf(initial.reminder) }
    val subtasks = remember { mutableStateListOf<Subtask>().apply { addAll(initial.subtasks) } }
    var newSub by remember { mutableStateOf("") }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var showRepeat by remember { mutableStateOf(initial.repeat.type == RepeatType.CUSTOM) }

    val parsed = remember(title, lists, today) {
        if (isNew) QuickAddParser.parse(title, today, lists.map { it.name }) else null
    }
    val effDate = if (!dateTouched && parsed?.date != null) parsed.date else date
    val effTime = if (!timeTouched && parsed?.time != null) parsed.time else time
    val effRepeat = if (repeat.type == RepeatType.NONE && parsed?.repeat != null) parsed.repeat else repeat
    val effList = parsed?.listName?.let { n -> lists.firstOrNull { it.name == n }?.id } ?: listId

    fun build(): Task {
        val finalTitle = (parsed?.title ?: title).trim()
        return initial.copy(
            title = finalTitle,
            dueDate = effDate?.toEpochDay(),
            dueTime = effTime?.let { it.hour * 60 + it.minute },
            listId = effList,
            notes = notes.trim(),
            reminder = reminder,
            subtasks = subtasks.toList() + listOfNotNull(newSub.trim().takeIf { it.isNotEmpty() }?.let { Subtask(it) }),
        ).withRepeat(effRepeat)
    }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isNew) runCatching { focus.requestFocus() } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            TextField(
                value = title,
                onValueChange = { v ->
                    if ('\n' in v) {
                        title = v.replace("\n", "")
                        if (title.isNotBlank()) onSave(build())
                    } else title = v
                },
                placeholder = { Text("Task") },
                textStyle = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (title.isNotBlank()) onSave(build()) }),
            )

            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                InputChip(
                    selected = effDate != null,
                    onClick = { showDate = true },
                    label = { Text(effDate?.let { Fmt.relative(it, today) } ?: "Date") },
                    leadingIcon = { Icon(Icons.Rounded.Event, null, Modifier.size(18.dp)) },
                    trailingIcon = if (effDate != null) {
                        { Icon(Icons.Rounded.Close, "Clear", Modifier.size(16.dp).clickableNoRipple { date = null; time = null; dateTouched = true; timeTouched = true }) }
                    } else null,
                )
                InputChip(
                    selected = effTime != null,
                    onClick = { showTime = true },
                    label = { Text(effTime?.let(Fmt::time) ?: "Time") },
                    leadingIcon = { Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp)) },
                    trailingIcon = if (effTime != null) {
                        { Icon(Icons.Rounded.Close, "Clear", Modifier.size(16.dp).clickableNoRipple { time = null; timeTouched = true }) }
                    } else null,
                )
                if (effTime != null) {
                    FilterChip(
                        selected = reminder,
                        onClick = { reminder = !reminder },
                        label = { Text(if (reminder) "Alarm" else "No alarm") },
                        leadingIcon = {
                            Icon(if (reminder) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff, null, Modifier.size(18.dp))
                        },
                    )
                }
            }

            Label("List")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                lists.forEach { l ->
                    FilterChip(
                        selected = effList == l.id,
                        onClick = { listId = l.id },
                        label = { Text(l.name) },
                        leadingIcon = { app.daybook.ui.common.Dot(listColor(l.color), 8.dp) },
                    )
                }
            }

            Label("Repeat")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    RepeatType.NONE to "None", RepeatType.DAILY to "Daily", RepeatType.WEEKDAYS to "Weekdays",
                    RepeatType.WEEKLY to "Weekly", RepeatType.MONTHLY to "Monthly", RepeatType.CUSTOM to "Custom",
                ).forEach { (type, label) ->
                    FilterChip(
                        selected = effRepeat.type == type,
                        onClick = {
                            repeat = if (type == RepeatType.CUSTOM) {
                                Repeat(RepeatType.CUSTOM, 1, RepeatUnit.WEEK, effDate?.let { 1 shl (it.dayOfWeek.value - 1) } ?: 0)
                            } else Repeat(type)
                            showRepeat = type == RepeatType.CUSTOM
                        },
                        label = { Text(label) },
                    )
                }
            }
            if (showRepeat && effRepeat.type == RepeatType.CUSTOM) {
                CustomRepeat(effRepeat) { repeat = it }
            }
            if (effRepeat.isRepeating) {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Repeat, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(Recurrence.label(effRepeat), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Label("Checklist")
            subtasks.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = s.done, onCheckedChange = { subtasks[i] = s.copy(done = it) })
                    androidx.compose.foundation.text.BasicTextField(
                        value = s.text,
                        onValueChange = { subtasks[i] = s.copy(text = it) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { subtasks.removeAt(i) }) { Icon(Icons.Rounded.Close, "Remove", Modifier.size(18.dp)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, null, Modifier.padding(12.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                TextField(
                    value = newSub,
                    onValueChange = { newSub = it },
                    placeholder = { Text("Item") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = {
                        if (newSub.isNotBlank()) { subtasks += Subtask(newSub.trim()); newSub = "" }
                    }),
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                placeholder = { Text("Notes") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    IconButton(onClick = { onDelete(initial) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete", tint = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(build()) }, enabled = title.isNotBlank()) { Text("Save") }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (effDate ?: today).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        dateTouched = true
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }

    if (showTime) {
        val start = effTime ?: LocalTime.now().plusHours(1).withMinute(0)
        val state = rememberTimePickerState(start.hour, start.minute)
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    time = LocalTime.of(state.hour, state.minute)
                    timeTouched = true
                    if (effDate == null) { date = today; dateTouched = true }
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomRepeat(r: Repeat, onChange: (Repeat) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Every", style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { onChange(r.copy(interval = (r.interval - 1).coerceAtLeast(1))) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
            Text("${r.interval}", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onChange(r.copy(interval = (r.interval + 1).coerceAtMost(99))) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(RepeatUnit.DAY to "Days", RepeatUnit.WEEK to "Weeks", RepeatUnit.MONTH to "Months", RepeatUnit.YEAR to "Years").forEach { (u, l) ->
                FilterChip(selected = r.unit == u, onClick = { onChange(r.copy(unit = u)) }, label = { Text(l) })
            }
        }
        if (r.unit == RepeatUnit.WEEK) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                DayOfWeek.entries.forEach { d ->
                    val bit = 1 shl (d.value - 1)
                    FilterChip(
                        selected = r.weekdays and bit != 0,
                        onClick = { onChange(r.copy(weekdays = r.weekdays xor bit)) },
                        label = { Text(d.getDisplayName(TextStyle.NARROW, locale)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    return this.then(Modifier.clickable(interactionSource = source, indication = null, onClick = onClick))
}

