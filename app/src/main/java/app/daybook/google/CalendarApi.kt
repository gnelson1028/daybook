package app.daybook.google

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

data class GCalendar(val id: String, val name: String, val color: String?, val primary: Boolean)

data class GEvent(
    val id: String,
    val title: String,
    val start: String,
    val end: String,
    val allDay: Boolean,
)

class HttpException(val code: Int, message: String) : IOException("HTTP $code: $message")

/** Minimal Google Calendar v3 REST client. */
class CalendarApi(private val http: OkHttpClient) {
    private val base = "https://www.googleapis.com/calendar/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun calendars(token: String): List<GCalendar> {
        val items = mutableListOf<GCalendar>()
        var page: String? = null
        do {
            val url = "$base/users/me/calendarList".toHttpUrl().newBuilder()
                .addQueryParameter("maxResults", "250")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build().toString()
            val o = call(token, "GET", url)
            o["items"]?.jsonArray?.forEach { e ->
                val c = e.jsonObject
                items += GCalendar(
                    id = c.str("id")!!,
                    name = c.str("summaryOverride") ?: c.str("summary") ?: "",
                    color = c.str("backgroundColor"),
                    primary = c["primary"]?.jsonPrimitive?.booleanOrNull == true,
                )
            }
            page = o.str("nextPageToken")
        } while (page != null)
        return items
    }

    suspend fun createCalendar(token: String, name: String, timeZone: String): String =
        call(token, "POST", "$base/calendars", """{"summary":${q(name)},"timeZone":${q(timeZone)}}""").str("id")!!

    suspend fun insertEvent(token: String, calendarId: String, body: String): String =
        call(token, "POST", "$base/calendars/${enc(calendarId)}/events", body).str("id")!!

    suspend fun patchEvent(token: String, calendarId: String, eventId: String, body: String) {
        call(token, "PATCH", "$base/calendars/${enc(calendarId)}/events/${enc(eventId)}", body)
    }

    suspend fun deleteEvent(token: String, calendarId: String, eventId: String) {
        try {
            call(token, "DELETE", "$base/calendars/${enc(calendarId)}/events/${enc(eventId)}")
        } catch (e: HttpException) {
            if (e.code != 404 && e.code != 410) throw e
        }
    }

    suspend fun events(token: String, calendarId: String, timeMin: String, timeMax: String): List<GEvent> {
        val out = mutableListOf<GEvent>()
        var page: String? = null
        do {
            val url = "$base/calendars/${enc(calendarId)}/events".toHttpUrl().newBuilder()
                .addQueryParameter("timeMin", timeMin)
                .addQueryParameter("timeMax", timeMax)
                .addQueryParameter("singleEvents", "true")
                .addQueryParameter("orderBy", "startTime")
                .addQueryParameter("maxResults", "2500")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build().toString()
            val o = call(token, "GET", url)
            o["items"]?.jsonArray?.forEach { e ->
                val ev = e.jsonObject
                if (ev.str("status") == "cancelled") return@forEach
                val start = ev["start"]?.jsonObject ?: return@forEach
                val end = ev["end"]?.jsonObject ?: return@forEach
                val allDay = start.str("date") != null
                out += GEvent(
                    id = ev.str("id")!!,
                    title = ev.str("summary") ?: "(busy)",
                    start = start.str("dateTime") ?: start.str("date")!!,
                    end = end.str("dateTime") ?: end.str("date")!!,
                    allDay = allDay,
                )
            }
            page = o.str("nextPageToken")
        } while (page != null)
        return out
    }

    private suspend fun call(token: String, method: String, url: String, body: String? = null): JsonObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $token")
                .method(method, body?.toRequestBody(jsonType))
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw HttpException(resp.code, text.take(300))
                if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
            }
        }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.takeIf { it.isString }?.content
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun q(s: String) = Json.encodeToString(s)
}
