package br.com.treino.domain

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class WorkoutNumbersTest {
    @Test fun exerciseDurationsUseExplicitUnitsForExactValuesAndRanges() {
        assertEquals("0 s", formatWorkoutDuration(0))
        assertEquals("30 s", formatWorkoutDuration(30))
        assertEquals("10 min", formatWorkoutDuration(600))
        assertEquals("10 min 30 s", formatWorkoutDuration(630))
        assertEquals("1 h 15 min", formatWorkoutDuration(4500))
        assertEquals("10 min", formatWorkoutDurationRange(600, 600))
        assertEquals("8 min – 12 min", formatWorkoutDurationRange(480, 720))
    }

    @Test fun editableAndSummaryNumbersFollowEachSupportedLocaleWithoutGroupingInputs() {
        for ((tag, decimal, grouped) in listOf(
            Triple("pt-BR", "1234,5", "1.234,5"),
            Triple("en", "1234.5", "1,234.5"),
            Triple("es", "1234,5", "1.234,5"),
        )) {
            val locale=Locale.forLanguageTag(tag)
            assertEquals(tag,decimal,formatWorkoutNumber(1234.5,locale))
            assertEquals(tag,grouped,formatGroupedWorkoutNumber(1234.5,locale))
            assertEquals(SetValueEdit.Weight(1234.5),parseWorkoutEdit(WorkoutField.WEIGHT,decimal,WeightUnit.KG))
            assertEquals("10",formatWorkoutNumber(10.0,locale))
            assertEquals("",formatWorkoutNumber(null,locale))
            assertEquals("0",formatWorkoutNumber(0.0,locale))
        }
        assertEquals("10.01",formatWorkoutNumber(10.005,Locale.ENGLISH))
        assertEquals("10.01",formatGroupedWorkoutNumber(10.005,Locale.ENGLISH))
        assertEquals("0.05",formatWorkoutNumber(0.045,Locale.ENGLISH))
        assertEquals("0.05",formatGroupedWorkoutNumber(0.045,Locale.ENGLISH))
    }

    @Test fun changingAppLocaleKeepsOldDraftsReadableAndUnitConversionUnchanged() {
        val previous=Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            assertEquals("22.5",formatWorkoutNumber(22.5))
            assertEquals(SetValueEdit.Weight(22.5),parseWorkoutEdit(WorkoutField.WEIGHT,"22,5",WeightUnit.KG))
            Locale.setDefault(Locale.forLanguageTag("es"))
            assertEquals("22,5",formatWorkoutNumber(22.5))
            assertEquals(SetValueEdit.Weight(22.5),parseWorkoutEdit(WorkoutField.WEIGHT,"22.5",WeightUnit.KG))
            val pounds=parseWorkoutEdit(WorkoutField.WEIGHT,"100.5",WeightUnit.LB) as SetValueEdit.Weight
            assertEquals(100.5,displayWeight(pounds.kilograms!!,WeightUnit.LB),0.000001)
        } finally {Locale.setDefault(previous)}
    }
    @Test fun decimalCommaAndPoundsConvertToCanonicalKilograms() {
        assertEquals(SetValueEdit.Weight(22.5), parseWorkoutEdit(WorkoutField.WEIGHT, "22,5", WeightUnit.KG))
        val edit = parseWorkoutEdit(WorkoutField.WEIGHT, "100", WeightUnit.LB) as SetValueEdit.Weight
        assertEquals(45.359237, edit.kilograms!!, .000001)
        assertEquals(100.0, displayWeight(edit.kilograms, WeightUnit.LB), .000001)
        assertEquals("22,5", formatWorkoutNumber(22.5))
    }
    @Test fun clearingAndZeroRemainUserChoices() {
        assertEquals(SetValueEdit.Weight(null), parseWorkoutEdit(WorkoutField.WEIGHT, "", WeightUnit.KG))
        assertEquals(SetValueEdit.Weight(0.0), parseWorkoutEdit(WorkoutField.WEIGHT, "0", WeightUnit.KG))
        assertEquals(SetValueEdit.Repetitions(9), parseWorkoutEdit(WorkoutField.REPS, "9", WeightUnit.KG))
        assertEquals(SetValueEdit.Duration(600), parseWorkoutEdit(WorkoutField.DURATION, "600", WeightUnit.KG))
    }
    @Test fun rejectsInvalidNumbersInsteadOfLoggingAnOldSuggestion() {
        listOf("NaN", "Infinity", "-1", "22,5,3").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseWorkoutEdit(WorkoutField.WEIGHT, it, WeightUnit.KG) }
        }
        listOf("1.5", "-1", "999999999999").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseWorkoutEdit(WorkoutField.REPS, it, WeightUnit.KG) }
        }
    }
}
