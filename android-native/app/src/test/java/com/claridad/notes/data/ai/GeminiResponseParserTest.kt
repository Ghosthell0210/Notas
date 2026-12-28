package com.claridad.notes.data.ai

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.reminders.ReminderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class GeminiResponseParserTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun cleanJson_stripsMarkdownFencesAnyCaseAndSurroundingProse() {
        val fenced = """
            ```JSON
            {"suggestedTitle": "Dentista"}
            ```
            Espero que te sea útil.
        """.trimIndent()
        assertEquals("""{"suggestedTitle": "Dentista"}""", GeminiResponseParser.cleanJson(fenced))

        val prose = """Aquí tienes el resultado: {"ok": true} ¡Listo!"""
        assertEquals("""{"ok": true}""", GeminiResponseParser.cleanJson(prose))

        assertEquals("", GeminiResponseParser.cleanJson("   "))
    }

    @Test
    fun extractInteractionText_prefersDirectOutputText() {
        val body = """
            {
              "output_text": "Respuesta directa [[nota:n1]]",
              "steps": []
            }
        """.trimIndent()
        assertEquals("Respuesta directa [[nota:n1]]", GeminiResponseParser.extractInteractionText(body))
    }

    @Test
    fun extractInteractionText_fallsBackToLastModelOutputStep() {
        val body = """
            {
              "output_text": "   ",
              "steps": [
                {"type": "model_output", "content": [{"type": "text", "text": "Primera"}]},
                {"type": "thought", "content": [{"type": "text", "text": "Razonamiento interno"}]},
                {"type": "model_output", "content": [
                  {"type": "text", "text": "Hola "},
                  {"type": "image", "url": "ignored"},
                  {"type": "text", "text": "mundo"}
                ]}
              ]
            }
        """.trimIndent()
        assertEquals("Hola mundo", GeminiResponseParser.extractInteractionText(body))
    }

    @Test
    fun extractInteractionText_handlesMalformedOrUnexpectedShapesSafely() {
        assertNull(GeminiResponseParser.extractInteractionText("not json"))
        assertNull(GeminiResponseParser.extractInteractionText("[]"))
        assertNull(GeminiResponseParser.extractInteractionText("""{"output_text": 42, "steps": "oops"}"""))
        assertNull(GeminiResponseParser.extractInteractionText("""{"steps": [123, {"type": "model_output", "content": "bad"}]}"""))
    }

    @Test
    fun parseAnalysisResult_parsesFullPayloadAndIgnoresUnknownKeys() {
        val raw = """
            ```json
            {
              "suggestedTitle": "Cita dentista",
              "formattedContent": "Llamar mañana al dentista a las 10:00.",
              "category": "Salud",
              "tags": ["salud", "cita"],
              "summary": "Llamar al dentista mañana.",
              "tasks": ["Confirmar seguro"],
              "ideas": ["Pedir revisión anual"],
              "spellingFixes": [{"before": "dentsta", "after": "dentista"}],
              "detectedReminder": {"hasReminder": true, "dueAt": "2026-12-28T09:00:00Z", "reason": "Menciona mañana a las 10"},
              "extraIgnored": 123
            }
            ```
        """.trimIndent()
        val parsed = GeminiResponseParser.parseAnalysisResult(raw)
        assertEquals("Cita dentista", parsed.suggestedTitle)
        assertEquals("Salud", parsed.category)
        assertEquals(1, parsed.spellingFixes.size)
        assertTrue(parsed.detectedReminder.hasReminder)
        assertEquals("2026-12-28T09:00:00Z", parsed.detectedReminder.dueAt)
    }

    @Test
    fun parseQuickActionResponse_defaultsMissingFields() {
        val parsed = GeminiResponseParser.parseQuickActionResponse("""{"summary": "Breve"}""")
        assertEquals("Breve", parsed.summary)
        assertTrue(parsed.tasks.isEmpty())
        assertTrue(parsed.ideas.isEmpty())
    }

    @Test
    fun parseSemanticSearchMatches_filtersUnknownAndDeduplicatesKeepingOrder() {
        val raw = """
            {
              "matches": [
                {"noteId": "n2", "reason": "Muy relevante"},
                {"noteId": "invented", "reason": "No existe"},
                {"noteId": "n1", "reason": "Relacionada"},
                {"noteId": "n2", "reason": "Duplicada"}
              ]
            }
        """.trimIndent()
        val result = GeminiResponseParser.parseSemanticSearchMatches(raw, validIds = setOf("n1", "n2"))
        assertEquals(listOf("n2", "n1"), result.map { it.noteId })
        assertEquals("Muy relevante", result[0].reason)
    }

    @Test
    fun buildChatNotesContext_handlesEmptyAndAllArchived() {
        assertEquals("(No hay notas guardadas todavía.)", GeminiResponseParser.buildChatNotesContext(emptyList(), madrid))
        val archivedOnly = listOf(NoteEntity(id = "a1", title = "Archivada", content = "x", archived = true))
        assertEquals("(No hay notas guardadas todavía.)", GeminiResponseParser.buildChatNotesContext(archivedOnly, madrid))
    }

    @Test
    fun buildChatNotesContext_formatsLocalReminderSnoozeAnchorTasksAndTruncates() {
        val anchorMs = ZonedDateTime.of(2026, 5, 10, 9, 0, 0, 0, madrid).toInstant().toEpochMilli()
        val snoozedDueMs = anchorMs + ReminderEngine.ONE_HOUR_MS
        val note = NoteEntity(
            id = "n1",
            title = "",
            content = "a".repeat(900),
            category = "Personal",
            tasks = listOf(NoteTask("t1", "Uno", done = true), NoteTask("t2", "Dos", done = false)),
            reminderDueAtMs = snoozedDueMs,
            reminderAnchorAtMs = anchorMs,
            reminderRepeat = "daily",
            reminderCompleted = false
        )

        val ctx = GeminiResponseParser.buildChatNotesContext(listOf(note), zoneId = madrid)
        assertTrue(ctx.contains("""[ID:n1] "Sin título" (Personal)"""))
        assertTrue(ctx.contains("[x] Uno | [ ] Dos"))
        assertTrue(ctx.contains("2026-05-10 10:00 (pendiente, repite: Diario, pospuesto; horario original: 2026-05-10 09:00)"))
        assertTrue(!ctx.contains("a".repeat(751)))
    }

    @Test
    fun mapHttpError_mapsStatusCodesToFriendlySpanishMessages() {
        assertTrue(GeminiResponseParser.mapHttpError(400).contains("400"))
        assertTrue(GeminiResponseParser.mapHttpError(401).contains("GEMINI_API_KEY"))
        assertTrue(GeminiResponseParser.mapHttpError(403).contains("GEMINI_API_KEY"))
        assertTrue(GeminiResponseParser.mapHttpError(404).contains("404"))
        assertTrue(GeminiResponseParser.mapHttpError(429).contains("límite"))
        assertTrue(GeminiResponseParser.mapHttpError(503).contains("503"))
    }

    @Test
    fun mapNetworkError_mapsOfflineTimeoutAndSerializationErrors() {
        assertTrue(GeminiResponseParser.mapNetworkError(java.net.UnknownHostException("host")).contains("Sin conexión"))
        assertTrue(GeminiResponseParser.mapNetworkError(java.net.ConnectException("refused")).contains("Sin conexión"))
        assertTrue(GeminiResponseParser.mapNetworkError(java.net.SocketTimeoutException("timeout")).contains("tardó demasiado"))
        assertTrue(
            GeminiResponseParser.mapNetworkError(kotlinx.serialization.SerializationException("bad"))
                .contains("formato inesperado")
        )
        assertEquals("Fallo concreto", GeminiResponseParser.mapNetworkError(IllegalStateException("Fallo concreto")))
    }

    @Test
    fun parseAnalysisResult_parsesDetectedReminderRepeatAndDefaultsToNone() {
        val withRepeat = """
            {
              "detectedReminder": {
                "hasReminder": true,
                "dueAt": "2026-12-28T09:00:00Z",
                "reason": "Cada semana",
                "repeat": "weekly"
              }
            }
        """.trimIndent()
        assertEquals("weekly", GeminiResponseParser.parseAnalysisResult(withRepeat).detectedReminder.repeat)

        val legacyWithoutRepeat = """
            {
              "detectedReminder": {
                "hasReminder": true,
                "dueAt": "2026-12-28T09:00:00Z",
                "reason": "Una sola vez"
              }
            }
        """.trimIndent()
        assertEquals("none", GeminiResponseParser.parseAnalysisResult(legacyWithoutRepeat).detectedReminder.repeat)
    }

    @Test
    fun buildChatNotesContext_excludesTrashedNotes() {
        val trashed = NoteEntity(id = "t1", title = "Eliminada", content = "No incluir", deletedAtMs = 1_000L)
        val active = NoteEntity(id = "a1", title = "Activa", content = "Sí incluir")
        val ctx = GeminiResponseParser.buildChatNotesContext(listOf(trashed, active), zoneId = madrid)
        assertTrue(!ctx.contains("Eliminada"))
        assertTrue(ctx.contains("Activa"))
    }

    @Test
    fun shouldRetryHelpers_matchTransientStatusesAndTimeoutsOnly() {
        assertTrue(GeminiResponseParser.shouldRetryHttpStatus(429))
        assertTrue(GeminiResponseParser.shouldRetryHttpStatus(500))
        assertTrue(GeminiResponseParser.shouldRetryHttpStatus(502))
        assertTrue(GeminiResponseParser.shouldRetryHttpStatus(503))
        assertTrue(GeminiResponseParser.shouldRetryHttpStatus(504))
        assertTrue(!GeminiResponseParser.shouldRetryHttpStatus(400))
        assertTrue(!GeminiResponseParser.shouldRetryHttpStatus(401))
        assertTrue(!GeminiResponseParser.shouldRetryHttpStatus(403))
        assertTrue(!GeminiResponseParser.shouldRetryHttpStatus(404))

        assertTrue(GeminiResponseParser.shouldRetryThrowable(java.net.SocketTimeoutException("timeout")))
        assertTrue(
            GeminiResponseParser.shouldRetryThrowable(
                IllegalStateException("wrapped", java.net.SocketTimeoutException("timeout"))
            )
        )
        assertTrue(!GeminiResponseParser.shouldRetryThrowable(java.net.UnknownHostException("offline")))
    }
}
