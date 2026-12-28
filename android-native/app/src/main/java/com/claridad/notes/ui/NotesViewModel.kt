package com.claridad.notes.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.claridad.notes.ClaridadApp
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.SemanticSearchMatch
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
        viewModelScope.launch { repo.seedIfEmpty() }
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    fun openNote(note: NoteEntity) {
        _selectedNote.value = note
    }

    fun openNoteById(noteId: String) {
        viewModelScope.launch {
            repo.getById(noteId)?.let { _selectedNote.value = it }
        }
    }

    fun closeEditor() {
        _selectedNote.value = null
    }

    fun createNewNote(withReminderInOneHour: Boolean = false) {
        val now = System.currentTimeMillis()
        val note = NoteEntity(
            id = "note-${UUID.randomUUID().toString().replace("-", "").take(16)}",
            title = "",
            content = "",
            category = "General",
            reminderDueAtMs = if (withReminderInOneHour) now + 3_600_000L else null,
            createdAtMs = now,
            updatedAtMs = now
        )
        _selectedNote.value = note
        viewModelScope.launch { repo.save(note) }
    }

    fun updateDraft(transform: (NoteEntity) -> NoteEntity) {
        val current = _selectedNote.value ?: return
        val updated = transform(current).copy(updatedAtMs = System.currentTimeMillis())
        _selectedNote.value = updated
        viewModelScope.launch { repo.save(updated) }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            repo.delete(noteId)
            if (_selectedNote.value?.id == noteId) _selectedNote.value = null
            _statusMessage.value = "Nota eliminada"
        }
    }

    fun toggleReminderCompleted(note: NoteEntity) {
        viewModelScope.launch {
            val updated = note.copy(reminderCompleted = !note.reminderCompleted)
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
        }
    }

    fun snoozeReminderOneHour(note: NoteEntity) {
        viewModelScope.launch {
            val updated = note.copy(
                reminderDueAtMs = System.currentTimeMillis() + 3_600_000L,
                reminderCompleted = false
            )
            repo.save(updated)
            if (_selectedNote.value?.id == note.id) _selectedNote.value = updated
            _statusMessage.value = "Recordatorio pospuesto 1 hora"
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
                _preview.value = PreviewState(
                    open = true,
                    loading = false,
                    error = err.message ?: "Error al analizar la nota"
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
                val existing = note.tasks.map { it.text.lowercase() }.toSet()
                val added = result.tasks
                    .filter { it.lowercase() !in existing }
                    .map { NoteTask(UUID.randomUUID().toString(), it, false) }
                note.tasks + added
            } else note.tasks

            val detectedMs = if (applyReminder && result.detectedReminder.hasReminder && result.detectedReminder.dueAt.isNotBlank()) {
                runCatching { Instant.parse(result.detectedReminder.dueAt).toEpochMilli() }.getOrNull()
            } else null

            note.copy(
                title = if (applyTitle && result.suggestedTitle.isNotBlank()) result.suggestedTitle else note.title,
                originalContent = if (applyContent && note.originalContent == null) note.content else note.originalContent,
                content = if (applyContent && result.formattedContent.isNotBlank()) result.formattedContent else note.content,
                category = if (applyCategory && result.category.isNotBlank()) result.category else note.category,
                tags = if (applyCategory && result.tags.isNotEmpty()) result.tags.take(10) else note.tags,
                summary = if (applySummary && result.summary.isNotBlank()) result.summary else note.summary,
                tasks = mergedTasks.take(30),
                ideas = if (applyIdeas && result.ideas.isNotEmpty()) result.ideas.take(8) else note.ideas,
                reminderDueAtMs = detectedMs ?: note.reminderDueAtMs,
                reminderCompleted = if (detectedMs != null) false else note.reminderCompleted,
                aiEnhanced = true
            )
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
                            val existing = current.tasks.map { it.text.lowercase() }.toSet()
                            val added = res.tasks.filter { it.lowercase() !in existing }
                                .map { NoteTask(UUID.randomUUID().toString(), it, false) }
                            current.copy(tasks = (current.tasks + added).take(30), aiEnhanced = true)
                        }
                    }
                }
                _statusMessage.value = "${action.label} completado"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Error de IA"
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
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Error en búsqueda IA"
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
                _statusMessage.value = err.message ?: "Error en el chat IA"
            }
            _chatBusy.value = false
        }
    }

    fun saveTextAsNote(text: String) {
        val now = System.currentTimeMillis()
        val note = NoteEntity(
            id = "note-${UUID.randomUUID().toString().replace("-", "").take(16)}",
            title = "Nota desde Chat IA",
            content = text,
            category = "Ideas",
            aiEnhanced = true,
            createdAtMs = now,
            updatedAtMs = now
        )
        _selectedNote.value = note
        viewModelScope.launch { repo.save(note) }
    }
}
