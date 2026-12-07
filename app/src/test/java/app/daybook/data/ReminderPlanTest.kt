package app.daybook.data

import app.daybook.data.backup.BackupManager
import app.daybook.data.model.NagRule
import app.daybook.data.model.ReminderPlan
import app.daybook.data.model.ReminderStage
import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.Task
import app.daybook.domain.TaskService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class ReminderPlanTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 7)
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = LocalDateTime.of(d, java.time.LocalTime.of(h, m)).toInstant(zone).toEpochMilli()
    private val nag = NagRule(everyMinutes = 10, pauseOvernight = true)

    // Due 15:00 with reminders 1 hour early, 15 min before and at the time.
    private val task = Task(title = "Dentist", dueDate = day.toEpochDay(), dueTime = 15 * 60, reminders = listOf(60, 15, 0))

    @Test fun firesEachReminderInTurn() {
        assertEquals(at(14), ReminderPlan.next(task, at(9), nag, zone))
        assertEquals(at(14, 45), ReminderPlan.next(task, at(14), nag, zone))
        assertEquals(at(15), ReminderPlan.next(task, at(14, 45), nag, zone))
        assertNull(ReminderPlan.next(task, at(15), nag, zone))
    }

    @Test fun constantKeepsGoingEveryFewMinutes() {
        val c = task.copy(constant = true)
        assertEquals(at(15, 10), ReminderPlan.next(c, at(15), nag, zone))
        assertEquals(at(15, 20), ReminderPlan.next(c, at(15, 12), nag, zone))
    }

    @Test fun constantPausesOvernight() {
        val late = task.copy(dueTime = 21 * 60 + 55, reminders = emptyList(), constant = true)
        assertEquals(at(8, 0, day.plusDays(1)), ReminderPlan.next(late, at(21, 56), nag, zone))
        assertEquals(at(22, 5), ReminderPlan.next(late, at(21, 56), nag.copy(pauseOvernight = false), zone))
    }

    @Test fun snoozeHoldsEverythingBack() {
        val snoozed = task.copy(constant = true, snoozedUntil = at(16))
        assertEquals(at(16), ReminderPlan.next(snoozed, at(15), nag, zone))
        // After it fires, the nagging carries on from the snoozed time.
        assertEquals(at(16, 10), ReminderPlan.next(snoozed, at(16), nag, zone))
    }

    @Test fun undatedNeverFires() {
        assertNull(ReminderPlan.next(task.copy(dueDate = null), at(9), nag, zone))
    }

    @Test fun untimedRemindsFromNine() {
        val t = task.copy(dueTime = null, reminders = listOf(0, 1440))
        assertEquals(at(9, 0, day.minusDays(1)), ReminderPlan.next(t, at(8, 0, day.minusDays(1)), nag, zone))
        assertEquals(at(9), ReminderPlan.next(t, at(10, 0, day.minusDays(1)), nag, zone))
    }

    @Test fun snoozePastStartMovesTheTask() {
        val moved = TaskService.snoozedTask(task, at(14, 18), zone)
        // 14:18 is before the 15:00 start: just remind again.
        assertEquals(15 * 60, moved.dueTime)
        val later = TaskService.snoozedTask(task, at(15, 18), zone)
        assertEquals(15 * 60 + 18, later.dueTime)
        assertEquals(15 * 60, later.originalTime)
        assertEquals(day.toEpochDay(), later.originalDate)
        // Snoozing again keeps the first original time.
        val again = TaskService.snoozedTask(later, at(16, 2), zone)
        assertEquals(16 * 60 + 2, again.dueTime)
        assertEquals(15 * 60, again.originalTime)
    }

    @Test fun earlyReminderWithMoreComingSaysGotIt() {
        // 14:00 and 14:45 still have the 15:00 reminder to come.
        assertEquals(ReminderStage.EARLY_MORE_COMING, ReminderPlan.stage(task, at(14), zone))
        assertEquals(ReminderStage.EARLY_MORE_COMING, ReminderPlan.stage(task, at(14, 45), zone))
        assertEquals(ReminderStage.DUE, ReminderPlan.stage(task, at(15), zone))
        assertEquals(ReminderStage.DUE, ReminderPlan.stage(task, at(16), zone))
    }

    @Test fun lastEarlyReminderKeepsSnooze() {
        val only15 = task.copy(reminders = listOf(15))
        assertEquals(ReminderStage.LAST_EARLY, ReminderPlan.stage(only15, at(14, 45), zone))
        // Snooze choices end before the start (the card adds "At start").
        assertEquals(listOf(5, 10), ReminderPlan.snoozeChoices(only15, at(14, 45), zone))
        assertEquals(listOf(10, 30), ReminderPlan.snoozeChoices(only15, at(14), zone))
        assertEquals(listOf(10, 30, 60, 180), ReminderPlan.snoozeChoices(only15, at(15), zone))
        // 1 hour early and 15 min before, no "at the time": the 15-minute one is the last.
        val two = task.copy(reminders = listOf(60, 15))
        assertEquals(ReminderStage.EARLY_MORE_COMING, ReminderPlan.stage(two, at(14), zone))
        assertEquals(ReminderStage.LAST_EARLY, ReminderPlan.stage(two, at(14, 45), zone))
    }

    @Test fun constantCountsAsMoreComing() {
        val c = task.copy(reminders = listOf(15), constant = true)
        assertEquals(ReminderStage.EARLY_MORE_COMING, ReminderPlan.stage(c, at(14, 45), zone))
    }

    @Test fun untimedTaskNeverOffersAtStart() {
        val t = task.copy(dueTime = null, reminders = listOf(1440))
        assertEquals(ReminderStage.DUE, ReminderPlan.stage(t, at(9, 0, day.minusDays(1)), zone))
        assertEquals(ReminderStage.EARLY_MORE_COMING, ReminderPlan.stage(t.copy(reminders = listOf(1440, 0)), at(9, 0, day.minusDays(1)), zone))
    }

    @Test fun startsInLabel() {
        assertEquals("Starts in 15 min", ReminderPlan.startsIn(task, at(14, 45), zone))
        assertEquals("Starts in 1 hr", ReminderPlan.startsIn(task, at(14), zone))
        assertEquals("Starts in 1 day", ReminderPlan.startsIn(task, at(15, 0, day.minusDays(1)), zone))
        assertNull(ReminderPlan.startsIn(task, at(15), zone))
    }

    @Test fun oldBackupsKeepTheirReminders() {
        val v2 = task.copy(reminders = emptyList(), reminderDays = 2)
        assertEquals(listOf(2880), BackupManager.upgrade(v2, 2).reminders)
        val v1 = task.copy(reminders = emptyList(), reminderDays = null, reminder = true)
        assertEquals(listOf(0), BackupManager.upgrade(v1, 1).reminders)
        val weekly = task.withRepeat(Repeat(RepeatType.WEEKLY))
        assertEquals(weekly, BackupManager.upgrade(weekly, 3))
    }
}
