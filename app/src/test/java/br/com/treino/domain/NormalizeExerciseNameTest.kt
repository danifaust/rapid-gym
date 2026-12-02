package br.com.treino.domain

import br.com.treino.domain.usecase.normalizeExerciseName
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class NormalizeExerciseNameTest {
    @Test fun trimsAndCollapsesUnicodeWhitespace() {
        assertEquals("supino 30° bilateral", normalizeExerciseName(" \tSupino\u00A030°\n Bilateral  "))
    }
    @Test fun canonicalUnicodeFormsMatchWithoutRemovingAccents() {
        assertEquals(normalizeExerciseName("Máquina"), normalizeExerciseName("Ma\u0301quina"))
        assertNotEquals(normalizeExerciseName("Máquina"), normalizeExerciseName("Maquina"))
    }
    @Test fun neverTranslatesOrDropsWords() {
        assertEquals("pulley frente neutra aberta", normalizeExerciseName("Pulley Frente Neutra Aberta"))
    }
    @Test fun usesLocaleIndependentLowercase() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("incline", normalizeExerciseName("INCLINE"))
        } finally { Locale.setDefault(original) }
    }
}
