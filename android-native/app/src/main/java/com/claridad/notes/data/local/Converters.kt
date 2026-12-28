package com.claridad.notes.data.local

import androidx.room.TypeConverter
import com.claridad.notes.data.model.NoteTask
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter
    fun fromStringList(value: List<String>): String =
        if (value.isEmpty()) "[]" else sharedJson.encodeToString(value)

    @TypeConverter
    fun toStringList(value: String): List<String> {
        if (value.isBlank() || value == "[]") return emptyList()
        return runCatching { sharedJson.decodeFromString<List<String>>(value) }
            .onFailure { err -> onDecodeError?.invoke("tags/ideas", err) }
            .getOrDefault(emptyList())
    }

    @TypeConverter
    fun fromTaskList(value: List<NoteTask>): String =
        if (value.isEmpty()) "[]" else sharedJson.encodeToString(value)

    @TypeConverter
    fun toTaskList(value: String): List<NoteTask> {
        if (value.isBlank() || value == "[]") return emptyList()
        return runCatching { sharedJson.decodeFromString<List<NoteTask>>(value) }
            .onFailure { err -> onDecodeError?.invoke("tasks", err) }
            .getOrDefault(emptyList())
    }

    companion object {
        private val sharedJson = Json { ignoreUnknownKeys = true }

        /** Optional hook so app initialization can log corrupted Room JSON without breaking JVM unit tests. */
        var onDecodeError: ((field: String, error: Throwable) -> Unit)? = null
    }
}
