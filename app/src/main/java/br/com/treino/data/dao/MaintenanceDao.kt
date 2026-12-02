package br.com.treino.data.dao

import androidx.room.*
import br.com.treino.data.entity.*
import java.util.UUID

@Dao
interface MaintenanceDao {
    @Transaction @Query("SELECT * FROM programs ORDER BY createdAt, id") suspend fun programs(): List<ProgramRow>
    @Transaction @Query("SELECT * FROM workout_sessions ORDER BY startedAt DESC, id") suspend fun sessions(): List<SessionRow>
    @Query("SELECT * FROM set_logs ORDER BY id") suspend fun sets(): List<SetLogEntity>
    @Query("DELETE FROM workout_sessions WHERE finishedAt IS NOT NULL AND id IN (:ids)") suspend fun deleteFinished(ids: List<UUID>): Int
    @Query("DELETE FROM workout_sessions") suspend fun clearSessions()
    @Query("DELETE FROM programs") suspend fun clearPrograms()
    @Query("DELETE FROM exercises") suspend fun clearExercises()
    @Query("SELECT * FROM restore_settings WHERE id = 1") suspend fun pendingSettings(): RestoreSettingsEntity?
    @Upsert suspend fun pendingSettings(row: RestoreSettingsEntity)
    @Query("DELETE FROM restore_settings WHERE token = :token") suspend fun acknowledgeSettings(token: UUID)
}
