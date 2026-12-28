package com.claridad.notes.data.repository

import android.content.Context
import com.claridad.notes.data.ai.GeminiClient
import com.claridad.notes.data.backup.BackupManager
import com.claridad.notes.data.backup.ImportSummary
import com.claridad.notes.data.local.NoteDao
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.diag.AppLogger
import com.claridad.notes.domain.AppPolicies
import com.claridad.notes.reminders.ReminderEngine
import com.claridad.notes.reminders.ReminderScheduler
import com.claridad.notes.widget.ClaridadWidgetProvider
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
                content = "Escribe tus notas tal como te salgan, incluso rápido o con errores. Pulsa «Analizar IA» para revisar una vista previa con ortografía corregida, categoría, tareas, ideas y recordatorios detectados automáticamente.",
                summary = "Nota inicial para probar la vista previa de IA y los recordatorios nativos.",
                category = "General",
                tags = listOf("inicio", "guia"),
                tasks = listOf(
                    NoteTask(UUID.randomUUID().toString(), "Crear una nota nueva y probar Analizar IA"),
                    NoteTask(UUID.randomUUID().toString(), "Programar tu primer recordatorio nativo")
                ),
                ideas = listOf("Usa el chat inteligente para resumir todas tus notas."),
                pinned = true,
                aiEnhanced = true,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i("Repo", "seedIfEmpty created welcome note")
    }

    suspend fun purgeExpiredTrash(): Int {
        val purged = dao.purgeTrashOlderThan(AppPolicies.trashCutoffMs(System.currentTimeMillis()))
        if (purged > 0) AppLogger.i("Repo", "purgeExpiredTrash removed=$purged")
        return purged
    }

    suspend fun save(note: NoteEntity) {
        val hasDue = note.reminderDueAtMs != null
        val updated = note.copy(
            reminderAnchorAtMs = if (hasDue) (note.reminderAnchorAtMs ?: note.reminderDueAtMs) else null,
            reminderRepeat = if (hasDue) RepeatOption.fromValue(note.reminderRepeat).value else RepeatOption.NONE.value,
            reminderCompleted = if (hasDue) note.reminderCompleted else false,
            updatedAtMs = System.currentTimeMillis()
        )
        val previous = dao.getById(updated.id)
        dao.upsert(updated)
        val alarmChanged = previous == null ||
            previous.reminderDueAtMs != updated.reminderDueAtMs ||
            previous.reminderCompleted != updated.reminderCompleted ||
            previous.reminderRepeat != updated.reminderRepeat ||
            previous.archived != updated.archived ||
            previous.deletedAtMs != updated.deletedAtMs ||
            (updated.reminderDueAtMs != null && (
                previous.title != updated.title ||
                    previous.summary != updated.summary ||
                    previous.content.take(120) != updated.content.take(120)
                ))
        if (alarmChanged) {
            AppLogger.d(
                "Repo",
                "save id=${updated.id} alarmChanged=true due=${updated.reminderDueAtMs} repeat=${updated.reminderRepeat} archived=${updated.archived} deleted=${updated.deletedAtMs != null}"
            )
            ReminderScheduler.schedule(context, updated)
            ClaridadWidgetProvider.refreshAll(context)
        }
    }

    suspend fun moveToTrash(noteId: String): NoteEntity? {
        val existing = dao.getById(noteId) ?: return null
        val nowMs = System.currentTimeMillis()
        val trashed = existing.copy(deletedAtMs = nowMs, pinned = false, updatedAtMs = nowMs)
        ReminderScheduler.cancel(context, noteId)
        dao.upsert(trashed)
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i("Repo", "moveToTrash id=$noteId")
        return existing
    }

    suspend fun restoreFromTrash(noteId: String): NoteEntity? {
        val existing = dao.getById(noteId) ?: return null
        val nowMs = System.currentTimeMillis()
        val restored = ReminderEngine.onBootReschedule(
            existing.copy(deletedAtMs = null, updatedAtMs = nowMs),
            nowMs
        )
        dao.upsert(restored)
        ReminderScheduler.schedule(context, restored)
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i("Repo", "restoreFromTrash id=$noteId due=${restored.reminderDueAtMs}")
        return restored
    }

    suspend fun deletePermanently(noteId: String) {
        ReminderScheduler.cancel(context, noteId)
        dao.deleteById(noteId)
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i("Repo", "deletePermanently id=$noteId")
    }

    suspend fun emptyTrash(): Int {
        val deleted = dao.emptyTrash()
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i("Repo", "emptyTrash removed=$deleted")
        return deleted
    }

    suspend fun getById(noteId: String): NoteEntity? = dao.getById(noteId)

    suspend fun exportBackupJson(): String {
        val active = dao.getAllOnce().filter { it.deletedAtMs == null }
        val json = BackupManager.exportToJson(active)
        AppLogger.i("Backup", "export count=${active.size} chars=${json.length}")
        return json
    }

    suspend fun importBackupJson(rawJson: String, replaceAll: Boolean): ImportSummary {
        val incoming = BackupManager.parseBackupJson(rawJson)
        val existing = dao.getAllOnce()
        val nowMs = System.currentTimeMillis()

        val summary: ImportSummary
        val toSchedule: List<NoteEntity>

        if (replaceAll) {
            existing.forEach { ReminderScheduler.cancel(context, it.id) }
            val finalNotes = incoming.map { ReminderEngine.onBootReschedule(it, nowMs) }
            dao.replaceAll(finalNotes)
            toSchedule = finalNotes
            summary = ImportSummary(
                totalInFile = incoming.size,
                importedOrUpdated = finalNotes.size,
                keptExisting = 0
            )
        } else {
            val (_, delta, mergeSummary) = BackupManager.mergeNotesWithDelta(existing, incoming)
            val reconciledDelta = delta.map { ReminderEngine.onBootReschedule(it, nowMs) }
            if (reconciledDelta.isNotEmpty()) {
                dao.upsertAll(reconciledDelta)
            }
            toSchedule = reconciledDelta
            summary = mergeSummary
        }

        toSchedule.forEach { ReminderScheduler.schedule(context, it) }
        ClaridadWidgetProvider.refreshAll(context)
        AppLogger.i(
            "Backup",
            "import replaceAll=$replaceAll totalInFile=${summary.totalInFile} imported=${summary.importedOrUpdated} kept=${summary.keptExisting}"
        )
        return summary
    }
}
