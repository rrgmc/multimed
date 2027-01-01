package com.rangelreale.multimed.reminder

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.net.toUri
import com.rangelreale.multimed.AlarmActivity
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.ui.format
import kotlin.math.ceil

/**
 * Rings like an alarm clock: plays on the alarm stream (audible in silent/vibrate mode), takes
 * audio focus and vibrates, while showing the alarm notification as a foreground service.
 * "Keep ringing" loops until the alarm is answered; otherwise each ring lasts one minute and the
 * controller's repeat alarm starts it again while ignored.
 */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var focusRequest: AudioFocusRequest? = null
    private var restoreVolume: Int? = null

    private val stopRinging = Runnable {
        silence()
        // Keep the notification visible after the sound stops.
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SILENCE) {
            // Stop the sound but keep the notification; the repeat alarm stays scheduled.
            handler.removeCallbacks(stopRinging)
            stopRinging.run()
            return START_NOT_STICKY
        }
        val alarm = intent?.let(::decode)
        if (alarm == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notifications = appContainer.notifications

        // Re-post so the full-screen alarm shows again on repeats.
        stopForeground(STOP_FOREGROUND_REMOVE)
        startForeground(Notifications.ID_ALARM, notifications.buildAlarm(alarm), foregroundType())
        // Android 14+ revokes the full-screen intent permission of sideloaded apps; "Display over
        // other apps" still allows opening the alarm screen directly (background start exemption).
        if (!notifications.canUseFullScreenIntent() && notifications.canDrawOverlays()) {
            try {
                startActivity(AlarmActivity.intent(this))
            } catch (e: Exception) {
                Log.w(TAG, "Could not open alarm screen", e)
            }
        }

        silence()
        val alert = alarm.alert
        Log.i(
            TAG,
            "Ringing ${alarm.doses.map { it.medicineId }}: sound=${alert.alarmSound ?: "system default"}, " +
                "keepRinging=${alert.keepRinging}, vibrate=${alert.vibrate}, raiseVolume=${alert.raiseVolume}, " +
                "repeat=${alert.repeatMinutes}",
        )
        startRinging(alert)
        handler.removeCallbacks(stopRinging)
        if (!alarm.alert.keepRinging) handler.postDelayed(stopRinging, RING_MILLIS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(stopRinging)
        silence()
        super.onDestroy()
    }

    /** The type for apps holding an exact alarm permission; it exists from Android 14. */
    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        } else {
            0 // no type
        }

    private fun startRinging(alert: AlertSettings) {
        val audio = getSystemService(AudioManager::class.java)
        if (alert.raiseVolume) {
            try {
                val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                val minimum = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * MIN_VOLUME).toInt()
                if (current < minimum) {
                    audio.setStreamVolume(AudioManager.STREAM_ALARM, minimum, 0)
                    restoreVolume = current
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not raise alarm volume", e)
            }
        }

        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(ALARM_AUDIO)
            .build()
            .also { audio.requestAudioFocus(it) }

        // The chosen sound, else the system alarm sound, else any sound that plays.
        val candidates = listOfNotNull(
            alert.alarmSound?.toUri(),
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in candidates) {
            player = play(uri)
            if (player != null) {
                Log.i(TAG, "Playing $uri")
                break
            }
        }

        if (alert.vibrate) {
            vibrator = getSystemService(VibratorManager::class.java).defaultVibrator.also {
                val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    it.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
                } else {
                    @Suppress("DEPRECATION") // the only alarm-usage overload before API 33
                    it.vibrate(effect, ALARM_AUDIO)
                }
            }
        }
    }

    private fun play(uri: Uri): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.apply {
                setAudioAttributes(ALARM_AUDIO)
                setDataSource(this@AlarmService, uri)
                isLooping = true
                setWakeMode(this@AlarmService, PowerManager.PARTIAL_WAKE_LOCK)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not play $uri", e)
            player.release()
            null
        }
    }

    private fun silence() {
        player?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
        val audio = getSystemService(AudioManager::class.java)
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        focusRequest = null
        restoreVolume?.let {
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0)
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore alarm volume", e)
            }
        }
        restoreVolume = null
    }

    companion object {
        private const val TAG = "AlarmService"
        private const val EXTRA_IDS = "ids"
        private const val EXTRA_NAMES = "names"
        private const val EXTRA_DOSE_TEXTS = "dose_texts"
        private const val EXTRA_DUE_TIMES = "due_times"
        private const val EXTRA_SOUND = "sound"
        private const val EXTRA_VIBRATE = "vibrate"
        private const val EXTRA_RAISE_VOLUME = "raise_volume"
        private const val EXTRA_KEEP_RINGING = "keep_ringing"
        private const val EXTRA_REPEAT_MINUTES = "repeat_minutes"
        private const val ACTION_SILENCE = "com.rangelreale.multimed.SILENCE"
        private const val RING_MILLIS = 60_000L
        private const val MIN_VOLUME = 0.6

        /** Whether the service is running (ringing, or about to stop). */
        @Volatile
        var isRunning: Boolean = false
            private set

        val VIBRATION_PATTERN = longArrayOf(0, 800, 600)

        val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /** Stops the sound, keeping the notification; the alarm stays due and repeats. */
        fun silenceIntent(context: Context): Intent =
            Intent(context, AlarmService::class.java).setAction(ACTION_SILENCE)

        fun ringIntent(context: Context, alarm: RingingAlarm): Intent =
            Intent(context, AlarmService::class.java)
                .putExtra(EXTRA_IDS, alarm.doses.map { it.medicineId }.toLongArray())
                .putExtra(EXTRA_NAMES, alarm.doses.map { it.name }.toTypedArray())
                .putExtra(EXTRA_DOSE_TEXTS, alarm.doses.map { it.dose?.format(context.resources).orEmpty() }.toTypedArray())
                .putExtra(EXTRA_DUE_TIMES, alarm.doses.map { it.dueAt }.toLongArray())
                .putExtra(EXTRA_SOUND, alarm.alert.alarmSound)
                .putExtra(EXTRA_VIBRATE, alarm.alert.vibrate)
                .putExtra(EXTRA_RAISE_VOLUME, alarm.alert.raiseVolume)
                .putExtra(EXTRA_KEEP_RINGING, alarm.alert.keepRinging)
                .putExtra(EXTRA_REPEAT_MINUTES, alarm.alert.repeatMinutes)

        /** The alarm a [ringIntent] carries, or null if it carries none. */
        fun decode(intent: Intent): RingingAlarm? {
            val ids = intent.getLongArrayExtra(EXTRA_IDS) ?: return null
            val names = intent.getStringArrayExtra(EXTRA_NAMES) ?: return null
            val doseTexts = intent.getStringArrayExtra(EXTRA_DOSE_TEXTS) ?: return null
            val dueTimes = intent.getLongArrayExtra(EXTRA_DUE_TIMES) ?: return null
            if (ids.isEmpty() || setOf(names.size, doseTexts.size, dueTimes.size) != setOf(ids.size)) return null
            val doses = ids.indices.map { RingingDose(ids[it], names[it], DoseAmount.text(doseTexts[it]), dueTimes[it]) }
            val defaults = AlertSettings()
            val alert = AlertSettings(
                alarmSound = intent.getStringExtra(EXTRA_SOUND),
                vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, defaults.vibrate),
                raiseVolume = intent.getBooleanExtra(EXTRA_RAISE_VOLUME, defaults.raiseVolume),
                keepRinging = intent.getBooleanExtra(EXTRA_KEEP_RINGING, defaults.keepRinging),
                repeatMinutes = intent.getIntExtra(EXTRA_REPEAT_MINUTES, defaults.repeatMinutes),
            )
            return RingingAlarm(doses, alert)
        }
    }
}
