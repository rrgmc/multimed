package com.rangelreale.multimed.data

import androidx.room.TypeConverter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Room converters: dates and times as ISO text, lists and sets as comma-separated text. */
class Converters {
    @TypeConverter
    fun localDateToText(value: LocalDate?): String? = value?.toString()

    @TypeConverter
    fun textToLocalDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @TypeConverter
    fun localTimeToText(value: LocalTime?): String? = value?.toString()

    @TypeConverter
    fun textToLocalTime(value: String?): LocalTime? = value?.let(LocalTime::parse)

    @TypeConverter
    fun timesToText(value: List<LocalTime>): String = value.joinToString(",")

    @TypeConverter
    fun textToTimes(value: String): List<LocalTime> =
        value.split(',').filter { it.isNotBlank() }.map(LocalTime::parse)

    @TypeConverter
    fun weekdaysToText(value: Set<DayOfWeek>): String = value.sorted().joinToString(",") { it.name }

    @TypeConverter
    fun textToWeekdays(value: String): Set<DayOfWeek> =
        value.split(',').filter { it.isNotBlank() }.map(DayOfWeek::valueOf).toSet()

    @TypeConverter
    fun ruleKindToText(value: RuleKind): String = value.name

    @TypeConverter
    fun textToRuleKind(value: String): RuleKind = RuleKind.valueOf(value)

    @TypeConverter
    fun dayFilterKindToText(value: DayFilterKind): String = value.name

    @TypeConverter
    fun textToDayFilterKind(value: String): DayFilterKind = DayFilterKind.valueOf(value)

    @TypeConverter
    fun doseUnitToText(value: DoseUnit?): String? = value?.name

    @TypeConverter
    fun textToDoseUnit(value: String?): DoseUnit? = value?.let(DoseUnit::valueOf)

    @TypeConverter
    fun doseStatusToText(value: DoseStatus): String = value.name

    @TypeConverter
    fun textToDoseStatus(value: String): DoseStatus = DoseStatus.valueOf(value)
}
