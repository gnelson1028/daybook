package app.daybook.ai

import app.daybook.data.prefs.AiProvider
import app.daybook.data.prefs.SecretStore
import app.daybook.data.prefs.SettingsStore
import okhttp3.OkHttpClient
import java.time.LocalDate

/** Picks the configured provider and opens a capture session. */
class AiCaptureService(
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val http: OkHttpClient,
) {
    suspend fun newSession(lists: List<String>): AiCaptureSession {
        val s = settings.current()
        val ctx = CaptureContext(
            LocalDate.now(), lists, java.time.LocalTime.now().withSecond(0).withNano(0).toString(),
            dayParts = s.dayParts, confirmVague = s.confirmVagueTimes,
        )
        val key = secrets.apiKey(s.aiProvider)
            ?: throw AiException("Add a ${s.aiProvider.label} API key in Settings.")
        return when (s.aiProvider) {
            AiProvider.CLAUDE -> ClaudeCaptureSession(key, s.claudeModel, ctx)
            AiProvider.GEMINI -> GeminiCaptureSession(key, s.geminiModel, ctx, http)
        }
    }
}

val AiProvider.label get() = when (this) {
    AiProvider.CLAUDE -> "Claude"
    AiProvider.GEMINI -> "Gemini"
}
