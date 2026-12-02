package br.com.treino.data.db

import androidx.room.TypeConverter
import br.com.treino.domain.model.SetStatus
import br.com.treino.domain.model.SetType
import java.time.Instant
import java.util.UUID

class DatabaseConverters {
    @TypeConverter fun uuidToString(value: UUID?): String? = value?.toString()
    @TypeConverter fun stringToUuid(value: String?): UUID? = value?.let(UUID::fromString)
    @TypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
    @TypeConverter fun typeToString(value: SetType): String = value.name
    @TypeConverter fun stringToType(value: String): SetType = SetType.valueOf(value)
    @TypeConverter fun statusToString(value: SetStatus): String = value.name
    @TypeConverter fun stringToStatus(value: String): SetStatus = SetStatus.valueOf(value)
}
