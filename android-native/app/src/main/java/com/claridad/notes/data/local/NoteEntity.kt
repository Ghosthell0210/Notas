package com.claridad.notes.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.claridad.notes.data.model.NoteTask

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val originalContent: String? = null,
    val summary: String = "",
    val category: String = "General",
    val tags: List<String> = emptyList(),
    val tasks: List<NoteTask> = emptyList(),
    val ideas: List<String> = emptyList(),
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val aiEnhanced: Boolean = false,
    val reminderDueAtMs: Long? = null,
    val reminderAnchorAtMs: Long? = null,
    val reminderCompleted: Boolean = false,
    val reminderRepeat: String = "none",
    val deletedAtMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
