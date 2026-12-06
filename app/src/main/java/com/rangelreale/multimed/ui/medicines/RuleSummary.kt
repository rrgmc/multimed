package com.rangelreale.multimed.ui.medicines

import android.content.res.Resources
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.ui.Countdown
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle

/** One-line descriptions of schedule rules for the Medicines list and the editor. */
object RuleSummary {
    /**
     * Every rule of a medicine, separated by "; ", then *follows the time taken* when
     * [followsDose] and it has a fixed rule.
     */
    fun describeAll(rules: List<ScheduleRule>, res: Resources, time: (LocalTime) -> String, followsDose: Boolean = false): String =
        if (rules.isEmpty()) {
            res.getString(R.string.summary_no_rules)
        } else {
            val parts = rules.map { describe(it, res, time) }
            val follows = followsDose && rules.any { it.kind != RuleKind.AFTER_DOSE }
            (if (follows) parts + res.getString(R.string.summary_follows_dose) else parts).joinToString("; ")
        }

    fun describe(rule: ScheduleRule, res: Resources, time: (LocalTime) -> String): String {
        val duration = Countdown.formatMinutes(rule.intervalMinutes ?: 0)
        val what = when (rule.kind) {
            RuleKind.TIMES_OF_DAY -> rule.times.sorted().joinToString(", ") { time(it) }
            RuleKind.INTERVAL -> {
                val anchor = time(rule.anchor ?: LocalTime.MIDNIGHT)
                val start = rule.windowStart
                val end = rule.windowEnd
                if (start != null && end != null && start != end) {
                    res.getString(R.string.summary_interval_window, duration, anchor, time(start), time(end))
                } else {
                    res.getString(R.string.summary_interval, duration, anchor)
                }
            }
            RuleKind.AFTER_DOSE -> return res.getString(R.string.summary_after_dose, duration)
        }
        return res.getString(R.string.summary_with_days, what, describeDays(rule.days, res))
    }

    fun describeDays(days: DayFilter, res: Resources): String = when (days.kind) {
        DayFilterKind.EVERY_DAY -> res.getString(R.string.summary_every_day)
        DayFilterKind.WEEKDAYS -> {
            val locale = res.configuration.locales[0]
            days.weekdays.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
        }
        DayFilterKind.EVERY_N_DAYS -> res.getQuantityString(R.plurals.summary_every_n_days, days.everyNDays, days.everyNDays)
    }

    /** Short weekday name in the resources' locale, for the day filter chips. */
    fun weekdayName(day: DayOfWeek, res: Resources): String =
        day.getDisplayName(TextStyle.SHORT, res.configuration.locales[0])
}
