package app.daybook.domain

import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RecurrenceTest {
    private val fri = LocalDate.of(2026, 12, 4)

    @Test fun weekdaysSkipWeekend() {
        assertEquals(LocalDate.of(2026, 12, 7), Recurrence.step(fri, Repeat(RepeatType.WEEKDAYS)))
    }

    @Test fun monthlyClampsEndOfMonth() {
        assertEquals(LocalDate.of(2027, 2, 28), Recurrence.step(LocalDate.of(2027, 1, 31), Repeat(RepeatType.MONTHLY)))
    }

    @Test fun customWeekdays() {
        val monWed = (1 shl 0) or (1 shl 2)
        val r = Repeat(RepeatType.CUSTOM, 1, RepeatUnit.WEEK, monWed)
        assertEquals(LocalDate.of(2026, 12, 7), Recurrence.step(fri, r))
        assertEquals(LocalDate.of(2026, 12, 9), Recurrence.step(LocalDate.of(2026, 12, 7), r))
    }

    @Test fun everyTwoWeeksOnMonday() {
        val r = Repeat(RepeatType.CUSTOM, 2, RepeatUnit.WEEK, 1)
        assertEquals(LocalDate.of(2026, 12, 21), Recurrence.step(LocalDate.of(2026, 12, 7), r))
    }

    @Test fun overdueDailyCatchesUpToToday() {
        val today = LocalDate.of(2026, 12, 10)
        assertEquals(today, Recurrence.nextAfter(LocalDate.of(2026, 12, 3), Repeat(RepeatType.DAILY), today.minusDays(1)))
    }
}
