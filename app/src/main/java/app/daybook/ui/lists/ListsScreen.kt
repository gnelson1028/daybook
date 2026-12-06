package app.daybook.ui.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.AppContainer
import app.daybook.data.model.TaskList
import app.daybook.ui.common.Dot
import app.daybook.ui.common.ListDialog
import app.daybook.ui.common.Fmt
import app.daybook.ui.common.SectionHeader
import app.daybook.ui.common.SwipeTaskRow
import app.daybook.ui.common.TaskActions
import app.daybook.ui.common.SectionOrder
import app.daybook.ui.common.reorderableTasks
import androidx.compose.foundation.lazy.rememberLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import app.daybook.ui.theme.ListColors
import app.daybook.ui.theme.Overdue
import app.daybook.ui.theme.listColor
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListsScreen(
    c: AppContainer,
    today: LocalDate,
    actions: TaskActions,
    onCurrentList: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    val scope = rememberCoroutineScope()
    val lists by c.tasks.observeLists().collectAsStateWithLifecycle(emptyList())
    if (lists.isEmpty()) return
    val pager = rememberPagerState { lists.size }
    var editing by remember { mutableStateOf<TaskList?>(null) }
    var adding by remember { mutableStateOf(false) }

    LaunchedEffect(pager.currentPage, lists) {
        lists.getOrNull(pager.currentPage)?.let { onCurrentList(it.id) }
    }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryScrollableTabRow(
                selectedTabIndex = pager.currentPage.coerceAtMost(lists.lastIndex),
                modifier = Modifier.weight(1f),
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                lists.forEachIndexed { i, l ->
                    Tab(
                        selected = pager.currentPage == i,
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        text = {
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(
                                    onClick = { scope.launch { pager.animateScrollToPage(i) } },
                                    onLongClick = { editing = l },
                                ).padding(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Dot(listColor(l.color), 8.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(l.name)
                            }
                        },
                    )
                }
            }
            IconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, "New list") }
        }
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val list = lists.getOrNull(page) ?: return@HorizontalPager
            ListPage(c, list, lists.associateBy { it.id }, today, actions, contentPadding)
        }
    }

    if (adding) {
        ListDialog(null, canDelete = false, onDismiss = { adding = false }, onSave = { name, color ->
            adding = false
            scope.launch {
                c.tasks.upsertList(TaskList(name = name, color = color, sortOrder = (lists.maxOfOrNull { it.sortOrder } ?: 0) + 1))
                pager.animateScrollToPage(lists.size)
            }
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
private fun ListPage(
    c: AppContainer,
    list: TaskList,
    lists: Map<Long, TaskList>,
    today: LocalDate,
    actions: TaskActions,
    contentPadding: PaddingValues,
) {
    val tasks by remember(list.id) { c.tasks.observeByList(list.id) }.collectAsStateWithLifecycle(emptyList())
    var showClosed by rememberSaveable(list.id) { mutableStateOf(false) }
    val open = tasks.filter { it.isOpen }
    val overdue = open.filter { it.date?.isBefore(today) == true }
    val upcoming = open.filter { it.date != null && !it.date!!.isBefore(today) }.groupBy { it.date!! }.toSortedMap()
    val undated = open.filter { it.date == null }
    val closed = tasks.filter { !it.isOpen }.sortedByDescending { it.completedAt ?: 0 }

    val listState = rememberLazyListState()
    val order = remember(list.id) { SectionOrder() }
    val reorderState = rememberReorderableLazyListState(listState) { from, to -> order.move(from.key, to.key) }
    val row: @Composable (app.daybook.data.model.Task, Modifier) -> Unit = { t, m ->
        SwipeTaskRow(t, lists[t.listId], today, actions, m)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = contentPadding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (overdue.isNotEmpty()) {
            item(key = "oh") { SectionHeader("Overdue", color = Overdue) }
            reorderableTasks("overdue", order.view("overdue", overdue), reorderState, order, actions.reorder, row)
        }
        upcoming.forEach { (date, ts) ->
            item(key = "d$date") { SectionHeader(Fmt.relative(date, today)) }
            reorderableTasks("d$date", order.view("d$date", ts), reorderState, order, actions.reorder, row)
        }
        if (undated.isNotEmpty()) {
            item(key = "nh") { SectionHeader("No date") }
            reorderableTasks("none", order.view("none", undated), reorderState, order, actions.reorder, row)
        }
        if (closed.isNotEmpty()) {
            item(key = "ch") {
                SectionHeader(
                    "Completed & won't do · ${closed.size}",
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { showClosed = !showClosed },
                    trailing = { Icon(if (showClosed) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
                )
            }
            if (showClosed) items(closed.take(100), key = { it.id }) {
                SwipeTaskRow(it, lists[it.listId], today, actions, Modifier.animateItem(), showDate = true)
            }
        }
    }
}
