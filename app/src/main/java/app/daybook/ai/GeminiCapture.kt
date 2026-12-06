package app.daybook.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Gemini through the generateContent REST endpoint with function calling. */
class GeminiCaptureSession(
    private val apiKey: String,
    private val model: String,
    private val ctx: CaptureContext,
    private val http: OkHttpClient,
) : AiCaptureSession {
    private val json = Json { ignoreUnknownKeys = true }
    private val contents = mutableListOf<JsonElement>()
    private var pendingCalls: List<JsonObject> = emptyList()

    override suspend fun start(input: CaptureInput): AiTurn {
        contents += buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                when (input) {
                    is CaptureInput.Text -> addJsonObject { put("text", input.text) }
                    is CaptureInput.Image -> {
                        addJsonObject {
                            putJsonObject("inlineData") {
                                put("mimeType", "image/jpeg")
                                put("data", Base64.encodeToString(input.jpeg, Base64.NO_WRAP))
                            }
                        }
                        addJsonObject { put("text", input.note?.takeIf { it.isNotBlank() } ?: "Extract the tasks from this photo.") }
                    }
                }
            }
        }
        return run()
    }

    override suspend fun answer(text: String): AiTurn {
        contents += buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                if (pendingCalls.isEmpty()) addJsonObject { put("text", text) }
                pendingCalls.forEach { call ->
                    addJsonObject {
                        putJsonObject("functionResponse") {
                            call["id"]?.let { put("id", it) }
                            put("name", call["name"]!!)
                            putJsonObject("response") {
                                put("answer", if (call.name() == CapturePrompt.TOOL_ASK) text else "Not saved yet; continue.")
                            }
                        }
                    }
                }
            }
        }
        return run()
    }

    private fun JsonObject.name() = (this["name"] as? JsonPrimitive)?.content

    private suspend fun run(): AiTurn = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { addJsonObject { put("text", CapturePrompt.system(ctx)) } }
            }
            put("contents", JsonArray(contents.toList()))
            putJsonArray("tools") {
                addJsonObject {
                    putJsonArray("functionDeclarations") {
                        add(declaration(CapturePrompt.TOOL_SAVE, CapturePrompt.SAVE_DESCRIPTION, CapturePrompt.saveSchema(ctx.lists, ::nullable)))
                        add(declaration(CapturePrompt.TOOL_ASK, CapturePrompt.ASK_DESCRIPTION, CapturePrompt.askSchema))
                    }
                }
            }
            putJsonObject("toolConfig") { putJsonObject("functionCallingConfig") { put("mode", "ANY") } }
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val text = try {
            http.newCall(req).execute().use { resp ->
                val t = resp.body?.string().orEmpty()
                when {
                    resp.code == 400 && t.contains("API_KEY_INVALID") -> throw AiException("Gemini rejected the API key.")
                    resp.code == 401 || resp.code == 403 -> throw AiException("Gemini rejected the API key.")
                    resp.code == 404 -> throw AiException("Gemini model \"$model\" wasn't found.")
                    resp.code == 429 -> throw AiException("Gemini is rate limited. Try again in a moment.")
                    !resp.isSuccessful -> throw AiException("Gemini error ${resp.code}: ${t.take(200)}")
                }
                t
            }
        } catch (e: IOException) {
            throw AiException("Couldn't reach Gemini. Check your connection.")
        }

        val root = json.parseToJsonElement(text).jsonObject
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiException("Gemini returned no answer.")
        val content = candidate["content"]?.jsonObject ?: throw AiException(
            "Gemini stopped: ${candidate["finishReason"]?.jsonPrimitive?.content ?: "unknown"}",
        )
        // Echo the model turn back unchanged so thought signatures survive.
        contents += content
        val parts = content["parts"]?.jsonArray.orEmpty().map { it.jsonObject }
        val calls = parts.mapNotNull { it["functionCall"] as? JsonObject }
        pendingCalls = calls
        calls.firstOrNull { it.name() == CapturePrompt.TOOL_SAVE }?.let { call ->
            return@withContext AiTurn.Tasks(CapturePrompt.parseTasks(call["args"] as? JsonObject ?: JsonObject(emptyMap()), ctx.lists))
        }
        calls.firstOrNull { it.name() == CapturePrompt.TOOL_ASK }?.let { call ->
            val q = ((call["args"] as? JsonObject)?.get("question") as? JsonPrimitive)?.content.orEmpty()
            return@withContext AiTurn.Question(q.ifBlank { "Can you add a bit more detail?" })
        }
        val reply = parts.mapNotNull { (it["text"] as? JsonPrimitive)?.content }.joinToString("\n").trim()
        AiTurn.Question(reply.ifBlank { "Can you add a bit more detail?" })
    }

    private fun declaration(name: String, description: String, schema: Map<String, Any>) = buildJsonObject {
        put("name", name)
        put("description", description)
        put("parameters", CapturePrompt.toJson(schema))
    }

    private fun nullable(s: Map<String, Any>): Map<String, Any> = s + ("nullable" to true)

}
