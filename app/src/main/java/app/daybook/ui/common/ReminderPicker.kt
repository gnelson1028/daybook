package app.daybook.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.daybook.data.model.ReminderOptions
import app.daybook.data.model.ReminderPreset

/**
 * The reminder checklist: tap as many times as you like (the menu stays open), add a custom one,
 * and switch on a constant reminder. Used inside a dropdown menu or a dialog.
 */
@Composable
fun ReminderChoices(
    selected: List<Int>,
    constant: Boolean,
    onToggle: (Int) -> Unit,
    onConstant: (Boolean) -> Unit,
    onCustom: () -> Unit,
    onNone: (() -> Unit)? = null,
) {
    val options = (ReminderOptions.PRESETS + selected.filter { it !in ReminderOptions.PRESETS }.sorted()).distinct()
    options.forEach { m ->
        DropdownMenuItem(
            text = { Text(ReminderOptions.label(m)) },
            leadingIcon = { Checkbox(checked = m in selected, onCheckedChange = null) },
            onClick = { onToggle(m) },
        )
    }
    DropdownMenuItem(
        text = { Text("Custom…") },
        leadingIcon = { Icon(Icons.Rounded.Add, null) },
        onClick = onCustom,
    )
    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
    DropdownMenuItem(
        text = {
            Column {
                Text("Constant reminder")
                Text(
                    "Keeps reminding until it's done",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingIcon = { Switch(checked = constant, onCheckedChange = null) },
        onClick = { onConstant(!constant) },
    )
    if (onNone != null && (selected.isNotEmpty() || constant)) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        DropdownMenuItem(
            text = { Text("No reminder") },
            leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) },
            onClick = onNone,
        )
    }
}

/** "Remind me ___ minutes/hours/days/weeks before". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomReminderDialog(onDismiss: () -> Unit, onAdd: (Int) -> Unit) {
    var amount by remember { mutableStateOf("30") }
    var unit by remember { mutableIntStateOf(1) }
    val units = listOf("Minutes" to 1, "Hours" to ReminderOptions.HOUR, "Days" to ReminderOptions.DAY, "Weeks" to ReminderOptions.WEEK)
    val minutes = amount.toIntOrNull()?.let { it * unit }?.takeIf { it in 1..ReminderOptions.MAX }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom reminder") },
        text = {
            Column {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { v -> amount = v.filter(Char::isDigit).take(4) },
                    singleLine = true,
                    label = { Text("How long before") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    units.forEach { (label, m) -> FilterChip(selected = unit == m, onClick = { unit = m }, label = { Text(label) }) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { minutes?.let(onAdd); onDismiss() }, enabled = minutes != null) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Settings: picks a default set of reminders. [inheritLabel] adds a button that clears the choice
 * (a list going back to "same as all lists"), reported as null.
 */
@Composable
fun ReminderPresetDialog(
    title: String,
    initial: ReminderPreset,
    inheritLabel: String? = null,
    onSave: (ReminderPreset?) -> Unit,
    onDismiss: () -> Unit,
) {
    var reminders by remember { mutableStateOf(initial.reminders) }
    var constant by remember { mutableStateOf(initial.constant) }
    var custom by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ReminderChoices(
                    selected = reminders,
                    constant = constant,
                    onToggle = { m -> reminders = if (m in reminders) reminders - m else reminders + m },
                    onConstant = { constant = it },
                    onCustom = { custom = true },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(ReminderPreset(reminders.sorted(), constant)) }) { Text("Save") } },
        dismissButton = {
            if (inheritLabel != null) TextButton(onClick = { onSave(null) }) { Text(inheritLabel) }
            else TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
    if (custom) CustomReminderDialog(onDismiss = { custom = false }, onAdd = { m -> reminders = (reminders + m).distinct() })
}
