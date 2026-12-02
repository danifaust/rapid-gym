package br.com.treino.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import br.com.treino.data.repository.DataStoreSettingsRepository
import br.com.treino.domain.model.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun explicitlyDisabledAlertsRemainDisabledWhenDefaultsAreEnabled() = runBlocking {
        val file = File(temporary.root, "disabled.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var repository = DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertTrue(repository.settings.first().timerSoundEnabled)
            repository.setTimerSoundEnabled(false)
            repository.setVibrationEnabled(false)
            repository.setRestTimerEnabled(false)
            scope.coroutineContext.job.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            repository = DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertFalse(repository.settings.first().timerSoundEnabled)
            assertFalse(repository.settings.first().vibrationEnabled)
            assertFalse(repository.settings.first().restTimerEnabled)
        } finally { scope.coroutineContext.job.cancelAndJoin() }
    }

    @Test fun defaultSettingsAndWritesSurviveRecreation() = runBlocking {
        val file = File(temporary.root, "settings.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var repository = DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertEquals(AppSettings(), repository.settings.first())
            repository.setVibrationEnabled(false)
            repository.setTimerSoundEnabled(true)
            repository.setWeightUnit(WeightUnit.LB)
            repository.setTheme(AppTheme.DARK)
            val expected = AppSettings(false, true, WeightUnit.LB, AppTheme.DARK)
            assertEquals(expected, repository.settings.first())
            scope.coroutineContext.job.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            repository = DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            assertEquals(expected, repository.settings.first())
        } finally { scope.coroutineContext.job.cancelAndJoin() }
    }

    @Test fun unknownEnumPreferencesFallBackToSafeDefaults() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) {
                File(temporary.root, "future.preferences_pb")
            }
            store.edit { it[stringPreferencesKey("theme")] = "future"; it[stringPreferencesKey("weight_unit")] = "future" }
            assertEquals(AppSettings(), DataStoreSettingsRepository(store).settings.first())
        } finally { scope.coroutineContext.job.cancelAndJoin() }
    }
}
