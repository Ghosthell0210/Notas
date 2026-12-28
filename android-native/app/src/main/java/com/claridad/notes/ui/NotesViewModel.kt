package com.claridad.notes.ui

import android.app.Application
import android.database.sqlite.SQLiteFullException
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.claridad.notes.ClaridadApp
import com.claridad.notes.data.ai.GeminiResponseParser
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.QuickAiAction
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

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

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
        runStorageOp("seed") { repo.seedIfEmpty() }
    }

    private fun runStorageOp(action: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { err ->
                Log.w(TAG, "Storage operation failed: $action", err)
                _statusMessage.value = if (err is SQLiteFullException) {
                    "Almacenamiento insuficiente en el teléfono. Libera espacio para guardar cambios."
                } else {
                    "No se pudo guardar el cambio: ${err.message ?: "error de almacenamiento"}"
                }
            }
        }
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    fun postMessage(msg: String) {
        _statusMessage.value = msg
    }

    fun openNote(note: NoteEntity) {
        _selectedNote.value = note
    }

    fun openNoteById(noteId: String) {
        runStorageOp("openById") {
            repo.getById(noteId)?.let { _selectedNote.value = it }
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
        runStorageOp("delete") {
            repo.delete(noteId)
            if (_selectedNote.value?.id == noteId) _selectedNote.value = null
            _statusMessage.value = "Nota eliminada"
        }
    }

    fun toggleArchive(note: NoteEntity) {
        val updated = note.copy(archived = !note.archived, updatedAtMs = System.currentTimeMillis())
        if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
        runStorageOp("archive") {
            repo.save(updated)
            _statusMessage.value = if (updated.archived) "Nota archivada" else "Nota restaurada"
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
                _statusMessage.value = "Siguiente recordatorio programado"
            }
        }
    }

    fun snoozeReminderOneHour(note: NoteEntity) {
        runStorageOp("snooze1h") {
            val updated = ReminderEngine.onSnoozeOneHour(note = note, nowMs = System.currentTimeMillis())
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            _statusMessage.value = "Recordatorio pospuesto 1 hora (horario original conservado)"
        }
    }

    fun snoozeReminderTomorrow(note: NoteEntity) {
        runStorageOp("snoozeTomorrow") {
            val updated = ReminderEngine.onSnoozeTomorrow(note = note, nowMs = System.currentTimeMillis())
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            _statusMessage.value = "Recordatorio pospuesto a mañana 09:00"
        }
    }

    fun analyzeCurrentNote() {
        val note = _selectedNote.value ?: return
        if (note.content.isBlank()) return
        _preview.value = PreviewState(open = true, loading = true)
        viewModelScope.launch {
            val categories = notes.value.filter { !it.archived }.map { it.category }.distinct()
            runCatching {
                repo.gemini.analyzeNote(note.title, note.content, categories)
            }.onSuccess { result ->
                _preview.value = PreviewState(open = true, loading = false, result = result)
            }.onFailure { err ->
                Log.w(TAG, "AI analysis failed", err)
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
                ReminderEngine.setCustomReminder(withContent, detectedMs, withContent.reminderRepeat)
            } else {
                withContent
            }
        }
        _preview.value = PreviewState()
        _statusMessage.value = "Cambios de IA aplicados"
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
                _statusMessage.value = "${action.label} completado"
            }.onFailure { err ->
                Log.w(TAG, "AI quick action failed: $action", err)
                _statusMessage.value = GeminiResponseParser.mapNetworkError(err)
            }
            _quickBusy.value = null
        }
    }

    fun runSemanticSearch(query: String) {
        if (query.isBlank() || _searchBusy.value) return
        _searchBusy.value = true
        viewModelScope.launch {
            runCatching {
                repo.gemini.semanticSearch(query, notes.value.filter { !it.archived })
            }.onSuccess { matches ->
                _semanticMatches.value = matches
                if (matches.isEmpty()) {
                    _statusMessage.value = "No se encontraron notas relacionadas."
                }
            }.onFailure { err ->
                Log.w(TAG, "AI semantic search failed", err)
                _statusMessage.value = GeminiResponseParser.mapNetworkError(err)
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
                Log.w(TAG, "AI chat failed", err)
                _statusMessage.value = GeminiResponseParser.mapNetworkError(err)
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

    suspend fun buildBackupJson(): String = repo.exportBackupJson()

    fun importBackupJson(rawJson: String, replaceAll: Boolean) {
        viewModelScope.launch {
            runCatching {
                repo.importBackupJson(rawJson, replaceAll)
            }.onSuccess { summary ->
                _selectedNote.value = null
                _statusMessage.value = if (replaceAll) {
                    "Copia restaurada: ${summary.importedOrUpdated} notas."
                } else {
                    "Copia importada: ${summary.importedOrUpdated} nuevas/actualizadas, ${summary.keptExisting} conservadas."
                }
            }.onFailure { err ->
                Log.w(TAG, "Backup import failed", err)
                _statusMessage.value = if (err is SQLiteFullException) {
                    "Almacenamiento insuficiente para restaurar la copia."
                } else {
                    err.message ?: "No se pudo importar la copia de seguridad."
                }
            }
        }
    }

    private companion object {
        const val TAG = "ClaridadVM"
    }
}
