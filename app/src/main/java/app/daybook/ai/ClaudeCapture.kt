package app.daybook.ai

import android.util.Base64
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.Tool
import com.anthropic.models.messages.ToolResultBlockParam
import com.anthropic.models.messages.ToolUseBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.time.Duration

/** Claude via the official Anthropic Java SDK, with tool use for structured tasks. */
class ClaudeCaptureSession(
    apiKey: String,
    private val model: String,
    private val ctx: CaptureContext,
) : AiCaptureSession {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofMinutes(3))
        .build()
    private val messages = mutableListOf<MessageParam>()
    /** tool_use ids from the last assistant turn that still need a tool_result. */
    private var pendingToolUses: List<ToolUseBlock> = emptyList()

    override suspend fun start(input: CaptureInput): AiTurn {
        val blocks = when (input) {
            is CaptureInput.Text -> listOf(ContentBlockParam.ofText(input.text))
            is CaptureInput.Image -> buildList {
                add(
                    ContentBlockParam.ofImage(
                        Base64ImageSource.builder()
                            .data(Base64.encodeToString(input.jpeg, Base64.NO_WRAP))
                            .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                            .build(),
                    ),
                )
                add(ContentBlockParam.ofText(input.note?.takeIf { it.isNotBlank() } ?: "Extract the tasks from this photo."))
            }
        }
        messages += MessageParam.ofUserOfContentBlockParams(blocks)
        return run()
    }

    override suspend fun answer(text: String): AiTurn {
        if (pendingToolUses.isEmpty()) {
            messages += MessageParam.ofUserOfContentBlockParams(listOf(ContentBlockParam.ofText(text)))
        } else {
            val results = pendingToolUses.map { use ->
                ContentBlockParam.ofToolResult(
                    ToolResultBlockParam.builder()
                        .toolUseId(use.id())
                        .content(if (use.name() == CapturePrompt.TOOL_ASK) text else "Not saved yet; continue.")
                        .build(),
                )
            }
            messages += MessageParam.ofUserOfContentBlockParams(results)
        }
        return run()
    }

    private suspend fun run(): AiTurn = withContext(Dispatchers.IO) {
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(CapturePrompt.system(ctx))
            .addTool(tool(CapturePrompt.TOOL_SAVE, CapturePrompt.SAVE_DESCRIPTION, CapturePrompt.saveSchema(ctx.lists, ::nullable)))
            .addTool(tool(CapturePrompt.TOOL_ASK, CapturePrompt.ASK_DESCRIPTION, CapturePrompt.askSchema))
            .messages(messages.toList())
        if (FALLBACK_MODELS.any { model == it }) {
            // Server-side refusal fallback: a declined request is retried on a fallback model.
            builder.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }

        val response = try {
            client.messages().create(builder.build())
        } catch (e: UnauthorizedException) {
            throw AiException("Claude rejected the API key.")
        } catch (e: PermissionDeniedException) {
            throw AiException("This API key can't use $model.")
        } catch (e: RateLimitException) {
            throw AiException("Claude is rate limited. Try again in a moment.")
        } catch (e: AnthropicServiceException) {
            throw AiException("Claude error ${e.statusCode()}: ${e.message?.take(200)}")
        } catch (e: AnthropicIoException) {
            throw AiException("Couldn't reach Claude. Check your connection.")
        }

        if (response.stopReason().orElse(null) == StopReason.REFUSAL) {
            throw AiException("Claude declined this request.")
        }
        messages += response.toParam()

        val uses = response.content().mapNotNull { it.toolUse().orElse(null) }
        pendingToolUses = uses
        uses.firstOrNull { it.name() == CapturePrompt.TOOL_SAVE }?.let { use ->
            return@withContext AiTurn.Tasks(CapturePrompt.parseTasks(inputJson(use), ctx.lists))
        }
        uses.firstOrNull { it.name() == CapturePrompt.TOOL_ASK }?.let { use ->
            val q = inputJson(use)["question"]?.toString()?.trim('"').orEmpty()
            return@withContext AiTurn.Question(q.ifBlank { "Can you add a bit more detail?" })
        }
        if (response.stopReason().orElse(null) == StopReason.MAX_TOKENS) {
            throw AiException("The response was cut off. Try a smaller capture.")
        }
        val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
        AiTurn.Question(text.ifBlank { "Can you add a bit more detail?" })
    }

    private fun inputJson(use: ToolUseBlock): JsonObject {
        return runCatching {
            CapturePrompt.toJson(use._input().convert(Any::class.java)) as JsonObject
        }.getOrElse { JsonObject(emptyMap()) }
    }

    private fun tool(name: String, description: String, schema: Map<String, Any>): Tool {
        @Suppress("UNCHECKED_CAST")
        val props = schema["properties"] as Map<String, Any>
        val propsBuilder = Tool.InputSchema.Properties.builder()
        props.forEach { (k, v) -> propsBuilder.putAdditionalProperty(k, JsonValue.from(v)) }
        @Suppress("UNCHECKED_CAST")
        return Tool.builder()
            .name(name)
            .description(description)
            .inputSchema(
                Tool.InputSchema.builder()
                    .properties(propsBuilder.build())
                    .required(schema["required"] as List<String>)
                    .build(),
            )
            .build()
    }

    private fun nullable(s: Map<String, Any>): Map<String, Any> = s + ("type" to listOf(s["type"], "null"))

    companion object {
        private val FALLBACK_MODELS = setOf(
            "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5",
        )
    }
}
