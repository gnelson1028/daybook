package app.daybook.reminders

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.daybook.R

/**
 * Daybook's reminder sounds. Reminders play one short sound once (no looping), chosen in Settings.
 * The notification channel itself is silent so the sound is always this one.
 */
enum class ReminderSound(val label: String, val res: Int?) {
    CHIME("Chime", R.raw.sound_chime),
    MARIMBA("Marimba", R.raw.sound_marimba),
    BELL("Bell", R.raw.sound_bell),
    POP("Pop", R.raw.sound_pop),
    GLASS("Glass", R.raw.sound_glass),
    SOFT("Soft", R.raw.sound_soft),
    PHONE("Phone default", null),
    NONE("None", null),
    ;

    companion object {
        val DEFAULT = CHIME
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

object ReminderAlert {
    private var player: MediaPlayer? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Plays the reminder alert once, respecting silent / vibrate mode and Do Not Disturb. */
    fun alert(context: Context, sound: ReminderSound, vibrate: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return
        val ringer = context.getSystemService(AudioManager::class.java).ringerMode
        if (ringer == AudioManager.RINGER_MODE_NORMAL) play(context, sound)
        if (vibrate && ringer != AudioManager.RINGER_MODE_SILENT) vibrate(context)
    }

    /** Plays [sound] once (also used for the preview in Settings). */
    fun play(context: Context, sound: ReminderSound) {
        val uri: Uri = when {
            sound == ReminderSound.NONE -> return
            sound.res != null -> Uri.parse("android.resource://${context.packageName}/${sound.res}")
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
        }
        runCatching {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(context.applicationContext, uri)
                isLooping = false
                setOnCompletionListener { mp -> mp.release(); if (player === mp) player = null }
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        }
    }

    private fun vibrate(context: Context) = runCatching {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400), -1)
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java).vibrate(effect)
        }
    }
}
