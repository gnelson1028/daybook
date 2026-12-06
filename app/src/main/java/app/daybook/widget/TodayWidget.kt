package app.daybook.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.daybook.MainActivity
import app.daybook.container
import app.daybook.data.model.Task
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = LocalDate.now()
        val tasks = context.container.tasks.openUpTo(today)
        val locale = Locale.getDefault()
        val weekday = today.format(DateTimeFormatter.ofPattern("EEEE", locale))
        val dayMonth = today.format(DateTimeFormatter.ofPattern("d MMM", locale))
        provideContent {
            GlanceTheme { Content(tasks, today, weekday, dayMonth) }
        }
    }

    @Composable
    private fun Content(tasks: List<Task>, today: LocalDate, weekday: String, dayMonth: String) {
        val open = actionStartActivity<MainActivity>()
        Column(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(20.dp).padding(14.dp),
        ) {
            Row(GlanceModifier.fillMaxWidth().clickable(open), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    weekday,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    dayMonth,
                    style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 14.sp),
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            if (tasks.isEmpty()) {
                Text("—", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp))
            } else {
                LazyColumn {
                    items(tasks, itemId = { it.id }) { t ->
                        val overdue = (t.dueDate ?: today.toEpochDay()) < today.toEpochDay()
                        val time = t.time?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                        CheckBox(
                            checked = false,
                            onCheckedChange = actionRunCallback<CompleteTaskAction>(actionParametersOf(TaskIdKey to t.id)),
                            text = listOfNotNull(time, t.title).joinToString("  "),
                            style = TextStyle(
                                color = if (overdue) GlanceTheme.colors.error else GlanceTheme.colors.onSurface,
                                fontSize = 14.sp,
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) {
            runCatching { TodayWidget().updateAll(context) }
        }
    }
}

val TaskIdKey = ActionParameters.Key<Long>("task_id")

class CompleteTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TaskIdKey] ?: return
        context.container.taskService.complete(id)
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}
