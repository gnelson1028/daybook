package app.daybook.ui.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.daybook.data.model.CalendarEvent
import app.daybook.data.model.Task
import app.daybook.data.model.TaskList
import app.daybook.ui.common.millisToDateTime
import app.daybook.ui.theme.listColor
import java.time.LocalDate
import java.time.LocalTime

private val HOUR_H = 56.dp

/** Minutes per calendar slot. */
private const val SLOT = 15

private data class Block(
    val key: String,
    val title: String,
    val startMin: Int,
    val endMin: Int,
    val color: Color,
    val done: Boolean,
    val task: Task?,
    var lane: Int = 0,
    var lanes: Int = 1,
)

/** One day of the time grid: hour lines, task and event blocks, long-press to add. */
@Composable
internal fun DayColumn(
    day: LocalDate,
    today: LocalDate,
    tasks: List<Task>,
    events: List<CalendarEvent>,
    lists: Map<Long, TaskList>,
    onOpen: (Task) -> Unit,
    onAdd: (LocalDate, LocalTime?) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val hourPx = with(density) { HOUR_H.toPx() }
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val nowColor = MaterialTheme.colorScheme.primary
    val eventFallback = MaterialTheme.colorScheme.tertiary

    val blocks = remember(tasks, events, day, lists) {
        val list = mutableListOf<Block>()
        tasks.forEach { t ->
            // Odd times (a task snoozed to 2:18) fill the quarter-hour slot they fall in (2:15).
            val s = (t.dueTime ?: return@forEach) / SLOT * SLOT
            list += Block("t${t.id}", t.title, s, (s + t.durationMinutes.coerceAtLeast(SLOT)).coerceAtMost(24 * 60),
                listColor(lists[t.listId]?.color ?: 0), !t.isOpen, t)
        }
        events.forEach { e ->
            val s = millisToDateTime(e.startMillis)
            val en = millisToDateTime(e.endMillis)
            val sm = if (s.toLocalDate().isBefore(day)) 0 else s.toLocalTime().toSecondOfDay() / 60
            val em = if (en.toLocalDate().isAfter(day)) 24 * 60 else en.toLocalTime().toSecondOfDay() / 60
            list += Block("e${e.key}", e.title, sm, em.coerceAtLeast(sm + 15), e.color?.let { Color(it) } ?: eventFallback, false, null)
        }
        layoutLanes(list)
    }

    BoxWithConstraints(
        modifier
            .pointerInput(day) {
                // Tap (or long-press) an empty slot to add a task there, snapped to the half hour.
                val add = { pos: Offset ->
                    val minutes = ((pos.y / hourPx) * 60).toInt().coerceIn(0, 24 * 60 - 1)
                    val snapped = (minutes / 30) * 30
                    onAdd(day, LocalTime.of(snapped / 60, snapped % 60))
                }
                detectTapGestures(onTap = add, onLongPress = add)
            },
    ) {
        val width = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            for (h in 1 until 24) {
                drawLine(lineColor, Offset(0f, h * hourPx), Offset(size.width, h * hourPx), strokeWidth = 1f)
            }
            drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1f)
            if (day == today) {
                val now = LocalTime.now()
                val y = (now.hour + now.minute / 60f) * hourPx
                drawLine(nowColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
                drawCircle(nowColor, 8f, Offset(4f, y))
            }
        }
        blocks.forEach { b ->
            val top: Dp = HOUR_H * (b.startMin / 60f)
            val height: Dp = (HOUR_H * ((b.endMin - b.startMin) / 60f)).coerceAtLeast(20.dp)
            val laneW = width / b.lanes
            Box(
                Modifier
                    .offset(x = laneW * b.lane, y = top)
                    .width(laneW)
                    .height(height)
                    .padding(1.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(b.color.copy(alpha = if (b.task != null) 0.85f else 0.28f))
                    .let { m -> b.task?.let { t -> m.clickable { onOpen(t) } } ?: m }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    b.title,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    color = if (b.task != null) Color.White else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (b.done) TextDecoration.LineThrough else null,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Puts overlapping blocks side by side. */
private fun layoutLanes(blocks: MutableList<Block>): List<Block> {
    val sorted = blocks.sortedWith(compareBy({ it.startMin }, { -it.endMin }))
    var cluster = mutableListOf<Block>()
    var clusterEnd = -1
    val laneEnds = mutableListOf<Int>()
    fun close() {
        val n = laneEnds.size.coerceAtLeast(1)
        cluster.forEach { it.lanes = n }
        cluster = mutableListOf()
        laneEnds.clear()
    }
    for (b in sorted) {
        if (b.startMin >= clusterEnd && cluster.isNotEmpty()) close()
        val lane = laneEnds.indexOfFirst { it <= b.startMin }
        if (lane >= 0) { b.lane = lane; laneEnds[lane] = b.endMin } else { b.lane = laneEnds.size; laneEnds += b.endMin }
        cluster += b
        clusterEnd = maxOf(clusterEnd, b.endMin)
    }
    close()
    return sorted
}
