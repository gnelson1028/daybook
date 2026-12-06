package app.daybook.ai

import app.daybook.data.model.Repeat
import app.daybook.data.model.RepeatType
import app.daybook.data.model.RepeatUnit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the user gave us: dictated text or a photo (JPEG), optionally with a spoken note. */
sealed interface CaptureInput {
    data class Text(val text: String) : CaptureInput
    data class Image(val jpeg: ByteArray, val note: String? = null) : CaptureInput
}

/** A task the model found, editable on the review screen before anything is saved. */
data class DraftTask(
    val title: String,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val notes: String = "",
    val list: String? = null,
    val repeat: Repeat = Repeat(),
    val subtasks: List<String> = emptyList(),
)

sealed interface AiTurn {
    data class Question(val text: String) : AiTurn
    data class Tasks(val tasks: List<DraftTask>) : AiTurn
}

data class CaptureContext(val today: LocalDate, val lists: List<String>)

/** One capture conversation. Implementations keep the message history between turns. */
interface AiCaptureSession {
    suspend fun start(input: CaptureInput): AiTurn
    suspend fun answer(text: String): AiTurn
}

class AiException(message: String) : Exception(message)

/** Prompt, tool definitions and parsing shared by every provider. */
object CapturePrompt {
    const val TOOL_SAVE = "propose_tasks"
    const val TOOL_ASK = "ask_user"

    fun system(ctx: CaptureContext): String {
        val day = ctx.today.format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale.ENGLISH))
        return """
            You turn the user's dictation or photo (often a handwritten notebook page) into tasks for their personal task app.
            Today is $day. Resolve relative dates ("tomorrow", "next Friday", "the 12th") to absolute YYYY-MM-DD dates.
            Lists available: ${ctx.lists.joinToString(", ")}. Pick the best fit; default to ${ctx.lists.firstOrNull() ?: "Personal"}.
            Use 24-hour HH:MM for times. Leave time null if none was given; that is fine.
            Keep titles short and actionable. Put extra detail in notes. Use subtasks only for real checklists.
            If a task has no date at all, or something essential is unclear, call $TOOL_ASK with ONE short question
            (under 15 words) before proposing. Ask about one thing at a time and ask at most 3 questions overall.
            When you have what you need, call $TOOL_SAVE once with every task. Always respond by calling one of the two tools.
        """.trimIndent()
    }

    /** JSON Schema for the propose_tasks input, expressed as plain maps so each provider can convert it. */
    fun saveSchema(lists: List<String>, nullable: (Map<String, Any>) -> Map<String, Any>): Map<String, Any> {
        val repeat = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "type" to mapOf("type" to "string", "enum" to RepeatType.entries.map { it.name }),
                "interval" to mapOf("type" to "integer", "description" to "For CUSTOM: every N units"),
                "unit" to mapOf("type" to "string", "enum" to RepeatUnit.entries.map { it.name }),
                "weekdays" to mapOf(
                    "type" to "array",
                    "items" to mapOf("type" to "string", "enum" to listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")),
                ),
            ),
            "required" to listOf("type"),
        )
        val task = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "title" to mapOf("type" to "string"),
                "date" to nullable(mapOf("type" to "string", "description" to "YYYY-MM-DD")),
                "time" to nullable(mapOf("type" to "string", "description" to "HH:MM, 24-hour")),
                "notes" to mapOf("type" to "string"),
                "list" to mapOf("type" to "string", "enum" to lists.ifEmpty { listOf("Personal") }),
                "repeat" to repeat,
                "subtasks" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
            ),
            "required" to listOf("title", "date", "time", "list"),
        )
        return mapOf(
            "type" to "object",
            "properties" to mapOf("tasks" to mapOf("type" to "array", "items" to task)),
            "required" to listOf("tasks"),
        )
    }

    val askSchema: Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf("question" to mapOf("type" to "string")),
        "required" to listOf("question"),
    )

    const val SAVE_DESCRIPTION = "Propose the final list of tasks for the user to review."
    const val ASK_DESCRIPTION = "Ask the user one short follow-up question when a task is missing a date or a key detail."

    fun parseTasks(input: JsonObject, lists: List<String>): List<DraftTask> {
        val arr = input["tasks"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val title = o.str("title")?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            DraftTask(
                title = title,
                date = o.str("date")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() },
                time = o.str("time")?.let { runCatching { LocalTime.parse(it.padStart(5, '0').take(5)) }.getOrNull() },
                notes = o.str("notes").orEmpty(),
                list = o.str("list")?.let { l -> lists.firstOrNull { it.equals(l, true) } },
                repeat = (o["repeat"] as? JsonObject)?.let(::parseRepeat) ?: Repeat(),
                subtasks = (o["subtasks"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }.orEmpty(),
            )
        }
    }

    private fun parseRepeat(o: JsonObject): Repeat {
        val type = o.str("type")?.let { runCatching { RepeatType.valueOf(it.uppercase()) }.getOrNull() } ?: RepeatType.NONE
        val unit = o.str("unit")?.let { runCatching { RepeatUnit.valueOf(it.uppercase()) }.getOrNull() } ?: RepeatUnit.WEEK
        val days = (o["weekdays"] as? JsonArray)?.mapNotNull { d ->
            val s = (d as? JsonPrimitive)?.content?.uppercase()?.take(3) ?: return@mapNotNull null
            DayOfWeek.entries.firstOrNull { it.name.startsWith(s) }
        }.orEmpty()
        val mask = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }
        val interval = (o["interval"] as? JsonPrimitive)?.intOrNull ?: 1
        return Repeat(type, interval.coerceAtLeast(1), unit, mask)
    }

    private fun JsonObject.str(k: String): String? =
        (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content?.takeIf { it.isNotBlank() && it != "null" }

    /** Converts schema maps to kotlinx JSON. */
    fun toJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJson(v) })
        is List<*> -> JsonArray(value.map(::toJson))
        else -> JsonPrimitive(value.toString())
    }
}
