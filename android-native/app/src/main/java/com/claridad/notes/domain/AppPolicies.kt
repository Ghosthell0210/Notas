package com.claridad.notes.domain

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.ui.components.stripNoteCitationTokens
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Pure JVM policies and helpers for trash retention, backup nudges,
 * daily digests, and extracting actionable tasks from AI chat replies.
 */
object AppPolicies {
    const val TRASH_RETENTION_DAYS = 30L
    const val BACKUP_REMINDER_DAYS = 30L
    val TRASH_RETENTION_MS: Long = TimeUnit.DAYS.toMillis(TRASH_RETENTION_DAYS)
    val BACKUP_REMINDER_MS: Long = TimeUnit.DAYS.toMillis(BACKUP_REMINDER_DAYS)

    private val bulletOrNumberRegex = Regex("""^\s*(?:[-*•]|\[[ xX]?]|\d+[.)])\s+(.+)$""")

    fun trashCutoffMs(nowMs: Long): Long = nowMs - TRASH_RETENTION_MS

    fun isExpiredInTrash(note: NoteEntity, nowMs: Long): Boolean {
        val deletedAt = note.deletedAtMs ?: return false
        return deletedAt <= trashCutoffMs(nowMs)
    }

    fun daysLeftInTrash(note: NoteEntity, nowMs: Long): Int {
        val deletedAt = note.deletedAtMs ?: return 0
        val remainingMs = (deletedAt + TRASH_RETENTION_MS) - nowMs
        if (remainingMs <= 0L) return 0
        return ceil(remainingMs.toDouble() / TimeUnit.DAYS.toMillis(1).toDouble()).toInt()
    }

    fun shouldRemindBackup(
        lastExportMs: Long,
        nowMs: Long,
        nonDeletedNotesCount: Int,
        dismissedUntilMs: Long = 0L
    ): Boolean {
        if (nonDeletedNotesCount <= 0) return false
        if (nowMs < dismissedUntilMs) return false
        if (lastExportMs <= 0L) return true
        return (nowMs - lastExportMs) >= BACKUP_REMINDER_MS
    }

    data class DailyDigest(
        val overdueCount: Int,
        val todayCount: Int,
        val upcomingWeekCount: Int,
        val openTasksCount: Int
    ) {
        fun buildAiPrompt(): String = buildString {
            append("Dame un resumen breve de mi día y 3 prioridades concretas usando mis notas y recordatorios. ")
            append("Datos actuales: ")
            append("$overdueCount vencidos, $todayCount para hoy, $upcomingWeekCount en los próximos 7 días y $openTasksCount tareas abiertas.")
        }
    }

    fun buildDailyDigest(
        notes: List<NoteEntity>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): DailyDigest {
        val today = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId).toLocalDate()
        val weekEnd = today.plusDays(7)
        var overdue = 0
        var dueToday = 0
        var upcomingWeek = 0
        var openTasks = 0

        for (note in notes) {
            if (note.archived || note.deletedAtMs != null) continue
            openTasks += note.tasks.count { !it.done }
            val dueMs = note.reminderDueAtMs ?: continue
            if (note.reminderCompleted) continue
            val dueDate = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dueMs), zoneId).toLocalDate()
            when {
                dueMs < nowMs -> overdue++
                dueDate == today -> dueToday++
                !dueDate.isAfter(weekEnd) -> upcomingWeek++
            }
        }
        return DailyDigest(overdue, dueToday, upcomingWeek, openTasks)
    }

    /**
     * Extracts clean task items from bullet/numbered/checklist lines of an AI reply.
     */
    fun extractTasksFromText(rawReply: String, maxTasks: Int = 20): List<String> {
        val clean = stripNoteCitationTokens(rawReply)
        return clean.lineSequence()
            .mapNotNull { line -> bulletOrNumberRegex.matchEntire(line)?.groupValues?.get(1) }
            .map { it.replace(Regex("""^\[[ xX]?]\s*"""), "").trim().take(300) }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .take(maxTasks)
            .toList()
    }
}
