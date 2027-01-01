package com.rangelreale.multimed.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.rangelreale.multimed.AlarmActivity
import com.rangelreale.multimed.MainActivity
import com.rangelreale.multimed.R
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.formatTime

/** Notification channels, the alarm notification and the fix-it warnings. */
class Notifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** The doses of the last alarm notification built, to skip updates that change nothing. */
    @Volatile
    private var lastPosted: List<RingingDose>? = null

    fun createChannels() {
        // Sound and vibration are played by AlarmService on the alarm stream.
        val alarm = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.channel_alarm),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_alarm_description)
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        // Used only if the ringing service cannot be started: the notification itself sounds.
        val fallback = NotificationChannel(
            CHANNEL_FALLBACK,
            context.getString(R.string.channel_alarm_fallback),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_alarm_description)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AlarmService.ALARM_AUDIO,
            )
            enableVibration(true)
            vibrationPattern = AlarmService.VIBRATION_PATTERN
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val setup = NotificationChannel(
            CHANNEL_SETUP,
            context.getString(R.string.channel_setup),
            NotificationManager.IMPORTANCE_HIGH,
        )
        // The heads-up banner: peeks and shows on the lock screen, without sound or vibration.
        val headsUp = NotificationChannel(
            CHANNEL_HEADS_UP,
            context.getString(R.string.channel_heads_up),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_heads_up_description)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannels(listOf(alarm, fallback, setup, headsUp))
    }

    fun canPostNotifications(): Boolean {
        // The runtime permission only exists from Android 13.
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) manager.canUseFullScreenIntent() else true

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /** Whether the alarm can take over the screen: full-screen intent, or overlay as a backup. */
    fun canShowAlarmScreen(): Boolean = canUseFullScreenIntent() || canDrawOverlays()

    fun canBypassDnd(): Boolean = manager.getNotificationChannel(CHANNEL_ALARM)?.canBypassDnd() ?: false

    /**
     * Android keeps a channel's Override Do Not Disturb only for apps with Do Not Disturb access;
     * once that is granted, [createChannels] (re-run on resume) turns it on for the alarm channels.
     */
    fun hasDndAccess(): Boolean = manager.isNotificationPolicyAccessGranted

    /**
     * Android turns the full-screen intent permission off for sideloaded apps (e.g. after each
     * update), and exact alarms can be revoked: warns with a notification that opens the
     * setting, or clears the warning.
     */
    fun updateSetupWarnings(canScheduleExact: Boolean) {
        val canPost = canPostNotifications()
        if (canShowAlarmScreen() || !canPost) {
            manager.cancel(ID_SETUP_SCREEN)
        } else {
            val settings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri())
            } else {
                Intent(context, MainActivity::class.java)
            }
            postSetup(ID_SETUP_SCREEN, R.string.setup_full_screen_title, R.string.setup_full_screen_text, settings)
        }
        if (canScheduleExact || !canPost) {
            manager.cancel(ID_SETUP_EXACT)
        } else {
            val settings = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri())
            postSetup(ID_SETUP_EXACT, R.string.setup_exact_title, R.string.setup_exact_text, settings)
        }
    }

    private fun packageUri() = "package:${context.packageName}".toUri()

    private fun postSetup(id: Int, title: Int, text: Int, intent: Intent) {
        val notification = NotificationCompat.Builder(context, CHANNEL_SETUP)
            .setSmallIcon(R.drawable.ic_stat_pill)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    id,
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        manager.notify(id, notification)
    }

    /** Starts ringing: foreground service playing on the alarm stream plus the alarm notification. */
    fun ring(alarm: RingingAlarm) {
        try {
            ContextCompat.startForegroundService(context, AlarmService.ringIntent(context, alarm))
        } catch (e: Exception) {
            // E.g. ForegroundServiceStartNotAllowedException: fall back to a sounding notification.
            Log.w(TAG, "Could not start alarm service", e)
            if (!canPostNotifications()) return
            val notification = buildAlarm(alarm, CHANNEL_FALLBACK)
            if (alarm.alert.keepRinging) notification.flags = notification.flags or Notification.FLAG_INSISTENT
            manager.cancel(ID_ALARM)
            manager.notify(ID_ALARM, notification)
        }
    }

    /** Updates the alarm notification if it is showing (keeps its channel, does not alert again). */
    fun updateAlarm(alarm: RingingAlarm) {
        if (!canPostNotifications()) return
        if (alarm.doses == lastPosted) return
        val showing = manager.activeNotifications.firstOrNull { it.id == ID_ALARM } ?: return
        val channel = showing.notification.channelId ?: CHANNEL_ALARM
        manager.notify(ID_ALARM, buildAlarm(alarm, channel, onlyAlertOnce = true))
    }

    fun dismissAlarm() {
        context.stopService(Intent(context, AlarmService::class.java))
        manager.cancel(ID_ALARM)
        lastPosted = null
    }

    /**
     * The alarm notification listing the group's medicines: full-screen intent to the alarm
     * screen, Take (that medicine's take flow, or the alarm screen for a group), Snooze 5, and
     * Stop for today for one medicine (Snooze 15 for a group: Android shows at most three
     * actions, and stopping a whole group in one tap is too easy to do by mistake).
     */
    fun buildAlarm(alarm: RingingAlarm, channel: String = CHANNEL_ALARM, onlyAlertOnce: Boolean = false): Notification {
        val alarmScreen = PendingIntent.getActivity(
            context,
            REQUEST_FULL_SCREEN,
            AlarmActivity.intent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        lastPosted = alarm.doses
        val single = alarm.doses.singleOrNull()
        val take = if (single != null) {
            PendingIntent.getActivity(
                context,
                REQUEST_TAKE,
                MainActivity.takeIntent(context, single.medicineId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            alarmScreen
        }
        val title = if (single != null) {
            context.getString(R.string.alarm_title_one, single.name)
        } else {
            context.resources.getQuantityString(R.plurals.alarm_title_many, alarm.doses.size, alarm.doses.size)
        }
        val lines = alarm.doses.map { line(it) }
        val text = if (single != null) line(single) else alarm.doses.joinToString(", ") { it.name }
        val style = NotificationCompat.InboxStyle().also { style -> lines.forEach { style.addLine(it) } }
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_pill)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setWhen(alarm.dueAt)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setContentIntent(alarmScreen)
            .setFullScreenIntent(alarmScreen, true)
            .addAction(0, context.getString(R.string.take), take)
            .addAction(0, context.getString(R.string.action_snooze_minutes, 5), snoozeAction(5))
            .apply {
                if (single != null) {
                    addAction(0, context.getString(R.string.stop_for_today), stopForTodayAction(single.medicineId))
                } else {
                    addAction(0, context.getString(R.string.action_snooze_minutes, 15), snoozeAction(15))
                }
            }
            .build()
    }

    /** The medicines of the heads-up banner showing now (empty when none is). */
    private fun visibleHeadsUpIds(): Set<Long> = manager.activeNotifications
        .firstOrNull { it.id == ID_HEADS_UP }
        ?.notification?.extras?.getLongArray(EXTRA_HEADS_UP_IDS)
        ?.toSet()
        .orEmpty()

    /** Posts the heads-up banner for the new doses plus those of a banner still showing. */
    fun showHeadsUp(applicable: HeadsUpBanner, newIds: Set<Long>) {
        if (!canPostNotifications()) return
        val banner = HeadsUpBanner.merge(applicable, visibleHeadsUpIds(), newIds) ?: return
        manager.notify(ID_HEADS_UP, buildHeadsUp(banner, onlyAlertOnce = false))
    }

    /** Shrinks a visible banner to the doses it still applies to, or removes it. */
    fun updateHeadsUp(applicable: HeadsUpBanner?) {
        val visible = visibleHeadsUpIds()
        if (visible.isEmpty()) return
        val banner = HeadsUpBanner.restrict(applicable, visible)
        when {
            banner == null -> cancelHeadsUp()
            banner.medicineIds != visible && canPostNotifications() ->
                manager.notify(ID_HEADS_UP, buildHeadsUp(banner, onlyAlertOnce = true))
        }
    }

    fun cancelHeadsUp() {
        manager.cancel(ID_HEADS_UP)
    }

    /**
     * The heads-up banner (pre-alert): silent, dismissible, public on the lock screen,
     * counting down to the first due time and timing out then (the alarm takes over), with
     * Take (that medicine's take sheet, or Home for a group) and Hide.
     */
    fun buildHeadsUp(banner: HeadsUpBanner, onlyAlertOnce: Boolean): Notification {
        val now = System.currentTimeMillis()
        val single = banner.doses.singleOrNull()
        val take = PendingIntent.getActivity(
            context,
            REQUEST_HEADS_UP_TAKE,
            if (single != null) {
                MainActivity.takeIntent(context, single.medicineId, silenceAlarm = false)
            } else {
                MainActivity.homeIntent(context)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hide = PendingIntent.getBroadcast(
            context,
            REQUEST_HEADS_UP_HIDE,
            Intent(context, ActionReceiver::class.java)
                .setAction(ActionReceiver.ACTION_HIDE_HEADS_UP)
                .putExtra(ActionReceiver.EXTRA_IDS, banner.doses.map { it.medicineId }.toLongArray())
                .putExtra(ActionReceiver.EXTRA_DUE_TIMES, banner.doses.map { it.dueAt }.toLongArray()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val time = formatTime(context, banner.dueAt)
        val title = if (single != null) {
            context.getString(R.string.heads_up_title_one, single.name, time)
        } else {
            context.resources.getQuantityString(R.plurals.heads_up_title_many, banner.doses.size, banner.doses.size, time)
        }
        val text = if (single != null) single.dose?.format(context.resources).orEmpty() else banner.doses.joinToString(", ") { it.name }
        val builder = NotificationCompat.Builder(context, CHANNEL_HEADS_UP)
            .setSmallIcon(R.drawable.ic_stat_pill)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(banner.dueAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setAutoCancel(true)
            .setTimeoutAfter((banner.dueAt - now).coerceAtLeast(1))
            .setContentIntent(take)
            .addAction(0, context.getString(R.string.take), take)
            .addAction(0, context.getString(R.string.hide), hide)
            .addExtras(Bundle().apply { putLongArray(EXTRA_HEADS_UP_IDS, banner.doses.map { it.medicineId }.toLongArray()) })
        if (single == null) {
            builder.setStyle(NotificationCompat.InboxStyle().also { style -> banner.doses.forEach { style.addLine(line(it)) } })
        }
        return builder.build()
    }

    /** "Name · 1 pill · 08:00". */
    private fun line(dose: RingingDose): String =
        listOfNotNull(dose.name, dose.dose?.format(context.resources), formatTime(context, dose.dueAt)).joinToString(" · ")

    private fun snoozeAction(minutes: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_SNOOZE + minutes,
        Intent(context, ActionReceiver::class.java)
            .setAction(ActionReceiver.ACTION_SNOOZE_ALL)
            .putExtra(ActionReceiver.EXTRA_MINUTES, minutes),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopForTodayAction(medicineId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_STOP_FOR_TODAY,
        Intent(context, ActionReceiver::class.java)
            .setAction(ActionReceiver.ACTION_STOP_FOR_TODAY)
            .putExtra(ActionReceiver.EXTRA_ID, medicineId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** Channel settings are immutable once created: use a new id to change them. */
        const val CHANNEL_ALARM = "alarm"
        const val CHANNEL_FALLBACK = "alarm_fallback"
        const val CHANNEL_SETUP = "setup"
        const val CHANNEL_HEADS_UP = "heads_up"
        const val ID_ALARM = 1
        const val ID_SETUP_SCREEN = 2
        const val ID_SETUP_EXACT = 3
        const val ID_HEADS_UP = 4

        /** The banner's medicine ids, so an update knows what is showing (even after a restart). */
        const val EXTRA_HEADS_UP_IDS = "com.rangelreale.multimed.heads_up_ids"
        private const val REQUEST_FULL_SCREEN = 1
        private const val REQUEST_TAKE = 2
        private const val REQUEST_HEADS_UP_TAKE = 3
        private const val REQUEST_HEADS_UP_HIDE = 4
        private const val REQUEST_STOP_FOR_TODAY = 5
        private const val REQUEST_SNOOZE = 100
        private const val TAG = "Notifications"
    }
}
