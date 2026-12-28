package com.claridad.notes.ui

import android.app.Application
import android.database.sqlite.SQLiteFullException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.claridad.notes.ClaridadApp
import com.claridad.notes.data.ai.GeminiResponseParser
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.diag.AppLogger
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.reminders.ReminderEngine
import com.claridad.notes.ui.components.stripNoteCitationTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

data class PreviewState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val result: AiAnalysisResult? = null
)

data class StatusNotice(
    val message: String,
    val undoLabel: String? = null,
    val onUndo: (() -> Unit)? = null
)

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as ClaridadApp).repository

    val notes: StateFlow<List<NoteEntity>> = repo.notes.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val geminiConfigured: Boolean = repo.gemini.isConfigured()

    private val _selectedNote = MutableStateFlow<NoteEntity?>(null)
    val selectedNote: StateFlow<NoteEntity?> = _selectedNote.asStateFlow()

    private val _preview = MutableStateFlow(PreviewState())
    val preview: StateFlow<PreviewState> = _preview.asStateFlow()

    private val _notice = MutableStateFlow<StatusNotice?>(null)
    val notice: StateFlow<StatusNotice?> = _notice.asStateFlow()

    private val _quickBusy = MutableStateFlow<QuickAiAction?>(null)
    val quickBusy: StateFlow<QuickAiAction?> = _quickBusy.asStateFlow()

    private val _semanticMatches = MutableStateFlow<List<SemanticSearchMatch>?>(null)
    val semanticMatches: StateFlow<List<SemanticSearchMatch>?> = _semanticMatches.asStateFlow()

    private val _searchBusy = MutableStateFlow(false)
    val searchBusy: StateFlow<Boolean> = _searchBusy.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _chatBusy = MutableStateFlow(false)
    val chatBusy: StateFlow<Boolean> = _chatBusy.asStateFlow()

    init {
        runStorageOp("init") {
            repo.purgeExpiredTrash()
            repo.seedIfEmpty()
        }
    }

    private fun runStorageOp(action: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { err ->
                AppLogger.e(TAG, "Storage operation failed: $action", err)
                _notice.value = StatusNotice(
                    if (err is SQLiteFullException) {
                        "Almacenamiento insuficiente en el teléfono. Libera espacio para guardar cambios."
                    } else {
                        "No se pudo guardar el cambio: ${err.message ?: "error de almacenamiento"}"
                    }
                )
            }
        }
    }

    fun clearStatus() {
        _notice.value = null
    }

    fun postMessage(msg: String) {
        _notice.value = StatusNotice(msg)
    }

    fun openNote(note: NoteEntity) {
        if (note.deletedAtMs != null) {
            postMessage("Restaura la nota desde la Papelera para editarla.")
            return
        }
        _selectedNote.value = note
    }

    fun openNoteById(noteId: String) {
        runStorageOp("openById") {
            val found = repo.getById(noteId) ?: return@runStorageOp
            if (found.deletedAtMs != null) {
                postMessage("Esta nota está en la Papelera.")
            } else {
                _selectedNote.value = found
            }
        }
    }

    fun closeEditor() {
        _selectedNote.value = null
    }

    fun createNewNote(withReminderInOneHour: Boolean = false) {
        val now = System.currentTimeMillis()
        val due = if (withReminderInOneHour) now + ReminderEngine.ONE_HOUR_MS else null
        val note = NoteEntity(
            id = "note-${UUID.randomUUID().toString().replace("-", "").take(16)}",
            title = "",
            content = "",
            category = "General",
            reminderDueAtMs = due,
            reminderAnchorAtMs = due,
            createdAtMs = now,
            updatedAtMs = now
        )
        _selectedNote.value = note
        runStorageOp("create") { repo.save(note) }
    }

    fun createNoteFromIncomingText(title: String, content: String, autoAnalyze: Boolean = false) {
        val cleanContent = content.trim().take(20000)
        if (cleanContent.isEmpty()) return
        val now = System.currentTimeMillis()
        val note = NoteEntity(
            id = "note-${UUID.randomUUID().toString().replace("-", "").take(16)}",
            title = title.trim().take(160),
            content = cleanContent,
            category = "General",
            createdAtMs = now,
            updatedAtMs = now
        )
        _selectedNote.value = note
        runStorageOp("createIncoming") { repo.save(note) }
        AppLogger.i("VM", "createNoteFromIncomingText contentLen=${cleanContent.length} autoAnalyze=$autoAnalyze")
        if (autoAnalyze && geminiConfigured) {
            analyzeCurrentNote()
        }
    }

    fun appendDictatedText(spoken: String) {
        val clean = spoken.trim()
        if (clean.isEmpty()) return
        updateDraft { current ->
            val joined = if (current.content.isBlank()) clean else "${current.content.trimEnd()}\n$clean"
            current.copy(content = joined.take(20000))
        }
        postMessage("Texto dictado añadido")
    }

    fun updateDraft(transform: (NoteEntity) -> NoteEntity) {
        val current = _selectedNote.value ?: return
        val updated = transform(current).copy(updatedAtMs = System.currentTimeMillis())
        _selectedNote.value = updated
        runStorageOp("update") { repo.save(updated) }
    }

    fun setReminder(dueAtMs: Long, repeatRaw: String) {
        updateDraft { ReminderEngine.setCustomReminder(it, dueAtMs, repeatRaw) }
    }

    fun setReminderRepeat(repeatRaw: String) {
        updateDraft { current ->
            val due = current.reminderDueAtMs ?: return@updateDraft current
            current.copy(
                reminderRepeat = repeatRaw,
                reminderAnchorAtMs = current.reminderAnchorAtMs ?: due
            )
        }
    }

    fun clearReminder() {
        updateDraft { ReminderEngine.clearReminder(it) }
    }

    fun deleteNote(noteId: String) {
        runStorageOp("trash") {
            repo.moveToTrash(noteId)
            if (_selectedNote.value?.id == noteId) _selectedNote.value = null
            _notice.value = StatusNotice(
                message = "Nota movida a la papelera",
                undoLabel = "Deshacer",
                onUndo = { restoreFromTrash(noteId, silentIfMissing = true) }
            )
        }
    }

    fun restoreFromTrash(noteId: String, silentIfMissing: Boolean = false) {
        runStorageOp("restore") {
            val restored = repo.restoreFromTrash(noteId)
            if (restored != null) {
                postMessage("Nota restaurada")
            } else if (!silentIfMissing) {
                postMessage("No se encontró la nota en la papelera")
            }
        }
    }

    fun deletePermanently(noteId: String) {
        runStorageOp("deletePerm") {
            repo.deletePermanently(noteId)
            if (_selectedNote.value?.id == noteId) _selectedNote.value = null
            postMessage("Nota eliminada definitivamente")
        }
    }

    fun emptyTrash() {
        runStorageOp("emptyTrash") {
            val removed = repo.emptyTrash()
            postMessage(if (removed > 0) "Papelera vaciada ($removed)" else "La papelera ya está vacía")
        }
    }

    fun toggleArchive(note: NoteEntity) {
        val nextArchived = !note.archived
        val updated = note.copy(archived = nextArchived, updatedAtMs = System.currentTimeMillis())
        if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
        runStorageOp("archive") {
            repo.save(updated)
            _notice.value = StatusNotice(
                message = if (nextArchived) "Nota archivada" else "Nota restaurada",
                undoLabel = "Deshacer",
                onUndo = {
                    val reverted = updated.copy(archived = !nextArchived, updatedAtMs = System.currentTimeMillis())
                    if (_selectedNote.value?.id == reverted.id) _selectedNote.value = reverted
                    runStorageOp("undoArchive") { repo.save(reverted) }
                }
            )
        }
    }

    fun toggleReminderCompleted(note: NoteEntity) {
        runStorageOp("toggleReminder") {
            val nowMs = System.currentTimeMillis()
            val updated = if (note.reminderRepeat != "none") {
                ReminderEngine.onComplete(note = note, nowMs = nowMs)
            } else {
                note.copy(reminderCompleted = !note.reminderCompleted, updatedAtMs = nowMs)
            }
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            if (note.reminderRepeat != "none") {
                postMessage("Siguiente recordatorio programado")
            }
        }
    }

    fun snoozeReminderOneHour(note: NoteEntity) {
        runStorageOp("snooze1h") {
            val updated = ReminderEngine.onSnoozeOneHour(note = note, nowMs = System.currentTimeMillis())
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            postMessage("Recordatorio pospuesto 1 hora (horario original conservado)")
        }
    }

    fun snoozeReminderTomorrow(note: NoteEntity) {
        runStorageOp("snoozeTomorrow") {
            val updated = ReminderEngine.onSnoozeTomorrow(note = note, nowMs = System.currentTimeMillis())
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            postMessage("Recordatorio pospuesto a mañana 09:00")
        }
    }

    fun analyzeCurrentNote() {
        val note = _selectedNote.value ?: return
        if (note.content.isBlank()) return
        _preview.value = PreviewState(open = true, loading = true)
        viewModelScope.launch {
            val categories = notes.value.filter { !it.archived && it.deletedAtMs == null }.map { it.category }.distinct()
            runCatching {
                repo.gemini.analyzeNote(note.title, note.content, categories)
            }.onSuccess { result ->
                AppLogger.i("VM", "analyzeCurrentNote ok hasReminder=${result.detectedReminder.hasReminder} repeat=${result.detectedReminder.repeat} tasks=${result.tasks.size}")
                _preview.value = PreviewState(open = true, loading = false, result = result)
            }.onFailure { err ->
                AppLogger.e(TAG, "AI analysis failed", err)
                _preview.value = PreviewState(
                    open = true,
                    loading = false,
                    error = GeminiResponseParser.mapNetworkError(err)
                )
            }
        }
    }

    fun dismissPreview() {
        _preview.value = PreviewState()
    }

    fun applyPreview(
        applyTitle: Boolean,
        applyContent: Boolean,
        applyCategory: Boolean,
        applySummary: Boolean,
        applyTasks: Boolean,
        applyIdeas: Boolean,
        applyReminder: Boolean
    ) {
        val result = _preview.value.result ?: return
        updateDraft { note ->
            val mergedTasks = if (applyTasks && result.tasks.isNotEmpty()) {
                val existing = note.tasks.map { it.text.trim().lowercase() }.toSet()
                val added = result.tasks
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it.lowercase() !in existing }
                    .distinctBy { it.lowercase() }
                    .map { NoteTask(UUID.randomUUID().toString(), it, false) }
                note.tasks + added
            } else note.tasks

            val detectedMs = if (applyReminder && result.detectedReminder.hasReminder && result.detectedReminder.dueAt.isNotBlank()) {
                runCatching { Instant.parse(result.detectedReminder.dueAt).toEpochMilli() }.getOrNull()
            } else null

            val withContent = note.copy(
                title = if (applyTitle && result.suggestedTitle.isNotBlank()) result.suggestedTitle else note.title,
                originalContent = if (applyContent && note.originalContent == null) note.content else note.originalContent,
                content = if (applyContent && result.formattedContent.isNotBlank()) result.formattedContent else note.content,
                category = if (applyCategory && result.category.isNotBlank()) result.category else note.category,
                tags = if (applyCategory && result.tags.isNotEmpty()) result.tags.take(10) else note.tags,
                summary = if (applySummary && result.summary.isNotBlank()) result.summary else note.summary,
                tasks = mergedTasks.take(30),
                ideas = if (applyIdeas && result.ideas.isNotEmpty()) result.ideas.take(8) else note.ideas,
                aiEnhanced = true
            )

            if (detectedMs != null) {
                val detectedRepeat = RepeatOption.fromValue(result.detectedReminder.repeat)
                val targetRepeat = if (detectedRepeat != RepeatOption.NONE) detectedRepeat.value else withContent.reminderRepeat
                ReminderEngine.setCustomReminder(withContent, detectedMs, targetRepeat)
            } else {
                withContent
            }
        }
        _preview.value = PreviewState()
        postMessage("Cambios de IA aplicados")
    }

    fun runQuickAction(action: QuickAiAction) {
        val note = _selectedNote.value ?: return
        if (note.content.isBlank() || _quickBusy.value != null) return
        _quickBusy.value = action
        viewModelScope.launch {
            runCatching {
                repo.gemini.quickAction(action, note.title, note.content)
            }.onSuccess { res ->
                updateDraft { current ->
                    when (action) {
                        QuickAiAction.FIX_SPELLING, QuickAiAction.STRUCTURE -> current.copy(
                            originalContent = current.originalContent ?: current.content,
                            content = res.formattedContent.ifBlank { current.content },
                            aiEnhanced = true
                        )
                        QuickAiAction.SUMMARIZE -> current.copy(
                            summary = res.summary.ifBlank { current.summary },
                            aiEnhanced = true
                        )
                        QuickAiAction.GENERATE_IDEAS -> current.copy(
                            ideas = res.ideas.ifEmpty { current.ideas }.take(8),
                            aiEnhanced = true
                        )
                        QuickAiAction.EXTRACT_TASKS -> {
                            val existing = current.tasks.map { it.text.trim().lowercase() }.toSet()
                            val added = res.tasks
                                .map { it.trim() }
                                .filter { it.isNotEmpty() && it.lowercase() !in existing }
                                .distinctBy { it.lowercase() }
                                .map { NoteTask(UUID.randomUUID().toString(), it, false) }
                            current.copy(tasks = (current.tasks + added).take(30), aiEnhanced = true)
                        }
                    }
                }
                postMessage("${action.label} completado")
            }.onFailure { err ->
                AppLogger.e(TAG, "AI quick action failed: $action", err)
                postMessage(GeminiResponseParser.mapNetworkError(err))
            }
            _quickBusy.value = null
        }
    }

    fun runSemanticSearch(query: String) {
        if (query.isBlank() || _searchBusy.value) return
        _searchBusy.value = true
        viewModelScope.launch {
            runCatching {
                repo.gemini.semanticSearch(query, notes.value.filter { !it.archived && it.deletedAtMs == null })
            }.onSuccess { matches ->
                _semanticMatches.value = matches
                AppLogger.i("VM", "semanticSearch ok matches=${matches.size}")
                if (matches.isEmpty()) {
                    postMessage("No se encontraron notas relacionadas.")
                }
            }.onFailure { err ->
                AppLogger.e(TAG, "AI semantic search failed", err)
                postMessage(GeminiResponseParser.mapNetworkError(err))
            }
            _searchBusy.value = false
        }
    }

    fun clearSemanticSearch() {
        _semanticMatches.value = null
    }

    fun sendChatMessage(message: String) {
        if (message.isBlank() || _chatBusy.value) return
        val userMsg = ChatMessage(UUID.randomUUID().toString(), isUser = true, text = message.trim())
        val nextHistory = _chatMessages.value + userMsg
        _chatMessages.value = nextHistory
        _chatBusy.value = true
        viewModelScope.launch {
            runCatching {
                repo.gemini.chatWithNotes(message.trim(), nextHistory, notes.value)
            }.onSuccess { reply ->
                _chatMessages.value = _chatMessages.value + ChatMessage(
                    UUID.randomUUID().toString(),
                    isUser = false,
                    text = reply
                )
            }.onFailure { err ->
                AppLogger.e(TAG, "AI chat failed", err)
                postMessage(GeminiResponseParser.mapNetworkError(err))
            }
            _chatBusy.value = false
        }
    }

    fun clearChat() {
        _chatMessages.value = emptyList()
    }

    fun saveTextAsNote(text: String) {
        val clean = stripNoteCitationTokens(text)
        val now = System.currentTimeMillis()
        val note = NoteEntity(
            id = "note-${UUID.randomUUID().toString().replace("-", "").take(16)}",
            title = "Nota desde Chat IA",
            content = clean,
            category = "Ideas",
            aiEnhanced = true,
            createdAtMs = now,
            updatedAtMs = now
        )
        _selectedNote.value = note
        runStorageOp("saveChatNote") { repo.save(note) }
    }

    fun appendTasksToNote(noteId: String, incomingTasks: List<String>) {
        if (incomingTasks.isEmpty()) return
        runStorageOp("appendChatTasks") {
            val target = repo.getById(noteId) ?: return@runStorageOp
            val existing = target.tasks.map { it.text.trim().lowercase() }.toSet()
            val added = incomingTasks
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.lowercase() !in existing }
                .distinctBy { it.lowercase() }
                .map { NoteTask(UUID.randomUUID().toString(), it, false) }
            if (added.isEmpty()) {
                postMessage("Esas tareas ya estaban en la nota.")
                return@runStorageOp
            }
            val updated = target.copy(
                tasks = (target.tasks + added).take(30),
                updatedAtMs = System.currentTimeMillis()
            )
            repo.save(updated)
            if (_selectedNote.value?.id == updated.id) _selectedNote.value = updated
            postMessage("${added.size} tarea(s) añadida(s) a «${updated.title.ifBlank { "Nota" }}»")
        }
    }

    suspend fun buildBackupJson(): String = repo.exportBackupJson()

    fun importBackupJson(rawJson: String, replaceAll: Boolean) {
        viewModelScope.launch {
            runCatching {
                repo.importBackupJson(rawJson, replaceAll)
            }.onSuccess { summary ->
                _selectedNote.value = null
                postMessage(
                    if (replaceAll) {
                        "Copia restaurada: ${summary.importedOrUpdated} notas."
                    } else {
                        "Copia importada: ${summary.importedOrUpdated} nuevas/actualizadas, ${summary.keptExisting} conservadas."
                    }
                )
            }.onFailure { err ->
                AppLogger.e(TAG, "Backup import failed", err)
                postMessage(
                    if (err is SQLiteFullException) {
                        "Almacenamiento insuficiente para restaurar la copia."
                    } else {
                        err.message ?: "No se pudo importar la copia de seguridad."
                    }
                )
            }
        }
    }

    private companion object {
        const val TAG = "ClaridadVM"
    }
}
