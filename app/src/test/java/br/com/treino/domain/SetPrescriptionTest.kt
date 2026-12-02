package br.com.treino.domain

import br.com.treino.domain.model.SetPrescription
import org.junit.Assert.assertThrows
import org.junit.Test

class SetPrescriptionTest {
    @Test fun acceptsRepRangesTargetsAndDuration() {
        SetPrescription(minReps = 6, maxReps = 10).validate()
        SetPrescription(targetReps = 10).validate()
        SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720).validate()
    }
    @Test fun rejectsAmbiguousIncompleteOrNegativePrescriptions() {
        listOf(SetPrescription(), SetPrescription(minReps = 10),
            SetPrescription(minReps = 10, maxReps = 6), SetPrescription(targetReps = 0),
            SetPrescription(minReps = 6, maxReps = 10, targetReps = 12),
            SetPrescription(targetReps = 8, minDurationSeconds = 60, maxDurationSeconds = 90),
            SetPrescription(minDurationSeconds = -5, maxDurationSeconds = 60)
        ).forEach { p -> assertThrows(IllegalArgumentException::class.java) { p.validate() } }
    }
}
