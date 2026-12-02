package br.com.treino.domain.model

enum class WeightUnit { KG, LB }
enum class AppTheme { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val vibrationEnabled: Boolean = true,
    val timerSoundEnabled: Boolean = true,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val theme: AppTheme = AppTheme.SYSTEM,
    val restTimerEnabled: Boolean = true,
)
