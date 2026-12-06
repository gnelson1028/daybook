package app.daybook.domain

import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import java.time.DayOfWeek
import java.time.LocalDate

object Recurrence {
    /** The next occurrence strictly after both [from] and [today]. */
    fun nextAfter(from: LocalDate, repeat: Repeat, today: LocalDate): LocalDate? {
        if (!repeat.isRepeating) return null
        var d = step(from, repeat)
        var guard = 0
        while (!d.isAfter(today) && guard++ < 5000) d = step(d, repeat)
        return d
    }

    fun step(from: LocalDate, r: Repeat): LocalDate {
        val n = r.interval.coerceAtLeast(1).toLong()
        return when (r.type) {
            RepeatType.NONE -> from
            RepeatType.DAILY -> from.plusDays(1)
            RepeatType.WEEKDAYS -> {
                var d = from.plusDays(1)
                while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
                d
            }
            RepeatType.WEEKLY -> from.plusWeeks(1)
            RepeatType.MONTHLY -> from.plusMonths(1)
            RepeatType.CUSTOM -> when (r.unit) {
                RepeatUnit.DAY -> from.plusDays(n)
                RepeatUnit.MONTH -> from.plusMonths(n)
                RepeatUnit.YEAR -> from.plusYears(n)
                RepeatUnit.WEEK -> if (r.weekdays == 0) from.plusWeeks(n) else {
                    var d = from.plusDays(1)
                    while (true) {
                        if (d.dayOfWeek == DayOfWeek.MONDAY && n > 1) d = d.plusWeeks(n - 1)
                        if (r.weekdays and (1 shl (d.dayOfWeek.value - 1)) != 0) break
                        d = d.plusDays(1)
                    }
                    d
                }
            }
        }
    }

    fun label(r: Repeat): String = when (r.type) {
        RepeatType.NONE -> ""
        RepeatType.DAILY -> "Daily"
        RepeatType.WEEKDAYS -> "Weekdays"
        RepeatType.WEEKLY -> "Weekly"
        RepeatType.MONTHLY -> "Monthly"
        RepeatType.CUSTOM -> {
            val unit = r.unit.name.lowercase()
            val base = if (r.interval <= 1) "Every $unit" else "Every ${r.interval} ${unit}s"
            if (r.unit == RepeatUnit.WEEK && r.weekdays != 0) {
                val days = DayOfWeek.entries.filter { r.weekdays and (1 shl (it.value - 1)) != 0 }
                    .joinToString(" ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
                "$base · $days"
            } else base
        }
    }
}
