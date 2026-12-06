package app.daybook.ai

import app.daybook.data.model.RepeatType
import app.daybook.ui.ai.toTask
import app.daybook.data.model.TaskList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import app.daybook.data.model.DayParts
import app.daybook.data.model.ReminderDefaults
import app.daybook.data.model.ReminderPreset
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
               "repeat":{"type":"MONTHLY"},"reminders_minutes_before":[1440, 60]}]}""",
        ).single()
        assertEquals(LocalDate.of(2026, 12, 31), t.date)
        assertEquals(LocalTime.of(9, 30), t.time)
        assertEquals("Work", t.list)
        assertEquals(RepeatType.MONTHLY, t.repeat.type)
        assertEquals(listOf(1440, 60), t.reminders)
        // The user's words win over the Work defaults.
        assertEquals(listOf(1440, 60), t.toTask(taskLists, 1, defaults).reminders)
    }

    // Personal: at the time; Work: 15 min + 1 hour, constant.
    private val defaults = ReminderDefaults(
        all = ReminderPreset(listOf(0)),
        lists = mapOf(2L to ReminderPreset(listOf(15, 60), constant = true)),
    )

    @Test fun timedTaskGetsItsListDefaults() {
        val personal = parse("""{"tasks":[{"title":"Dentist","date":"2026-12-07","time":"15:00","list":"Personal"}]}""").single()
        assertEquals(listOf(0), personal.toTask(taskLists, 1, defaults).reminders)
        val work = parse("""{"tasks":[{"title":"Standup","date":"2026-12-07","time":"09:00","list":"Work","constant":false}]}""").single()
        val task = work.toTask(taskLists, 1, defaults)
        assertEquals(listOf(15, 60), task.reminders)
        assertTrue("a plain false isn't the user asking", task.constant)
    }

    @Test fun noReminderWhenAsked() {
        val t = parse("""{"tasks":[{"title":"Gym","date":"2026-12-07","time":"18:00","list":"Work","no_reminder":true}]}""").single()
        val task = t.toTask(taskLists, 1, defaults)
        assertTrue(task.reminders.isEmpty())
        assertFalse(task.constant)
    }

    @Test fun undatedTaskHasNoReminder() {
        val t = parse("""{"tasks":[{"title":"Read a book","date":null,"time":null,"list":"Personal","reminders_minutes_before":[0]}]}""").single()
        assertFalse(t.toTask(taskLists, 1, defaults).hasReminder)
    }

    @Test fun olderReminderWordingStillWorks() {
        val t = parse("""{"tasks":[{"title":"Bills","date":"2026-12-07","time":"10:00","list":"Personal","reminder_days_before":2}]}""").single()
        assertEquals(listOf(2880), t.reminders)
    }

    @Test fun questionOptions() {
        val q = CapturePrompt.parseQuestion(
            Json.parseToJsonElement("""{"question":"What time this afternoon?","options":["2:00 PM","3:00 PM","3:00 PM",""]}""") as JsonObject,
        )
        assertEquals("What time this afternoon?", q.text)
        assertEquals(listOf("2:00 PM", "3:00 PM"), q.options)
    }

    @Test fun promptKnowsTimesOfDay() {
        val ctx = CaptureContext(LocalDate.of(2026, 12, 6), lists, "10:00", DayParts(afternoon = 15 * 60), confirmVague = true)
        val prompt = CapturePrompt.system(ctx)
        assertTrue(prompt.contains("afternoon = 15:00"))
        assertTrue(prompt.contains("confirm the time"))
        assertFalse(CapturePrompt.system(ctx.copy(confirmVague = false)).contains("confirm the time"))
    }
}
