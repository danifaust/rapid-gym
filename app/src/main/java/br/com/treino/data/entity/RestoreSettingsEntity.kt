package br.com.treino.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/** Transactional outbox: a committed restore's DataStore settings survive a crash or write failure. */
@Entity(tableName = "restore_settings")
data class RestoreSettingsEntity(@PrimaryKey val id: Int = 1, val token: UUID, val vibration: Boolean, val sound: Boolean, val unit: String, val theme: String, @ColumnInfo(defaultValue = "1") val restTimerEnabled: Boolean = true)
