package br.com.treino.domain.model

import java.util.UUID

sealed interface UndoableWorkoutAction {
    data class RemoveExtra(val setId: UUID) : UndoableWorkoutAction
    data class Uncomplete(val setId: UUID) : UndoableWorkoutAction
    data class Replace(val exerciseId: UUID, val replacementId: UUID) : UndoableWorkoutAction
}
