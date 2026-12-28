package com.claridad.notes.data.model

import kotlinx.serialization.Serializable

@Serializable
data class NoteTask(
    val id: String,
    val text: String,
    val done: Boolean = false
)

@Serializable
data class SpellingFix(
    val before: String = "",
    val after: String = ""
)

@Serializable
data class DetectedReminder(
    val hasReminder: Boolean = false,
    val dueAt: String = "",
    val reason: String = "",
    val repeat: String = "none"
)

@Serializable
data class AiAnalysisResult(
    val suggestedTitle: String = "",
    val formattedContent: String = "",
    val category: String = "General",
    val tags: List<String> = emptyList(),
    val summary: String = "",
    val tasks: List<String> = emptyList(),
    val ideas: List<String> = emptyList(),
    val spellingFixes: List<SpellingFix> = emptyList(),
    val detectedReminder: DetectedReminder = DetectedReminder()
)

@Serializable
data class SemanticSearchMatch(
    val noteId: String = "",
    val reason: String = ""
)

@Serializable
data class SemanticSearchResponse(
    val matches: List<SemanticSearchMatch> = emptyList()
)

@Serializable
data class QuickActionResponse(
    val formattedContent: String = "",
    val summary: String = "",
    val ideas: List<String> = emptyList(),
    val tasks: List<String> = emptyList(),
    val spellingFixes: List<SpellingFix> = emptyList()
)

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String
)

enum class RepeatOption(val value: String, val label: String) {
    NONE("none", "Una vez"),
    DAILY("daily", "Diario"),
    WEEKLY("weekly", "Semanal"),
    MONTHLY("monthly", "Mensual");

    companion object {
        fun fromValue(raw: String): RepeatOption =
            entries.firstOrNull { it.value == raw } ?: NONE
    }
}

enum class QuickAiAction(val label: String) {
    FIX_SPELLING("Corregir ortografía"),
    STRUCTURE("Ordenar texto"),
    SUMMARIZE("Resumir"),
    GENERATE_IDEAS("Dar ideas"),
    EXTRACT_TASKS("Sacar tareas")
}
