package app.daybook.ui.settings

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import app.daybook.data.model.ReminderOptions
import app.daybook.ui.common.Fmt
import app.daybook.ui.common.ReminderPresetDialog
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.IconButton
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.daybook.data.model.TaskList
import app.daybook.ui.common.Dot
import app.daybook.ui.common.ListDialog
import app.daybook.ui.theme.AppIcon
import app.daybook.ui.theme.Palette
import app.daybook.ui.theme.listColor
import sh.calvin.reorderable.ReorderableColumn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.SystemUpdate
import app.daybook.update.UpdateState
import androidx.compose.material.icons.rounded.ExpandMore
import app.daybook.reminders.ReminderAlert
import app.daybook.reminders.ReminderSound
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.AppContainer
import app.daybook.ai.label
import app.daybook.data.prefs.AiProvider
import app.daybook.data.prefs.Settings
import app.daybook.data.prefs.ThemeMode
import app.daybook.google.GCalendar
import app.daybook.reminders.Channels
import kotlinx.coroutines.launch
import java.time.LocalDate

private val TABS = listOf("General", "Theme", "Lists", "Reminders", "AI", "Google", "Backup")

@Composable
fun SettingsScreen(c: AppContainer, settings: Settings, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { TABS.size }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
            TABS.forEachIndexed { i, t ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }, text = { Text(t) })
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            ) {
                when (page) {
                    0 -> General(c, settings)
                    1 -> ThemeTab(c, settings)
                    2 -> ListsTab(c)
                    3 -> Reminders(c, settings)
                    4 -> Ai(c, settings)
                    5 -> Google(c, settings)
                    else -> Backup(c)
                }
            }
        }
    }
}

@Composable
private fun General(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    UpdateCard(c)
    SwitchRow("Overdue at top", s.overdueOnTop) { scope.launch { c.settings.setOverdueOnTop(it) } }
    SwitchRow("Show completed & won't do on Today", s.showClosedOnToday) { scope.launch { c.settings.setShowClosedOnToday(it) } }
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    VersionRow(c)
}

/** Shown at the top of General when a newer version is on the releases page. */
@Composable
private fun UpdateCard(c: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by c.updater.state.collectAsStateWithLifecycle()
    val info = when (val st = state) {
        is UpdateState.Available -> st.info
        is UpdateState.Downloading -> st.info
        is UpdateState.Failed -> st.info
        else -> null
    } ?: return
    var needsPermission by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (needsPermission && c.updater.canInstall()) needsPermission = false }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Update available · ${info.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(info.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(14.dp))
            val st = state
            when {
                st is UpdateState.Downloading -> {
                    LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("Downloading… ${(st.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                }
                needsPermission -> {
                    Text(
                        "Allow Daybook to install updates, then come back.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { context.startActivity(c.updater.openInstallPermission()) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Open setting")
                    }
                }
                else -> {
                    if (st is UpdateState.Failed) {
                        Text(st.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = {
                            if (!c.updater.canInstall()) {
                                needsPermission = true
                            } else scope.launch {
                                c.updater.download(info)?.let { intent -> runCatching { context.startActivity(intent) } }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Update") }
                }
            }
        }
    }
}

@Composable
private fun VersionRow(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val state by c.updater.state.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Version ${c.updater.currentVersionName}", style = MaterialTheme.typography.bodyLarge)
            val sub = when (state) {
                UpdateState.Checking -> "Checking…"
                UpdateState.UpToDate -> "Up to date"
                is UpdateState.Failed -> (state as UpdateState.Failed).message
                else -> null
            }
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { scope.launch { c.updater.check(force = true) } }) { Text("Check for updates") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeTab(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    Heading("Mode")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ThemeMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = s.theme == m,
                onClick = { scope.launch { c.settings.setTheme(m) } },
                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
            ) { Text(m.name.lowercase().replaceFirstChar(Char::uppercase)) }
        }
    }
    Heading("Colors")
    val current = Palette.of(s.palette)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        maxItemsInEachRow = 4,
    ) {
        Palette.entries.forEach { p ->
            if (p == Palette.DEVICE && Build.VERSION.SDK_INT < 31) return@forEach
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .clickable { scope.launch { c.settings.setPalette(p.name) } }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Swatch(p, selected = p == current)
                Spacer(Modifier.height(6.dp))
                Text(p.label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    AppIconSection()
}

/** Picks the home-screen icon. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppIconSection() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppIcon.current(context)) }
    Heading("App icon")
    Text(
        "Your home screen can take a few seconds to update. If Daybook disappears from it, add it again from the app list.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp),
    )
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        maxItemsInEachRow = 4,
    ) {
        AppIcon.entries.forEach { icon ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .clickable {
                        if (icon != current) {
                            AppIcon.apply(context, icon)
                            current = icon
                        }
                    }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIconPreview(icon, selected = icon == current)
                Spacer(Modifier.height(6.dp))
                Text(icon.label, style = MaterialTheme.typography.labelMedium)
            }
        }
        // Keep the last row's tiles the same width as the others.
        repeat((4 - AppIcon.entries.size % 4) % 4) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun AppIconPreview(icon: AppIcon, selected: Boolean) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(56.dp)
            .then(if (selected) Modifier.border(3.dp, ring, RoundedCornerShape(19.dp)) else Modifier)
            .padding(5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(icon.background),
    ) {
        // Launchers show the middle two-thirds of the artwork, so zoom in to match.
        Image(
            painterResource(icon.foreground),
            contentDescription = icon.label,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
        )
    }
}

@Composable
private fun Swatch(p: Palette, selected: Boolean) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(56.dp)
            .then(if (selected) Modifier.border(3.dp, ring, CircleShape) else Modifier)
            .padding(5.dp)
            .clip(CircleShape),
    ) {
        if (p == Palette.DEVICE) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Wallpaper, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f).background(p.primary))
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(p.secondary))
                    Box(Modifier.weight(1f).fillMaxHeight().background(p.tertiary))
                }
            }
        }
    }
}

@Composable
private fun ListsTab(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val lists by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    var local by remember(lists) { mutableStateOf(lists) }
    var editing by remember { mutableStateOf<TaskList?>(null) }
    var adding by remember { mutableStateOf(false) }

    Heading("Lists")
    ReorderableColumn(
        list = local,
        onSettle = { from, to ->
            local = local.toMutableList().apply { add(to, removeAt(from)) }
            scope.launch { c.tasks.setListOrder(local.map { it.id }) }
        },
        onMove = { haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { _, l, dragging ->
        key(l.id) { ReorderableItem {
            Row(
                Modifier.fillMaxWidth()
                    .shadow(if (dragging) 8.dp else 0.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { editing = l }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(listColor(l.color), 14.dp)
                Spacer(Modifier.width(14.dp))
                Text(l.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = {}, modifier = Modifier.draggableHandle()) {
                    Icon(Icons.Rounded.DragHandle, "Reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } }
    }
    Spacer(Modifier.height(12.dp))
    FilledTonalButton(onClick = { adding = true }) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("New list")
    }

    if (adding) {
        ListDialog(null, canDelete = false, onDismiss = { adding = false }, onSave = { name, color ->
            adding = false
            scope.launch { c.tasks.upsertList(TaskList(name = name, color = color, sortOrder = lists.size)) }
        }, onDelete = {})
    }
    editing?.let { l ->
        ListDialog(l, canDelete = lists.size > 1, onDismiss = { editing = null }, onSave = { name, color ->
            editing = null
            scope.launch { c.tasks.upsertList(l.copy(name = name, color = color)) }
        }, onDelete = {
            editing = null
            scope.launch { c.tasks.deleteList(l.id, lists.first { it.id != l.id }.id) }
        })
    }
}

@Composable
private fun Reminders(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    SwitchRow("Full-screen reminder on lock screen", s.fullScreenAlarms) { scope.launch { c.settings.setFullScreenAlarms(it) } }
    SwitchRow("Pop-up over other apps", s.popupOverApps) { scope.launch { c.settings.setPopupOverApps(it) } }
    SoundRow(ReminderSound.of(s.reminderSound)) { scope.launch { c.settings.setReminderSound(it.name) } }
    SwitchRow("Vibration", s.alarmVibrate) { scope.launch { c.settings.setAlarmVibrate(it) } }
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Heading("Focus timer")
    SwitchRow("Ring and show a card when time is up", s.focusAlarm) { scope.launch { c.settings.setFocusAlarm(it) } }
    Text(
        if (s.focusAlarm) "Rings like an alarm (your reminder sound, at alarm volume) until you answer, for up to 2 minutes."
        else "Just a notification, with the phone's notification sound.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SwitchRow("Start the break by itself", s.focusAutoNext) { scope.launch { c.settings.setFocusAutoNext(it) } }
    Text(
        if (s.focusAutoNext) "The break starts as soon as the focus ends."
        else "When the focus ends, the timer waits until you tap Start break.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    ReminderDefaultsSection(c, s)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    DayPartsSection(c, s)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Heading("Permissions")
    @Suppress("UNUSED_EXPRESSION") refresh
    PermissionRow("Notifications", Channels.canPost(context)) {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    PermissionRow("Full-screen alerts", Channels.canUseFullScreen(context)) {
        if (Build.VERSION.SDK_INT >= 34) {
            context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
        }
    }
    PermissionRow("Reminders pop on screen", Channels.reminderChannelOk(context)) {
        context.startActivity(Channels.fixIntent(context, app.daybook.reminders.LockScreenProblem.CHANNEL_TURNED_DOWN))
    }
    PermissionRow("Display over other apps", Channels.canDrawOverApps(context)) {
        context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }
    PermissionRow("Exact alarms", c.alarms.canScheduleExact()) {
        if (Build.VERSION.SDK_INT >= 31) {
            context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
        }
    }
}

/** Default reminders for new tasks, overall and per list, and how constant reminders repeat. */
@Composable
private fun ReminderDefaultsSection(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    val lists by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    val defaults = s.reminderDefaults
    // null = nothing open, 0 = all lists, otherwise a list id.
    var editing by remember { mutableStateOf<Long?>(null) }

    Heading("Default reminders")
    Text(
        "New tasks with a time start with these. You can still change them on each task, and anything you tell the AI wins for that task.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ValueRow("All lists", ReminderOptions.summary(defaults.all.reminders, defaults.all.constant)) { editing = 0L }
    lists.forEach { l ->
        val own = defaults.lists[l.id]
        ValueRow(
            l.name,
            own?.let { ReminderOptions.summary(it.reminders, it.constant) } ?: "Same as all lists",
            dot = listColor(l.color),
        ) { editing = l.id }
    }

    editing?.let { id ->
        val list = lists.firstOrNull { it.id == id }
        ReminderPresetDialog(
            title = if (list == null) "Reminders for all lists" else "Reminders for ${list.name}",
            initial = if (list == null) defaults.all else defaults.forList(id),
            inheritLabel = if (list != null) "Same as all lists" else null,
            onSave = { preset ->
                val next = when {
                    list == null -> defaults.copy(all = preset ?: defaults.all)
                    preset == null -> defaults.copy(lists = defaults.lists - id)
                    else -> defaults.copy(lists = defaults.lists + (id to preset))
                }
                scope.launch { c.settings.setReminderDefaults(next) }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    Heading("Constant reminders")
    var nagMenu by remember { mutableStateOf(false) }
    Box {
        ValueRow("Remind again every", "${s.nagMinutes} min") { nagMenu = true }
        DropdownMenu(expanded = nagMenu, onDismissRequest = { nagMenu = false }) {
            listOf(5, 10, 15, 30, 60).forEach { m ->
                DropdownMenuItem(text = { Text("$m minutes") }, onClick = {
                    nagMenu = false
                    scope.launch { c.settings.setNagMinutes(m); c.rescheduleAll() }
                })
            }
        }
    }
    SwitchRow("Pause overnight (10 PM – 8 AM)", s.nagPauseOvernight) {
        scope.launch { c.settings.setNagPauseOvernight(it); c.rescheduleAll() }
    }
}

/** Times used for "morning", "this afternoon", "tonight"… when typing, speaking or sending a photo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPartsSection(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Pair<String, Int>?>(null) }
    Heading("Times of day")
    Text(
        "Used when you say or type \"this afternoon\", \"tonight\" and so on, so the task gets a time and shows on the calendar.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    s.dayParts.entries().forEach { (label, minute) ->
        ValueRow(label, Fmt.time(java.time.LocalTime.of(minute / 60, minute % 60))) { editing = label to minute }
    }
    SwitchRow("AI asks which time when it's vague", s.confirmVagueTimes) { scope.launch { c.settings.setConfirmVagueTimes(it) } }

    editing?.let { (label, minute) ->
        val state = androidx.compose.material3.rememberTimePickerState(minute / 60, minute % 60)
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(label) },
            text = { androidx.compose.material3.TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { c.settings.setDayParts(s.dayParts.with(label, state.hour * 60 + state.minute)) }
                    editing = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

/** A setting whose value opens a picker. */
@Composable
private fun ValueRow(label: String, value: String, dot: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Dot(dot, 10.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 210.dp),
        )
        Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Ai(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    val hasKeys by c.secrets.hasKeys.collectAsStateWithLifecycle()
    Heading("Provider")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        AiProvider.entries.forEachIndexed { i, p ->
            SegmentedButton(
                selected = s.aiProvider == p,
                onClick = { scope.launch { c.settings.setAiProvider(p) } },
                shape = SegmentedButtonDefaults.itemShape(i, AiProvider.entries.size),
            ) { Text(p.label) }
        }
    }
    AiProvider.entries.forEach { p ->
        Heading(p.label)
        KeyField(hasKeys[p] == true, onSave = { c.secrets.setApiKey(p, it) }, onClear = { c.secrets.setApiKey(p, null) })
        Spacer(Modifier.height(8.dp))
        val current = if (p == AiProvider.CLAUDE) s.claudeModel else s.geminiModel
        var model by remember(current) { mutableStateOf(current) }
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (model.trim() != current && model.isNotBlank()) {
                    TextButton(onClick = {
                        scope.launch { if (p == AiProvider.CLAUDE) c.settings.setClaudeModel(model) else c.settings.setGeminiModel(model) }
                    }) { Text("Save") }
                }
            },
        )
    }
}

@Composable
private fun KeyField(saved: Boolean, onSave: (String) -> Unit, onClear: () -> Unit) {
    var key by remember { mutableStateOf("") }
    if (saved) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(8.dp))
            Text("API key saved", Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Remove") }
        }
    } else {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("API key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (key.isNotBlank()) TextButton(onClick = { onSave(key.trim()); key = "" }) { Text("Save") }
            },
        )
    }
}

@Composable
private fun Google(c: AppContainer, s: Settings) {
    val scope = rememberCoroutineScope()
    var calendars by remember { mutableStateOf<List<GCalendar>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun enable() {
        c.settings.setGoogleSync(true)
        c.settings.setGoogleAccount("connected")
        c.calendarSync.setPeriodic(true)
        c.calendarSync.pushAll()
        runCatching { calendars = c.calendarSync.calendars() }
            .onSuccess {
                if (s.googleShownCalendars.isEmpty()) {
                    calendars?.firstOrNull { it.primary }?.let { c.settings.setGoogleShownCalendars(setOf(it.id)) }
                }
            }
            .onFailure { error = it.message }
        c.calendarSync.enqueueRefresh()
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val r = runCatching { c.googleAuth.resultFromIntent(result.data) }.getOrNull()
            if (r?.accessToken != null) scope.launch { enable() } else error = "Google access was not granted"
        } else error = "Google access was not granted"
        busy = false
    }

    fun connect() {
        busy = true; error = null
        scope.launch {
            runCatching { c.googleAuth.authorize() }
                .onSuccess { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) {
                        consent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    } else {
                        enable(); busy = false
                    }
                }
                .onFailure { error = it.message ?: "Couldn't reach Google"; busy = false }
        }
    }

    LaunchedEffect(s.googleSync) {
        if (s.googleSync && calendars == null) {
            runCatching { calendars = c.calendarSync.calendars() }.onFailure { error = it.message }
        }
    }

    SwitchRow("Google Calendar", s.googleSync, enabled = !busy) { on ->
        if (on) connect() else scope.launch {
            c.settings.setGoogleSync(false)
            c.settings.setGoogleAccount(null)
            c.calendarSync.setPeriodic(false)
            c.events.clear()
            calendars = null
        }
    }
    error?.let {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (s.googleSync) {
        Heading("Show calendars")
        calendars?.filter { it.id != s.googleTasksCalendarId }?.forEach { cal ->
            val checked = cal.id in s.googleShownCalendars
            Row(
                Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        c.settings.setGoogleShownCalendars(if (checked) s.googleShownCalendars - cal.id else s.googleShownCalendars + cal.id)
                        c.calendarSync.enqueueRefresh()
                    }
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                Text(cal.name)
            }
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = { scope.launch { c.calendarSync.pushAll(); c.calendarSync.enqueueRefresh() } }) {
            Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sync now")
        }
    }
}

@Composable
private fun Backup(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching { c.backup.export(context.contentResolver, uri) }
                .fold({ "Exported $it tasks" }, { "Export failed: ${it.message}" })
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingImport = uri }

    Heading("Backup")
    Button(onClick = { export.launch("daybook-${LocalDate.now()}.json") }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Export JSON")
    }
    Spacer(Modifier.height(8.dp))
    FilledTonalButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Import JSON")
    }
    message?.let { Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium) }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Replace all tasks?") },
            text = { Text("Everything on this phone will be replaced by the backup.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    scope.launch {
                        message = runCatching { c.backup.import(context.contentResolver, uri) }
                            .fold({ c.rescheduleAll(); "Imported $it tasks" }, { "Import failed: ${it.message}" })
                    }
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun SoundRow(current: ReminderSound, onPick: (ReminderSound) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Sound", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(current.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) {
        var picked by remember { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Reminder sound") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ReminderSound.entries.forEach { snd ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    picked = snd
                                    ReminderAlert.play(context, snd)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = picked == snd, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                            Text(snd.label, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onPick(picked); open = false }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null,
            tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
        )
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}
