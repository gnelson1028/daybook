package app.daybook.data.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Reminder choices, as minutes before the task starts (0 = at the time). */
object ReminderOptions {
    const val AT_TIME = 0
    const val HOUR = 60
    const val DAY = 24 * 60
    const val WEEK = 7 * DAY

    /** The quick picks shown in every reminder menu. */
    val PRESETS = listOf(AT_TIME, 5, 15, HOUR, DAY, WEEK)

    /** Longest custom offset allowed (30 days). */
    const val MAX = 30 * DAY

    fun label(minutes: Int): String = when (minutes) {
        AT_TIME -> "At the time"
        5 -> "5 minutes before"
        15 -> "15 minutes before"
        HOUR -> "1 hour early"
        DAY -> "1 day early"
        WEEK -> "1 week early"
        else -> custom(minutes)
    }

    /** Short form for summaries ("15 min, 1 day"). */
    fun short(minutes: Int): String = when {
        minutes == AT_TIME -> "At the time"
        minutes % WEEK == 0 -> plural(minutes / WEEK, "wk")
        minutes % DAY == 0 -> plural(minutes / DAY, "day")
        minutes % HOUR == 0 -> plural(minutes / HOUR, "hr")
        else -> "$minutes min"
    }

    private fun custom(minutes: Int): String = when {
        minutes % WEEK == 0 -> plural(minutes / WEEK, "week") + " early"
        minutes % DAY == 0 -> plural(minutes / DAY, "day") + " early"
        minutes % HOUR == 0 -> plural(minutes / HOUR, "hour") + " early"
        else -> "$minutes minutes before"
    }

    private fun plural(n: Int, unit: String) = if (n == 1) "1 $unit" else "$n ${unit}s"

    /** "At time, 15 min" plus "constant" for summaries, or "None". */
    fun summary(reminders: List<Int>, constant: Boolean): String {
        val parts = reminders.sorted().map(::short) + listOfNotNull("constant".takeIf { constant })
        return if (parts.isEmpty()) "None" else parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }
}

/** A set of reminders to start new tasks with. */
@Serializable
data class ReminderPreset(
    val reminders: List<Int> = listOf(ReminderOptions.AT_TIME),
    /** Keep alerting every few minutes until the task is done. */
    val constant: Boolean = false,
)

/** The user's default reminders: one set for everything, optionally a different set per list. */
@Serializable
data class ReminderDefaults(
    val all: ReminderPreset = ReminderPreset(),
    val lists: Map<Long, ReminderPreset> = emptyMap(),
) {
    fun forList(listId: Long): ReminderPreset = lists[listId] ?: all
}

/** Times used for "morning", "this afternoon", "tonight"… (minute of day). */
@Serializable
data class DayParts(
    val morning: Int = 9 * 60,
    val afternoon: Int = 14 * 60,
    val evening: Int = 18 * 60,
    val tonight: Int = 20 * 60,
    val night: Int = 21 * 60,
) {
    fun of(word: String): LocalTime? = when (word.lowercase()) {
        "morning" -> morning
        "afternoon" -> afternoon
        "evening" -> evening
        "tonight" -> tonight
        "night" -> night
        else -> null
    }?.let { LocalTime.of(it / 60, it % 60) }

    /** Label + value pairs, in the order shown in Settings. */
    fun entries() = listOf("Morning" to morning, "Afternoon" to afternoon, "Evening" to evening, "Tonight" to tonight, "Night" to night)

    fun with(label: String, minute: Int) = when (label) {
        "Morning" -> copy(morning = minute)
        "Afternoon" -> copy(afternoon = minute)
        "Evening" -> copy(evening = minute)
        "Tonight" -> copy(tonight = minute)
        else -> copy(night = minute)
    }
}

/** How a constant reminder repeats. */
data class NagRule(
    val everyMinutes: Int = 10,
    /** Don't nag between 22:00 and 08:00. */
    val pauseOvernight: Boolean = true,
) {
    companion object {
        val QUIET_START: LocalTime = LocalTime.of(22, 0)
        val QUIET_END: LocalTime = LocalTime.of(8, 0)
    }
}

/** Works out when a task should alert next. */
object ReminderPlan {
    /**
     * The next alert strictly after [now]: a pending snooze holds everything else back; otherwise
     * the earliest of the task's upcoming reminders and, for a constant reminder, the next nag.
     */
    fun next(task: Task, now: Long, nag: NagRule, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (!task.isOpen) return null
        task.snoozedUntil?.let { if (it > now) return it }
        val upcoming = task.reminderTimes(zone).filter { it > now }.minOrNull()
        val nagAt = if (task.constant) nextNag(task, now, nag, zone) else null
        return listOfNotNull(upcoming, nagAt).minOrNull()
    }

    private fun nextNag(task: Task, now: Long, nag: NagRule, zone: ZoneId): Long? {
        val start = task.anchorMillis(zone) ?: return null
        val step = nag.everyMinutes.coerceAtLeast(1) * 60_000L
        // After a snooze, keep going from the snoozed time.
        val from = maxOf(start, task.snoozedUntil ?: start)
        val t = if (from > now) from else from + ((now - from) / step + 1) * step
        return if (nag.pauseOvernight) skipNight(t, zone) else t
    }

    private fun skipNight(at: Long, zone: ZoneId): Long {
        val dt = Instant.ofEpochMilli(at).atZone(zone)
        val time = dt.toLocalTime()
        return when {
            time >= NagRule.QUIET_START -> dt.toLocalDate().plusDays(1).atTime(NagRule.QUIET_END).atZone(zone).toInstant().toEpochMilli()
            time < NagRule.QUIET_END -> dt.toLocalDate().atTime(NagRule.QUIET_END).atZone(zone).toInstant().toEpochMilli()
            else -> at
        }
    }
}
