package com.claridad.notes.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DateTimeFormatTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId = madrid): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun formatReminderSmart_handlesTodayTomorrowYesterdayAndOlder() {
        val now = ms(2026, 5, 10, 12, 0)
        assertEquals("Hoy, 18:30", formatReminderSmart(ms(2026, 5, 10, 18, 30), now, madrid))
        assertEquals("Mañana, 09:05", formatReminderSmart(ms(2026, 5, 11, 9, 5), now, madrid))
        assertEquals("Ayer, 21:15", formatReminderSmart(ms(2026, 5, 9, 21, 15), now, madrid))
        val older = formatReminderSmart(ms(2026, 5, 2, 14, 0), now, madrid)
        assertTrue(older.contains("14:00"))
        assertTrue(older.startsWith("2 "))
    }

    @Test
    fun formatIsoReminderSmart_convertsUtcToTargetZoneAndKeepsInvalidVerbatim() {
        val now = ms(2026, 5, 10, 12, 0)
        // 2026-05-10T16:00:00Z in Europe/Madrid (UTC+2 in May) is 18:00
        assertEquals("Hoy, 18:00", formatIsoReminderSmart("2026-05-10T16:00:00Z", now, madrid))
        assertEquals("fecha inválida", formatIsoReminderSmart("fecha inválida", now, madrid))
    }

    @Test
    fun computeTomorrowNineAmMs_handlesDstSpringForward() {
        val beforeDst = ms(2025, 3, 29, 22, 0, madrid)
        val tomorrow = computeTomorrowNineAmMs(beforeDst, madrid)
        val zdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(tomorrow), madrid)
        assertEquals(2025, zdt.year)
        assertEquals(3, zdt.monthValue)
        assertEquals(30, zdt.dayOfMonth)
        assertEquals(9, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun stripNoteCitationTokens_removesTokensPunctuationGapAndPreservesNewlines() {
        val raw = "Resumen [[nota:abc-123]] :\n- Punto uno [[nota:n_2]]\n\n- Punto dos  [[nota:xyz]] ."
        val expected = "Resumen:\n- Punto uno\n\n- Punto dos."
        assertEquals(expected, stripNoteCitationTokens(raw))
    }
}
