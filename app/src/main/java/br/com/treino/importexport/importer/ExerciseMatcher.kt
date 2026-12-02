package br.com.treino.importexport.importer

import br.com.treino.domain.model.Exercise
import br.com.treino.domain.usecase.normalizeExerciseName
import br.com.treino.importexport.schema.ImportedExercise
import kotlin.math.max

data class ExerciseMatch(val automatic: Exercise?, val candidates: List<Exercise>, val ambiguous: Boolean = false)

class ExerciseMatcher(private val bundledNames:Map<java.util.UUID,List<String>> = emptyMap()) {
    fun match(incoming: ImportedExercise, catalog: List<Exercise>): ExerciseMatch {
        val normalized = normalizeExerciseName(incoming.name)
        // No portable identity registry exists in v1; an incoming local UUID is never matching evidence.
        val stages = listOf<(Exercise) -> Boolean>(
            { it.displayName == incoming.name },
            { e -> e.aliases.any { it.alias == incoming.name } },
            { e -> e.normalizedName == normalized || e.aliases.any { it.normalizedAlias == normalized } },
        )
        for (stage in stages) {
            val exact = catalog.filter(stage)
            if (exact.size == 1) return ExerciseMatch(exact.single(), exact)
            if (exact.size > 1) return ExerciseMatch(null, exact, ambiguous = true)
        }
        val translated=catalog.filter { e -> !e.isCustom && bundledNames[e.id].orEmpty().any { normalizeExerciseName(it)==normalized } }
        if(translated.size==1)return ExerciseMatch(translated.single(),translated)
        if(translated.size>1)return ExerciseMatch(null,translated,ambiguous=true)
        val suggestions = catalog.map { e ->
            e to (listOf(e.normalizedName) + e.aliases.map { it.normalizedAlias })
                .maxOf { similarity(normalized, it) }
        }.filter { it.second >= .72 }.sortedByDescending { it.second }.take(3).map { it.first }
        return ExerciseMatch(null, suggestions)
    }

    private fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var previous = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, ca ->
            val row = IntArray(b.length + 1)
            row[0] = i + 1
            b.forEachIndexed { j, cb ->
                row[j + 1] = minOf(row[j] + 1, previous[j + 1] + 1, previous[j] + if (ca == cb) 0 else 1)
            }
            previous = row
        }
        return 1.0 - previous.last().toDouble() / max(a.length, b.length)
    }
}
