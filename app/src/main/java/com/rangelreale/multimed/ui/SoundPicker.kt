package com.rangelreale.multimed.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.rangelreale.multimed.R

/**
 * The system alarm-sound picker. Returns a launcher taking the current sound (a URI, or null for
 * the system default alarm sound); [onPicked] gets the chosen URI, or null when the picker's
 * "Default" entry (the system default alarm sound) was chosen. Cancelling calls nothing.
 */
@Composable
fun rememberAlarmSoundPicker(onPicked: (String?) -> Unit): (String?) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        }
        onPicked(uri?.takeUnless { it == RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }?.toString())
    }
    return { current ->
        launcher.launch(
            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(
                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    current?.toUri() ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                ),
        )
    }
}

/** The title of an alarm sound URI, or "System default alarm sound" for null (or an unknown sound). */
@Composable
fun soundTitle(uri: String?): String {
    val context = LocalContext.current
    val title = remember(uri) { uri?.let { RingtoneManager.getRingtone(context, it.toUri())?.getTitle(context) } }
    return title ?: stringResource(R.string.system_default_sound)
}
