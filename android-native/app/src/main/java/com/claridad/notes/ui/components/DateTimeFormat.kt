package com.claridad.notes.ui.components

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val localeEs = Locale("es", "ES")
private val noteDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", localeEs)
private val timeOnlyFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", localeEs)
private val citationTokenRegex = Regex("""\[\[nota:[a-zA-Z0-9_-]+]]""")
private val multiHorizontalSpaceRegex = Regex("""[ \t]{2,}""")
private val spaceBeforePunctuationRegex = Regex("""[ \t]+([,.;:!?])""")
private val trailingHorizontalSpaceRegex = Regex("""[ \t]+$""", RegexOption.MULTILINE)

fun formatNoteDate(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), zone).format(noteDateFormatter)

fun formatReminderSmart(
    ms: Long,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val due = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
    val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
    val timeStr = due.format(timeOnlyFormatter)
    return when {
        due.toLocalDate() == now.toLocalDate() -> "Hoy, $timeStr"
        due.toLocalDate() == now.toLocalDate().plusDays(1) -> "Mañana, $timeStr"
        due.toLocalDate() == now.toLocalDate().minusDays(1) -> "Ayer, $timeStr"
        else -> due.format(noteDateFormatter)
    }
}

fun formatIsoReminderSmart(
    iso: String,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val ms = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull() ?: return iso
    return formatReminderSmart(ms, nowMs, zone)
}

fun computeTomorrowNineAmMs(
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): Long = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
    .toLocalDate()
    .plusDays(1)
    .atTime(9, 0)
    .atZone(zone)
    .toInstant()
    .toEpochMilli()

/**
 * Removes inline [[nota:ID]] citation tokens while preserving intentional line breaks.
 */
fun stripNoteCitationTokens(text: String): String = text
    .replace(citationTokenRegex, "")
    .replace(spaceBeforePunctuationRegex, "$1")
    .replace(multiHorizontalSpaceRegex, " ")
    .replace(trailingHorizontalSpaceRegex, "")
    .trim()
