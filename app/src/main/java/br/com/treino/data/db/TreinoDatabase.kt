package br.com.treino.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import br.com.treino.data.dao.*
import br.com.treino.data.entity.*

@Database(
    entities = [ProgramEntity::class, WorkoutTemplateEntity::class, ExerciseEntity::class,
        ExerciseAliasEntity::class, WorkoutExerciseTemplateEntity::class, SetTemplateEntity::class,
        WorkoutSessionEntity::class, ExerciseSessionEntity::class, SetLogEntity::class, RestoreSettingsEntity::class, AdjustmentStepEntity::class],
    version = 5,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class TreinoDatabase : RoomDatabase() {
    abstract fun programs(): ProgramDao
    abstract fun exercises(): ExerciseDao
    abstract fun sessions(): SessionDao
    abstract fun maintenance(): MaintenanceDao

    companion object {
        fun open(context: Context): TreinoDatabase = Room.databaseBuilder(
            context.applicationContext, TreinoDatabase::class.java, "treino.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
    }
}
