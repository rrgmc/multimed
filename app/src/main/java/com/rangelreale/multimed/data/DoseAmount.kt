package com.rangelreale.multimed.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import kotlin.math.abs
import kotlin.math.floor

/**
 * What a dose is counted or measured in. A [counted] one (pills, drops) comes in whole numbers
 * unless the medicine allows fractions ([Medicine.allowFractions]); a measured one (mg, ml) takes
 * any amount. Stored and exported by name: never rename one.
 */
enum class DoseUnit(val counted: Boolean) {
    PILL(true),
    CAPSULE(true),
    DROP(true),
    PUFF(true),
    SACHET(true),
    PATCH(true),
    ML(false),
    MG(false),
    MCG(false),
    G(false),
    IU(false),
}

/** An amount of medicine: a [Quantity] of a unit, or free [Text] for a medicine without one. */
sealed interface DoseAmount {
    data class Text(val text: String) : DoseAmount

    data class Quantity(val value: Double, val unit: DoseUnit) : DoseAmount

    companion object {
        /** [text] trimmed, or null when blank. */
        fun text(text: String?): DoseAmount? = text?.trim()?.takeIf { it.isNotEmpty() }?.let(::Text)
    }
}

/** The medicine's usual dose: its quantity, else its dose text, else null. */
val Medicine.usualDose: DoseAmount?
    get() {
        val unit = doseUnit
        val quantity = doseQuantity
        return if (unit != null && quantity != null) DoseAmount.Quantity(quantity, unit) else DoseAmount.text(doseText)
    }

/** The amount given when the dose was logged, or null when none was. */
val DoseEvent.taken: DoseAmount?
    get() {
        val unit = unit
        val quantity = quantity
        return if (unit != null && quantity != null) DoseAmount.Quantity(quantity, unit) else DoseAmount.text(amount)
    }

/** This event with [amount] as the amount taken (null clears it). */
fun DoseEvent.withTaken(amount: DoseAmount?): DoseEvent {
    val quantity = amount as? DoseAmount.Quantity
    return copy(
        amount = (amount as? DoseAmount.Text)?.text?.trim()?.takeIf { it.isNotEmpty() },
        quantity = quantity?.value,
        unit = quantity?.unit,
    )
}

/** Reading and writing quantities as people do: "1/2", "1 1/2", "1½", "2.5" (or "2,5"). */
object DoseQuantity {
    /** The fractions written as one character. */
    private val GLYPHS = listOf(
        Glyph('¼', 1, 4),
        Glyph('⅓', 1, 3),
        Glyph('½', 1, 2),
        Glyph('⅔', 2, 3),
        Glyph('¾', 3, 4),
        Glyph('⅛', 1, 8),
        Glyph('⅜', 3, 8),
        Glyph('⅝', 5, 8),
        Glyph('⅞', 7, 8),
    )
    private const val DECIMALS = 4
    private const val MAX = 1_000_000.0
    private const val TOLERANCE = 0.0005

    private val FRACTION = Regex("(?:([0-9]{1,6}) )?([0-9]{1,4})/([0-9]{1,4})")
    private val DECIMAL = Regex("([0-9]{0,7})(?:([.,])([0-9]{0,$DECIMALS}))?")

    private data class Glyph(val char: Char, val numerator: Int, val denominator: Int) {
        val value: Double get() = numerator.toDouble() / denominator
    }

    /** The decimal separator of the phone's language. */
    fun localSeparator(): Char = DecimalFormatSymbols.getInstance().decimalSeparator

    /**
     * The quantity [text] says, or null when it is not one above zero. Both "." and "," separate
     * decimals, but the one that is not the language's own [separator] is refused where it reads
     * as a thousands separator ("1,000"): taking it for 1 would be a dose a thousand times off.
     */
    fun parse(text: String, counted: Boolean, separator: Char = localSeparator()): Double? {
        val plain = GLYPHS
            .fold(text) { t, glyph -> t.replace(glyph.char.toString(), " ${glyph.numerator}/${glyph.denominator}") }
            .replace('⁄', '/')
            .trim()
            .replace(Regex("\\s+"), " ")
            .replace(Regex(" ?/ ?"), "/")
        val value = FRACTION.matchEntire(plain)?.destructured?.let { (whole, numerator, denominator) ->
            val divisor = denominator.toInt()
            if (divisor == 0) null else (whole.toIntOrNull() ?: 0) + numerator.toDouble() / divisor
        } ?: DECIMAL.matchEntire(plain)?.destructured?.let { (whole, mark, decimals) ->
            val thousands = mark.isNotEmpty() && mark[0] != separator && decimals.length == 3 && (whole.toIntOrNull() ?: 0) != 0
            if (thousands || (whole.isEmpty() && decimals.isEmpty())) null else "${whole.ifEmpty { "0" }}.${decimals.ifEmpty { "0" }}".toDouble()
        }
        return value?.let { round(it, counted) }?.takeIf { it > 0 && it <= MAX }
    }

    /** [value] as text: "½" and "1½" for a [counted] unit, else decimals with [separator]. */
    fun format(value: Double, counted: Boolean, separator: Char = localSeparator()): String {
        val whole = floor(value)
        val glyph = if (counted) glyphOf(value - whole) else null
        if (glyph != null) return (if (whole > 0) whole.toLong().toString() else "") + glyph.char
        return BigDecimal(value).setScale(DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', separator)
    }

    fun isWhole(value: Double): Boolean = value == floor(value)

    /**
     * [value] as it is stored: no more decimals than are shown, except that a common fraction of a
     * [counted] unit is kept exactly.
     */
    fun round(value: Double, counted: Boolean): Double {
        val whole = floor(value)
        if (counted) glyphOf(value - whole)?.let { return whole + it.value }
        return BigDecimal(value).setScale(DECIMALS, RoundingMode.HALF_UP).toDouble()
    }

    private fun glyphOf(fraction: Double): Glyph? = GLYPHS.firstOrNull { abs(it.value - fraction) < TOLERANCE }
}

/**
 * How an amount of a medicine is entered: a quantity of [unit], picked from [choices] or typed, or
 * (null [unit]) free text. [usual] is the medicine's usual quantity.
 */
data class DoseInput(val unit: DoseUnit?, val allowFractions: Boolean = false, val usual: Double? = null) {
    /** Blank (no amount), or an amount that can be stored. */
    fun accepts(text: String): Boolean = unit == null || text.isBlank() || quantity(text) != null

    /** The amount [text] says, or null when it is blank or not accepted. */
    fun read(text: String): DoseAmount? =
        if (unit == null) DoseAmount.text(text) else quantity(text)?.let { DoseAmount.Quantity(it, unit) }

    /** The quantity [text] says: a whole one for a counted unit, unless fractions are allowed. */
    fun quantity(text: String): Double? = DoseQuantity.parse(text, unit?.counted == true)
        ?.takeIf { unit?.counted != true || allowFractions || DoseQuantity.isWhole(it) }

    fun write(value: Double): String = DoseQuantity.format(value, unit?.counted == true)

    /** The text to start with: the usual quantity, which is taken most often. */
    fun initial(): String = if (unit != null && usual != null) write(usual) else ""

    /**
     * The quantities offered as one tap, smallest first: the common ones of a counted unit plus
     * the usual one, or for a measured unit the usual one with its half, one and a half and double.
     */
    fun choices(): List<Double> = when {
        unit == null -> emptyList()
        unit.counted -> (if (allowFractions) FRACTIONS else WHOLE) + listOfNotNull(usual)
        else -> usual?.let { listOf(it / 2, it, it * 1.5, it * 2) }.orEmpty().map { DoseQuantity.round(it, counted = false) }.filter { it > 0 }
    }.distinct().sorted()

    companion object {
        private val WHOLE = listOf(1.0, 2.0, 3.0, 4.0, 5.0)
        private val FRACTIONS = listOf(1.0 / 4, 1.0 / 3, 1.0 / 2, 2.0 / 3, 3.0 / 4, 1.0, 1.5, 2.0, 3.0)

        /** The amount taken of a dose of [medicine]. */
        fun of(medicine: Medicine) = DoseInput(medicine.doseUnit, medicine.allowFractions, medicine.doseQuantity)

        /**
         * Correcting the amount of [event]: in the unit it was logged in, which the medicine may
         * have changed since, or as text when it was logged as text.
         */
        fun of(event: DoseEvent, medicine: Medicine): DoseInput = when {
            event.amount != null -> DoseInput(null)
            event.unit == null || event.unit == medicine.doseUnit -> {
                val fraction = event.quantity?.let { !DoseQuantity.isWhole(it) } == true
                of(medicine).let { it.copy(allowFractions = it.allowFractions || fraction) }
            }
            else -> DoseInput(event.unit, allowFractions = true)
        }
    }
}
