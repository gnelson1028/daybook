package app.daybook.domain

import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class QuickAddParserTest {
    // A Wednesday.
    private val today = LocalDate.of(2026, 12, 2)
    private fun p(s: String) = QuickAddParser.parse(s, today, listOf("Personal", "Work", "Projects"))

    @Test fun tomorrowAt3pm() {
        val r = p("dentist tomorrow 3pm")
        assertEquals("dentist", r.title)
        assertEquals(today.plusDays(1), r.date)
        assertEquals(LocalTime.of(15, 0), r.time)
    }

    @Test fun weekdayAndMinutes() {
        val r = p("call mom friday at 10:30am")
        assertEquals("call mom", r.title)
        assertEquals(LocalDate.of(2026, 12, 4), r.date)
        assertEquals(LocalTime.of(10, 30), r.time)
    }

    @Test fun nextWeekdaySameDay() {
        assertEquals(LocalDate.of(2026, 12, 9), p("standup wednesday").date)
    }

    @Test fun monthDay() {
        val r = p("pay rent dec 15")
        assertEquals("pay rent", r.title)
        assertEquals(LocalDate.of(2026, 12, 15), r.date)
    }

    @Test fun dayMonthRollsToNextYear() {
        assertEquals(LocalDate.of(2027, 3, 1), p("taxes 1st march").date)
        assertEquals(LocalDate.of(2027, 1, 5), p("renew passport jan 5").date)
    }

    @Test fun twentyFourHour() {
        val r = p("gym 18:45 today")
        assertEquals("gym", r.title)
        assertEquals(today, r.date)
        assertEquals(LocalTime.of(18, 45), r.time)
    }

    @Test fun inDays() {
        assertEquals(today.plusDays(3), p("follow up in 3 days").date)
        assertEquals(today.plusWeeks(2), p("review in two weeks").date)
    }

    @Test fun atHourMeansAfternoon() {
        assertEquals(LocalTime.of(15, 0), p("meeting tomorrow at 3").time)
        assertEquals(LocalTime.of(9, 0), p("meeting tomorrow at 9").time)
    }

    @Test fun repeatAndList() {
        val r = p("water plants every monday #work")
        assertEquals("water plants", r.title)
        assertEquals("Work", r.listName)
        assertEquals(RepeatType.CUSTOM, r.repeat!!.type)
        assertEquals(RepeatUnit.WEEK, r.repeat!!.unit)
        assertEquals(LocalDate.of(2026, 12, 7), r.date)
    }

    @Test fun daily() {
        val r = p("vitamins daily 8am")
        assertEquals("vitamins", r.title)
        assertEquals(RepeatType.DAILY, r.repeat!!.type)
        assertEquals(LocalTime.of(8, 0), r.time)
    }

    @Test fun plainTitleUntouched() {
        val r = p("buy milk")
        assertEquals("buy milk", r.title)
        assertNull(r.date)
        assertNull(r.time)
    }

    @Test fun wordsContainingKeywordsAreKept() {
        val r = p("update calendar for todays meeting notes")
        assertEquals("update calendar for todays meeting notes", r.title)
        assertNull(r.date)
    }

    @Test fun partsOfTheDayGetTimes() {
        val a = p("call the bank this afternoon")
        assertEquals("call the bank", a.title)
        assertEquals(LocalTime.of(14, 0), a.time)

        val b = p("send the report tomorrow morning")
        assertEquals("send the report", b.title)
        assertEquals(today.plusDays(1), b.date)
        assertEquals(LocalTime.of(9, 0), b.time)

        val c = p("finish slides by tonight")
        assertEquals("finish slides", c.title)
        assertEquals(today, c.date)
        assertEquals(LocalTime.of(20, 0), c.time)

        val d = p("laundry friday evening")
        assertEquals("laundry", d.title)
        assertEquals(LocalDate.of(2026, 12, 4), d.date)
        assertEquals(LocalTime.of(18, 0), d.time)
    }

    @Test fun ownTimesOfDay() {
        val r = QuickAddParser.parse("gym in the morning", today, emptyList(), app.daybook.data.model.DayParts(morning = 7 * 60 + 30))
        assertEquals("gym", r.title)
        assertEquals(LocalTime.of(7, 30), r.time)
    }

    @Test fun exactTimeBeatsPartOfDay() {
        val r = p("dentist tomorrow afternoon at 3:30pm")
        assertEquals(LocalTime.of(15, 30), r.time)
    }

    @Test fun titlesWithDayWordsStay() {
        assertEquals("Morning run", p("Morning run").title)
        assertNull(p("Morning run").time)
        assertEquals("Game night", p("Game night").title)
        assertNull(p("Game night").time)
    }
}
