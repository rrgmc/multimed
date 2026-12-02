package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.ScheduleRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which scheduled dose a forgotten past dose answered ([ScheduleLogic.suggestDueAt]). */
class SuggestDueTest {
    private val med = medicine(activeSince = at(3, 9, 0))

    private fun suggest(takenAt: Long, vararg events: com.rangelreale.multimed.data.DoseEvent, rule: ScheduleRule = threeTimesADay()) =
        ScheduleLogic.suggestDueAt(input(med, rule, events = events.toList()), takenAt, NY)

    @Test
    fun theLatestDueTimeBeforeTheDose() {
        assertEquals(at(3, 10, 8), suggest(at(3, 10, 9)))
        assertEquals(at(3, 10, 8), suggest(at(3, 10, 8)))
        // Late the previous evening's dose.
        assertEquals(at(3, 9, 20), suggest(at(3, 10, 2)))
    }

    @Test
    fun aMissedOrSkippedDueTimeIsSuggestedATakenOneIsNot() {
        assertEquals(at(3, 10, 8), suggest(at(3, 10, 9), missed(at(3, 10, 8))))
        assertEquals(at(3, 10, 8), suggest(at(3, 10, 9), skipped(at(3, 10, 8))))
        assertNull(suggest(at(3, 10, 9), taken(at(3, 10, 8), at(3, 10, 8))))
    }

    @Test
    fun withinTheEarlyWindowTheNextDueTime() {
        // 08:00 was taken: 12:30 is within two hours of 14:00.
        assertEquals(at(3, 10, 14), suggest(at(3, 10, 12, 30), taken(at(3, 10, 8), at(3, 10, 8))))
        assertNull(suggest(at(3, 10, 11, 30), taken(at(3, 10, 8), at(3, 10, 8))))
        val narrow = input(med, threeTimesADay(), events = listOf(taken(at(3, 10, 8), at(3, 10, 8))), alert = AlertSettings(earlyWindowMinutes = 30))
        assertNull(ScheduleLogic.suggestDueAt(narrow, at(3, 10, 12, 30), NY))
    }

    @Test
    fun nothingBeforeTheMedicineWasActive() {
        assertNull(suggest(at(3, 9, 5)))
        assertEquals(at(3, 9, 8), suggest(at(3, 9, 6, 30)))
    }

    @Test
    fun anAfterDoseMedicineAnswersThePlannedTime() {
        val rule = ScheduleRule.afterDose(1, 240)
        val first = taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 12))
        assertEquals(at(3, 10, 12), suggest(at(3, 10, 12, 30), first, rule = rule))
        // Before the planned time it is an extra dose.
        assertNull(suggest(at(3, 10, 11), first, rule = rule))
        assertNull(suggest(at(3, 10, 12, 30), first, taken(at(3, 10, 12), at(3, 10, 12, 5)), rule = rule))
    }
}
