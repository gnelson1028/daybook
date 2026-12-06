package app.daybook.domain

import app.daybook.data.model.DayParts
import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

data class ParsedTask(
    val title: String,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val repeat: Repeat? = null,
    val listName: String? = null,
)

/** Turns "dentist tomorrow 3pm" into title + date + time. English keywords only. */
object QuickAddParser {
    private val months = listOf(
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
    )
    private const val MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
    private const val WEEKDAY = "(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)"

    private fun rx(p: String) = Regex("(?i)(?<![\\w#])$p(?![\\w])")

    private val rxList = Regex("(?i)(?<!\\w)#(\\w+)")
    private val rxRepeatEveryWeekday = rx("every\\s+$WEEKDAY")
    private val rxRepeatEveryN = rx("every\\s+(\\d+)\\s+(days?|weeks?|months?|years?)")
    private val rxRepeatSimple = rx("(every\\s*day|daily|every\\s+weekday|weekdays|every\\s+week|weekly|every\\s+month|monthly|every\\s+year|yearly|annually)")
    private val rxIso = rx("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
    private val rxSlash = rx("(?:on\\s+)?(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?")
    private val rxMonthDay = rx("(?:on\\s+)?$MONTH\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?")
    private val rxDayMonth = rx("(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?$MONTH(?:,?\\s+(\\d{4}))?")
    private val rxInN = rx("in\\s+(\\d+|a|an|one|two|three)\\s+(days?|weeks?|months?)")
    private val rxDayAfter = rx("(?:the\\s+)?day\\s+after\\s+tomorrow")
    private val rxTomorrow = rx("(?:tomorrow|tmrw?|tmw)")
    private val rxToday = rx("(today|tonight)")
    private val rxNextWeek = rx("next\\s+week")
    private val rxWeekday = rx("(?:(next|this|on)\\s+)?$WEEKDAY")
    private val rxTime12 = rx("(?:at\\s+|@\\s*)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)")
    private val rxTime24 = rx("(?:at\\s+|@\\s*)?([01]?\\d|2[0-3])[:h]([0-5]\\d)")
    private val rxAtHour = rx("(?:at|@)\\s*(\\d{1,2})")
    private val rxNoon = rx("(?:at\\s+)?(noon|midday|midnight)")
    /**
     * A part of the day. Needs a lead-in word so titles like "Morning run" or "Game night" stay as they are:
     * "this afternoon", "in the morning", "by tonight", "tomorrow evening", "Friday night", "at night".
     */
    private val rxDayPart = rx(
        "(?:(this|in\\s+the|by\\s+the|by|before|during\\s+the|later\\s+this|at|tomorrow|today|$WEEKDAY)\\s+)(morning|afternoon|evening|night)",
    )

    fun parse(
        input: String,
        today: LocalDate = LocalDate.now(),
        listNames: List<String> = emptyList(),
        dayParts: DayParts = DayParts(),
    ): ParsedTask {
        var text = " $input "
        var date: LocalDate? = null
        var time: LocalTime? = null
        var repeat: Repeat? = null
        var listName: String? = null

        fun take(r: Regex, block: (MatchResult) -> Boolean) {
            val m = r.find(text) ?: return
            if (block(m)) text = text.removeRange(m.range).let { " $it " }
        }

        take(rxList) { m ->
            val match = listNames.firstOrNull { it.equals(m.groupValues[1], ignoreCase = true) }
            if (match != null) { listName = match; true } else false
        }

        take(rxRepeatEveryWeekday) { m ->
            val dow = weekday(m.groupValues[1])
            repeat = Repeat(RepeatType.CUSTOM, 1, RepeatUnit.WEEK, 1 shl (dow.value - 1))
            date = date ?: today.with(TemporalAdjusters.nextOrSame(dow))
            true
        }
        if (repeat == null) take(rxRepeatEveryN) { m ->
            val n = m.groupValues[1].toInt().coerceAtLeast(1)
            val unit = when (m.groupValues[2].lowercase().first()) {
                'd' -> RepeatUnit.DAY; 'w' -> RepeatUnit.WEEK; 'm' -> RepeatUnit.MONTH; else -> RepeatUnit.YEAR
            }
            repeat = Repeat(RepeatType.CUSTOM, n, unit)
            true
        }
        if (repeat == null) take(rxRepeatSimple) { m ->
            val k = m.groupValues[1].lowercase().replace(Regex("\\s+"), " ")
            repeat = when {
                k.contains("weekday") -> Repeat(RepeatType.WEEKDAYS)
                k.contains("day") || k == "daily" -> Repeat(RepeatType.DAILY)
                k.contains("week") -> Repeat(RepeatType.WEEKLY)
                k.contains("month") -> Repeat(RepeatType.MONTHLY)
                else -> Repeat(RepeatType.CUSTOM, 1, RepeatUnit.YEAR)
            }
            true
        }

        // "tomorrow evening": note the evening, leave "tomorrow" for the date rules below.
        var partTime: LocalTime? = null
        rxDayPart.find(text)?.let { m ->
            val lead = m.groupValues[1]
            val part = m.groupValues.last()
            if (lead.equals("at", true) && !part.equals("night", true)) return@let
            partTime = dayParts.of(part)
            val keep = if (Regex("(?i)tomorrow|today|$WEEKDAY").matches(lead)) " $lead " else " "
            text = text.replaceRange(m.range, keep).let { " $it " }
        }

        if (date == null) take(rxIso) { m ->
            date = runCatching {
                LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            }.getOrNull()
            date != null
        }
        if (date == null) take(rxMonthDay) { m ->
            date = monthDay(today, monthIndex(m.groupValues[1]), m.groupValues[2].toInt(), m.groupValues[3])
            date != null
        }
        if (date == null) take(rxDayMonth) { m ->
            date = monthDay(today, monthIndex(m.groupValues[2]), m.groupValues[1].toInt(), m.groupValues[3])
            date != null
        }
        if (date == null) take(rxSlash) { m ->
            // Month/day, US style.
            date = monthDay(today, m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3])
            date != null
        }
        if (date == null) take(rxInN) { m ->
            val n = when (val raw = m.groupValues[1].lowercase()) {
                "a", "an", "one" -> 1; "two" -> 2; "three" -> 3; else -> raw.toInt()
            }.toLong()
            date = when (m.groupValues[2].lowercase().first()) {
                'd' -> today.plusDays(n); 'w' -> today.plusWeeks(n); else -> today.plusMonths(n)
            }
            true
        }
        if (date == null) take(rxDayAfter) { date = today.plusDays(2); true }
        if (date == null) take(rxTomorrow) { date = today.plusDays(1); true }
        if (date == null) take(rxToday) { m ->
            date = today
            if (m.groupValues[1].equals("tonight", true)) partTime = partTime ?: dayParts.of("tonight")
            true
        }
        if (date == null) take(rxNextWeek) { date = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)); true }
        if (date == null) take(rxWeekday) { m ->
            val dow = weekday(m.groupValues[2])
            date = if (m.groupValues[1].equals("this", true)) today.with(TemporalAdjusters.nextOrSame(dow))
            else today.with(TemporalAdjusters.next(dow))
            true
        }

        take(rxTime12) { m ->
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            val pm = m.groupValues[3].lowercase().startsWith("p")
            if (h !in 1..12 || min > 59) return@take false
            if (h == 12) h = 0
            if (pm) h += 12
            time = LocalTime.of(h, min)
            true
        }
        if (time == null) take(rxTime24) { m ->
            time = LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()); true
        }
        if (time == null) take(rxNoon) { m ->
            time = if (m.groupValues[1].equals("midnight", true)) LocalTime.MIDNIGHT else LocalTime.NOON; true
        }
        if (time == null) take(rxAtHour) { m ->
            val h = m.groupValues[1].toInt()
            if (h > 23) return@take false
            // "at 3" almost always means the afternoon.
            time = LocalTime.of(if (h in 1..7) h + 12 else h, 0)
            true
        }

        // An exact time ("at 3pm") wins over a part of the day.
        if (time == null) time = partTime

        if (time != null && date == null) {
            date = if (time!! > LocalTime.now() || today != LocalDate.now()) today else today.plusDays(1)
        }

        val title = text
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace(Regex("(?i)\\s+(at|on|by|in|for|@)$"), "")
            .replace(Regex("(?i)^(on|at)\\s+"), "")
            .trim(' ', ',', '-')
        return ParsedTask(title.ifEmpty { input.trim() }, date, time, repeat, listName)
    }

    private fun monthIndex(s: String) = months.indexOf(s.lowercase().take(3)) + 1

    private fun monthDay(today: LocalDate, month: Int, day: Int, year: String?): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        val y = year?.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
        return runCatching {
            val d = LocalDate.of(y ?: today.year, month, day)
            if (y == null && d.isBefore(today)) d.plusYears(1) else d
        }.getOrNull()
    }

    private fun weekday(s: String): DayOfWeek = when (s.lowercase().take(3)) {
        "mon" -> DayOfWeek.MONDAY
        "tue" -> DayOfWeek.TUESDAY
        "wed" -> DayOfWeek.WEDNESDAY
        "thu" -> DayOfWeek.THURSDAY
        "fri" -> DayOfWeek.FRIDAY
        "sat" -> DayOfWeek.SATURDAY
        else -> DayOfWeek.SUNDAY
    }
}
