package com.rangelreale.multimed.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoseAmountTest {
    private fun counted(text: String) = DoseQuantity.parse(text, counted = true, separator = '.')

    private fun measured(text: String, separator: Char = '.') = DoseQuantity.parse(text, counted = false, separator = separator)

    @Test
    fun quantitiesAreReadAsPeopleWriteThem() {
        assertEquals(2.0, counted("2")!!, 0.0)
        assertEquals(0.5, counted("1/2")!!, 0.0)
        assertEquals(0.25, counted("¼")!!, 0.0)
        assertEquals(1.5, counted("1½")!!, 0.0)
        assertEquals(1.5, counted(" 1  1/2 ")!!, 0.0)
        assertEquals(5.5, counted("11/2")!!, 0.0)
        assertEquals(2.5, counted("2.5")!!, 0.0)
        assertEquals(2.5, counted("2,5")!!, 0.0)
        assertEquals(0.5, counted(".5")!!, 0.0)
        assertEquals("while typing 1.5", 1.0, counted("1.")!!, 0.0)
        assertEquals("a third is kept exactly", 1.0 / 3, counted("0.333")!!, 0.0)
        assertEquals("a measured one as typed", 0.333, measured("0.333")!!, 0.0)
    }

    @Test
    fun whatIsNotAQuantityIsRefused() {
        listOf("", " ", ".", "0", "0/2", "1/0", "-1", "1 2", "one", "1/2/3", "2 pills", "0.00001", "99999999").forEach {
            assertNull(it, counted(it))
        }
    }

    @Test
    fun aThousandsSeparatorIsNeverReadAsADecimalOne() {
        assertNull(measured("1,000"))
        assertNull(measured("1.000", separator = ','))
        assertEquals(1.125, measured("1.125")!!, 0.0)
        assertEquals(1.125, measured("1,125", separator = ',')!!, 0.0)
        assertEquals("nothing else it could mean", 0.125, measured("0,125")!!, 0.0)
    }

    @Test
    fun fractionsShowOnlyForCountedUnits() {
        assertEquals("½", DoseQuantity.format(0.5, counted = true))
        assertEquals("1¾", DoseQuantity.format(1.75, counted = true))
        assertEquals("⅔", DoseQuantity.format(2.0 / 3, counted = true))
        assertEquals("3", DoseQuantity.format(3.0, counted = true))
        assertEquals("500", DoseQuantity.format(500.0, counted = false))
        assertEquals("2.5", DoseQuantity.format(2.5, counted = false, separator = '.'))
        assertEquals("2,5", DoseQuantity.format(2.5, counted = false, separator = ','))
        assertEquals("0.3", DoseQuantity.format(0.3, counted = true, separator = '.'))
    }

    @Test
    fun everyChoiceReadsBackAsItself() {
        listOf(
            DoseInput(DoseUnit.PILL),
            DoseInput(DoseUnit.PILL, allowFractions = true, usual = 2.5),
            DoseInput(DoseUnit.DROP, usual = 20.0),
            DoseInput(DoseUnit.MG, usual = 0.125),
            DoseInput(DoseUnit.ML, usual = 7.5),
        ).forEach { input ->
            input.choices().forEach { assertEquals(it, input.quantity(input.write(it))!!, 0.0) }
        }
    }

    @Test
    fun theChoicesFollowTheMedicine() {
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0), DoseInput(DoseUnit.PILL).choices())
        val split = DoseInput(DoseUnit.PILL, allowFractions = true)
        assertEquals(listOf("¼", "⅓", "½", "⅔", "¾", "1", "1½", "2", "3"), split.choices().map(split::write))
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0, 20.0), DoseInput(DoseUnit.DROP, usual = 20.0).choices())
        assertEquals(listOf(250.0, 500.0, 750.0, 1000.0), DoseInput(DoseUnit.MG, usual = 500.0).choices())
        assertEquals(emptyList<Double>(), DoseInput(DoseUnit.MG).choices())
        assertEquals(emptyList<Double>(), DoseInput(null).choices())
    }

    @Test
    fun aCountedUnitTakesFractionsOnlyWhenAllowed() {
        val whole = DoseInput(DoseUnit.PILL)
        assertFalse(whole.accepts("1/2"))
        assertNull(whole.read("1/2"))
        assertTrue(whole.accepts(""))
        assertEquals(DoseAmount.Quantity(0.5, DoseUnit.PILL), whole.copy(allowFractions = true).read("1/2"))
        assertEquals(DoseAmount.Quantity(2.5, DoseUnit.ML), DoseInput(DoseUnit.ML).read("2.5"))
        assertEquals(DoseAmount.Text("half a pill"), DoseInput(null).read(" half a pill "))
        assertNull(DoseInput(null).read(" "))
    }

    @Test
    fun theUsualDoseFallsBackToTheText() {
        val medicine = Medicine(name = "A", doseText = "500 mg", activeSince = 0)
        assertEquals(DoseAmount.Text("500 mg"), medicine.usualDose)
        assertEquals(DoseAmount.Text("500 mg"), medicine.copy(doseUnit = DoseUnit.PILL).usualDose)
        assertEquals(DoseAmount.Quantity(0.5, DoseUnit.PILL), medicine.copy(doseUnit = DoseUnit.PILL, doseQuantity = 0.5).usualDose)
        assertNull(medicine.copy(doseText = "").usualDose)
    }

    @Test
    fun aLoggedAmountIsCorrectedInItsOwnUnit() {
        val medicine = Medicine(name = "A", activeSince = 0, doseUnit = DoseUnit.PILL, doseQuantity = 1.0)
        val event = DoseEvent(medicineId = 1, status = DoseStatus.TAKEN)
        assertEquals(DoseInput(DoseUnit.PILL, usual = 1.0), DoseInput.of(event, medicine))
        assertNull("text stays text", DoseInput.of(event.copy(amount = "2 pills"), medicine).unit)
        assertEquals(DoseUnit.MG, DoseInput.of(event.copy(quantity = 250.0, unit = DoseUnit.MG), medicine).unit)
        // A half logged while fractions were allowed can still be saved.
        assertTrue(DoseInput.of(event.copy(quantity = 0.5, unit = DoseUnit.PILL), medicine).accepts("½"))
    }
}
