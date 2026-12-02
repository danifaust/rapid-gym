package br.com.treino.domain.usecase

import br.com.treino.domain.model.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

enum class WorkoutField { WEIGHT, REPS, DURATION }
const val POUNDS_PER_KILOGRAM = 2.2046226218487757

fun displayWeight(kilograms: Double, unit: WeightUnit): Double = if (unit == WeightUnit.KG) kilograms else kilograms * POUNDS_PER_KILOGRAM
fun formatWorkoutNumber(value: Double?, locale: Locale = Locale.getDefault()): String = value?.let {
    // Keep editable values ungrouped and ASCII; both decimal separators remain accepted on input.
    BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        .replace('.', DecimalFormatSymbols(locale).decimalSeparator)
}.orEmpty()

/** Display exercise durations with their units, independently of the running timer's clock format. */
internal fun formatWorkoutDuration(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val hours = total / 3600
    val minutes = total / 60 % 60
    val remainder = total % 60
    return buildList {
        if (hours > 0) add("$hours h")
        if (minutes > 0) add("$minutes min")
        if (remainder > 0 || total == 0) add("$remainder s")
    }.joinToString(" ")
}

internal fun formatWorkoutDurationRange(minimum: Int, maximum: Int): String {
    val start = formatWorkoutDuration(minimum)
    return if (minimum == maximum) start else "$start – ${formatWorkoutDuration(maximum)}"
}

fun parseWorkoutEdit(field: WorkoutField, raw: String, unit: WeightUnit): SetValueEdit {
    val text = raw.trim()
    return when (field) {
        WorkoutField.WEIGHT -> {
            val value = if (text.isEmpty()) null else text.replace(',', '.').toDouble().also { require(it.isFinite() && it >= 0) }
            SetValueEdit.Weight(value?.let { if (unit == WeightUnit.KG) it else it / POUNDS_PER_KILOGRAM })
        }
        WorkoutField.REPS -> SetValueEdit.Repetitions(if (text.isEmpty()) null else text.toInt().also { require(it >= 0) })
        WorkoutField.DURATION -> SetValueEdit.Duration(if (text.isEmpty()) null else text.toInt().also { require(it >= 0) })
    }
}

fun setFieldText(set: SetLog, field: WorkoutField, unit: WeightUnit): String = when (field) {
    WorkoutField.WEIGHT -> formatWorkoutNumber(set.weightKg?.let { displayWeight(it, unit) })
    WorkoutField.REPS -> set.reps?.toString().orEmpty()
    WorkoutField.DURATION -> set.prescriptionSnapshot.durationForConfirmation(set.durationSeconds, set.durationEdited, set.status)?.toString().orEmpty()
}

/** A fixed target can be confirmed as-is until the user enters or clears a result. */
internal fun SetPrescription.durationForConfirmation(recorded: Int?, edited: Boolean, status: SetStatus): Int? =
    recorded ?: minDurationSeconds?.takeIf {
        !edited && (status == SetStatus.PENDING || status == SetStatus.ACTIVE) && it == maxDurationSeconds
    }

/** Group only read-only summaries; input fields keep an unambiguous ungrouped decimal value. */
fun formatGroupedWorkoutNumber(value: Double, locale: Locale = Locale.getDefault()): String =
    DecimalFormat("#,##0.##", DecimalFormatSymbols(locale)).apply { roundingMode = RoundingMode.HALF_UP }.format(BigDecimal.valueOf(value))

fun seriesNumber(set: SetLog, session: WorkoutSession?): Int = session?.exercises?.firstOrNull { e -> e.sets.any { it.id == set.id } }
    ?.sets?.filter { it.setType == set.setType }?.indexOfFirst { it.id == set.id }?.takeIf { it >= 0 }?.plus(1) ?: (set.orderIndex + 1)
