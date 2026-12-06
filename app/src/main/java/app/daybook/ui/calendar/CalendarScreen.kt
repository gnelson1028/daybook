package app.daybook.ui.calendar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.AppContainer
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.ui.common.AgendaList
import app.daybook.ui.common.Dot
import app.daybook.ui.common.Fmt
import app.daybook.ui.common.TaskActions
import app.daybook.ui.common.agenda
import app.daybook.ui.common.millisToDateTime
import app.daybook.ui.common.startMillis
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

private const val CENTER = 5_000
private val TABS = listOf("Year", "Month", "Week", "Day")

@Composable
fun CalendarScreen(
    c: AppContainer,
    today: LocalDate,
    initialView: Int,
    actions: TaskActions,
    onAdd: (LocalDate, LocalTime?) -> Unit,
    contentPadding: PaddingValues,
) {
    val scope = rememberCoroutineScope()
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedDay)
    val viewPager = rememberPagerState(initialPage = initialView.coerceIn(0, 3)) { 4 }
    val listsRaw by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    val lists = remember(listsRaw) { listsRaw.associateBy { it.id } }
    val firstDow = remember { WeekFields.of(Locale.getDefault()).firstDayOfWeek }

    LaunchedEffect(viewPager) {
        snapshotFlow { viewPager.settledPage }.distinctUntilChanged().collect { c.settings.setLastCalendarView(it) }
    }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (viewPager.currentPage) {
                    0 -> "${selected.year}"
                    1 -> Fmt.monthYear(selected)
                    2 -> Fmt.monthYear(selected.with(TemporalAdjusters.previousOrSame(firstDow)))
                    else -> Fmt.relative(selected, today) + if (selected == today || selected == today.plusDays(1) || selected == today.minusDays(1)) " · " + Fmt.dayMonth(selected) else ""
                },
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { selectedDay = today.toEpochDay() }) {
                Icon(Icons.Rounded.Today, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Today")
            }
        }
        PrimaryTabRow(selectedTabIndex = viewPager.currentPage, containerColor = MaterialTheme.colorScheme.background) {
            TABS.forEachIndexed { i, t ->
                Tab(
                    selected = viewPager.currentPage == i,
                    onClick = { scope.launch { viewPager.animateScrollToPage(i) } },
                    text = { Text(t) },
                )
            }
        }
        // Horizontal swipes move between months/weeks/days, so the view tabs switch by tap.
        HorizontalPager(viewPager, Modifier.weight(1f), userScrollEnabled = false, beyondViewportPageCount = 0) { page ->
            when (page) {
                0 -> YearView(c, today, selected, firstDow) { month ->
                    selectedDay = (if (YearMonth.from(today) == month) today else month.atDay(1)).toEpochDay()
                    scope.launch { viewPager.animateScrollToPage(1) }
                }
                1 -> MonthView(c, today, selected, firstDow, lists, actions, { selectedDay = it.toEpochDay() }, onAdd, contentPadding)
                2 -> TimeGridPager(c, today, selected, days = 7, firstDow, lists, actions, { selectedDay = it.toEpochDay() }, onAdd, contentPadding) { d ->
                    selectedDay = d.toEpochDay(); scope.launch { viewPager.animateScrollToPage(3) }
                }
                else -> TimeGridPager(c, today, selected, days = 1, firstDow, lists, actions, { selectedDay = it.toEpochDay() }, onAdd, contentPadding) {}
            }
        }
    }
}

/** Keeps an "infinite" pager and a selected date in step with each other. */
@Composable
private fun SyncPager(
    pager: PagerState,
    targetPage: Int,
    pageToDate: (Int) -> LocalDate,
    onPageDate: (LocalDate) -> Unit,
) {
    val currentTarget by rememberUpdatedState(targetPage)
    val onPage by rememberUpdatedState(onPageDate)
    val toDate by rememberUpdatedState(pageToDate)
    LaunchedEffect(targetPage) {
        if (pager.currentPage != targetPage) {
            if (kotlin.math.abs(pager.currentPage - targetPage) > 2) pager.scrollToPage(targetPage)
            else pager.animateScrollToPage(targetPage)
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { p ->
            if (p != currentTarget) onPage(toDate(p))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Year

@Composable
private fun YearView(c: AppContainer, today: LocalDate, selected: LocalDate, firstDow: DayOfWeek, onMonth: (YearMonth) -> Unit) {
    val pager = rememberPagerState(initialPage = CENTER) { CENTER * 2 }
    val baseYear = remember { today.year }
    val targetPage = CENTER + (selected.year - baseYear)
    SyncPager(pager, targetPage, { LocalDate.of(baseYear + (it - CENTER), 1, 1) }) { d ->
        onMonth(YearMonth.of(d.year, if (d.year == today.year) today.monthValue else 1))
    }
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
        val year = baseYear + (page - CENTER)
        val start = LocalDate.of(year, 1, 1)
        val end = LocalDate.of(year, 12, 31)
        val busy = rememberBusyDays(c, start, end)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            (0 until 4).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    (1..3).forEach { col ->
                        val ym = YearMonth.of(year, row * 3 + col)
                        MiniMonth(ym, today, busy, firstDow, Modifier.weight(1f)) { onMonth(ym) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniMonth(ym: YearMonth, today: LocalDate, busy: Set<LocalDate>, firstDow: DayOfWeek, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.padding(6.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickableCompat(onClick = onClick).padding(6.dp),
    ) {
        Text(
            Fmt.monthName(ym.monthValue),
            style = MaterialTheme.typography.labelLarge,
            color = if (YearMonth.from(today) == ym) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        monthWeeks(ym, firstDow).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { d ->
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (d.month == ym.month) {
                            val isBusy = d in busy
                            val isToday = d == today
                            Box(
                                Modifier.fillMaxSize().padding(1.dp).clip(CircleShape).background(
                                    when {
                                        isToday -> MaterialTheme.colorScheme.primary
                                        isBusy -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.background
                                    },
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${d.dayOfMonth}",
                                    fontSize = 8.sp,
                                    lineHeight = 8.sp,
                                    style = androidx.compose.ui.text.TextStyle(
                                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberBusyDays(c: AppContainer, start: LocalDate, end: LocalDate): Set<LocalDate> {
    val tasks by remember(start, end) { c.tasks.observeRange(start, end) }.collectAsStateWithLifecycle(emptyList())
    val events by remember(start, end) { c.events.observeRange(start.startMillis(), end.plusDays(1).startMillis()) }
        .collectAsStateWithLifecycle(emptyList())
    return remember(tasks, events) {
        buildSet {
            tasks.forEach { t -> if (t.isOpen) t.date?.let(::add) }
            events.forEach { e -> addAll(eventDays(e)) }
        }
    }
}

private fun eventDays(e: CalendarEvent): List<LocalDate> {
    val s = millisToDateTime(e.startMillis).toLocalDate()
    val last = millisToDateTime((e.endMillis - 1).coerceAtLeast(e.startMillis)).toLocalDate()
    val n = ChronoUnit.DAYS.between(s, last).coerceIn(0, 60)
    return (0..n).map { s.plusDays(it) }
}

private fun monthWeeks(ym: YearMonth, firstDow: DayOfWeek): List<List<LocalDate>> {
    val start = ym.atDay(1).with(TemporalAdjusters.previousOrSame(firstDow))
    return (0 until 6).map { w -> (0 until 7).map { start.plusDays((w * 7 + it).toLong()) } }
}

// ---------------------------------------------------------------------------------------------
// Month

@Composable
private fun MonthView(
    c: AppContainer,
    today: LocalDate,
    selected: LocalDate,
    firstDow: DayOfWeek,
    lists: Map<Long, TaskList>,
    actions: TaskActions,
    onSelect: (LocalDate) -> Unit,
    onAdd: (LocalDate, LocalTime?) -> Unit,
    contentPadding: PaddingValues,
) {
    val base = remember { YearMonth.from(today) }
    val pager = rememberPagerState(initialPage = CENTER) { CENTER * 2 }
    val target = CENTER + ChronoUnit.MONTHS.between(base, YearMonth.from(selected)).toInt()
    SyncPager(pager, target, { base.plusMonths((it - CENTER).toLong()).atDay(1) }) { first ->
        onSelect(if (YearMonth.from(first) == YearMonth.from(today)) today else first)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            (0 until 7).forEach { i ->
                Text(
                    Fmt.weekdayLetter(LocalDate.of(2024, 1, 1).with(TemporalAdjusters.nextOrSame(firstDow)).plusDays(i.toLong())),
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().height(52.dp * 6), beyondViewportPageCount = 1) { page ->
            val ym = base.plusMonths((page - CENTER).toLong())
            val weeks = monthWeeks(ym, firstDow)
            val tasks by remember(ym) { c.tasks.observeRange(weeks.first().first(), weeks.last().last()) }
                .collectAsStateWithLifecycle(emptyList())
            val events by remember(ym) {
                c.events.observeRange(weeks.first().first().startMillis(), weeks.last().last().plusDays(1).startMillis())
            }.collectAsStateWithLifecycle(emptyList())
            val taskDays = remember(tasks) { tasks.filter { it.isOpen }.mapNotNull { it.date }.toSet() }
            val eventDays = remember(events) { events.flatMap(::eventDays).toSet() }
            Column(Modifier.padding(horizontal = 8.dp)) {
                weeks.forEach { week ->
                    Row(Modifier.fillMaxWidth().height(52.dp)) {
                        week.forEach { d ->
                            DayCell(
                                d, inMonth = d.month == ym.month, today = today, selected = d == selected,
                                hasTask = d in taskDays, hasEvent = d in eventDays,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelect(d) },
                                onLongClick = { onAdd(d, null) },
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        DayPanel(c, today, selected, lists, actions, Modifier.weight(1f), contentPadding)
    }
}

@Composable
private fun DayCell(
    d: LocalDate,
    inMonth: Boolean,
    today: LocalDate,
    selected: Boolean,
    hasTask: Boolean,
    hasEvent: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
            .combinedClickableCompat(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val isToday = d == today
        Box(
            Modifier.size(28.dp).clip(CircleShape)
                .background(if (isToday) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "${d.dayOfMonth}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday || selected) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    !inMonth -> MaterialTheme.colorScheme.outline
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Row(Modifier.height(8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasTask) Dot(MaterialTheme.colorScheme.primary, 5.dp)
            if (hasEvent) Dot(MaterialTheme.colorScheme.tertiary, 5.dp)
        }
    }
}

@Composable
private fun DayPanel(
    c: AppContainer,
    today: LocalDate,
    day: LocalDate,
    lists: Map<Long, TaskList>,
    actions: TaskActions,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val tasks by remember(day) { c.tasks.observeOn(day) }.collectAsStateWithLifecycle(emptyList())
    val events by remember(day) { c.events.observeRange(day.startMillis(), day.plusDays(1).startMillis()) }
        .collectAsStateWithLifecycle(emptyList())
    val items = remember(tasks, events, day) { agenda(tasks.filter { it.isOpen }, events, day) }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 96.dp),
    ) {
        AgendaList(items, lists, today, actions)
    }
}

// ---------------------------------------------------------------------------------------------
// Week & day time grid

private val HOUR = 56.dp

@Composable
private fun TimeGridPager(
    c: AppContainer,
    today: LocalDate,
    selected: LocalDate,
    days: Int,
    firstDow: DayOfWeek,
    lists: Map<Long, TaskList>,
    actions: TaskActions,
    onSelect: (LocalDate) -> Unit,
    onAdd: (LocalDate, LocalTime?) -> Unit,
    contentPadding: PaddingValues,
    onDayHeader: (LocalDate) -> Unit,
) {
    val base = remember { if (days == 7) today.with(TemporalAdjusters.previousOrSame(firstDow)) else today }
    val pager = rememberPagerState(initialPage = CENTER) { CENTER * 2 }
    val selStart = if (days == 7) selected.with(TemporalAdjusters.previousOrSame(firstDow)) else selected
    val target = CENTER + (ChronoUnit.DAYS.between(base, selStart) / days).toInt()
    SyncPager(pager, target, { base.plusDays(((it - CENTER) * days).toLong()) }) { start ->
        onSelect(if (days == 7 && !today.isBefore(start) && today.isBefore(start.plusDays(7))) today else start)
    }
    val is24 = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
    val vScroll = rememberScrollState(initial = with(androidx.compose.ui.platform.LocalDensity.current) { (HOUR * 7).roundToPx() })

    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
        val start = base.plusDays(((page - CENTER) * days).toLong())
        val dates = (0 until days).map { start.plusDays(it.toLong()) }
        val tasks by remember(start) { c.tasks.observeRange(dates.first(), dates.last()) }.collectAsStateWithLifecycle(emptyList())
        val events by remember(start) {
            c.events.observeRange(dates.first().startMillis(), dates.last().plusDays(1).startMillis())
        }.collectAsStateWithLifecycle(emptyList())

        Column(Modifier.fillMaxSize()) {
            // Day headers + all-day / untimed row
            Row(Modifier.fillMaxWidth().padding(start = 44.dp, end = 4.dp)) {
                dates.forEach { d ->
                    Column(
                        Modifier.weight(1f).padding(2.dp).clip(RoundedCornerShape(10.dp))
                            .combinedClickableCompat(onClick = { onSelect(d); onDayHeader(d) }, onLongClick = { onAdd(d, null) })
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (days == 7) {
                            Text(Fmt.weekdayLetter(d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${d.dayOfMonth}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                        val untimed = tasks.filter { it.dueDate == d.toEpochDay() && it.time == null && it.isOpen }
                        val allDay = events.filter { it.allDay && d in eventDays(it) }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            allDay.take(if (days == 7) 2 else 4).forEach { e -> MiniBlock(e.title, eventColor(e), null) }
                            untimed.take(if (days == 7) 3 else 6).forEach { t ->
                                MiniBlock(t.title, taskColor(t, lists), onClick = { actions.open(t) })
                            }
                            val more = untimed.size + allDay.size - (if (days == 7) 5 else 10)
                            if (more > 0) Text("+$more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).verticalScroll(vScroll)) {
                Row(Modifier.fillMaxWidth().height(HOUR * 24).padding(bottom = 0.dp)) {
                    Column(Modifier.width(44.dp)) {
                        (0 until 24).forEach { h ->
                            Box(Modifier.height(HOUR).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                if (h > 0) Text(
                                    hourLabel(h, is24),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 0.dp),
                                )
                            }
                        }
                    }
                    dates.forEach { d ->
                        val dayTasks = tasks.filter { it.dueDate == d.toEpochDay() && it.time != null && it.status != app.daybook.data.model.TaskStatus.WONT_DO }
                        val dayEvents = events.filter { !it.allDay && d in eventDays(it) }
                        DayColumn(
                            day = d, today = today, tasks = dayTasks, events = dayEvents, lists = lists,
                            onOpen = actions.open, onAdd = onAdd,
                            modifier = Modifier.weight(1f).fillMaxSize(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(contentPadding.calculateBottomPadding()))
        }
    }
}

@Composable
private fun MiniBlock(title: String, color: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)?) {
    Text(
        title,
        maxLines = 1,
        fontSize = 10.sp,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.22f))
            .let { if (onClick != null) it.combinedClickableCompat(onClick = onClick) else it }
            .padding(horizontal = 3.dp, vertical = 1.dp),
    )
}

private fun taskColor(t: Task, lists: Map<Long, TaskList>) = app.daybook.ui.theme.listColor(lists[t.listId]?.color ?: 0)

@Composable
private fun eventColor(e: CalendarEvent) =
    e.color?.let { androidx.compose.ui.graphics.Color(it) } ?: MaterialTheme.colorScheme.tertiary


@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)? = null) =
    combinedClickable(onClick = onClick, onLongClick = onLongClick)

/** "9 AM" / "21" style hour label that fits the narrow time column. */
private fun hourLabel(h: Int, is24: Boolean): String {
    val pattern = if (is24) "H:00" else "h a"
    return LocalTime.of(h, 0).format(java.time.format.DateTimeFormatter.ofPattern(pattern))
}
