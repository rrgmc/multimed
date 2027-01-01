package com.rangelreale.multimed.ui.medicines

import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.DoseInput
import com.rangelreale.multimed.data.DoseUnit
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.ScheduleRule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** The colors a medicine can have; the first is [Medicine.DEFAULT_COLOR]. */
val MEDICINE_COLORS: List<Int> = listOf(
    Medicine.DEFAULT_COLOR,
    0xFFE53935.toInt(),
    0xFFFB8C00.toInt(),
    0xFFFDD835.toInt(),
    0xFF43A047.toInt(),
    0xFF00ACC1.toInt(),
    0xFF8E24AA.toInt(),
    0xFF6D4C41.toInt(),
)

/** Why a medicine or rule cannot be saved; each maps to a message in the UI. */
enum class DraftError {
    NAME_MISSING,
    DOSE_QUANTITY_INVALID,
    NO_RULES,
    MORE_THAN_ONE_AFTER_DOSE,
    END_BEFORE_START,
    END_IN_PAST,
    TOTAL_DOSES_INVALID,
    NO_TIMES,
    INTERVAL_INVALID,
    INTERVAL_TOO_LONG,
    NO_WEEKDAYS,
    EVERY_N_DAYS_INVALID,
    PRE_ALERT_INVALID,
    EARLY_WINDOW_INVALID,
}

/**
 * A medicine's alert overrides being edited: null means *Use default* (the global setting).
 * [alarmSound] is a sound URI, [Medicine.SYSTEM_DEFAULT_SOUND] for the system default alarm
 * sound, or null for the global sound. Repeat, vibrate and volume boost are global only.
 */
data class AlertOverrides(
    val preAlertMinutes: Int? = null,
    val keepRinging: Boolean? = null,
    val alarmSound: String? = null,
    val earlyWindowMinutes: Int? = null,
) {
    /** Values outside the ranges the settings allow. */
    fun errors(): List<DraftError> = buildList {
        if (preAlertMinutes != null && preAlertMinutes !in GlobalSettings.PRE_ALERT_RANGE) add(DraftError.PRE_ALERT_INVALID)
        if (earlyWindowMinutes != null && earlyWindowMinutes !in GlobalSettings.EARLY_WINDOW_RANGE) {
            add(DraftError.EARLY_WINDOW_INVALID)
        }
    }

    /** [medicine] with these overrides. */
    fun applyTo(medicine: Medicine): Medicine = medicine.copy(
        preAlertMinutes = preAlertMinutes,
        keepRinging = keepRinging,
        alarmSound = alarmSound,
        earlyWindowMinutes = earlyWindowMinutes,
    )

    companion object {
        fun from(medicine: Medicine) = AlertOverrides(
            preAlertMinutes = medicine.preAlertMinutes,
            keepRinging = medicine.keepRinging,
            alarmSound = medicine.alarmSound,
            earlyWindowMinutes = medicine.earlyWindowMinutes,
        )

        /** Typed minutes as a value in [range], or null if they are not a whole number in it. */
        fun parseMinutes(text: String, range: IntRange): Int? = text.trim().toIntOrNull()?.takeIf { it in range }
    }
}

/**
 * A schedule rule being edited. Number fields keep the text typed so the user can clear them
 * while typing; only the fields of [kind] are used.
 */
data class RuleDraft(
    val kind: RuleKind = RuleKind.TIMES_OF_DAY,
    val times: List<LocalTime> = listOf(LocalTime.of(8, 0)),
    val hoursText: String = "8",
    val minutesText: String = "0",
    val anchor: LocalTime = LocalTime.of(8, 0),
    val windowEnabled: Boolean = false,
    val windowStart: LocalTime = LocalTime.of(7, 0),
    val windowEnd: LocalTime = LocalTime.of(23, 0),
    val dayKind: DayFilterKind = DayFilterKind.EVERY_DAY,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val everyNDaysText: String = "2",
) {
    /** The interval in minutes, or null when the fields are not a positive duration. */
    val intervalMinutes: Int?
        get() {
            val h = hoursText.trim().ifEmpty { "0" }.toIntOrNull() ?: return null
            val m = minutesText.trim().ifEmpty { "0" }.toIntOrNull() ?: return null
            if (h < 0 || m !in 0..59) return null
            return (h * 60 + m).takeIf { it > 0 }
        }

    private val everyNDays: Int? get() = everyNDaysText.trim().toIntOrNull()?.takeIf { it in 1..MAX_EVERY_N_DAYS }

    fun withTime(old: LocalTime?, new: LocalTime): RuleDraft =
        copy(times = (times.filter { it != old } + new).distinct().sorted())

    fun withoutTime(time: LocalTime): RuleDraft = copy(times = times - time)

    fun errors(): List<DraftError> = buildList {
        when (kind) {
            RuleKind.TIMES_OF_DAY -> if (times.isEmpty()) add(DraftError.NO_TIMES)
            RuleKind.INTERVAL, RuleKind.AFTER_DOSE -> {
                val minutes = intervalMinutes
                when {
                    minutes == null -> add(DraftError.INTERVAL_INVALID)
                    minutes > MAX_INTERVAL_MINUTES -> add(DraftError.INTERVAL_TOO_LONG)
                }
            }
        }
        if (kind != RuleKind.AFTER_DOSE) {
            when (dayKind) {
                DayFilterKind.EVERY_DAY -> Unit
                DayFilterKind.WEEKDAYS -> if (weekdays.isEmpty()) add(DraftError.NO_WEEKDAYS)
                DayFilterKind.EVERY_N_DAYS -> if (everyNDays == null) add(DraftError.EVERY_N_DAYS_INVALID)
            }
        }
    }

    /** The rule to store; call only when [errors] is empty. */
    fun toRule(medicineId: Long): ScheduleRule {
        val days = when (dayKind) {
            DayFilterKind.EVERY_DAY -> DayFilter.EVERY_DAY
            DayFilterKind.WEEKDAYS -> DayFilter(DayFilterKind.WEEKDAYS, weekdays = weekdays)
            DayFilterKind.EVERY_N_DAYS -> DayFilter.everyNDays(everyNDays ?: 1)
        }
        val minutes = intervalMinutes ?: 0
        return when (kind) {
            RuleKind.TIMES_OF_DAY -> ScheduleRule.timesOfDay(medicineId, times.distinct().sorted(), days)
            RuleKind.INTERVAL -> ScheduleRule.interval(
                medicineId,
                minutes,
                anchor,
                windowStart.takeIf { windowEnabled },
                windowEnd.takeIf { windowEnabled },
                days,
            )
            RuleKind.AFTER_DOSE -> ScheduleRule.afterDose(medicineId, minutes)
        }
    }

    companion object {
        /** Longer gaps between fixed doses are "every N days" rules. */
        const val MAX_INTERVAL_MINUTES = 24 * 60
        const val MAX_EVERY_N_DAYS = 365

        fun from(rule: ScheduleRule): RuleDraft {
            val minutes = rule.intervalMinutes ?: (8 * 60)
            val window = rule.windowStart != null && rule.windowEnd != null
            return RuleDraft(
                kind = rule.kind,
                times = rule.times.ifEmpty { listOf(LocalTime.of(8, 0)) },
                hoursText = (minutes / 60).toString(),
                minutesText = (minutes % 60).toString(),
                anchor = rule.anchor ?: LocalTime.of(8, 0),
                windowEnabled = window,
                windowStart = rule.windowStart ?: LocalTime.of(7, 0),
                windowEnd = rule.windowEnd ?: LocalTime.of(23, 0),
                dayKind = rule.days.kind,
                weekdays = rule.days.weekdays,
                everyNDaysText = rule.days.everyNDays.coerceAtLeast(2).toString(),
            )
        }
    }
}

/**
 * A medicine being added or edited; [original] is null for a new one. [showInWidget] false leaves
 * its doses out of the home-screen widget. [notes] show on the alarm screen; [memo] is longer
 * text kept for the record. [followsDose] (*Follow the time I take it*) applies only while it has
 * a fixed rule ([canFollowDose]). [variableDose] asks for the amount when a dose is logged. The usual dose is
 * [doseQuantityText] in [doseUnit]s, a counted one in whole numbers unless [allowFractions], or (null
 * [doseUnit]) the free [doseText]. [active] off deactivates an existing medicine on save (no
 * reminders, left out of Home and the widget); on again reactivates it from then.
 */
data class MedicineDraft(
    val original: Medicine? = null,
    val name: String = "",
    val doseText: String = "",
    val notes: String = "",
    val memo: String = "",
    val color: Int = MEDICINE_COLORS.first(),
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val totalDosesText: String = "",
    val rules: List<RuleDraft> = emptyList(),
    val alerts: AlertOverrides = AlertOverrides(),
    val showInWidget: Boolean = true,
    val followsDose: Boolean = false,
    val variableDose: Boolean = false,
    val doseUnit: DoseUnit? = null,
    val doseQuantityText: String = "",
    val allowFractions: Boolean = false,
    val active: Boolean = true,
) {
    val isNew: Boolean get() = original == null

    /** True when saving should turn an existing medicine on or off. */
    val activeChanged: Boolean get() = original != null && active != original.active

    /** Following the time taken moves TimesOfDay and Interval rules; AfterDose ones never move. */
    val canFollowDose: Boolean get() = rules.any { it.kind != RuleKind.AFTER_DOSE }

    /** How the usual dose is entered. */
    val doseInput: DoseInput get() = DoseInput(doseUnit, allowFractions)

    /**
     * Chooses the dose type. The quantity is kept between two counted or two measured types. Else a
     * counted one starts at one, except when a dose was written as text before: that one may say
     * another quantity, so it is left to be entered.
     */
    fun withDoseUnit(unit: DoseUnit?): MedicineDraft = copy(
        doseUnit = unit,
        doseQuantityText = when {
            unit == null || unit.counted == doseUnit?.counted -> doseQuantityText
            unit.counted && doseText.isBlank() -> "1"
            else -> ""
        },
    )

    private val totalDoses: Int? get() = totalDosesText.trim().toIntOrNull()

    /** Everything that blocks saving, given the local date [today]. */
    fun errors(today: LocalDate): List<DraftError> = buildList {
        if (name.isBlank()) add(DraftError.NAME_MISSING)
        if (!doseInput.accepts(doseQuantityText)) add(DraftError.DOSE_QUANTITY_INVALID)
        if (rules.isEmpty()) add(DraftError.NO_RULES)
        if (rules.count { it.kind == RuleKind.AFTER_DOSE } > 1) add(DraftError.MORE_THAN_ONE_AFTER_DOSE)
        val start = startDate
        val end = endDate
        if (start != null && end != null && end.isBefore(start)) add(DraftError.END_BEFORE_START)
        // An end date already past would end the course at once; an unchanged one is kept.
        if (end != null && end.isBefore(today) && end != original?.endDate) add(DraftError.END_IN_PAST)
        if (totalDosesText.isNotBlank() && (totalDoses ?: 0) <= 0) add(DraftError.TOTAL_DOSES_INVALID)
        rules.flatMap { it.errors() }.distinct().forEach(::add)
        addAll(alerts.errors())
    }

    /** The medicine to save, keeping [original]'s id and state, with the edited overrides. */
    fun toMedicine(now: Long): Medicine = alerts.applyTo(
        (original ?: Medicine(name = "", activeSince = now)).copy(
            name = name.trim(),
            doseText = doseText.trim(),
            notes = notes.trim(),
            memo = memo.trim(),
            color = color,
            startDate = startDate,
            endDate = endDate,
            totalDoses = totalDoses?.takeIf { it > 0 },
            showInWidget = showInWidget,
            followsDose = followsDose && canFollowDose,
            variableDose = variableDose,
            doseUnit = doseUnit,
            doseQuantity = if (doseUnit != null) doseInput.quantity(doseQuantityText) else null,
            allowFractions = allowFractions && doseUnit?.counted == true,
        ),
    )

    fun toRules(): List<ScheduleRule> = rules.map { it.toRule(original?.id ?: 0) }

    companion object {
        fun from(item: MedicineWithRules): MedicineDraft {
            val m = item.medicine
            return MedicineDraft(
                original = m,
                name = m.name,
                doseText = m.doseText,
                notes = m.notes,
                memo = m.memo,
                color = m.color,
                startDate = m.startDate,
                endDate = m.endDate,
                totalDosesText = m.totalDoses?.toString().orEmpty(),
                rules = item.rules.map(RuleDraft::from),
                alerts = AlertOverrides.from(m),
                showInWidget = m.showInWidget,
                followsDose = m.followsDose,
                variableDose = m.variableDose,
                doseUnit = m.doseUnit,
                doseQuantityText = DoseInput.of(m).initial(),
                allowFractions = m.allowFractions,
                active = m.active,
            )
        }
    }
}
