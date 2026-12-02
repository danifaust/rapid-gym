package br.com.treino.data

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import br.com.treino.data.db.TreinoDatabase
import br.com.treino.data.repository.*
import br.com.treino.domain.model.*
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class DatabaseMigrationTest {
    @Test fun versionTwoUpgradesDirectlyWithoutLosingExistingProgramsOrSettingsJournalSupport() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("treino.db")
        val file = context.getDatabasePath("treino.db")
        file.parentFile!!.mkdirs()
        val id = UUID.randomUUID()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            val schema = Json.parseToJsonElement(File("schemas/br.com.treino.data.db.TreinoDatabase/2.json").readText()).jsonObject.getValue("database").jsonObject
            val placeholder = '$' + "{TABLE_NAME}"
            schema.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                legacy.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace(placeholder, table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index -> legacy.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace(placeholder, table)) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { legacy.execSQL(it.jsonPrimitive.content) }
            legacy.execSQL("INSERT INTO programs (id, name, description, createdAt, updatedAt) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any>(id.toString(), "Existing ABC", "Keep notes", 1L, 1L))
            legacy.version = 2
        }
        val database = TreinoDatabase.open(context)
        try {
            assertEquals("Existing ABC", RoomProgramRepository(database).getProgram(id)!!.name)
            assertEquals(5, database.openHelper.readableDatabase.version)
            assertNull(database.maintenance().pendingSettings())
            val row = br.com.treino.data.entity.RestoreSettingsEntity(token = UUID.randomUUID(), vibration = true, sound = true, unit = "KG", theme = "SYSTEM")
            database.maintenance().pendingSettings(row)
            assertEquals(row, database.maintenance().pendingSettings())
        } finally { database.close(); context.deleteDatabase("treino.db") }
    }

    @Test fun productionMigrationPreservesTemplatesHistoryActiveTimerAndLegacyValues() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("treino.db")
        file.parentFile!!.mkdirs()
        val programId = UUID.randomUUID()
        val workoutId = UUID.randomUUID()
        val exerciseId = UUID.randomUUID()
        val templateId = UUID.randomUUID()
        val activeId = UUID.randomUUID()
        val historyId = UUID.randomUUID()
        val activeExercise = UUID.randomUUID()
        val oldExercise = UUID.randomUUID()
        val activeSets = List(3) { UUID.randomUUID() }
        val now = Instant.parse("2026-11-11T12:00:00Z")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            val schema = Json.parseToJsonElement(File("schemas/br.com.treino.data.db.TreinoDatabase/1.json").readText()).jsonObject.getValue("database").jsonObject
            val placeholder = '$' + "{TABLE_NAME}"
            schema.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                legacy.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace(placeholder, table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index ->
                    legacy.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace(placeholder, table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { legacy.execSQL(it.jsonPrimitive.content) }
            fun insert(table: String, vararg pairs: Pair<String, Any?>) {
                val values = ContentValues()
                pairs.forEach { (key, value) -> when (value) {
                    null -> values.putNull(key)
                    is Int -> values.put(key, value)
                    is Long -> values.put(key, value)
                    is Double -> values.put(key, value)
                    else -> values.put(key, value.toString())
                } }
                legacy.insertOrThrow(table, null, values)
            }
            insert("programs", "id" to programId, "name" to "ABC", "description" to "Program notes", "createdAt" to now.toEpochMilli(), "updatedAt" to now.toEpochMilli())
            insert("workout_templates", "id" to workoutId, "programId" to programId, "name" to "Treino A", "orderIndex" to 0)
            insert("exercises", "id" to exerciseId, "displayName" to "Current name", "normalizedName" to "current name", "equipment" to "dumbbell", "notes" to "Catalogue notes", "isCustom" to 1, "createdAt" to now.toEpochMilli(), "updatedAt" to now.toEpochMilli())
            insert("exercise_aliases", "id" to UUID.randomUUID(), "exerciseId" to exerciseId, "alias" to "Bench", "normalizedAlias" to "bench")
            insert("workout_exercise_templates", "id" to templateId, "workoutTemplateId" to workoutId, "exerciseId" to exerciseId, "orderIndex" to 0, "notes" to "Template note", "restSeconds" to 60)
            repeat(3) { index -> insert("set_templates", "id" to UUID.randomUUID(), "workoutExerciseTemplateId" to templateId, "orderIndex" to index,
                "setType" to "WORKING", "minReps" to 6, "maxReps" to 10) }
            insert("workout_sessions", "id" to historyId, "workoutTemplateId" to workoutId, "workoutNameSnapshot" to "Old workout name",
                "startedAt" to now.minusSeconds(3600).toEpochMilli(), "finishedAt" to now.minusSeconds(1800).toEpochMilli(), "notes" to "Historical note")
            insert("workout_sessions", "id" to activeId, "workoutTemplateId" to workoutId, "workoutNameSnapshot" to "Treino A",
                "startedAt" to now.toEpochMilli(), "notes" to "Active note", "restEndsAt" to now.plusSeconds(60).toEpochMilli())
            listOf(oldExercise to historyId, activeExercise to activeId).forEach { (id, parent) ->
                insert("exercise_sessions", "id" to id, "workoutSessionId" to parent, "exerciseId" to exerciseId, "sourceTemplateId" to templateId,
                    "exerciseNameSnapshot" to if (id == oldExercise) "Old exercise name" else "Current name", "equipmentSnapshot" to "machine",
                    "orderIndex" to 0, "notes" to "Session exercise note", "restSecondsSnapshot" to 60)
            }
            insert("set_logs", "id" to UUID.randomUUID(), "exerciseSessionId" to oldExercise, "orderIndex" to 0, "setType" to "WORKING",
                "target_minReps" to 6, "target_maxReps" to 10, "weightKg" to 22.0, "reps" to 9, "status" to "COMPLETED",
                "completedAt" to now.minusSeconds(1900).toEpochMilli(), "isAdded" to 0)
            activeSets.forEachIndexed { index, id ->
                insert("set_logs", "id" to id, "exerciseSessionId" to activeExercise, "orderIndex" to index, "setType" to "WORKING",
                    "target_minReps" to 6, "target_maxReps" to 10, "weightKg" to listOf(10.0, 17.0, null)[index],
                    "reps" to listOf(10, 8, null)[index], "status" to "PENDING", "isAdded" to 0)
            }
            legacy.version = 1
        }
        val database = TreinoDatabase.open(context)
        try {
            val sessions = RoomSessionRepository(database)
            val before = sessions.getSession(historyId)!! // Opens and validates the production v1 -> v2 -> v3 chain.
            assertEquals(5, database.openHelper.readableDatabase.version)
            assertEquals("Old workout name", before.workoutNameSnapshot)
            assertEquals("Old exercise name", before.exercises.single().exerciseNameSnapshot)
            assertEquals("machine", before.exercises.single().equipmentSnapshot)
            assertEquals(22.0, before.exercises.single().sets.single().weightKg!!, 0.0)
            assertEquals(9, before.exercises.single().sets.single().reps)
            assertEquals("Historical note", before.notes)
            assertEquals(now.plusSeconds(60), sessions.getSession(activeId)!!.restEndsAt)
            assertEquals(3, RoomProgramRepository(database).getProgram(programId)!!.workouts.single().exercises.single().sets.size)
            assertEquals("Bench", RoomExerciseRepository(database).getExercise(exerciseId)!!.aliases.single().alias)
            sessions.updateSet(activeSets[0], 12.0, 10, null)
            val after = sessions.getSession(activeId)!!.exercises.single().sets
            assertEquals(listOf(12.0, 17.0, 17.0), after.map { it.weightKg })
            assertEquals(listOf(10, 8, 8), after.map { it.reps })
            assertTrue(after.all { it.status == SetStatus.PENDING && it.completedAt == null })
            assertEquals(before, sessions.getSession(historyId))
        } finally { database.close(); context.deleteDatabase("treino.db") }
    }
    @Test fun versionThreePreservesSessionProvenanceAndAddsOnlyDefaultedFields() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("treino.db")
        val file = context.getDatabasePath("treino.db")
        file.parentFile!!.mkdirs()
        val session = UUID.randomUUID(); val exercise = UUID.randomUUID(); val set = UUID.randomUUID()
        val at = Instant.parse("2026-11-11T12:00:00Z")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            val schema = Json.parseToJsonElement(File("schemas/br.com.treino.data.db.TreinoDatabase/3.json").readText()).jsonObject.getValue("database").jsonObject
            val placeholder = '$' + "{TABLE_NAME}"
            schema.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject; val table = entity.getValue("tableName").jsonPrimitive.content
                legacy.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace(placeholder, table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index -> legacy.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace(placeholder, table)) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { legacy.execSQL(it.jsonPrimitive.content) }
            legacy.execSQL("INSERT INTO workout_sessions (id, workoutNameSnapshot, startedAt, notes, restEndsAt) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any>(session.toString(), "Treino antigo", at.toEpochMilli(), "Anotação", at.plusSeconds(60).toEpochMilli()))
            legacy.execSQL("INSERT INTO exercise_sessions (id, workoutSessionId, exerciseNameSnapshot, equipmentSnapshot, orderIndex, notes, restSecondsSnapshot) VALUES (?, ?, ?, ?, 0, ?, 60)",
                arrayOf<Any>(exercise.toString(), session.toString(), "Supino antigo", "Halteres", "Banco 3"))
            legacy.execSQL("INSERT INTO set_logs (id, exerciseSessionId, orderIndex, setType, target_minReps, target_maxReps, weightKg, reps, status, completedAt, isAdded, weightEdited, repsEdited, durationEdited) VALUES (?, ?, 0, 'WORKING', 6, 10, 22.5, 8, 'COMPLETED', ?, 0, 1, 0, 0)",
                arrayOf<Any>(set.toString(), exercise.toString(), at.toEpochMilli()))
            legacy.version = 3
        }
        val database = TreinoDatabase.open(context)
        try {
            val old = RoomSessionRepository(database).getSession(session)!!
            assertEquals(5, database.openHelper.readableDatabase.version)
            assertEquals("Anotação", old.notes)
            assertEquals(at.plusSeconds(60), old.restEndsAt)
            assertNull(old.restExpiredAt)
            val e = old.exercises.single()
            assertFalse(e.isTemporary); assertFalse(e.recordedBeforeReplacement)
            assertEquals("Banco 3", e.notes)
            val result = e.sets.single()
            assertEquals(set, result.id); assertEquals(22.5, result.weightKg!!, 0.0)
            assertEquals(at, result.completedAt); assertTrue(result.weightEdited); assertFalse(result.repsEdited)
            assertTrue(database.sessions().getSteps().isEmpty())
        } finally { database.close(); context.deleteDatabase("treino.db") }
    }
    @Test fun versionFourPreservesThePendingRestoreAndDefaultsItsNewTimerPreferenceToEnabled() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("treino.db")
        val file = context.getDatabasePath("treino.db")
        file.parentFile!!.mkdirs()
        val token = UUID.randomUUID()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            val schema = Json.parseToJsonElement(File("schemas/br.com.treino.data.db.TreinoDatabase/4.json").readText()).jsonObject.getValue("database").jsonObject
            val placeholder = '$' + "{TABLE_NAME}"
            schema.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject; val table = entity.getValue("tableName").jsonPrimitive.content
                legacy.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace(placeholder, table))
                entity["indices"]?.jsonArray.orEmpty().forEach { index -> legacy.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace(placeholder, table)) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { legacy.execSQL(it.jsonPrimitive.content) }
            legacy.execSQL("INSERT INTO restore_settings (id, token, vibration, sound, unit, theme) VALUES (1, ?, 0, 1, 'LB', 'DARK')", arrayOf<Any>(token.toString()))
            legacy.version = 4
        }
        val database = TreinoDatabase.open(context)
        try {
            val row = database.maintenance().pendingSettings()!!
            assertEquals(token, row.token); assertTrue(row.restTimerEnabled)
            val settings = br.com.treino.ui.TestSettings()
            RoomDataMaintenance(database, settings).recoverSettings()
            assertEquals(AppSettings(false, true, WeightUnit.LB, AppTheme.DARK), settings.settings.first())
            database.maintenance().pendingSettings(row.copy(restTimerEnabled = false))
            RoomDataMaintenance(database, settings).recoverSettings()
            assertFalse(settings.settings.first().restTimerEnabled)
            assertNull(database.maintenance().pendingSettings())
        } finally { database.close(); context.deleteDatabase("treino.db") }
    }

}
