package com.claridad.notes.diag

import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LogSummary(
    val totalLines: Int,
    val warnCount: Int,
    val errorCount: Int,
    val fatalCount: Int
)

/**
 * Pure JVM formatter and secret redactor for diagnostic logs.
 * Ensures API keys, Bearer tokens, cookies, and sensitive query parameters
 * are never written to disk, clipboard, or shared log files.
 */
object LogSanitizer {
    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    private val googleApiKeyRegex = Regex("""AIza[0-9A-Za-z_\-]{12,}""")
    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9\-._~+/]+=*""")
    private val sensitiveAssignmentRegex = Regex(
        """(?i)(?<![A-Za-z0-9_])((?:api_?key|apikey|key|token|access_token|id_token|refresh_token|secret|password|passwd|cookie|auth|sig|signature)=)([^\s&"'#,;)]+)"""
    )
    private val sensitiveJsonRegex = Regex(
        """(?i)("(?:x-goog-api-key|api_?key|apikey|token|access_?token|id_?token|refresh_?token|secret|password|cookie|authorization)"\s*:\s*")[^"]*(")"""
    )
    private val sensitiveHeaderRegex = Regex(
        """(?i)((?:x-goog-api-key|authorization|cookie|set-cookie)\s*[:=]\s*)[^\r\n,;]+"""
    )

    fun sanitize(raw: String, extraSecrets: Collection<String> = emptyList()): String {
        if (raw.isEmpty()) return raw
        var out = raw
        for (secret in extraSecrets) {
            val trimmed = secret.trim()
            if (trimmed.length >= 6) {
                out = out.replace(trimmed, "[REDACTED_SECRET]")
            }
        }
        out = googleApiKeyRegex.replace(out, "[REDACTED_KEY]")
        out = bearerRegex.replace(out, "Bearer [REDACTED]")
        out = sensitiveAssignmentRegex.replace(out) { "${it.groupValues[1]}[REDACTED]" }
        out = sensitiveJsonRegex.replace(out) { "${it.groupValues[1]}[REDACTED]${it.groupValues[2]}" }
        out = sensitiveHeaderRegex.replace(out) { "${it.groupValues[1]}[REDACTED]" }
        return out
    }

    fun formatEntry(
        timestampMs: Long,
        level: String,
        tag: String,
        threadName: String,
        message: String,
        throwable: Throwable? = null,
        extraSecrets: Collection<String> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val ts = timestampFormatter.format(Instant.ofEpochMilli(timestampMs).atZone(zoneId))
        val safeMsg = sanitize(message.replace("\r", ""), extraSecrets)
        val header = "$ts | ${level.padEnd(5)} | $tag | [$threadName] | $safeMsg"
        if (throwable == null) return header
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val safeTrace = sanitize(sw.toString().trimEnd().replace("\r", ""), extraSecrets)
        return "$header\n$safeTrace"
    }

    fun truncateForClipboard(
        fullText: String,
        maxLines: Int = 250,
        maxChars: Int = 60_000
    ): String {
        if (fullText.length <= maxChars && fullText.lineSequence().count() <= maxLines) {
            return fullText
        }
        val lines = fullText.lines()
        val tail = if (lines.size > maxLines) lines.takeLast(maxLines) else lines
        val joined = buildString {
            append("[...recortado para portapapeles; usa Guardar/Compartir para el log completo...]\n")
            append(tail.joinToString("\n"))
        }
        return if (joined.length <= maxChars) joined else joined.takeLast(maxChars)
    }

    fun buildSummary(lines: List<String>): LogSummary {
        var warns = 0
        var errors = 0
        var fatals = 0
        for (line in lines) {
            when {
                line.contains(" | FATAL |") -> fatals++
                line.contains(" | ERROR |") || line.contains(" | E     |") -> errors++
                line.contains(" | WARN  |") || line.contains(" | W     |") -> warns++
            }
        }
        return LogSummary(
            totalLines = lines.size,
            warnCount = warns,
            errorCount = errors,
            fatalCount = fatals
        )
    }
}
