package br.com.treino.data

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.data.timer.AndroidRestTimer
import br.com.treino.importexport.BackupFixture
import br.com.treino.ui.TestSettings
import java.time.Clock
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExactRestAlarmTest {
    @Test fun permissionControlsExactnessAndReschedulingReplacesTheFallback() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TreinoDatabase::class.java).build()
        try {
            val settings = TestSettings()
            val clock = Clock.fixed(BackupFixture.at, ZoneOffset.UTC)
            val data = RoomDataMaintenance(db, settings, clock)
            data.restore(data.preview(BackupFixture.document(true)))
            val sessions = RoomSessionRepository(db, clock)
            val timer = AndroidRestTimer(context, sessions, settings, clock)
            val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            timer.sync(sessions.getSession(BackupFixture.id(19)))
            assertFalse(timer.exactAlarmsAllowed())
            val countdown = Shadows.shadowOf(context as Application).nextStartedService
            assertEquals(br.com.treino.data.timer.RestPlaybackService.ACTION_COUNTDOWN, countdown.action)
            assertEquals(BackupFixture.at.plusSeconds(60).toEpochMilli(), countdown.getLongExtra(AndroidRestTimer.EXTRA_DEADLINE, 0))
            assertNotEquals(0L, alarms.scheduledAlarms.single().windowLengthMs)
            assertTrue(alarms.scheduledAlarms.single().isAllowWhileIdle)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            timer.reschedule(); timer.sync(sessions.getSession(BackupFixture.id(19)))
            assertTrue(timer.exactAlarmsAllowed())
            val native=context.getSystemService(AlarmManager::class.java).nextAlarmClock
            assertNotNull(native)
            assertEquals(BackupFixture.at.plusSeconds(60).toEpochMilli(),native.triggerTime)
            assertNotNull(native.showIntent)
            assertEquals(1, alarms.scheduledAlarms.size)
            assertEquals(0L, alarms.scheduledAlarms.single().windowLengthMs)
            assertEquals(BackupFixture.at.plusSeconds(60).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        } finally { db.close() }
    }
}
