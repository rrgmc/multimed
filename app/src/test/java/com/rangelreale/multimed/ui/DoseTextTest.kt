package com.rangelreale.multimed.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DoseTextTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources

    private fun text(value: Double, unit: DoseUnit) = DoseAmount.Quantity(value, unit).format(resources)

    @Test
    fun amountsReadInEnglish() {
        assertEquals("½ pill", text(0.5, DoseUnit.PILL))
        assertEquals("1 pill", text(1.0, DoseUnit.PILL))
        assertEquals("1½ pills", text(1.5, DoseUnit.PILL))
        assertEquals("20 drops", text(20.0, DoseUnit.DROP))
        assertEquals("2.5 ml", text(2.5, DoseUnit.ML))
        assertEquals("as needed", DoseAmount.Text("as needed").format(resources))
        assertEquals("pills", DoseUnit.PILL.label(resources, 2.0))
    }

    @Test
    @Config(qualifiers = "pt-rBR")
    fun amountsReadInPortuguese() {
        assertEquals("½ comprimido", text(0.5, DoseUnit.PILL))
        assertEquals("1½ comprimido", text(1.5, DoseUnit.PILL))
        assertEquals("2 comprimidos", text(2.0, DoseUnit.PILL))
        assertEquals("2½ gotas", text(2.5, DoseUnit.DROP))
    }
}
