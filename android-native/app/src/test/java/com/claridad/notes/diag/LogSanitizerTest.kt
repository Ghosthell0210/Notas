package com.claridad.notes.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LogSanitizerTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun sanitize_redactsApiKeysBearerTokensQueriesJsonAndHeaders() {
        val fakeKey = "AIzaSyFAKEKEYVALUE_1234567890"
        val raw = """
            url=https://example.test/api?key=secretKey123&token=tok_abc&ok=1
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            x-goog-api-key: $fakeKey
            {"apiKey": "my-secret-api", "cookie": "sid=xyz", "status": "ok"}
            custom=TOP_SECRET_VALUE_999
        """.trimIndent()

        val clean = LogSanitizer.sanitize(raw, extraSecrets = listOf("TOP_SECRET_VALUE_999"))
        assertFalse(clean.contains("secretKey123"))
        assertFalse(clean.contains("tok_abc"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains(fakeKey))
        assertFalse(clean.contains("my-secret-api"))
        assertFalse(clean.contains("sid=xyz"))
        assertFalse(clean.contains("TOP_SECRET_VALUE_999"))
        assertTrue(clean.contains("ok=1"))
        assertTrue(clean.contains("\"status\": \"ok\""))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun formatEntry_includesTimestampLevelTagThreadAndSanitizedStacktrace() {
        val ts = ZonedDateTime.of(2026, 12, 28, 10, 15, 30, 123_000_000, utc).toInstant().toEpochMilli()
        val err = IllegalStateException("fallo con token=SECRET_TOK_1")
        val line = LogSanitizer.formatEntry(
            timestampMs = ts,
            level = "ERROR",
            tag = "Gemini",
            threadName = "main",
            message = "Error AIzaSyTEST_KEY_0123456789",
            throwable = err,
            zoneId = utc
        )
        assertTrue(line.startsWith("2026-12-28 10:15:30.123 | ERROR | Gemini | [main] |"))
        assertFalse(line.contains("AIzaSyTEST_KEY_0123456789"))
        assertFalse(line.contains("SECRET_TOK_1"))
        assertTrue(line.contains("IllegalStateException"))
    }

    @Test
    fun truncateForClipboard_keepsTailLinesAndAddsNotice() {
        val text = (1..300).joinToString("\n") { "line $it" }
        val truncated = LogSanitizer.truncateForClipboard(text, maxLines = 10, maxChars = 10_000)
        assertTrue(truncated.contains("recortado para portapapeles"))
        assertTrue(truncated.contains("line 300"))
        assertFalse(truncated.contains("line 1\n"))
    }

    @Test
    fun buildSummary_countsWarnErrorAndFatalLines() {
        val lines = listOf(
            "2026-12-28 10:00:00.000 | INFO  | App | [main] | start",
            "2026-12-28 10:00:01.000 | WARN  | DB | [io] | slow",
            "2026-12-28 10:00:02.000 | ERROR | Gemini | [io] | fail",
            "2026-12-28 10:00:03.000 | FATAL | Crash | [main] | boom"
        )
        val summary = LogSanitizer.buildSummary(lines)
        assertEquals(4, summary.totalLines)
        assertEquals(1, summary.warnCount)
        assertEquals(1, summary.errorCount)
        assertEquals(1, summary.fatalCount)
    }
}
