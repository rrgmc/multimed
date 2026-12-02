package com.rangelreale.multimed.data

/**
 * Global alert settings. [preAlertMinutes], [keepRinging], [alarmSound] and [earlyWindowMinutes]
 * are defaults a medicine can override; [repeatMinutes], [vibrate], [raiseVolume] and
 * [groupWindowMinutes] apply to every medicine.
 */
data class GlobalSettings(
    /** Minutes before a dose to show the heads-up banner; 0 = off. */
    val preAlertMinutes: Int = DEFAULT_PRE_ALERT_MINUTES,
    /** How often an ignored reminder rings again, in minutes. */
    val repeatMinutes: Int = DEFAULT_REPEAT_MINUTES,
    /** Keep the alarm sound looping until the reminder is answered. */
    val keepRinging: Boolean = true,
    /** Alarm sound URI, or null for the system default alarm sound. */
    val alarmSound: String? = null,
    val vibrate: Boolean = true,
    /** Temporarily raise the alarm volume while ringing if it is set too low. */
    val raiseVolume: Boolean = true,
    /** A dose taken at most this long before a fixed occurrence satisfies it. */
    val earlyWindowMinutes: Int = DEFAULT_EARLY_WINDOW_MINUTES,
    /** Doses due within this many minutes of the earliest ring together. */
    val groupWindowMinutes: Int = DEFAULT_GROUP_WINDOW_MINUTES,
) {
    companion object {
        const val DEFAULT_PRE_ALERT_MINUTES = 10
        const val DEFAULT_REPEAT_MINUTES = 5
        const val DEFAULT_EARLY_WINDOW_MINUTES = 120
        const val DEFAULT_GROUP_WINDOW_MINUTES = 5

        /** Allowed values, for the global setting and for a medicine's override alike (where it has one). */
        val PRE_ALERT_RANGE = 0..60
        val REPEAT_RANGE = 1..60
        val EARLY_WINDOW_RANGE = 0..360
        val GROUP_WINDOW_RANGE = 0..30
    }
}

/**
 * The alert settings that apply to one medicine: its overrides over the global defaults, and the
 * global-only [repeatMinutes], [vibrate] and [raiseVolume].
 */
data class AlertSettings(
    val preAlertMinutes: Int = GlobalSettings.DEFAULT_PRE_ALERT_MINUTES,
    val repeatMinutes: Int = GlobalSettings.DEFAULT_REPEAT_MINUTES,
    val keepRinging: Boolean = true,
    /** Sound URI, or null for the system default alarm sound. */
    val alarmSound: String? = null,
    val vibrate: Boolean = true,
    val raiseVolume: Boolean = true,
    val earlyWindowMinutes: Int = GlobalSettings.DEFAULT_EARLY_WINDOW_MINUTES,
)

/** Applies [medicine]'s overrides (non-null columns) over [global]; repeat, vibrate and volume boost are always global. */
fun resolveAlertSettings(global: GlobalSettings, medicine: Medicine): AlertSettings = AlertSettings(
    preAlertMinutes = medicine.preAlertMinutes ?: global.preAlertMinutes,
    repeatMinutes = global.repeatMinutes,
    keepRinging = medicine.keepRinging ?: global.keepRinging,
    alarmSound = when (val sound = medicine.alarmSound) {
        null -> global.alarmSound
        Medicine.SYSTEM_DEFAULT_SOUND -> null
        else -> sound
    },
    vibrate = global.vibrate,
    raiseVolume = global.raiseVolume,
    earlyWindowMinutes = medicine.earlyWindowMinutes ?: global.earlyWindowMinutes,
)

/**
 * Transient alert state of one medicine (all epoch millis).
 *
 * @param snoozedDueAt the due time that was snoozed; the snooze only applies while that
 * occurrence is still the pending one.
 * @param snoozedUntil when the snoozed dose rings again.
 * @param stoppedAt when "Stop for today" was chosen, or null when not stopped.
 * @param lastAlertAt when this medicine's alarm last rang, to space out repeats.
 * @param preAlertShownFor the due time the heads-up banner was already shown for.
 */
data class MedicineAlertState(
    val snoozedDueAt: Long? = null,
    val snoozedUntil: Long? = null,
    val stoppedAt: Long? = null,
    val lastAlertAt: Long? = null,
    val preAlertShownFor: Long? = null,
) {
    val isEmpty: Boolean get() = this == MedicineAlertState()
}

/**
 * Text encoding of every medicine's [MedicineAlertState] in one DataStore value: one
 * `id:snoozedDueAt:snoozedUntil:stoppedAt:lastAlertAt:preAlertShownFor` entry per medicine,
 * separated by `;`, empty fields for null. Malformed entries are dropped.
 */
object AlertStateCodec {
    private const val FIELDS = 6

    fun encode(states: Map<Long, MedicineAlertState>): String = states
        .filterValues { !it.isEmpty }
        .toSortedMap()
        .entries
        .joinToString(";") { (id, s) ->
            listOf(id, s.snoozedDueAt, s.snoozedUntil, s.stoppedAt, s.lastAlertAt, s.preAlertShownFor)
                .joinToString(":") { it?.toString().orEmpty() }
        }

    fun decode(text: String?): Map<Long, MedicineAlertState> {
        if (text.isNullOrBlank()) return emptyMap()
        return text.split(';').mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != FIELDS) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            fun field(i: Int) = parts[i].toLongOrNull()
            id to MedicineAlertState(
                snoozedDueAt = field(1),
                snoozedUntil = field(2),
                stoppedAt = field(3),
                lastAlertAt = field(4),
                preAlertShownFor = field(5),
            )
        }.toMap()
    }
}

/**
 * Per-medicine recently chosen AfterDose durations (the picker's quick choices), most recent first,
 * kept in one DataStore value: one `id:m1,m2,...` entry per medicine, separated by `;`.
 * Malformed entries and values are dropped.
 */
object RecentIntervals {
    /** At most this many durations are kept, and offered as quick choices. */
    const val MAX = 4

    /** [minutes] becomes the most recent duration of [recent]. */
    fun remember(recent: List<Int>, minutes: Int): List<Int> = (listOf(minutes) + recent).distinct().take(MAX)

    /** The quick duration choices: the rule's [defaultMinutes] first, then the recent ones. */
    fun quickChoices(defaultMinutes: Int?, recent: List<Int>): List<Int> =
        (listOfNotNull(defaultMinutes) + recent).filter { it > 0 }.distinct().take(MAX)

    fun encode(all: Map<Long, List<Int>>): String = all
        .filterValues { it.isNotEmpty() }
        .toSortedMap()
        .entries
        .joinToString(";") { (id, minutes) -> "$id:${minutes.joinToString(",")}" }

    fun decode(text: String?): Map<Long, List<Int>> {
        if (text.isNullOrBlank()) return emptyMap()
        return text.split(';').mapNotNull { entry ->
            val id = entry.substringBefore(':', "").toLongOrNull() ?: return@mapNotNull null
            val minutes = entry.substringAfter(':').split(',').mapNotNull { it.toIntOrNull()?.takeIf { m -> m > 0 } }
            if (minutes.isEmpty()) null else id to minutes.take(MAX)
        }.toMap()
    }
}
