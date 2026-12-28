package com.claridad.notes.data.ai

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.QuickActionResponse
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.data.model.SemanticSearchResponse
import com.claridad.notes.reminders.ReminderEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Pure JVM parsing and context-building helpers for Gemini Interactions API responses.
 * Kept free of Android/OkHttp dependencies so all edge cases are unit-testable.
 */
object GeminiResponseParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val fencedBlockRegex = Regex("""```(?:[a-zA-Z]+)?\s*([\s\S]*?)```""")
    private val localDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /**
     * Strips Markdown code fences (any casing) or leading/trailing prose around a JSON object.
     */
    fun cleanJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed

        val fencedMatch = fencedBlockRegex.find(trimmed)
        if (fencedMatch != null) {
            return fencedMatch.groupValues[1].trim()
        }

        val firstBrace = trimmed.indexOf('{')
        val lastBrace = trimmed.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return trimmed.substring(firstBrace, lastBrace + 1).trim()
        }
        return trimmed
    }

    /**
     * Extracts model text from a raw Gemini Interactions API JSON body.
     * Safely tolerates malformed or unexpected JSON shapes without throwing ClassCastException.
     */
    fun extractInteractionText(rawBody: String): String? {
        val root = runCatching { json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()
            ?: return null

        val directText = (root["output_text"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?.takeIf { it.isNotBlank() }
        if (directText != null) return directText

        return extractTrailingText(root)
    }

    fun extractTrailingText(root: JsonObject): String? {
        val steps = root["steps"] as? JsonArray ?: return null
        for (step in steps.reversed()) {
            val obj = step as? JsonObject ?: continue
            val stepType = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (stepType != "model_output") continue
            val content = obj["content"] as? JsonArray ?: continue
            val text = content.mapNotNull { item ->
                val c = item as? JsonObject ?: return@mapNotNull null
                val type = (c["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (type == "text") {
                    (c["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                } else {
                    null
                }
            }.joinToString("")
            if (text.isNotBlank()) return text
        }
        return null
    }

    fun parseAnalysisResult(raw: String): AiAnalysisResult =
        json.decodeFromString(cleanJson(raw))

    fun parseQuickActionResponse(raw: String): QuickActionResponse =
        json.decodeFromString(cleanJson(raw))

    /**
     * Parses semantic search JSON, removes IDs not belonging to the user's notes,
     * and deduplicates repeated note IDs while preserving relevance ordering.
     */
    fun parseSemanticSearchMatches(raw: String, validIds: Set<String>): List<SemanticSearchMatch> {
        val parsed = json.decodeFromString<SemanticSearchResponse>(cleanJson(raw))
        return parsed.matches
            .filter { it.noteId in validIds }
            .distinctBy { it.noteId }
    }

    /**
     * Builds the prompt catalog of active (non-archived) notes for AI chat.
     * Formats reminders in the user's local timezone and includes the original schedule
     * if a repeating reminder is currently snoozed.
     */
    fun buildChatNotesContext(
        notes: List<NoteEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxNotes: Int = 60
    ): String {
        val activeNotes = notes.filter { !it.archived }
        if (activeNotes.isEmpty()) {
            return "(No hay notas guardadas todavía.)"
        }

        return activeNotes.take(maxNotes).joinToString("\n\n---\n\n") { n ->
            val tasksText = if (n.tasks.isNotEmpty()) {
                "\nTareas: " + n.tasks.joinToString(" | ") { "${if (it.done) "[x]" else "[ ]"} ${it.text}" }
            } else ""

            val remText = n.reminderDueAtMs?.let { dueMs ->
                val localDue = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dueMs), zoneId)
                    .format(localDateTimeFormatter)
                val status = if (n.reminderCompleted) "completado" else "pendiente"
                val repeat = RepeatOption.fromValue(n.reminderRepeat)
                val anchorHint = if (n.reminderAnchorAtMs != null && ReminderEngine.isSnoozed(n, zoneId)) {
                    val localAnchor = ZonedDateTime.ofInstant(Instant.ofEpochMilli(n.reminderAnchorAtMs), zoneId)
                        .format(localDateTimeFormatter)
                    ", pospuesto; horario original: $localAnchor"
                } else ""
                "\nRecordatorio: $localDue ($status, repite: ${repeat.label}$anchorHint)"
            } ?: ""

            "[ID:${n.id}] \"${n.title.ifBlank { "Sin título" }}\" (${n.category})\n${n.content.take(750)}$tasksText$remText"
        }
    }
}
