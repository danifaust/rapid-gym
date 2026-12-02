package br.com.treino.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE set_logs ADD COLUMN weightEdited INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE set_logs ADD COLUMN repsEdited INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE set_logs ADD COLUMN durationEdited INTEGER NOT NULL DEFAULT 0")
        // Version 1 had no provenance: conservatively preserve every existing non-null result/suggestion.
        db.execSQL("""UPDATE set_logs SET
            weightEdited = CASE WHEN weightKg IS NOT NULL THEN 1 ELSE 0 END,
            repsEdited = CASE WHEN reps IS NOT NULL THEN 1 ELSE 0 END,
            durationEdited = CASE WHEN durationSeconds IS NOT NULL THEN 1 ELSE 0 END""")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS restore_settings (
            id INTEGER NOT NULL, token TEXT NOT NULL, vibration INTEGER NOT NULL, sound INTEGER NOT NULL,
            unit TEXT NOT NULL, theme TEXT NOT NULL, PRIMARY KEY(id))""")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE workout_sessions ADD COLUMN restExpiredAt INTEGER")
        db.execSQL("ALTER TABLE exercise_sessions ADD COLUMN isTemporary INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE exercise_sessions ADD COLUMN recordedBeforeReplacement INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS adjustment_steps (`key` TEXT NOT NULL, amount REAL NOT NULL, PRIMARY KEY(`key`))")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE restore_settings ADD COLUMN restTimerEnabled INTEGER NOT NULL DEFAULT 1")
    }
}
