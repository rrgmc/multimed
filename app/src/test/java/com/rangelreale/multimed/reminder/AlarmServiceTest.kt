package com.rangelreale.multimed.reminder

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.MultimedApp
import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DoseAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The foreground service type of the ringing service, on versions before and after it exists. */
@RunWith(RobolectricTestRunner::class)
class AlarmServiceTest {
    private val app: MultimedApp = ApplicationProvider.getApplicationContext()

    private fun ringingService(): AlarmService {
        val alarm = RingingAlarm(listOf(RingingDose(1, "Medicine", DoseAmount.Text("1 pill"), 0)), AlertSettings())
        return Robolectric.buildService(AlarmService::class.java, AlarmService.ringIntent(app, alarm))
            .create().startCommand(0, 1).get()
    }

    private fun assertRingsInForeground(service: AlarmService) {
        assertEquals(Notifications.ID_ALARM, shadowOf(service).lastForegroundNotificationId)
        assertFalse(shadowOf(service).isForegroundStopped)
        assertTrue(AlarmService.isRunning)
        service.onDestroy()
    }

    @Test
    @Config(sdk = [34])
    fun `rings as a system exempted service, the type for apps with exact alarms`() {
        val service = ringingService()
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED, service.foregroundServiceType)
        assertRingsInForeground(service)
    }

    @Test
    @Config(sdk = [31])
    fun `on Android 12, which has no such type, it rings without one`() {
        val service = ringingService()
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE, service.foregroundServiceType)
        assertRingsInForeground(service)
    }

    @Test
    @Config(sdk = [34])
    fun `the manifest declares the type and holds the permissions it needs`() {
        val info = app.packageManager.getServiceInfo(ComponentName(app, AlarmService::class.java), 0)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED, info.foregroundServiceType)
        val requested = app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        assertTrue(android.Manifest.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED in requested)
        assertTrue(android.Manifest.permission.USE_EXACT_ALARM in requested)
    }
}
