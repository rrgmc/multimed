package com.rangelreale.multimed.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTest {
    private val medicine = Medicine(name = "A", activeSince = 0)

    @Test
    fun globalDefaultsMatchTheSpec() {
        assertEquals(
            GlobalSettings(
                preAlertMinutes = 10,
                repeatMinutes = 5,
                keepRinging = true,
                alarmSound = null,
                vibrate = true,
                raiseVolume = true,
                earlyWindowMinutes = 120,
                groupWindowMinutes = 5,
            ),
            GlobalSettings(),
        )
    }

    @Test
    fun medicineWithoutOverridesUsesTheGlobalSettings() {
        val global = GlobalSettings(preAlertMinutes = 15, repeatMinutes = 7, keepRinging = false, alarmSound = "content://a", vibrate = false, raiseVolume = false, earlyWindowMinutes = 60)
        assertEquals(
            AlertSettings(15, 7, keepRinging = false, alarmSound = "content://a", vibrate = false, raiseVolume = false, earlyWindowMinutes = 60),
            resolveAlertSettings(global, medicine),
        )
    }

    @Test
    fun everyOverrideReplacesItsGlobalSetting() {
        val overridden = medicine.copy(
            preAlertMinutes = 0,
            keepRinging = false,
            alarmSound = "content://b",
            earlyWindowMinutes = 30,
        )
        assertEquals(
            AlertSettings(0, 5, keepRinging = false, alarmSound = "content://b", vibrate = true, raiseVolume = true, earlyWindowMinutes = 30),
            resolveAlertSettings(GlobalSettings(), overridden),
        )
    }

    @Test
    fun repeatVibrateAndVolumeBoostAlwaysComeFromTheGlobalSettings() {
        val overridden = medicine.copy(preAlertMinutes = 0, keepRinging = true, alarmSound = "content://b", earlyWindowMinutes = 30)
        for (global in listOf(
            GlobalSettings(repeatMinutes = 1, vibrate = true, raiseVolume = true),
            GlobalSettings(repeatMinutes = 60, vibrate = false, raiseVolume = false),
        )) {
            for (m in listOf(medicine, overridden)) {
                val resolved = resolveAlertSettings(global, m)
                assertEquals(global.repeatMinutes, resolved.repeatMinutes)
                assertEquals(global.vibrate, resolved.vibrate)
                assertEquals(global.raiseVolume, resolved.raiseVolume)
            }
        }
    }

    @Test
    fun soundOverrideCanChooseTheSystemDefaultOverACustomGlobalSound() {
        val global = GlobalSettings(alarmSound = "content://a")
        assertNull(resolveAlertSettings(global, medicine.copy(alarmSound = Medicine.SYSTEM_DEFAULT_SOUND)).alarmSound)
    }

    @Test
    fun alertStatesRoundTrip() {
        val states = mapOf(
            1L to MedicineAlertState(snoozedDueAt = 10, snoozedUntil = 20, lastAlertAt = 15),
            42L to MedicineAlertState(stoppedAt = 99, preAlertShownFor = 1_000_000_000_000),
        )
        assertEquals(states, AlertStateCodec.decode(AlertStateCodec.encode(states)))
    }

    @Test
    fun emptyAlertStatesAreNotStored() {
        assertEquals("", AlertStateCodec.encode(mapOf(3L to MedicineAlertState())))
        assertEquals(emptyMap<Long, MedicineAlertState>(), AlertStateCodec.decode(null))
    }

    @Test
    fun malformedAlertStateEntriesAreDropped() {
        assertEquals(
            mapOf(2L to MedicineAlertState(lastAlertAt = 5)),
            AlertStateCodec.decode("x:1:2:3:4:5;1:2;2::::5:"),
        )
    }
}
