package br.com.treino

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.repository.*
import br.com.treino.importexport.AndroidProgramFiles
import br.com.treino.data.timer.AndroidRestTimer
import br.com.treino.importexport.backup.AndroidBackupFiles
import br.com.treino.domain.usecase.WorkoutCommandQueue
import kotlinx.coroutines.*

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** One database and DataStore per application process; no service locator in domain/UI code. */
class AppContainer(context: Context) {
    private val database = TreinoDatabase.open(context)
    val programs: ProgramRepository = RoomProgramRepository(database)
    val exercises: ExerciseRepository = RoomExerciseRepository(database)
    val settings: SettingsRepository = DataStoreSettingsRepository(context.settingsStore)
    val sessions: SessionRepository = RoomSessionRepository(database, settings = settings)
    val programFiles = AndroidProgramFiles(context.applicationContext)
    val restTimer = AndroidRestTimer(context.applicationContext, sessions, settings)
    val maintenance = RoomDataMaintenance(database, settings)
    val backupFiles = AndroidBackupFiles(context.applicationContext)
    val workoutWrites = WorkoutCommandQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO))
}
