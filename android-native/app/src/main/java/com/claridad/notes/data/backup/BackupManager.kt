package com.claridad.notes.data.backup

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.RepeatOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class BackupPayload(
    val version: Int = BackupManager.CURRENT_VERSION,
    val app: String = "claridad-notes-android",
    val exportedAtMs: Long,
    val notes: List<BackupNote>
)

@Serializable
data class BackupNote(
    val id: String,
    val title: String = "",
    val content: String = "",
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
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class ImportSummary(
    val totalInFile: Int,
    val importedOrUpdated: Int,
    val keptExisting: Int
)

object BackupManager {
    const val CURRENT_VERSION = 1
    const val MAX_BACKUP_NOTES = 10_000

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportToJson(notes: List<NoteEntity>, nowMs: Long = System.currentTimeMillis()): String {
        val sorted = notes.sortedWith(
            compareByDescending<NoteEntity> { it.pinned }
                .thenByDescending { it.updatedAtMs }
                .thenBy { it.id }
        )
        val payload = BackupPayload(
            version = CURRENT_VERSION,
            exportedAtMs = nowMs,
            notes = sorted.map { it.toBackupNote() }
        )
        return json.encodeToString(payload)
    }

    fun parseBackupJson(raw: String, fallbackNowMs: Long = System.currentTimeMillis()): List<NoteEntity> {
        require(raw.isNotBlank()) { "El archivo de copia está vacío." }
        val payload = runCatching { json.decodeFromString<BackupPayload>(raw) }
            .getOrElse {
                throw IllegalArgumentException("El archivo no es una copia de seguridad válida de Claridad Notes.")
            }
        require(payload.version in 1..CURRENT_VERSION) {
            "Versión de copia de seguridad no compatible (v${payload.version})."
        }
        require(payload.notes.size <= MAX_BACKUP_NOTES) {
            "La copia supera el límite máximo permitido ($MAX_BACKUP_NOTES notas)."
        }

        // Deduplicate duplicate IDs inside the same backup file keeping the newest updatedAtMs
        val sanitized = payload.notes.map { it.toEntitySanitized(fallbackNowMs) }
        val byId = LinkedHashMap<String, NoteEntity>(sanitized.size)
        for (note in sanitized) {
            val prev = byId[note.id]
            if (prev == null || note.updatedAtMs >= prev.updatedAtMs) {
                byId[note.id] = note
            }
        }
        return byId.values.toList()
    }

    /**
     * Merges [incoming] notes into [existing] notes by ID, keeping whichever version has the
     * newer (or equal) [NoteEntity.updatedAtMs]. Returns the full merged list, the summary,
     * and the minimal subset of changed/new notes to upsert into Room.
     */
    fun mergeNotes(
        existing: List<NoteEntity>,
        incoming: List<NoteEntity>
    ): Pair<List<NoteEntity>, ImportSummary> {
        val (merged, _, summary) = mergeNotesWithDelta(existing, incoming)
        return merged to summary
    }

    fun mergeNotesWithDelta(
        existing: List<NoteEntity>,
        incoming: List<NoteEntity>
    ): Triple<List<NoteEntity>, List<NoteEntity>, ImportSummary> {
        val byId = existing.associateBy { it.id }.toMutableMap()
        val dedupIncoming = LinkedHashMap<String, NoteEntity>(incoming.size)
        for (note in incoming) {
            val prev = dedupIncoming[note.id]
            if (prev == null || note.updatedAtMs >= prev.updatedAtMs) {
                dedupIncoming[note.id] = note
            }
        }

        val toUpsert = mutableListOf<NoteEntity>()
        var imported = 0
        var kept = 0
        for (note in dedupIncoming.values) {
            val prev = byId[note.id]
            if (prev == null || note.updatedAtMs >= prev.updatedAtMs) {
                byId[note.id] = note
                toUpsert.add(note)
                imported++
            } else {
                kept++
            }
        }
        return Triple(
            byId.values.toList(),
            toUpsert,
            ImportSummary(
                totalInFile = incoming.size,
                importedOrUpdated = imported,
                keptExisting = kept
            )
        )
    }

    private fun NoteEntity.toBackupNote(): BackupNote {
        val safeDue = reminderDueAtMs?.takeIf { it > 0L }
        return BackupNote(
            id = id,
            title = title,
            content = content,
            originalContent = originalContent,
            summary = summary,
            category = category,
            tags = tags,
            tasks = tasks,
            ideas = ideas,
            pinned = pinned,
            archived = archived,
            aiEnhanced = aiEnhanced,
            reminderDueAtMs = safeDue,
            reminderAnchorAtMs = if (safeDue != null) (reminderAnchorAtMs ?: safeDue) else null,
            reminderCompleted = if (safeDue != null) reminderCompleted else false,
            reminderRepeat = if (safeDue != null) RepeatOption.fromValue(reminderRepeat).value else RepeatOption.NONE.value,
            deletedAtMs = deletedAtMs?.takeIf { it > 0L },
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }

    private fun BackupNote.toEntitySanitized(fallbackNowMs: Long): NoteEntity {
        val safeId = id.trim()
            .ifBlank { "note-${UUID.randomUUID().toString().replace("-", "").take(16)}" }
            .take(128)
        val safeDue = reminderDueAtMs?.takeIf { it > 0L }
        val safeRepeat = if (safeDue != null) RepeatOption.fromValue(reminderRepeat).value else RepeatOption.NONE.value
        val safeAnchor = if (safeDue != null) (reminderAnchorAtMs?.takeIf { it > 0L } ?: safeDue) else null
        val safeUpdated = updatedAtMs.takeIf { it > 0L } ?: fallbackNowMs
        val rawCreated = createdAtMs.takeIf { it > 0L } ?: safeUpdated
        val safeCreated = minOf(rawCreated, safeUpdated)

        return NoteEntity(
            id = safeId,
            title = title.take(160),
            content = content.take(20000),
            originalContent = originalContent?.take(20000),
            summary = summary.take(800),
            category = category.trim().ifBlank { "General" }.take(60),
            tags = tags
                .map { it.trim().removePrefix("#").lowercase().take(40) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(10),
            tasks = tasks
                .filter { it.text.isNotBlank() }
                .take(30)
                .map {
                    it.copy(
                        id = it.id.trim().ifBlank { UUID.randomUUID().toString() }.take(64),
                        text = it.text.trim().take(300)
                    )
                },
            ideas = ideas
                .map { it.trim().take(300) }
                .filter { it.isNotEmpty() }
                .take(8),
            pinned = pinned,
            archived = archived,
            aiEnhanced = aiEnhanced,
            reminderDueAtMs = safeDue,
            reminderAnchorAtMs = safeAnchor,
            reminderCompleted = if (safeDue != null) reminderCompleted else false,
            reminderRepeat = safeRepeat,
            deletedAtMs = deletedAtMs?.takeIf { it > 0L },
            createdAtMs = safeCreated,
            updatedAtMs = safeUpdated
        )
    }
}
