package app.daybook.ui.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.daybook.data.model.Task
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState

/**
 * Local ordering for drag-to-reorder sections inside one LazyColumn. While a section is being
 * dragged (and until the database catches up) it shows the locally moved order, so nothing jumps.
 * Items can only move within their own section.
 */
class SectionOrder {
    private val local = mutableStateMapOf<String, List<Task>>()
    private var dragging by mutableStateOf<String?>(null)

    /** The order to display for [section], given the latest list from the database. */
    fun view(section: String, source: List<Task>): List<Task> {
        val l = local[section] ?: return source
        if (dragging == section) return l
        val byId = source.associateBy { it.id }
        return if (byId.keys == l.mapTo(HashSet()) { it.id }) l.mapNotNull { byId[it.id] } else source
    }

    fun start(section: String, current: List<Task>) {
        local[section] = current
        dragging = section
    }

    /** Called by the reorderable state; ignores moves across sections. */
    fun move(fromKey: Any, toKey: Any) {
        val (fs, fid) = parse(fromKey) ?: return
        val (ts, tid) = parse(toKey) ?: return
        if (fs != ts || fs != dragging) return
        val list = local[fs]?.toMutableList() ?: return
        val from = list.indexOfFirst { it.id == fid }
        val to = list.indexOfFirst { it.id == tid }
        if (from < 0 || to < 0) return
        list.add(to, list.removeAt(from))
        local[fs] = list
    }

    /** Ends the drag and returns the new id order to persist. */
    fun stop(): List<Long>? {
        val s = dragging ?: return null
        dragging = null
        return local[s]?.map { it.id }
    }

    companion object {
        fun key(section: String, id: Long) = "$section|$id"
        private fun parse(key: Any): Pair<String, Long>? {
            val s = key as? String ?: return null
            val i = s.lastIndexOf('|')
            if (i < 0) return null
            return s.substring(0, i) to (s.substring(i + 1).toLongOrNull() ?: return null)
        }
    }
}

/** Emits a section of tasks the user can long-press and drag to reorder. */
fun LazyListScope.reorderableTasks(
    section: String,
    tasks: List<Task>,
    state: ReorderableLazyListState,
    order: SectionOrder,
    onSettled: (List<Long>) -> Unit,
    row: @Composable (task: Task, modifier: Modifier) -> Unit,
) {
    items(tasks, key = { SectionOrder.key(section, it.id) }) { t ->
        ReorderableItem(state, key = SectionOrder.key(section, t.id)) { isDragging ->
            val haptic = LocalHapticFeedback.current
            val elevation by animateDpAsState(if (isDragging) 10.dp else 0.dp, label = "drag")
            row(
                t,
                Modifier
                    .shadow(elevation, RoundedCornerShape(16.dp))
                    .longPressDraggableHandle(
                        onDragStarted = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            order.start(section, tasks)
                        },
                        onDragStopped = { order.stop()?.let(onSettled) },
                    ),
            )
        }
    }
}
