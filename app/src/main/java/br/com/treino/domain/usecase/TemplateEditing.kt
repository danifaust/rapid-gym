package br.com.treino.domain.usecase

import br.com.treino.domain.model.*
import java.util.UUID

data class SetForm(
    val id: UUID = UUID.randomUUID(),
    val type: SetType = SetType.WORKING,
    val duration: Boolean = false,
    val minimum: String = "6",
    val maximum: String = "10",
    val target: String = "",
) {
    fun toTemplate(parent: UUID, index: Int): SetTemplate {
        val prescription = if (duration) {
            require(target.isBlank())
            SetPrescription(minDurationSeconds = minimum.toInt(), maxDurationSeconds = maximum.toInt())
        } else {
            SetPrescription(minimum.toIntOrNull().also { require(minimum.isBlank() || it != null) },
                maximum.toIntOrNull().also { require(maximum.isBlank() || it != null) },
                target.toIntOrNull().also { require(target.isBlank() || it != null) })
        }
        prescription.validate()
        return SetTemplate(id, parent, index, type, prescription)
    }

    companion object {
        fun from(set: SetTemplate) = set.prescription.let { p ->
            SetForm(set.id, set.setType, p.minDurationSeconds != null,
                (p.minDurationSeconds ?: p.minReps)?.toString().orEmpty(),
                (p.maxDurationSeconds ?: p.maxReps)?.toString().orEmpty(), p.targetReps?.toString().orEmpty())
        }
    }
}

data class ExerciseTemplateForm(val id: UUID, val notes: String, val rest: String, val sets: List<SetForm>) {
    fun applyTo(template: WorkoutExerciseTemplate): WorkoutExerciseTemplate {
        require(notes.length <= 10_000)
        require(sets.isNotEmpty() && sets.size <= 100)
        val seconds = rest.toInt()
        require(seconds in 0..86400)
        return template.copy(notes = notes, restSeconds = seconds,
            sets = sets.mapIndexed { i, form -> form.toTemplate(id, i) })
    }
}

fun <T> moveItem(items: List<T>, from: Int, to: Int): List<T> {
    require(from in items.indices && to in items.indices)
    return items.toMutableList().apply { add(to, removeAt(from)) }.toList()
}
