package com.rangelreale.multimed.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.reminder.Notifications

/** What the alarms are allowed to do on this device. */
data class PermissionStatus(
    val notifications: Boolean,
    val exactAlarms: Boolean,
    val fullScreen: Boolean,
    val overlay: Boolean,
    val batteryUnrestricted: Boolean,
    val bypassDnd: Boolean,
) {
    /** Missing permissions that stop reminders from ringing on time or being seen. */
    val hasCriticalIssue: Boolean get() = !notifications || !exactAlarms || (!fullScreen && !overlay)
}

fun Context.permissionStatus(): PermissionStatus {
    val container = appContainer
    return PermissionStatus(
        notifications = container.notifications.canPostNotifications(),
        exactAlarms = container.scheduler.canScheduleExact(),
        fullScreen = container.notifications.canUseFullScreenIntent(),
        overlay = container.notifications.canDrawOverlays(),
        batteryUnrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
        bypassDnd = container.notifications.canBypassDnd(),
    )
}

/** Permission status, refreshed whenever the screen resumes (the user may come back from Settings). */
@Composable
fun rememberPermissionStatus(): PermissionStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(context.permissionStatus()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // Re-applies Override Do Not Disturb to the alarm channels if access was just granted.
        context.appContainer.notifications.createChannels()
        status = context.permissionStatus()
        context.appContainer.notifications.updateSetupWarnings(status.exactAlarms)
    }
    return status
}

private fun Context.packageUri() = "package:$packageName".toUri()

fun Context.openNotificationSettings() = startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
)

fun Context.openExactAlarmSettings() = startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri()))

fun Context.openFullScreenSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri()))
    }
}

fun Context.openOverlaySettings() = startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()))

// A medication alarm must not be deferred by battery optimization; the app is sideloaded, so
// the Play policy behind this check does not apply.
@SuppressLint("BatteryLife")
fun Context.requestBatteryUnrestricted() = startActivity(
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri()),
)

/**
 * Do Not Disturb access first (with it the app sets Override Do Not Disturb on its alarm
 * channels itself); with access but still no override, the alarm channel's own settings.
 */
fun Context.fixDndOverride() {
    if (!appContainer.notifications.hasDndAccess()) {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    } else {
        startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, Notifications.CHANNEL_ALARM),
        )
    }
}
