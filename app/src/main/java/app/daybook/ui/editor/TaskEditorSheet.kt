package app.daybook.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import app.daybook.data.model.ReminderOptions
import app.daybook.data.prefs.Settings
import app.daybook.ui.common.CustomReminderDialog
import app.daybook.ui.common.ReminderChoices
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import app.daybook.data.model.Subtask
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.domain.QuickAddParser
import app.daybook.domain.Recurrence
import app.daybook.ui.common.Dot
import app.daybook.ui.common.Fmt
import app.daybook.ui.theme.listColor
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle

private val REPEAT_OPTIONS = listOf(
    RepeatType.NONE to "None", RepeatType.DAILY to "Daily", RepeatType.WEEKDAYS to "Weekdays",
    RepeatType.WEEKLY to "Weekly", RepeatType.MONTHLY to "Monthly", RepeatType.CUSTOM to "Custom…",
)

/**
 * Create or edit a task. New tasks parse their title ("dentist tomorrow 3pm") unless a date or
 * time was picked by hand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    initial: Task,
    lists: List<TaskList>,
    today: LocalDate,
    settings: Settings,
    onSave: (Task) -> Unit,
    onDelete: ((Task) -> Unit)?,
    onDismiss: () -> Unit,
    /** An existing task's checklist, saved straight away when an item is ticked. */
    onChecklistChange: ((List<Subtask>) -> Unit)? = null,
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
    var reminders by remember { mutableStateOf(initial.reminders) }
    var constant by remember { mutableStateOf(initial.constant) }
    // Until chosen by hand, a task with a time gets the default reminders of its list (Settings).
    var reminderTouched by remember { mutableStateOf(!isNew && (initial.hasReminder || initial.time != null)) }
    var showCustomReminder by remember { mutableStateOf(false) }
    val subtasks = remember { mutableStateListOf<Subtask>().apply { addAll(initial.subtasks) } }
    var newSub by remember { mutableStateOf("") }
    // The checklist as last saved (ticks save at once), so they don't count as unsaved changes.
    var savedSubs by remember { mutableStateOf(initial.subtasks) }
    var askDelete by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    val parsed = remember(title, lists, today) {
        if (isNew) QuickAddParser.parse(title, today, lists.map { it.name }, settings.dayParts) else null
    }
    val effDate = if (!dateTouched && parsed?.date != null) parsed.date else date
    val effTime = if (!timeTouched && parsed?.time != null) parsed.time else time
    val effRepeat = if (repeat.type == RepeatType.NONE && parsed?.repeat != null) parsed.repeat else repeat
    val effList = parsed?.listName?.let { n -> lists.firstOrNull { it.name == n }?.id } ?: listId
    val preset = settings.reminderDefaults.forList(effList)
    val effReminders = when {
        effDate == null -> emptyList()
        reminderTouched -> reminders
        effTime != null -> preset.reminders
        else -> emptyList()
    }
    val effConstant = when {
        effDate == null -> false
        reminderTouched -> constant
        effTime != null -> preset.constant
        else -> false
    }
    /** The first change starts from what's shown (the defaults), then becomes the task's own choice. */
    fun touchReminders() {
        if (!reminderTouched) { reminders = effReminders; constant = effConstant; reminderTouched = true }
    }

    fun build(): Task {
        val finalTitle = (parsed?.title ?: title).trim()
        return initial.copy(
            title = finalTitle,
            dueDate = effDate?.toEpochDay(),
            dueTime = effTime?.let { it.hour * 60 + it.minute },
            listId = effList,
            notes = notes.trim(),
            reminders = effReminders.sorted(),
            constant = effConstant,
            subtasks = subtasks.toList() + listOfNotNull(newSub.trim().takeIf { it.isNotEmpty() }?.let { Subtask(it) }),
        ).withRepeat(effRepeat)
    }

    // Anything typed or picked that Save hasn't stored yet.
    val dirty = if (isNew) {
        title.isNotBlank() || notes.isNotBlank() || subtasks.isNotEmpty() || newSub.isNotBlank()
    } else {
        title != initial.title || notes != initial.notes || date != initial.date || time != initial.time ||
            listId != initial.listId || repeat != initial.repeat ||
            (reminderTouched && (reminders != initial.reminders || constant != initial.constant)) ||
            subtasks.toList() != savedSubs || newSub.isNotBlank()
    }
    /** Closing the card by swipe, tap outside or Back keeps what was typed (Cancel throws it away). */
    fun closeAndKeep() {
        if (closed) return
        closed = true
        if (dirty && title.isNotBlank()) onSave(build()) else onDismiss()
    }
    val closeNow by rememberUpdatedState(::closeAndKeep)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isNew) runCatching { focus.requestFocus() } }

    // Swipe down closes the card when the swipe starts with the card already scrolled to the top.
    // A gentle scroll back up from further down (keyboard open or not) stops at the top, so a slow
    // drag can't pull the card closed by accident; a second swipe from the top closes it. A strong
    // flick that still has plenty of speed when it reaches the top closes it straight away.
    val scroll = rememberScrollState()
    var startedAtTop by remember { mutableStateOf(true) }
    val flickSpeed = with(LocalDensity.current) { 2_000.dp.toPx() }
    val keepOpen = remember(sheet) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (!startedAtTop && available.y > 0f) Offset(0f, available.y) else Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (startedAtTop || available.y <= 0f) return Velocity.Zero
                if (available.y >= flickSpeed) {
                    sheet.hide()
                    closeNow()
                }
                return Velocity(0f, available.y)
            }
        }
    }
    ModalBottomSheet(onDismissRequest = ::closeAndKeep, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        startedAtTop = scroll.value == 0
                    }
                }
                .nestedScroll(keepOpen)
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // --- Title ------------------------------------------------------------------
            TextField(
                value = title,
                onValueChange = { v ->
                    if ('\n' in v) {
                        title = v.replace("\n", "")
                        if (title.isNotBlank()) onSave(build())
                    } else title = v
                },
                placeholder = { Text("What needs doing?") },
                textStyle = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (title.isNotBlank()) onSave(build()) }),
            )

            // --- When -------------------------------------------------------------------
            Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(
                    icon = Icons.Rounded.Event,
                    text = effDate?.let { Fmt.relative(it, today) } ?: "Date",
                    active = effDate != null,
                    onClick = { showDate = true },
                    onClear = { date = null; time = null; dateTouched = true; timeTouched = true },
                )
                Pill(
                    icon = Icons.Rounded.Schedule,
                    text = effTime?.let(Fmt::time) ?: "Time",
                    active = effTime != null,
                    onClick = { showTime = true },
                    onClear = { time = null; timeTouched = true },
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // --- Properties ---------------------------------------------------------------
            val list = lists.firstOrNull { it.id == effList }
            DropdownRow(
                icon = Icons.Rounded.Folder,
                label = "List",
                value = {
                    if (list != null) {
                        Dot(listColor(list.color), 9.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(list.name)
                    }
                },
            ) { close ->
                lists.forEach { l ->
                    DropdownMenuItem(
                        text = { Text(l.name) },
                        leadingIcon = { Dot(listColor(l.color), 10.dp) },
                        onClick = { listId = l.id; close() },
                    )
                }
            }
            DropdownRow(
                icon = Icons.Rounded.Notifications,
                label = "Reminder",
                enabled = effDate != null,
                value = {
                    Text(
                        if (effDate == null) "Needs a date" else ReminderOptions.summary(effReminders, effConstant),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                },
            ) { close ->
                ReminderChoices(
                    selected = effReminders,
                    constant = effConstant,
                    onToggle = { m -> touchReminders(); reminders = if (m in reminders) reminders - m else reminders + m },
                    onConstant = { touchReminders(); constant = it },
                    onCustom = { showCustomReminder = true; close() },
                    onNone = { touchReminders(); reminders = emptyList(); constant = false; close() },
                )
            }
            DropdownRow(
                icon = Icons.Rounded.Repeat,
                label = "Repeat",
                value = { Text(if (effRepeat.isRepeating) Recurrence.label(effRepeat) else "None") },
            ) { close ->
                REPEAT_OPTIONS.forEach { (type, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            repeat = if (type == RepeatType.CUSTOM) {
                                Repeat(RepeatType.CUSTOM, 1, RepeatUnit.WEEK, effDate?.let { 1 shl (it.dayOfWeek.value - 1) } ?: 0)
                            } else Repeat(type)
                            close()
                        },
                    )
                }
            }
            if (effRepeat.type == RepeatType.CUSTOM) {
                CustomRepeat(effRepeat) { repeat = it }
            }

            HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)

            // --- Checklist ------------------------------------------------------------------
            SectionLabel(Icons.Rounded.Checklist, "Checklist")
            subtasks.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = s.done, onCheckedChange = {
                        subtasks[i] = s.copy(done = it)
                        // Ticking saves right away for a task that already exists.
                        if (onChecklistChange != null && !isNew) {
                            savedSubs = subtasks.toList()
                            onChecklistChange(savedSubs)
                        }
                    })
                    BasicTextField(
                        value = s.text,
                        onValueChange = { subtasks[i] = s.copy(text = it) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = if (s.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (s.done) TextDecoration.LineThrough else null,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { subtasks.removeAt(i) }) {
                        Icon(Icons.Rounded.Close, "Remove", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, null, Modifier.padding(horizontal = 12.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = newSub,
                    onValueChange = { newSub = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = {
                        if (newSub.isNotBlank()) { subtasks += Subtask(newSub.trim()); newSub = "" }
                    }),
                    modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                    decorationBox = { inner ->
                        Box {
                            if (newSub.isEmpty()) Text("Add item", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                            inner()
                        }
                    },
                )
            }

            // --- Notes ----------------------------------------------------------------------
            SectionLabel(Icons.AutoMirrored.Rounded.Notes, "Notes")
            BasicTextField(
                value = notes,
                onValueChange = { notes = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(14.dp),
                decorationBox = { inner ->
                    Box {
                        if (notes.isEmpty()) Text("Add notes", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        inner()
                    }
                },
            )

            // --- Actions --------------------------------------------------------------------
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    IconButton(onClick = { askDelete = true }) {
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

    if (askDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Delete this task?") },
            text = { Text("\u201c${initial.title}\u201d and its reminders will be deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { askDelete = false; closed = true; onDelete(initial) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } },
        )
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

    if (showCustomReminder) {
        CustomReminderDialog(
            onDismiss = { showCustomReminder = false },
            onAdd = { m -> touchReminders(); reminders = (reminders + m).distinct() },
        )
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

/** Date/time pill: tap to pick, × to clear. */
@Composable
private fun Pill(icon: ImageVector, text: String, active: Boolean, onClick: () -> Unit, onClear: () -> Unit) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val fg = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(start = 14.dp, end = if (active) 6.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
        if (active) {
            Icon(
                Icons.Rounded.Close, "Clear",
                Modifier.padding(start = 6.dp).size(22.dp).clip(RoundedCornerShape(50))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClear)
                    .padding(3.dp),
                tint = fg,
            )
        }
    }
}

/** A labelled row whose value opens a dropdown menu. */
@Composable
private fun DropdownRow(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    value: @Composable () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val alpha = if (enabled) 1f else 0.45f
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { open = true }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                ) {
                    androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) { value() }
                }
                Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
        }
    }
}

@Composable
private fun SectionLabel(icon: ImageVector, text: String) {
    Row(Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomRepeat(r: Repeat, onChange: (Repeat) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    Column(
        Modifier.fillMaxWidth().padding(start = 42.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Every", style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { onChange(r.copy(interval = (r.interval - 1).coerceAtLeast(1))) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
            Text("${r.interval}", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onChange(r.copy(interval = (r.interval + 1).coerceAtMost(99))) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(RepeatUnit.DAY to "Days", RepeatUnit.WEEK to "Weeks", RepeatUnit.MONTH to "Months", RepeatUnit.YEAR to "Years").forEach { (u, l) ->
                FilterChip(selected = r.unit == u, onClick = { onChange(r.copy(unit = u)) }, label = { Text(l) })
            }
        }
        if (r.unit == RepeatUnit.WEEK) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
