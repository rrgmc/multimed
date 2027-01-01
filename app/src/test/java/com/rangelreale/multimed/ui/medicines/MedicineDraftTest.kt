package com.rangelreale.multimed.ui.medicines

import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.DoseUnit
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** Validation and conversion of the medicine editor's draft. */
class MedicineDraftTest {
    private val today = LocalDate.of(2026, 3, 10)
    private val valid = MedicineDraft(name = "Ibuprofen", rules = listOf(RuleDraft()))

    @Test
    fun aNamedMedicineWithOneRuleIsValid() {
        assertEquals(emptyList<DraftError>(), valid.errors(today))
    }

    @Test
    fun needsANameAndARule() {
        assertEquals(listOf(DraftError.NAME_MISSING, DraftError.NO_RULES), MedicineDraft(name = "  ").errors(today))
    }

    @Test
    fun atMostOneAfterDoseRule() {
        val draft = valid.copy(rules = listOf(RuleDraft(kind = RuleKind.AFTER_DOSE), RuleDraft(kind = RuleKind.AFTER_DOSE)))
        assertEquals(listOf(DraftError.MORE_THAN_ONE_AFTER_DOSE), draft.errors(today))
    }

    @Test
    fun courseDatesAndTotalDoses() {
        assertEquals(
            listOf(DraftError.END_BEFORE_START),
            valid.copy(startDate = today.plusDays(5), endDate = today.plusDays(1)).errors(today),
        )
        assertEquals(listOf(DraftError.END_IN_PAST), valid.copy(endDate = today.minusDays(1)).errors(today))
        // An end date already saved (a finished course) does not block other edits.
        val ended = valid.copy(original = Medicine(id = 1, name = "x", activeSince = 0, endDate = today.minusDays(1)), endDate = today.minusDays(1))
        assertEquals(emptyList<DraftError>(), ended.errors(today))
        assertEquals(listOf(DraftError.TOTAL_DOSES_INVALID), valid.copy(totalDosesText = "0").errors(today))
        assertEquals(emptyList<DraftError>(), valid.copy(totalDosesText = "20").errors(today))
    }

    @Test
    fun ruleErrors() {
        assertEquals(listOf(DraftError.NO_TIMES), RuleDraft(times = emptyList()).errors())
        assertEquals(listOf(DraftError.INTERVAL_INVALID), RuleDraft(kind = RuleKind.INTERVAL, hoursText = "0", minutesText = "").errors())
        assertEquals(listOf(DraftError.INTERVAL_INVALID), RuleDraft(kind = RuleKind.AFTER_DOSE, hoursText = "1", minutesText = "75").errors())
        assertEquals(listOf(DraftError.INTERVAL_TOO_LONG), RuleDraft(kind = RuleKind.INTERVAL, hoursText = "25").errors())
        assertEquals(listOf(DraftError.NO_WEEKDAYS), RuleDraft(dayKind = DayFilterKind.WEEKDAYS).errors())
        assertEquals(listOf(DraftError.EVERY_N_DAYS_INVALID), RuleDraft(dayKind = DayFilterKind.EVERY_N_DAYS, everyNDaysText = "0").errors())
        // AfterDose rules have no day filter.
        assertEquals(emptyList<DraftError>(), RuleDraft(kind = RuleKind.AFTER_DOSE, dayKind = DayFilterKind.WEEKDAYS).errors())
    }

    @Test
    fun ruleErrorsBlockTheMedicine() {
        assertEquals(listOf(DraftError.NO_TIMES), valid.copy(rules = listOf(RuleDraft(times = emptyList()))).errors(today))
    }

    @Test
    fun timesAreKeptSortedAndDistinct() {
        val rule = RuleDraft(times = listOf(t(8))).withTime(null, t(20)).withTime(null, t(14)).withTime(null, t(8))
        assertEquals(listOf(t(8), t(14), t(20)), rule.times)
        assertEquals(listOf(t(8), t(9), t(20)), rule.withTime(t(14), t(9)).times)
        assertEquals(listOf(t(8), t(20)), rule.withoutTime(t(14)).times)
    }

    @Test
    fun rulesConvertBothWays() {
        val rules = listOf(
            ScheduleRule.timesOfDay(3, listOf(t(8), t(20)), DayFilter.weekdays(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            ScheduleRule.interval(3, 270, t(7), t(7), t(23), DayFilter.everyNDays(3)),
            ScheduleRule.interval(3, 240, t(6)),
            ScheduleRule.afterDose(3, 210),
        )
        assertEquals(rules, rules.map { RuleDraft.from(it).toRule(3) })
    }

    @Test
    fun draftKeepsTheOriginalMedicine() {
        val original = Medicine(id = 4, name = "Old", activeSince = 99, active = false, preAlertMinutes = 0, keepRinging = false)
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
            .copy(name = " New ", doseText = "1 pill ", totalDosesText = "")
        val saved = draft.toMedicine(now = 5_000)
        assertEquals(original.copy(name = "New", doseText = "1 pill"), saved)
        assertEquals(listOf(ScheduleRule.afterDose(4, 60)), draft.toRules())

        val fresh = MedicineDraft(name = "A", totalDosesText = "10").toMedicine(now = 5_000)
        assertEquals(0L, fresh.id)
        assertEquals(10, fresh.totalDoses)
        assertNull(fresh.endDate)
        assertTrue("a new medicine shows in the widget", fresh.showInWidget)
    }

    @Test
    fun activeSwitchChangesOnlyAnExistingMedicine() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, active = false)
        val draft = MedicineDraft.from(MedicineWithRules(original, emptyList()))
        assertFalse(draft.active)
        assertFalse("unchanged", draft.activeChanged)
        assertTrue("turned on", draft.copy(active = true).activeChanged)
        assertFalse("the saved medicine keeps its state; the switch applies through setActive", draft.copy(active = true).toMedicine(now = 0).active)
        assertFalse("a new medicine is always active", MedicineDraft(active = false).activeChanged)
    }

    @Test
    fun showInWidgetRoundTripsThroughTheDraft() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, showInWidget = false)
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        assertFalse(draft.showInWidget)
        assertEquals(original, draft.toMedicine(now = 0))
        assertTrue(draft.copy(showInWidget = true).toMedicine(now = 0).showInWidget)
    }

    @Test
    fun followsDoseRoundTripsAndNeedsAFixedRule() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, followsDose = true)
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.timesOfDay(4, listOf(t(8))))))
        assertTrue(draft.followsDose)
        assertTrue(draft.canFollowDose)
        assertEquals(original, draft.toMedicine(now = 0))
        // With only an AfterDose rule there is nothing to move: the switch is hidden and off.
        val afterDoseOnly = draft.copy(rules = listOf(RuleDraft(kind = RuleKind.AFTER_DOSE)))
        assertFalse(afterDoseOnly.canFollowDose)
        assertFalse(afterDoseOnly.toMedicine(now = 0).followsDose)
    }

    @Test
    fun variableDoseRoundTripsThroughTheDraft() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, variableDose = true)
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        assertTrue(draft.variableDose)
        assertEquals(original, draft.toMedicine(now = 0))
        assertFalse(draft.copy(variableDose = false).toMedicine(now = 0).variableDose)
    }

    @Test
    fun theUsualDoseRoundTripsThroughTheDraft() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, doseText = "old", doseUnit = DoseUnit.PILL, doseQuantity = 1.5, allowFractions = true)
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        assertEquals("1½", draft.doseQuantityText)
        assertEquals(original, draft.toMedicine(now = 0))
        assertEquals(emptyList<DraftError>(), draft.errors(today))

        // Without fractions the half is refused, not rounded.
        assertEquals(listOf(DraftError.DOSE_QUANTITY_INVALID), draft.copy(allowFractions = false).errors(today))
        // Only a counted dose has the switch, and only a dose type has a quantity.
        assertFalse(draft.withDoseUnit(DoseUnit.MG).toMedicine(now = 0).allowFractions)
        val text = draft.withDoseUnit(null).toMedicine(now = 0)
        assertNull(text.doseQuantity)
        assertEquals("old", text.doseText)
    }

    @Test
    fun choosingADoseTypeStartsAtOneUnlessADoseWasWritten() {
        val empty = MedicineDraft()
        assertEquals("1", empty.withDoseUnit(DoseUnit.PILL).doseQuantityText)
        assertEquals("", empty.withDoseUnit(DoseUnit.MG).doseQuantityText)
        assertEquals("", empty.copy(doseText = "2 pills").withDoseUnit(DoseUnit.PILL).doseQuantityText)
        val two = empty.withDoseUnit(DoseUnit.PILL).copy(doseQuantityText = "2")
        assertEquals("2", two.withDoseUnit(DoseUnit.CAPSULE).doseQuantityText)
        assertEquals("one pill is not one milligram", "", two.withDoseUnit(DoseUnit.MG).doseQuantityText)
    }

    @Test
    fun memoRoundTripsThroughTheDraft() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, notes = "with food", memo = "line 1\nline 2")
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        assertEquals("line 1\nline 2", draft.memo)
        assertEquals(original, draft.toMedicine(now = 0))
        assertEquals("x", draft.copy(memo = "  x \n").toMedicine(now = 0).memo)
    }

    @Test
    fun editorStateTellsWhetherTheDraftChanged() {
        val draft = MedicineDraft.from(MedicineWithRules(Medicine(id = 4, name = "A", activeSince = 99), listOf(ScheduleRule.afterDose(4, 60))))
        val state = EditorState(draft)
        assertFalse(state.changed)
        val edited = state.copy(draft = draft.copy(memo = "m"))
        assertTrue(edited.changed)
        assertFalse(edited.copy(draft = draft).changed)
        assertFalse(EditorState(MedicineDraft()).changed)
    }

    @Test
    fun overridesRoundTripThroughTheDraft() {
        val original = Medicine(
            id = 4,
            name = "A",
            activeSince = 99,
            preAlertMinutes = 2,
            keepRinging = false,
            alarmSound = Medicine.SYSTEM_DEFAULT_SOUND,
            earlyWindowMinutes = 30,
        )
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        assertEquals(AlertOverrides(2, false, "", 30), draft.alerts)
        assertEquals(original, draft.toMedicine(now = 0))
    }

    @Test
    fun resettingAnOverrideStoresNullMeaningUseDefault() {
        val original = Medicine(id = 4, name = "A", activeSince = 99, preAlertMinutes = 2, alarmSound = "content://x")
        val draft = MedicineDraft.from(MedicineWithRules(original, listOf(ScheduleRule.afterDose(4, 60))))
        val reset = draft.copy(alerts = draft.alerts.copy(preAlertMinutes = null, alarmSound = null)).toMedicine(now = 0)
        assertNull(reset.preAlertMinutes)
        assertNull(reset.alarmSound)
        // A new medicine uses every default.
        assertEquals(AlertOverrides(), AlertOverrides.from(valid.toMedicine(now = 0)))
    }

    @Test
    fun overrideRangesAreValidated() {
        assertEquals(emptyList<DraftError>(), valid.copy(alerts = AlertOverrides(0, earlyWindowMinutes = 0)).errors(today))
        assertEquals(emptyList<DraftError>(), valid.copy(alerts = AlertOverrides(60, earlyWindowMinutes = 360)).errors(today))
        assertEquals(
            listOf(DraftError.PRE_ALERT_INVALID, DraftError.EARLY_WINDOW_INVALID),
            valid.copy(alerts = AlertOverrides(61, earlyWindowMinutes = 361)).errors(today),
        )
        assertEquals(listOf(DraftError.PRE_ALERT_INVALID), valid.copy(alerts = AlertOverrides(preAlertMinutes = -1)).errors(today))
    }

    @Test
    fun typedMinutesMustBeAWholeNumberInRange() {
        assertEquals(5, AlertOverrides.parseMinutes(" 5 ", 0..60))
        assertEquals(0, AlertOverrides.parseMinutes("0", 0..60))
        assertNull(AlertOverrides.parseMinutes("0", 1..60))
        assertNull(AlertOverrides.parseMinutes("", 0..60))
        assertNull(AlertOverrides.parseMinutes("61", 0..60))
        assertNull(AlertOverrides.parseMinutes("1.5", 0..60))
    }
}
