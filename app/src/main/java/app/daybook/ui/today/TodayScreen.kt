package app.daybook.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.AppContainer
import app.daybook.data.prefs.Settings
import app.daybook.ui.common.AgendaItem
import app.daybook.ui.common.EventRow
import app.daybook.ui.common.Fmt
import app.daybook.ui.common.SectionHeader
import app.daybook.ui.common.SwipeTaskRow
import app.daybook.ui.common.TaskActions
import app.daybook.ui.common.agenda
import app.daybook.ui.common.SectionOrder
import app.daybook.ui.common.reorderableTasks
import androidx.compose.foundation.lazy.rememberLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import app.daybook.ui.common.startMillis
import app.daybook.ui.theme.Overdue
import java.time.LocalDate

@Composable
fun TodayScreen(
    c: AppContainer,
    today: LocalDate,
    settings: Settings,
    actions: TaskActions,
    contentPadding: PaddingValues,
) {
    val todays by remember(today) { c.tasks.observeOn(today) }.collectAsStateWithLifecycle(emptyList())
    val overdue by remember(today) { c.tasks.observeOverdue(today) }.collectAsStateWithLifecycle(emptyList())
    val week by remember(today) { c.tasks.observeRange(today.plusDays(1), today.plusDays(7)) }.collectAsStateWithLifecycle(emptyList())
    val events by remember(today) {
        c.events.observeRange(today.startMillis(), today.plusDays(8).startMillis())
    }.collectAsStateWithLifecycle(emptyList())
    val listsRaw by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    val lists = remember(listsRaw) { listsRaw.associateBy { it.id } }

    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var showClosed by rememberSaveable { mutableStateOf(false) }

    val openToday = todays.filter { it.isOpen }
    val closedToday = todays.filter { !it.isOpen }.sortedByDescending { it.completedAt ?: 0 }
    val todayEvents = remember(events, today) {
        agenda(emptyList(), events, today).filterIsInstance<AgendaItem.E>()
    }

    val listState = rememberLazyListState()
    val order = remember { SectionOrder() }
    val reorderState = rememberReorderableLazyListState(listState) { from, to -> order.move(from.key, to.key) }
    val row: @Composable (app.daybook.data.model.Task, Modifier) -> Unit = { t, m ->
        SwipeTaskRow(t, lists[t.listId], today, actions, m)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "header") {
            Column(Modifier.padding(start = 4.dp, bottom = 12.dp)) {
                Text(Fmt.weekday(today), style = MaterialTheme.typography.displayMedium)
                Text(
                    Fmt.dayMonthYear(today),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        item(key = "reminder_setup") {
            app.daybook.ui.common.ReminderSetupBanner(settings, Modifier.padding(bottom = 8.dp))
        }

        fun overdueSection() {
            if (overdue.isEmpty()) return
            item(key = "overdue_h") { SectionHeader("Overdue · ${overdue.size}", color = Overdue) }
            reorderableTasks("overdue", order.view("overdue", overdue), reorderState, order, actions.reorder, row)
        }

        if (settings.overdueOnTop) overdueSection()

        items(todayEvents, key = { it.key }) { e -> EventRow(e.event, Modifier.animateItem()) }
        reorderableTasks("today", order.view("today", openToday), reorderState, order, actions.reorder, row)

        item(key = "strip") {
            WeekStrip(
                today = today,
                counts = (1..7).associate { off ->
                    val d = today.plusDays(off.toLong())
                    val n = week.count { it.dueDate == d.toEpochDay() && it.isOpen } +
                        events.count { e -> agenda(emptyList(), listOf(e), d).isNotEmpty() }
                    d to n
                },
                selected = selectedDay?.let(LocalDate::ofEpochDay),
                onSelect = { d -> selectedDay = if (selectedDay == d.toEpochDay()) null else d.toEpochDay() },
            )
        }

        selectedDay?.let(LocalDate::ofEpochDay)?.let { day ->
            val dayTasks = week.filter { it.dueDate == day.toEpochDay() && it.isOpen }
            val dayEvents = agenda(emptyList(), events, day).filterIsInstance<AgendaItem.E>()
            item(key = "sel_h") { SectionHeader(Fmt.relative(day, today)) }
            items(dayEvents, key = { "s" + it.key }) { e -> EventRow(e.event, Modifier.animateItem()) }
            reorderableTasks("day$day", order.view("day$day", dayTasks), reorderState, order, actions.reorder, row)
        }

        if (!settings.overdueOnTop) overdueSection()

        if (settings.showClosedOnToday && closedToday.isNotEmpty()) {
            item(key = "closed_h") {
                SectionHeader(
                    "Completed & won't do · ${closedToday.size}",
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { showClosed = !showClosed },
                    trailing = {
                        Icon(
                            if (showClosed) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
            if (showClosed) {
                items(closedToday, key = { "c${it.id}" }) { t ->
                    SwipeTaskRow(t, lists[t.listId], today, actions, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun WeekStrip(
    today: LocalDate,
    counts: Map<LocalDate, Int>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        (1..7).forEach { off ->
            val d = today.plusDays(off.toLong())
            val isSel = d == selected
            val n = counts[d] ?: 0
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSel) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                    )
                    .clickable { onSelect(d) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    Fmt.weekdayShort(d).take(3),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "${d.dayOfMonth}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Box(Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                    if (n > 0) {
                        Text(
                            "$n",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
