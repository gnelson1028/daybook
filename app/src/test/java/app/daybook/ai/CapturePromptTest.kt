package app.daybook.ai

import app.daybook.data.model.RepeatType
import app.daybook.ui.ai.toTask
import app.daybook.data.model.TaskList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CapturePromptTest {
    private val lists = listOf("Personal", "Work")
    private val taskLists = listOf(TaskList(id = 1, name = "Personal", color = 0), TaskList(id = 2, name = "Work", color = 1))

    private fun parse(json: String) = CapturePrompt.parseTasks(Json.parseToJsonElement(json) as JsonObject, lists)

    @Test fun readsReminderRepeatAndList() {
        val t = parse(
            """{"tasks":[{"title":"Pay rent","date":"2026-12-31","time":"09:30","list":"work",
               "repeat":{"type":"MONTHLY"},"reminder_days_before":1}]}""",
        ).single()
        assertEquals(LocalDate.of(2026, 12, 31), t.date)
        assertEquals(LocalTime.of(9, 30), t.time)
        assertEquals("Work", t.list)
        assertEquals(RepeatType.MONTHLY, t.repeat.type)
        assertEquals(1, t.reminderDays)
        assertEquals(1, t.toTask(taskLists, 1).reminderDays)
    }

    @Test fun timedTaskRemindsOnTheDayByDefault() {
        val t = parse("""{"tasks":[{"title":"Dentist","date":"2026-12-07","time":"15:00","list":"Personal"}]}""").single()
        assertEquals(0, t.toTask(taskLists, 1).reminderDays)
    }

    @Test fun noReminderWhenAsked() {
        val t = parse("""{"tasks":[{"title":"Gym","date":"2026-12-07","time":"18:00","list":"Personal","no_reminder":true}]}""").single()
        assertNull(t.toTask(taskLists, 1).reminderDays)
    }

    @Test fun undatedTaskHasNoReminder() {
        val t = parse("""{"tasks":[{"title":"Read a book","date":null,"time":null,"list":"Personal","reminder_days_before":0}]}""").single()
        assertNull(t.toTask(taskLists, 1).reminderDays)
    }
}
