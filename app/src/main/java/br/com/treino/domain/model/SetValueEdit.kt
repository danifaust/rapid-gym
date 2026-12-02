package br.com.treino.domain.model

sealed interface SetValueEdit {
    data class Weight(val kilograms: Double?) : SetValueEdit
    data class Repetitions(val count: Int?) : SetValueEdit
    data class Duration(val seconds: Int?) : SetValueEdit
}
