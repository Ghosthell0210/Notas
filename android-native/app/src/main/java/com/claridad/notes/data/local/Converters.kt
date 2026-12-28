package com.claridad.notes.data.local

import androidx.room.TypeConverter
import com.claridad.notes.data.model.NoteTask
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromStringList(value: List<String>): String = json.encodeToString(value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())

    @TypeConverter
    fun fromTaskList(value: List<NoteTask>): String = json.encodeToString(value)

    @TypeConverter
    fun toTaskList(value: String): List<NoteTask> =
        runCatching { json.decodeFromString<List<NoteTask>>(value) }.getOrDefault(emptyList())
}
