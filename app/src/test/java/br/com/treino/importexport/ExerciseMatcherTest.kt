package br.com.treino.importexport

import br.com.treino.domain.model.*
import br.com.treino.domain.usecase.normalizeExerciseName
import br.com.treino.importexport.importer.*
import br.com.treino.importexport.schema.*
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ExerciseMatcherTest {
    private fun exercise(name: String, aliases: List<String> = emptyList()): Exercise {
        val id = UUID.randomUUID()
        return Exercise(id, name, normalizeExerciseName(name), "machine", "", true, Instant.EPOCH, Instant.EPOCH,
            aliases.map { ExerciseAlias(UUID.randomUUID(), id, it, normalizeExerciseName(it)) })
    }
    private fun incoming(name: String) = ImportedExercise(name, "machine", "", emptyList())
    private val matcher = ExerciseMatcher()

    @Test fun resolvesExactNameBeforeAliasThenNormalizedNamesAndAliases() {
        val exact = exercise("Supino")
        val aliased = exercise("Bench Press", listOf("Supino", "Chest Press"))
        assertEquals(exact.id, matcher.match(incoming("Supino"), listOf(aliased, exact)).automatic?.id)
        assertEquals(aliased.id, matcher.match(incoming("Chest Press"), listOf(exact, aliased)).automatic?.id)
        assertEquals(aliased.id, matcher.match(incoming("  CHEST  PRESS "), listOf(exact, aliased)).automatic?.id)
        assertEquals(exact.id, matcher.match(incoming("  SUPINO "), listOf(exact, aliased.copy(aliases = emptyList()))).automatic?.id)
    }

    @Test fun duplicateExactNamesRequireAChoice() {
        val match = matcher.match(incoming("Supino"), listOf(exercise("Supino"), exercise("Supino")))
        assertNull(match.automatic)
        assertTrue(match.ambiguous)
        assertEquals(2, match.candidates.size)
    }

    @Test fun fuzzyMatchesAreSuggestionsAndNeverDefaultSelections() {
        val existing = exercise("Supino Bilateral")
        val incoming = incoming("Supino Bilatera")
        val model = ImportedProgram("ABC", "", listOf(ImportedWorkout("B", listOf(ImportedWorkoutExercise(incoming, "", 60,
            listOf(ImportedSet(SetType.WORKING, SetPrescription(targetReps = 10))))))))
        val plan = planProgramImport(model, listOf(existing))
        assertNull(plan.entries.single().match.automatic)
        assertEquals(existing.id, plan.entries.single().match.candidates.single().id)
        assertNull(plan.defaultChoices[0])
        assertEquals(1, plan.materialize(plan.defaultChoices).newExercises.size)
        val confirmed = plan.materialize(mapOf(0 to existing.id))
        assertTrue(confirmed.newExercises.isEmpty())
        assertEquals(existing.id, confirmed.program.workouts.single().exercises.single().exerciseId)
        assertThrows(IllegalArgumentException::class.java) { plan.materialize(mapOf(0 to UUID.randomUUID())) }
    }

    @Test fun accentsAreNotSilentlyRemovedAndNamesAreNotTranslated() {
        assertNull(matcher.match(incoming("Maquina"), listOf(exercise("Máquina"))).automatic)
        assertNull(matcher.match(incoming("Supino máquina"), listOf(exercise("Chest Press Machine"))).automatic)
    }
}
