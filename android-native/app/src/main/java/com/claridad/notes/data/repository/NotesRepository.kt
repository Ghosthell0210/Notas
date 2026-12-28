package com.claridad.notes.data.repository

import android.content.Context
import com.claridad.notes.data.ai.GeminiClient
import com.claridad.notes.data.local.NoteDao
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.reminders.ReminderScheduler
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class NotesRepository(
    private val context: Context,
    private val dao: NoteDao
) {
    val gemini = GeminiClient()
    val notes: Flow<List<NoteEntity>> = dao.observeAll()

    suspend fun seedIfEmpty() {
        if (dao.count() > 0) return
        val now = System.currentTimeMillis()
        dao.upsert(
            NoteEntity(
                id = "welcome-android",
                title = "Bienvenido a Claridad Notes",
                content = "Escribe tus notas tal como te salgan, incluso rápido o con errores. Pulsa «Analizar con IA» para revisar una vista previa con ortografía corregida, categoría, tareas, ideas y recordatorios detectados automáticamente.",
                summary = "Nota inicial para probar la vista previa de IA y los recordatorios nativos.",
                category = "General",
                tags = listOf("inicio", "guia"),
                tasks = listOf(
                    NoteTask(UUID.randomUUID().toString(), "Crear una nota nueva y probar Analizar con IA"),
                    NoteTask(UUID.randomUUID().toString(), "Programar tu primer recordatorio nativo")
                ),
                ideas = listOf("Usa el chat inteligente para resumir todas tus notas."),
                pinned = true,
                aiEnhanced = true,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    suspend fun save(note: NoteEntity) {
        val updated = note.copy(updatedAtMs = System.currentTimeMillis())
        dao.upsert(updated)
        ReminderScheduler.schedule(context, updated)
    }

    suspend fun delete(noteId: String) {
        ReminderScheduler.cancel(context, noteId)
        dao.deleteById(noteId)
    }

    suspend fun getById(noteId: String): NoteEntity? = dao.getById(noteId)
}
