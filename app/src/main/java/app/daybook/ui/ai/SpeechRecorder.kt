package app.daybook.ui.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Speech-to-text inside Daybook (no Google pop-up), listening until [stop] is called.
 *
 * Where the phone supports it (Android 13+ with the offline speech pack), it records one long
 * continuous session, so there is a single start sound and pauses don't end it. If the pack is missing,
 * Android is asked (once) to download it, and meanwhile the regular recognizer is used, which ends after
 * each pause and is quietly restarted (some phones play a short sound each time).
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
    /** Speech recognition can't be used at all (only set when nothing was heard). */
    var unavailable by mutableStateOf(false); private set
    /** When new words were last recognised (stops after a long silence, even with background noise). */
    var lastHeardAt = 0L; private set

    /** Called when listening ended by itself after hearing something (e.g. the speech service gave up). */
    var onGaveUp: (String) -> Unit = {}

    val text: String get() = listOf(committed, partial).filter { it.isNotBlank() }.joinToString(" ")

    private var recognizer: SpeechRecognizer? = null
    private var wanted = false
    private var failures = 0
    /** Recording modes, best first: one long on-device session, one long session, restart after pauses. */
    private enum class Mode { ON_DEVICE, SEGMENTED, RESTARTING }
    private var mode = Mode.RESTARTING
    private val continuous get() = mode != Mode.RESTARTING
    private val handler = Handler(Looper.getMainLooper())
    private val beeps = BeepMuter(context)

    private fun supportsContinuous() =
        Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start(initial: String = "") {
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !supportsContinuous()) { unavailable = true; return }
        committed = initial.trim(); partial = ""; level = 0f; failures = 0; unavailable = false
        lastHeardAt = System.currentTimeMillis()
        mode = when {
            supportsContinuous() -> Mode.ON_DEVICE
            Build.VERSION.SDK_INT >= 33 -> Mode.SEGMENTED
            else -> Mode.RESTARTING
        }
        wanted = true
        listening = true
        listen() // the first start sound plays normally
    }

    /** Stops listening and returns everything heard. */
    fun stop(): String {
        wanted = false
        listening = false
        handler.removeCallbacksAndMessages(null)
        if (partial.isNotBlank()) committed = text
        partial = ""
        level = 0f
        release()
        beeps.restoreSoon()
        return committed.trim()
    }

    private fun release() {
        recognizer?.run { runCatching { cancel() }; runCatching { destroy() } }
        recognizer = null
    }

    private fun listen() {
        val r = recognizer ?: create().also { recognizer = it }
        val intent = baseIntent()
        if (continuous && Build.VERSION.SDK_INT >= 33) {
            // One long session that delivers each sentence as a segment instead of stopping at pauses.
            intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 10 * 60 * 1000L)
        } else {
            // Ask for longer pauses before it decides you're done (not every phone honours these).
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        }
        runCatching { r.startListening(intent) }.onFailure { fail() }
    }

    private fun baseIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)

    private fun create(): SpeechRecognizer =
        if (mode == Mode.ON_DEVICE && Build.VERSION.SDK_INT >= 33) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            .also { it.setRecognitionListener(listener) }
        else SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(listener) }

    private fun again(delayMs: Long = 120) {
        if (!wanted) return
        partial = ""
        // Restarting makes the speech service beep again: keep those quiet until recording ends.
        beeps.mute()
        handler.postDelayed({ if (wanted) listen() }, delayMs)
    }

    /** The speech service keeps failing: send what we have, or report it only if nothing was heard. */
    private fun fail() {
        val heard = stop()
        if (heard.isNotBlank()) onGaveUp(heard) else unavailable = true
    }

    private fun addSegment(results: Bundle?) {
        val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        failures = 0
        if (best.isNotBlank()) {
            lastHeardAt = System.currentTimeMillis()
            committed = listOf(committed, best).filter { it.isNotBlank() }.joinToString(" ")
        }
        partial = ""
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
            if (!wanted) return
            when {
                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail()
                // On-device speech isn't ready (e.g. language not downloaded): ask Android to fetch it for
                // next time, and use the phone's regular speech service now.
                mode == Mode.ON_DEVICE -> {
                    // Android shows its own "download speech pack" prompt; only ever ask once.
                    val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
                    if (Build.VERSION.SDK_INT >= 33 && error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE &&
                        !prefs.getBoolean("pack_asked", false)
                    ) {
                        prefs.edit().putBoolean("pack_asked", true).apply()
                        runCatching { recognizer?.triggerModelDownload(baseIntent()) }
                    }
                    mode = Mode.SEGMENTED
                    release()
                    again()
                }
                // The regular service can't do one long session: restart after each pause instead.
                mode == Mode.SEGMENTED && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    mode = Mode.RESTARTING
                    release()
                    again()
                }
                // Silence or nothing understood: keep waiting for more.
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> again()
                // Busy or a hiccup: start fresh after a short pause.
                ++failures <= 4 -> { release(); again(400L * failures) }
                else -> fail()
            }
        }
        override fun onResults(results: Bundle?) {
            addSegment(results)
            again()
        }
        override fun onSegmentResults(segmentResults: Bundle) = addSegment(segmentResults)
        override fun onEndOfSegmentedSession() = again()
        override fun onPartialResults(partialResults: Bundle?) {
            val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (p != partial && p.isNotBlank()) lastHeardAt = System.currentTimeMillis()
            partial = p
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}

/**
 * The phone's speech service plays its beeps as notification sounds. While Daybook restarts listening
 * after each pause it mutes notification sounds, and turns them back on when recording ends (or the
 * next time the app starts, in case it was closed mid-recording).
 */
private class BeepMuter(context: Context) {
    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    private val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())

    fun mute() {
        handler.removeCallbacksAndMessages(null)
        if (prefs.getBoolean(KEY, false)) return
        val stream = android.media.AudioManager.STREAM_NOTIFICATION
        if (audio.isStreamMute(stream)) return // already silent: nothing to undo later
        runCatching {
            audio.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_MUTE, 0)
            prefs.edit().putBoolean(KEY, true).apply()
        }
    }

    /** Waits a moment so the closing beep stays quiet too, then restores notification sounds. */
    fun restoreSoon() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ restoreNotificationSounds(audio, prefs) }, 900)
    }
}

private const val KEY = "notif_muted"

private fun restoreNotificationSounds(audio: android.media.AudioManager, prefs: android.content.SharedPreferences) {
    if (!prefs.getBoolean(KEY, false)) return
    runCatching { audio.adjustStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.ADJUST_UNMUTE, 0) }
    prefs.edit().putBoolean(KEY, false).apply()
}

/** Turns notification sounds back on if Daybook was closed while recording. */
fun restoreNotificationSounds(context: Context) = restoreNotificationSounds(
    context.getSystemService(android.media.AudioManager::class.java),
    context.getSharedPreferences("speech", Context.MODE_PRIVATE),
)
