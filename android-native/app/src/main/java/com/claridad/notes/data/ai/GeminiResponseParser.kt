package com.claridad.notes.data.ai

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.QuickActionResponse
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.data.model.SemanticSearchResponse
import com.claridad.notes.reminders.ReminderEngine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
     * Maps HTTP status codes from Gemini into safe, clear Spanish messages
     * without leaking raw server payloads or credentials.
     */
    fun mapHttpError(statusCode: Int): String = when (statusCode) {
        400 -> "La solicitud a Gemini no pudo procesarse (400). Intenta acortar o simplificar la nota."
        401, 403 -> "La clave GEMINI_API_KEY no es válida o no tiene permisos ($statusCode)."
        404 -> "El modelo configurado en el APK no está disponible ($statusCode)."
        429 -> "Se alcanzó el límite de solicitudes de Gemini (429). Espera unos segundos e inténtalo de nuevo."
        in 500..599 -> "Gemini no está disponible temporalmente ($statusCode). Tus notas siguen seguras en el teléfono."
        else -> "Error al comunicarse con Gemini (HTTP $statusCode)."
    }

    /**
     * Maps network, timeout, and serialization failures into friendly Spanish messages.
     */
    fun mapNetworkError(error: Throwable): String = when (error) {
        is UnknownHostException, is ConnectException ->
            "Sin conexión a Internet. Tus notas y recordatorios siguen funcionando en local."
        is SocketTimeoutException, is InterruptedIOException ->
            "Gemini tardó demasiado en responder. Inténtalo de nuevo en un momento."
        is SerializationException ->
            "Gemini devolvió una respuesta con formato inesperado. Inténtalo de nuevo."
        else ->
            error.message?.takeIf { it.isNotBlank() }
                ?: "No se pudo completar la operación con Gemini."
    }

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
        val activeNotes = notes.filter { !it.archived && it.deletedAtMs == null }
        if (activeNotes.isEmpty()) {
            return "(No hay notas guardadas todavía.)"
        }

        return activeNotes.take(maxNotes).joinToString("\n\n---\n\n") { n ->
            val tasksText = if (n.tasks.isNotEmpty()) {
                "\nTareas: " + n.tasks.joinToString(" | ") { "${if (it.done) "[x]" else "[ ]"} ${it.text}" }
            } else ""

            val anchorMs = n.reminderAnchorAtMs
            val remText = n.reminderDueAtMs?.let { dueMs ->
                val localDue = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dueMs), zoneId)
                    .format(localDateTimeFormatter)
                val status = if (n.reminderCompleted) "completado" else "pendiente"
                val repeat = RepeatOption.fromValue(n.reminderRepeat)
                val anchorHint = if (anchorMs != null && ReminderEngine.isSnoozed(n, zoneId)) {
                    val localAnchor = ZonedDateTime.ofInstant(Instant.ofEpochMilli(anchorMs), zoneId)
                        .format(localDateTimeFormatter)
                    ", pospuesto; horario original: $localAnchor"
                } else ""
                "\nRecordatorio: $localDue ($status, repite: ${repeat.label}$anchorHint)"
            } ?: ""

            "[ID:${n.id}] \"${n.title.ifBlank { "Sin título" }}\" (${n.category})\n${n.content.take(750)}$tasksText$remText"
        }
    }

    /**
     * Returns true when a failed Gemini HTTP status is transient and worth retrying on a faster fallback model.
     */
    fun shouldRetryHttpStatus(code: Int): Boolean =
        code == 429 || code == 500 || code == 502 || code == 503 || code == 504

    /**
     * Returns true when a thrown exception represents a timeout worth retrying on a faster fallback model.
     */
    fun shouldRetryThrowable(err: Throwable): Boolean =
        err is java.net.SocketTimeoutException || err.cause is java.net.SocketTimeoutException
}
