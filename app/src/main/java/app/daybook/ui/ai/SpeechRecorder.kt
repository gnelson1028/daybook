package app.daybook.ui.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Speech-to-text inside Daybook (no Google pop-up). It keeps listening until [stop] is called:
 * Android's recognizer ends after each pause, so it quietly starts again and keeps adding to the text.
 * Transcription runs on the phone's speech service and costs no AI credits.
 */
class SpeechRecorder(private val context: Context) {
    /** Finished phrases so far. */
    private var committed by mutableStateOf("")
    /** The phrase being spoken right now (still changing). */
    private var partial by mutableStateOf("")
    /** 0..1 loudness for the animation. */
    var level by mutableFloatStateOf(0f); private set
    var listening by mutableStateOf(false); private set
    var unavailable by mutableStateOf(false); private set
    /** When new words were last recognised (stops after a long silence, even with background noise). */
    var lastHeardAt = 0L; private set

    val text: String get() = listOf(committed, partial).filter { it.isNotBlank() }.joinToString(" ")

    private var recognizer: SpeechRecognizer? = null
    private var wanted = false
    private var failures = 0
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    fun start(initial: String = "") {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) { unavailable = true; return }
        committed = initial.trim(); partial = ""; level = 0f; failures = 0; unavailable = false
        lastHeardAt = System.currentTimeMillis()
        wanted = true
        listening = true
        listen()
    }

    /** Stops listening and returns everything heard. */
    fun stop(): String {
        wanted = false
        listening = false
        if (partial.isNotBlank()) committed = text
        partial = ""
        level = 0f
        recognizer?.run { cancel(); destroy() }
        recognizer = null
        return committed.trim()
    }

    fun clear() { stop(); committed = "" }

    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            // Ask for longer pauses before it decides you're done (not every phone honours these).
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        runCatching { r.startListening(intent) }.onFailure { unavailable = true; stop() }
    }

    private fun again() {
        if (!wanted) return
        partial = ""
        handler.postDelayed({ if (wanted) listen() }, 120)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            // rmsdB is roughly -2 (quiet) .. 10 (loud).
            val target = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            level = level * 0.6f + target * 0.4f
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { level = 0f }
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { unavailable = true; stop() }
                // Silence or nothing understood: keep waiting for more.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> again()
                else -> if (++failures > 3) { unavailable = true; stop() } else again()
            }
        }
        override fun onResults(results: Bundle?) {
            val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            failures = 0
            if (best.isNotBlank()) lastHeardAt = System.currentTimeMillis()
            if (best.isNotBlank()) committed = listOf(committed, best).filter { it.isNotBlank() }.joinToString(" ")
            partial = ""
            again()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (p != partial && p.isNotBlank()) lastHeardAt = System.currentTimeMillis()
            partial = p
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
