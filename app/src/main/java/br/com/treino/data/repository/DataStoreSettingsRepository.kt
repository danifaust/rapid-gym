package br.com.treino.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import br.com.treino.domain.model.*
import br.com.treino.domain.repository.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {
    private object Keys {
        val restTimer = booleanPreferencesKey("rest_timer_enabled")
        val vibration = booleanPreferencesKey("vibration_enabled")
        val sound = booleanPreferencesKey("timer_sound_enabled")
        val unit = stringPreferencesKey("weight_unit")
        val theme = stringPreferencesKey("theme")
    }

    override val settings = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { p ->
        AppSettings(p[Keys.vibration] ?: true, p[Keys.sound] ?: true,
            WeightUnit.entries.firstOrNull { it.name == p[Keys.unit] } ?: WeightUnit.KG,
            AppTheme.entries.firstOrNull { it.name == p[Keys.theme] } ?: AppTheme.SYSTEM, p[Keys.restTimer] ?: true)
    }

    override suspend fun setRestTimerEnabled(enabled: Boolean) { store.edit { it[Keys.restTimer] = enabled } }
    override suspend fun setVibrationEnabled(enabled: Boolean) { store.edit { it[Keys.vibration] = enabled } }
    override suspend fun setTimerSoundEnabled(enabled: Boolean) { store.edit { it[Keys.sound] = enabled } }
    override suspend fun setWeightUnit(unit: WeightUnit) { store.edit { it[Keys.unit] = unit.name } }
    override suspend fun setTheme(theme: AppTheme) { store.edit { it[Keys.theme] = theme.name } }
    override suspend fun replaceAll(settings: AppSettings) { store.edit {
        it[Keys.restTimer] = settings.restTimerEnabled
        it[Keys.vibration] = settings.vibrationEnabled
        it[Keys.sound] = settings.timerSoundEnabled
        it[Keys.unit] = settings.weightUnit.name
        it[Keys.theme] = settings.theme.name
    } }
}
