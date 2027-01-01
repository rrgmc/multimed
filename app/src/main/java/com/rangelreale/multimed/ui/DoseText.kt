package com.rangelreale.multimed.ui

import android.content.res.Resources
import android.icu.text.PluralRules
import androidx.annotation.PluralsRes
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseQuantity
import com.rangelreale.multimed.data.DoseUnit
import kotlin.math.ceil

/** The amount as read: "½ pill", "1½ pills", "500 mg", or its free text. */
fun DoseAmount.format(res: Resources): String = when (this) {
    is DoseAmount.Text -> text
    is DoseAmount.Quantity ->
        res.getQuantityString(unit.plural(), pluralCount(value, res), DoseQuantity.format(value, unit.counted))
}

/** The unit alone, as it follows [quantity]: "pill", "pills", "mg". */
fun DoseUnit.label(res: Resources, quantity: Double = 1.0): String =
    res.getQuantityString(plural(), pluralCount(quantity, res), "").trim()

/**
 * The whole number whose plural form fits [value] (Android's plurals take no fractions): one for up
 * to one ("½ pill"), and for a fraction above it what the language says ("1½ pills", but
 * "1½ comprimido").
 */
private fun pluralCount(value: Double, res: Resources): Int = when {
    value <= 1 -> 1
    DoseQuantity.isWhole(value) -> value.toInt()
    PluralRules.forLocale(res.configuration.locales[0]).select(value) == PluralRules.KEYWORD_ONE -> 1
    else -> ceil(value).toInt()
}

@PluralsRes
private fun DoseUnit.plural(): Int = when (this) {
    DoseUnit.PILL -> R.plurals.dose_pills
    DoseUnit.CAPSULE -> R.plurals.dose_capsules
    DoseUnit.DROP -> R.plurals.dose_drops
    DoseUnit.PUFF -> R.plurals.dose_puffs
    DoseUnit.SACHET -> R.plurals.dose_sachets
    DoseUnit.PATCH -> R.plurals.dose_patches
    DoseUnit.ML -> R.plurals.dose_ml
    DoseUnit.MG -> R.plurals.dose_mg
    DoseUnit.MCG -> R.plurals.dose_mcg
    DoseUnit.G -> R.plurals.dose_g
    DoseUnit.IU -> R.plurals.dose_iu
}
