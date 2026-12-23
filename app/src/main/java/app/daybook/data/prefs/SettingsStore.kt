package app.daybook.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import app.daybook.data.model.DayParts
import app.daybook.data.model.NagRule
import app.daybook.data.model.ReminderDefaults

private val Context.dataStore by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AiProvider { CLAUDE, GEMINI }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val palette: String = "WARM",
    val overdueOnTop: Boolean = false,
    val fullScreenAlarms: Boolean = true,
    val popupOverApps: Boolean = true,
    /** Name of a [app.daybook.reminders.ReminderSound]. */
    val reminderSound: String = "CHIME",
    val showClosedOnToday: Boolean = true,
    /** Reminders new tasks start with, overall and per list. */
    val reminderDefaults: ReminderDefaults = ReminderDefaults(),
    /** Constant reminders: minutes between alerts, and whether they pause overnight. */
    val nagMinutes: Int = 10,
    val nagPauseOvernight: Boolean = true,
    /** Times for "morning", "afternoon", "tonight"… */
    val dayParts: DayParts = DayParts(),
    /** The AI asks which time you mean when you only say "this afternoon" (otherwise uses [dayParts]). */
    val confirmVagueTimes: Boolean = true,
    val alarmVibrate: Boolean = true,
    val fullScreenPrompted: Boolean = false,
    val aiProvider: AiProvider = AiProvider.CLAUDE,
    val claudeModel: String = DEFAULT_CLAUDE_MODEL,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val pomoFocusMin: Int = 25,
    val pomoBreakMin: Int = 5,
    /** When a focus or break ends: ring and show the focus card (true), or just a notification. */
    val focusAlarm: Boolean = true,
    /** Start the break (or next focus) by itself, instead of waiting for a tap. */
    val focusAutoNext: Boolean = false,
    val lastCalendarView: Int = 1,
    val googleSync: Boolean = false,
    val googleAccount: String? = null,
    val googleTasksCalendarId: String? = null,
    val googleShownCalendars: Set<String> = emptySet(),
) {
    companion object {
        const val DEFAULT_CLAUDE_MODEL = "claude-opus-5-5"
        const val DEFAULT_GEMINI_MODEL = "gemini-4-hydrogen"
    }

    val nag get() = NagRule(nagMinutes, nagPauseOvernight)
}

class SettingsStore(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val palette = stringPreferencesKey("palette")
        val overdueOnTop = booleanPreferencesKey("overdue_top")
        val fullScreen = booleanPreferencesKey("full_screen")
        val popup = booleanPreferencesKey("popup_over_apps")
        val sound = booleanPreferencesKey("sound") // old on/off switch; false maps to NONE
        val soundName = stringPreferencesKey("reminder_sound")
        val showClosed = booleanPreferencesKey("show_closed")
        val vibrate = booleanPreferencesKey("vibrate")
        val reminderDefaults = stringPreferencesKey("reminder_defaults")
        val nagMinutes = intPreferencesKey("nag_minutes")
        val nagNight = booleanPreferencesKey("nag_pause_night")
        val dayParts = stringPreferencesKey("day_parts")
        val confirmVague = booleanPreferencesKey("confirm_vague")
        val fsPrompted = booleanPreferencesKey("fs_prompted")
        val aiProvider = stringPreferencesKey("ai_provider")
        val claudeModel = stringPreferencesKey("claude_model")
        val geminiModel = stringPreferencesKey("gemini_model")
        val pomoFocus = intPreferencesKey("pomo_focus")
        val pomoBreak = intPreferencesKey("pomo_break")
        val focusAlarm = booleanPreferencesKey("focus_alarm")
        val focusAutoNext = booleanPreferencesKey("focus_auto_next")
        val calView = intPreferencesKey("cal_view")
        val gSync = booleanPreferencesKey("g_sync")
        val gAccount = stringPreferencesKey("g_account")
        val gTasksCal = stringPreferencesKey("g_tasks_cal")
        val gShown = stringSetPreferencesKey("g_shown")
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val settings: Flow<Settings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): Settings = settings.first()

    private fun Preferences.toSettings() = Settings(
        theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        palette = this[K.palette] ?: "WARM",
        overdueOnTop = this[K.overdueOnTop] ?: false,
        fullScreenAlarms = this[K.fullScreen] ?: true,
        popupOverApps = this[K.popup] ?: true,
        reminderSound = this[K.soundName] ?: if (this[K.sound] == false) "NONE" else "CHIME",
        showClosedOnToday = this[K.showClosed] ?: true,
        alarmVibrate = this[K.vibrate] ?: true,
        reminderDefaults = this[K.reminderDefaults]?.let { runCatching { json.decodeFromString<ReminderDefaults>(it) }.getOrNull() } ?: ReminderDefaults(),
        nagMinutes = this[K.nagMinutes] ?: 10,
        nagPauseOvernight = this[K.nagNight] ?: true,
        dayParts = this[K.dayParts]?.let { runCatching { json.decodeFromString<DayParts>(it) }.getOrNull() } ?: DayParts(),
        confirmVagueTimes = this[K.confirmVague] ?: true,
        fullScreenPrompted = this[K.fsPrompted] ?: false,
        aiProvider = this[K.aiProvider]?.let { runCatching { AiProvider.valueOf(it) }.getOrNull() } ?: AiProvider.CLAUDE,
        claudeModel = this[K.claudeModel]?.takeIf { it.isNotBlank() } ?: Settings.DEFAULT_CLAUDE_MODEL,
        geminiModel = this[K.geminiModel]?.takeIf { it.isNotBlank() } ?: Settings.DEFAULT_GEMINI_MODEL,
        pomoFocusMin = this[K.pomoFocus] ?: 25,
        pomoBreakMin = this[K.pomoBreak] ?: 5,
        focusAlarm = this[K.focusAlarm] ?: true,
        focusAutoNext = this[K.focusAutoNext] ?: false,
        lastCalendarView = this[K.calView] ?: 1,
        googleSync = this[K.gSync] ?: false,
        googleAccount = this[K.gAccount],
        googleTasksCalendarId = this[K.gTasksCal],
        googleShownCalendars = this[K.gShown] ?: emptySet(),
    )

    suspend fun setTheme(v: ThemeMode) = context.dataStore.edit { it[K.theme] = v.name }
    suspend fun setPalette(v: String) = context.dataStore.edit { it[K.palette] = v }
    suspend fun setOverdueOnTop(v: Boolean) = context.dataStore.edit { it[K.overdueOnTop] = v }
    suspend fun setFullScreenAlarms(v: Boolean) = context.dataStore.edit { it[K.fullScreen] = v }
    suspend fun setPopupOverApps(v: Boolean) = context.dataStore.edit { it[K.popup] = v }
    suspend fun setReminderSound(v: String) = context.dataStore.edit { it[K.soundName] = v }
    suspend fun setShowClosedOnToday(v: Boolean) = context.dataStore.edit { it[K.showClosed] = v }
    suspend fun setReminderDefaults(v: ReminderDefaults) = context.dataStore.edit { it[K.reminderDefaults] = json.encodeToString(v) }
    suspend fun setNagMinutes(v: Int) = context.dataStore.edit { it[K.nagMinutes] = v.coerceIn(1, 240) }
    suspend fun setNagPauseOvernight(v: Boolean) = context.dataStore.edit { it[K.nagNight] = v }
    suspend fun setDayParts(v: DayParts) = context.dataStore.edit { it[K.dayParts] = json.encodeToString(v) }
    suspend fun setConfirmVagueTimes(v: Boolean) = context.dataStore.edit { it[K.confirmVague] = v }
    suspend fun setAlarmVibrate(v: Boolean) = context.dataStore.edit { it[K.vibrate] = v }
    suspend fun setFullScreenPrompted() = context.dataStore.edit { it[K.fsPrompted] = true }
    suspend fun setAiProvider(v: AiProvider) = context.dataStore.edit { it[K.aiProvider] = v.name }
    suspend fun setClaudeModel(v: String) = context.dataStore.edit { it[K.claudeModel] = v.trim() }
    suspend fun setGeminiModel(v: String) = context.dataStore.edit { it[K.geminiModel] = v.trim() }
    suspend fun setPomo(focus: Int, brk: Int) = context.dataStore.edit {
        it[K.pomoFocus] = focus.coerceIn(1, 180)
        it[K.pomoBreak] = brk.coerceIn(1, 60)
    }
    suspend fun setFocusAlarm(v: Boolean) = context.dataStore.edit { it[K.focusAlarm] = v }
    suspend fun setFocusAutoNext(v: Boolean) = context.dataStore.edit { it[K.focusAutoNext] = v }
    suspend fun setLastCalendarView(v: Int) = context.dataStore.edit { it[K.calView] = v }
    suspend fun setGoogleSync(v: Boolean) = context.dataStore.edit { it[K.gSync] = v }
    suspend fun setGoogleAccount(v: String?) = context.dataStore.edit {
        if (v == null) it.remove(K.gAccount) else it[K.gAccount] = v
    }
    suspend fun setGoogleTasksCalendar(v: String?) = context.dataStore.edit {
        if (v == null) it.remove(K.gTasksCal) else it[K.gTasksCal] = v
    }
    suspend fun setGoogleShownCalendars(v: Set<String>) = context.dataStore.edit { it[K.gShown] = v }
}
