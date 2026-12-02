package br.com.treino.domain.model

import br.com.treino.domain.usecase.normalizeExerciseName
import java.time.Instant
import java.util.UUID

/** Stable seed IDs prevent duplication and never overwrite subsequent user edits. */
fun builtInExercises(): List<Exercise> = (listOf(
    "Pulley Frente Neutra Aberta" to "machine", "Pulldown Máquina" to "machine",
    "Remada Baixa Neutra" to "machine", "Crucifixo Inverso" to "machine",
    "Rosca Scott" to "machine", "Rosca Martelo" to "dumbbell", "Esteira" to "treadmill",
    "Supino 30° Bilateral" to "dumbbell", "Supino Reto Vertical" to "machine",
    "Crucifixo no Voador" to "machine", "Elevação Lateral" to "dumbbell",
    "Desenvolvimento Neutro" to "machine", "Tríceps Pulley" to "cable",
    "Tríceps Máquina" to "machine", "Leg Press Horizontal" to "machine",
    "Banco Extensor" to "machine", "Banco Adutor" to "machine", "Banco Flexor" to "machine",
    "Banco Abdutor" to "machine", "Panturrilha na Máquina ou Leg Press" to "machine",
) + expandedExerciseNames).map { (name, equipment) ->
    Exercise(UUID.nameUUIDFromBytes("treino:builtin:v1:$name:$equipment".toByteArray(Charsets.UTF_8)),
        name, normalizeExerciseName(name), equipment, "", false, Instant.EPOCH, Instant.EPOCH)
}
