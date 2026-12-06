package app.daybook.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

object Fmt {
    private val locale get() = Locale.getDefault()
    val time: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    fun time(t: LocalTime): String = t.format(time)
    fun weekday(d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    fun weekdayShort(d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
    fun weekdayLetter(d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
    fun dayMonth(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMMM", locale))
    fun dayMonthYear(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
    fun monthYear(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
    fun monthName(month: Int): String = java.time.Month.of(month).getDisplayName(TextStyle.SHORT, locale)

    /** Short date relative to today: "Today", "Tomorrow", "Thu 3 Dec", "3 Dec 2027". */
    fun relative(d: LocalDate, today: LocalDate): String = when {
        d == today -> "Today"
        d == today.plusDays(1) -> "Tomorrow"
        d == today.minusDays(1) -> "Yesterday"
        d.year == today.year -> d.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))
        else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
    }

    fun duration(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
}

fun LocalDate.startMillis(zone: ZoneId = ZoneId.systemDefault()) = atStartOfDay(zone).toInstant().toEpochMilli()

fun millisToDateTime(ms: Long): LocalDateTime =
    LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), ZoneId.systemDefault())

/** Today's date, refreshed at midnight and whenever the app comes back to the foreground. */
@Composable
fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                today = LocalDate.now()
                val untilMidnight = Duration.between(LocalDateTime.now(), today.plusDays(1).atStartOfDay()).toMillis()
                delay(untilMidnight.coerceIn(1_000, 3_600_000))
            }
        }
    }
    return today
}

@Composable
fun Dot(color: Color, size: Dp = 6.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(color, CircleShape))
}
