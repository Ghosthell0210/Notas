package com.claridad.notes.domain

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class AppPoliciesTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val oneDayMs = TimeUnit.DAYS.toMillis(1)

    private fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, madrid).toInstant().toEpochMilli()

    @Test
    fun trashRetention_cutoffExpirationAndDaysLeft() {
        val now = ms(2026, 6, 30, 12)
        assertEquals(now - 30 * oneDayMs, AppPolicies.trashCutoffMs(now))

        val active = NoteEntity(id = "a", title = "Activa", content = "", deletedAtMs = null)
        assertFalse(AppPolicies.isExpiredInTrash(active, now))
        assertEquals(0, AppPolicies.daysLeftInTrash(active, now))

        val deletedToday = active.copy(deletedAtMs = now)
        assertFalse(AppPolicies.isExpiredInTrash(deletedToday, now))
        assertEquals(30, AppPolicies.daysLeftInTrash(deletedToday, now))

        val deleted29DaysAnd1HourAgo = active.copy(deletedAtMs = now - (29 * oneDayMs + TimeUnit.HOURS.toMillis(1)))
        assertFalse(AppPolicies.isExpiredInTrash(deleted29DaysAnd1HourAgo, now))
        assertEquals(1, AppPolicies.daysLeftInTrash(deleted29DaysAnd1HourAgo, now))

        val deletedExactly30DaysAgo = active.copy(deletedAtMs = now - 30 * oneDayMs)
        assertTrue(AppPolicies.isExpiredInTrash(deletedExactly30DaysAgo, now))
        assertEquals(0, AppPolicies.daysLeftInTrash(deletedExactly30DaysAgo, now))

        val deleted40DaysAgo = active.copy(deletedAtMs = now - 40 * oneDayMs)
        assertTrue(AppPolicies.isExpiredInTrash(deleted40DaysAgo, now))
        assertEquals(0, AppPolicies.daysLeftInTrash(deleted40DaysAgo, now))
    }

    @Test
    fun shouldRemindBackup_respectsNoteCountDismissalAnd30DayThreshold() {
        val now = ms(2026, 6, 30, 12)

        assertFalse(AppPolicies.shouldRemindBackup(lastExportMs = 0L, nowMs = now, nonDeletedNotesCount = 0))
        assertTrue(AppPolicies.shouldRemindBackup(lastExportMs = 0L, nowMs = now, nonDeletedNotesCount = 1))
        assertFalse(
            AppPolicies.shouldRemindBackup(
                lastExportMs = 0L,
                nowMs = now,
                nonDeletedNotesCount = 3,
                dismissedUntilMs = now + 1_000L
            )
        )
        assertTrue(
            AppPolicies.shouldRemindBackup(
                lastExportMs = 0L,
                nowMs = now,
                nonDeletedNotesCount = 3,
                dismissedUntilMs = now
            )
        )
        assertFalse(
            AppPolicies.shouldRemindBackup(
                lastExportMs = now - 29 * oneDayMs,
                nowMs = now,
                nonDeletedNotesCount = 5
            )
        )
        assertTrue(
            AppPolicies.shouldRemindBackup(
                lastExportMs = now - 30 * oneDayMs,
                nowMs = now,
                nonDeletedNotesCount = 5
            )
        )
    }

    @Test
    fun buildDailyDigest_countsCategoriesAndIgnoresArchivedTrashedAndCompleted() {
        val now = ms(2026, 6, 10, 12)
        val notes = listOf(
            NoteEntity(
                id = "overdue",
                title = "Vencida",
                content = "",
                reminderDueAtMs = ms(2026, 6, 10, 9),
                tasks = listOf(NoteTask("t1", "Abierta 1", done = false), NoteTask("t2", "Hecha", done = true))
            ),
            NoteEntity(
                id = "today",
                title = "Hoy",
                content = "",
                reminderDueAtMs = ms(2026, 6, 10, 18),
                tasks = listOf(NoteTask("t3", "Abierta 2", done = false))
            ),
            NoteEntity(
                id = "week_edge",
                title = "En 7 días",
                content = "",
                reminderDueAtMs = ms(2026, 6, 17, 23, 30)
            ),
            NoteEntity(
                id = "beyond_week",
                title = "En 8 días",
                content = "",
                reminderDueAtMs = ms(2026, 6, 18, 0, 1)
            ),
            NoteEntity(
                id = "completed",
                title = "Completada",
                content = "",
                reminderDueAtMs = ms(2026, 6, 10, 8),
                reminderCompleted = true
            ),
            NoteEntity(
                id = "archived",
                title = "Archivada",
                content = "",
                archived = true,
                reminderDueAtMs = ms(2026, 6, 10, 8),
                tasks = listOf(NoteTask("t4", "Ignorada", done = false))
            ),
            NoteEntity(
                id = "trashed",
                title = "Papelera",
                content = "",
                deletedAtMs = now - oneDayMs,
                reminderDueAtMs = ms(2026, 6, 10, 8),
                tasks = listOf(NoteTask("t5", "Ignorada", done = false))
            )
        )

        val digest = AppPolicies.buildDailyDigest(notes, now, madrid)
        assertEquals(1, digest.overdueCount)
        assertEquals(1, digest.todayCount)
        assertEquals(1, digest.upcomingWeekCount)
        assertEquals(2, digest.openTasksCount)

        val prompt = digest.buildAiPrompt()
        assertTrue(prompt.contains("1 vencidos"))
        assertTrue(prompt.contains("1 para hoy"))
        assertTrue(prompt.contains("1 en los próximos 7 días"))
        assertTrue(prompt.contains("2 tareas abiertas"))
    }

    @Test
    fun extractTasksFromText_parsesBulletsNumbersChecklistsStripsCitationsAndDeduplicates() {
        val raw = """
            Aquí tienes tu plan:
            - Comprar leche [[nota:n1]]
            * [ ] Llamar al médico
            • [x] Enviar contrato
            1. Preparar presentación
            2) comprar leche
            - a
            - [ ] Revisar factura
            Párrafo normal sin viñeta
        """.trimIndent()

        val tasks = AppPolicies.extractTasksFromText(raw)
        assertEquals(
            listOf(
                "Comprar leche",
                "Llamar al médico",
                "Enviar contrato",
                "Preparar presentación",
                "Revisar factura"
            ),
            tasks
        )
        assertEquals(2, AppPolicies.extractTasksFromText(raw, maxTasks = 2).size)
    }
}
