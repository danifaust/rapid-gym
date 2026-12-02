package br.com.treino.data

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.*
import br.com.treino.domain.model.AppSettings
import br.com.treino.importexport.BackupFixture
import br.com.treino.importexport.backup.BackupCodec
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.ZoneOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class RestTimerSettingsTest {
    @Test fun disableCancelsCurrentAlarmAndNewCompletionsAndEnableOnlyAppliesToTheNextSeries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        val settings = TestSettings(AppSettings())
        val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
        val sessions = RoomSessionRepository(db, clock, settings)
        val maintenance = RoomDataMaintenance(db, settings, clock)
        maintenance.restore(maintenance.preview(BackupFixture.document(true)))
        val timer = AndroidRestTimer(context, sessions, settings, clock)
        val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        val observer = launch(Dispatchers.Default) { timer.observe() }
        try {
            waitFor { alarms.scheduledAlarms.size == 1 }
            settings.setRestTimerEnabled(false)
            waitFor { sessions.getSession(BackupFixture.id(19))!!.restEndsAt == null && alarms.scheduledAlarms.isEmpty() }
            assertNull(sessions.getSession(BackupFixture.id(19))!!.restExpiredAt)
            sessions.updateSet(BackupFixture.id(22), 12.5, 10, null)
            sessions.completeSet(BackupFixture.id(22))
            assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
            // Even a stale screen emission cannot re-arm while the policy is disabled.
            timer.sync(BackupFixture.document(true).sessions.first().model())
            assertTrue(alarms.scheduledAlarms.isEmpty())
            settings.setRestTimerEnabled(true)
            waitFor { settings.settings.first().restTimerEnabled }
            assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
            sessions.updateSet(BackupFixture.id(23), 12.5, 10, null)
            sessions.completeSet(BackupFixture.id(23))
            waitFor { alarms.scheduledAlarms.size == 1 }
            assertEquals(clock.instant().plusSeconds(60), sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
        } finally { observer.cancelAndJoin(); db.close() }
    }

    @Test fun disabledSavedPreferencePreventsAStaleReceiverFromPlaying() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        try {
            val settings = TestSettings()
            val maintenance = RoomDataMaintenance(db, settings, Clock.fixed(BackupFixture.at, ZoneOffset.UTC))
            maintenance.restore(maintenance.preview(BackupFixture.document(true)))
            settings.setRestTimerEnabled(false)
            val sessions = RoomSessionRepository(db, Clock.fixed(BackupFixture.at.plusSeconds(60), ZoneOffset.UTC), settings)
            var calls = 0
            val output = object : RestAlertOutput {
                override suspend fun play(settings: AppSettings): AlertPlayback { calls++; error("Disabled timer must never play") }
            }
            val timer = AndroidRestTimer(context, sessions, settings, Clock.fixed(BackupFixture.at.plusSeconds(60), ZoneOffset.UTC), output)
            timer.expire(BackupFixture.id(19), BackupFixture.at.plusSeconds(60))
            assertEquals(0, calls)
            assertNull(sessions.getSession(BackupFixture.id(19))!!.restEndsAt)
            assertNull(sessions.getSession(BackupFixture.id(19))!!.restExpiredAt)
        } finally { db.close() }
    }

    @Test fun backupRestoresDisabledTimerAndLegacyFilesKeepThePreviousEnabledBehavior() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        try {
            val settings = TestSettings()
            val maintenance = RoomDataMaintenance(db, settings)
            val original = BackupFixture.document()
            val disabled = original.copy(settings = original.settings.copy(restTimerEnabled = false))
            val decoded = BackupCodec.decode(BackupCodec.encode(disabled))
            maintenance.restore(maintenance.preview(decoded))
            assertFalse(settings.settings.first().restTimerEnabled)
            assertFalse(maintenance.export().settings.restTimerEnabled)
            for (version in listOf(1, 2)) {
                val root = Json.parseToJsonElement(BackupCodec.encode(original)).jsonObject.toMutableMap()
                root["schema_version"] = JsonPrimitive(version)
                root["settings"] = JsonObject(root.getValue("settings").jsonObject - "restTimerEnabled")
                assertTrue(BackupCodec.decode(JsonObject(root).toString()).settings.restTimerEnabled)
            }
        } finally { db.close() }
    }

    private suspend fun waitFor(condition: suspend () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(10)
    }
}
