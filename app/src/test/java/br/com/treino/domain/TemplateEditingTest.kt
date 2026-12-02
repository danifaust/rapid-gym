package br.com.treino.domain

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TemplateEditingTest {
    @Test fun formRoundtripsRangesTargetsAndDurationWithoutChangingIdentity() {
        val parent = UUID.randomUUID()
        listOf(SetPrescription(minReps = 6, maxReps = 10), SetPrescription(targetReps = 12),
            SetPrescription(minDurationSeconds = 480, maxDurationSeconds = 720)).forEach { p ->
            val original = SetTemplate(UUID.randomUUID(), parent, 0, SetType.WARMUP, p)
            assertEquals(original, SetForm.from(original).toTemplate(parent, 0))
        }
    }
    @Test fun rejectsInvalidDraftRatherThanKeepingAnOldNumericValue() {
        listOf(SetForm(minimum = "", maximum = ""), SetForm(minimum = "oops"),
            SetForm(minimum = "10", maximum = "6"), SetForm(target = "50000000000"),
            SetForm(duration = true, minimum = "", maximum = "720")
        ).forEach { form -> assertThrows(IllegalArgumentException::class.java) { form.toTemplate(UUID.randomUUID(), 0) } }
    }
    @Test fun movingItemsPreservesAllIdsAndSupportsBothDirections() {
        val ids = List(4) { UUID.randomUUID() }
        assertEquals(listOf(ids[1], ids[2], ids[3], ids[0]), moveItem(ids, 0, 3))
        assertEquals(ids, moveItem(moveItem(ids, 0, 3), 3, 0))
    }
}
