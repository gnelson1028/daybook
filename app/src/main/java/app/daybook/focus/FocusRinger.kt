package app.daybook.focus

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.daybook.reminders.ReminderSound

/**
 * Rings when a focus or break ends, like a kitchen timer: the chosen sound repeats (with a short
 * pause) and the phone vibrates until the person answers, or for [MAX_MS] at most. It plays as an
 * alarm, so it is heard at alarm volume like the Clock app's timer.
 */
object FocusRinger {
    private const val MAX_MS = 2 * 60_000L
    private const val GAP_MS = 1_200L

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null
    private var uri: Uri? = null
    private var app: Context? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    @Volatile var ringing = false
        private set

    fun start(context: Context, sound: ReminderSound, vibrate: Boolean) = main.post {
        stopNow()
        val ctx = context.applicationContext
        app = ctx
        ringing = true
        wake = runCatching {
            ctx.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "daybook:focus_ring")
                .apply { acquire(MAX_MS + 5_000) }
        }.getOrNull()
        uri = when {
            sound == ReminderSound.NONE -> null
            sound.res != null -> Uri.parse("android.resource://${ctx.packageName}/${sound.res}")
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
        playOnce()
        if (vibrate) vibrate(ctx)
        main.postDelayed(::stopNow, MAX_MS)
    }

    fun stop() = main.post(::stopNow)

    private val replay = Runnable { if (ringing) playOnce() }

    private fun playOnce() {
        val ctx = app ?: return
        val u = uri ?: return
        runCatching {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(ctx, u)
                isLooping = false
                setOnCompletionListener { mp ->
                    mp.release()
                    if (player === mp) player = null
                    if (ringing) main.postDelayed(replay, GAP_MS)
                }
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        }
    }

    private fun vibrate(ctx: Context) = runCatching {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        }
        vibrator = v
        // Buzz-buzz, pause; repeated until stopped.
        val pattern = longArrayOf(0, 500, 300, 500, 1_500)
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(VibrationEffect.createWaveform(pattern, 0), android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs)
        }
    }

    private fun stopNow() {
        ringing = false
        main.removeCallbacksAndMessages(null)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        wake = null
    }
}
