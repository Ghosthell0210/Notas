package com.claridad.notes.reminders

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.RepeatOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderEngineTest {
    private val utc = ZoneId.of("UTC")
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun zdtMs(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        zone: ZoneId = utc
    ): Long = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone)
        .toInstant()
        .toEpochMilli()

    private fun baseNote(
        dueMs: Long?,
        anchorMs: Long? = dueMs,
        repeat: RepeatOption = RepeatOption.NONE,
        completed: Boolean = false,
        archived: Boolean = false
    ): NoteEntity = NoteEntity(
        id = "note-test-1",
        title = "Prueba",
        content = "Contenido",
        reminderDueAtMs = dueMs,
        reminderAnchorAtMs = anchorMs,
        reminderRepeat = repeat.value,
        reminderCompleted = completed,
        archived = archived
    )

    @Test
    fun nextOccurrenceAfter_dailyWeeklyMonthlyAndNone() {
        val anchor = zdtMs(2025, 3, 1, 9, 30)
        assertEquals(
            zdtMs(2025, 3, 2, 9, 30),
            ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.DAILY.value, anchor, utc)
        )
        assertEquals(
            zdtMs(2025, 3, 8, 9, 30),
            ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.WEEKLY.value, anchor, utc)
        )
        assertEquals(
            zdtMs(2025, 4, 1, 9, 30),
            ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, anchor, utc)
        )
        assertNull(ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.NONE.value, anchor, utc))
        assertNull(ReminderEngine.nextOccurrenceAfter(anchor, "invalid_repeat", anchor, utc))
    }

    @Test
    fun nextOccurrenceAfter_futureAnchorReturnsAnchorItself() {
        val anchor = zdtMs(2026, 6, 15, 10, 0)
        val now = zdtMs(2026, 6, 10, 10, 0)
        assertEquals(anchor, ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.DAILY.value, now, utc))
    }

    @Test
    fun nextOccurrenceAfter_monthlyPreservesMonthEndAcrossYear() {
        val anchor = zdtMs(2025, 1, 31, 10, 0)
        val feb = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, anchor, utc)!!
        assertEquals(zdtMs(2025, 2, 28, 10, 0), feb)

        val mar = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, feb, utc)!!
        assertEquals(zdtMs(2025, 3, 31, 10, 0), mar)

        val apr = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, mar, utc)!!
        assertEquals(zdtMs(2025, 4, 30, 10, 0), apr)

        val may = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, apr, utc)!!
        assertEquals(zdtMs(2025, 5, 31, 10, 0), may)
    }

    @Test
    fun nextOccurrenceAfter_leapYearPreservesDay29() {
        val anchor = zdtMs(2024, 1, 29, 8, 15)
        val feb2024 = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.MONTHLY.value, anchor, utc)!!
        assertEquals(zdtMs(2024, 2, 29, 8, 15), feb2024)

        val feb2025 = ReminderEngine.nextOccurrenceAfter(
            anchor,
            RepeatOption.MONTHLY.value,
            zdtMs(2025, 1, 29, 8, 15),
            utc
        )!!
        assertEquals(zdtMs(2025, 2, 28, 8, 15), feb2025)

        val feb2028 = ReminderEngine.nextOccurrenceAfter(
            anchor,
            RepeatOption.MONTHLY.value,
            zdtMs(2028, 1, 29, 8, 15),
            utc
        )!!
        assertEquals(zdtMs(2028, 2, 29, 8, 15), feb2028)
    }

    @Test
    fun nextOccurrenceAfter_veryOldAnchorJumpsInConstantTimeAndIsStrictlyFuture() {
        val oldAnchor = zdtMs(1995, 4, 12, 7, 45)
        val now = zdtMs(2026, 12, 27, 12, 0)

        val nextDaily = ReminderEngine.nextOccurrenceAfter(oldAnchor, RepeatOption.DAILY.value, now, utc)!!
        assertEquals(zdtMs(2026, 12, 28, 7, 45), nextDaily)

        val nextWeekly = ReminderEngine.nextOccurrenceAfter(oldAnchor, RepeatOption.WEEKLY.value, now, utc)!!
        assertTrue(nextWeekly > now)
        assertEquals(
            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(oldAnchor), utc).dayOfWeek,
            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nextWeekly), utc).dayOfWeek
        )

        val nextMonthly = ReminderEngine.nextOccurrenceAfter(oldAnchor, RepeatOption.MONTHLY.value, now, utc)!!
        assertEquals(zdtMs(2027, 1, 12, 7, 45), nextMonthly)
    }

    @Test
    fun nextOccurrenceAfter_epochOneAnchorDailyStillStrictlyFuture() {
        val now = zdtMs(2026, 5, 1, 12, 0)
        val next = ReminderEngine.nextOccurrenceAfter(1L, RepeatOption.DAILY.value, now, utc)
        assertNotNull(next)
        assertTrue(next!! > now)
    }

    @Test
    fun nextOccurrenceAfter_preservesLocalTimeAcrossDstSpringAndFall() {
        // Europe/Madrid springs forward on 2025-03-30 (02:00 -> 03:00)
        val springAnchor = zdtMs(2025, 3, 29, 9, 0, madrid)
        val springNext = ReminderEngine.nextOccurrenceAfter(springAnchor, RepeatOption.DAILY.value, springAnchor, madrid)!!
        assertEquals(zdtMs(2025, 3, 30, 9, 0, madrid), springNext)

        // Europe/Madrid falls back on 2025-10-26 (03:00 -> 02:00)
        val fallAnchor = zdtMs(2025, 10, 25, 9, 0, madrid)
        val fallNext = ReminderEngine.nextOccurrenceAfter(fallAnchor, RepeatOption.DAILY.value, fallAnchor, madrid)!!
        assertEquals(zdtMs(2025, 10, 26, 9, 0, madrid), fallNext)
    }

    @Test
    fun nextOccurrenceAfter_dstGapTimeStillAdvancesToNextDay() {
        val anchor = zdtMs(2025, 3, 29, 2, 30, madrid)
        val gapNext = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.DAILY.value, anchor, madrid)!!
        val gapZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(gapNext), madrid)
        assertEquals(30, gapZdt.dayOfMonth)
        assertEquals(3, gapZdt.hour)
        assertEquals(30, gapZdt.minute)

        // Following day returns cleanly to original 02:30
        val afterGap = ReminderEngine.nextOccurrenceAfter(anchor, RepeatOption.DAILY.value, gapNext, madrid)!!
        val afterZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(afterGap), madrid)
        assertEquals(31, afterZdt.dayOfMonth)
        assertEquals(2, afterZdt.hour)
        assertEquals(30, afterZdt.minute)
    }

    @Test
    fun shouldNotifyForAlarm_blocksDeletedArchivedCompletedAndStale() {
        val now = zdtMs(2025, 5, 10, 9, 0)
        val active = baseNote(dueMs = now, repeat = RepeatOption.DAILY)

        assertFalse(ReminderEngine.shouldNotifyForAlarm(null, now, now))
        assertFalse(ReminderEngine.shouldNotifyForAlarm(active.copy(archived = true), now, now))
        assertFalse(ReminderEngine.shouldNotifyForAlarm(active.copy(reminderCompleted = true), now, now))
        assertFalse(ReminderEngine.shouldNotifyForAlarm(active.copy(reminderDueAtMs = null), now, now))

        // Rescheduled to 15:00 while stale 09:00 broadcast arrives
        val rescheduled = active.copy(reminderDueAtMs = zdtMs(2025, 5, 10, 15, 0))
        assertFalse(ReminderEngine.shouldNotifyForAlarm(rescheduled, firedOccurrenceMs = now, nowMs = now))

        // Exact match and null occurrence notify
        assertTrue(ReminderEngine.shouldNotifyForAlarm(active, firedOccurrenceMs = now, nowMs = now))
        assertTrue(ReminderEngine.shouldNotifyForAlarm(active, firedOccurrenceMs = null, nowMs = now))
    }

    @Test
    fun onReminderFired_ignoresStaleBroadcastAndArchivedAndCompleted() {
        val oldOccurrence = zdtMs(2025, 5, 10, 9, 0)
        val newFutureDue = zdtMs(2025, 5, 10, 15, 0)
        val rescheduled = baseNote(dueMs = newFutureDue, anchorMs = oldOccurrence, repeat = RepeatOption.DAILY)

        val resultStale = ReminderEngine.onReminderFired(
            note = rescheduled,
            nowMs = oldOccurrence + 1_000L,
            firedOccurrenceMs = oldOccurrence,
            zoneId = utc
        )
        assertEquals(newFutureDue, resultStale.reminderDueAtMs)

        val archived = baseNote(dueMs = oldOccurrence, repeat = RepeatOption.DAILY, archived = true)
        assertEquals(archived, ReminderEngine.onReminderFired(archived, oldOccurrence + 1_000L, oldOccurrence, utc))

        val completed = baseNote(dueMs = oldOccurrence, repeat = RepeatOption.DAILY, completed = true)
        assertEquals(completed, ReminderEngine.onReminderFired(completed, oldOccurrence + 1_000L, oldOccurrence, utc))
    }

    @Test
    fun onReminderFired_advancesRepeatingAndHandlesLateWakeup() {
        val anchor = zdtMs(2025, 5, 10, 9, 0)
        val note = baseNote(dueMs = anchor, anchorMs = anchor, repeat = RepeatOption.DAILY)

        // Normal fire
        val updated = ReminderEngine.onReminderFired(note, nowMs = anchor + 1_000L, firedOccurrenceMs = anchor, zoneId = utc)
        assertEquals(anchor, updated.reminderAnchorAtMs)
        assertEquals(zdtMs(2025, 5, 11, 9, 0), updated.reminderDueAtMs)
        assertFalse(updated.reminderCompleted)

        // Phone wakes up 3 days late
        val late = ReminderEngine.onReminderFired(note, nowMs = zdtMs(2025, 5, 13, 14, 0), zoneId = utc)
        assertEquals(anchor, late.reminderAnchorAtMs)
        assertEquals(zdtMs(2025, 5, 14, 9, 0), late.reminderDueAtMs)
    }

    @Test
    fun onReminderFired_leavesOneTimeUnchanged() {
        val due = zdtMs(2025, 5, 10, 9, 0)
        val note = baseNote(dueMs = due, repeat = RepeatOption.NONE)

        val updated = ReminderEngine.onReminderFired(note, nowMs = due + 1_000L, zoneId = utc)
        assertEquals(due, updated.reminderDueAtMs)
        assertFalse(updated.reminderCompleted)
    }

    @Test
    fun onSnoozeOneHour_repeatedSnoozeAlwaysPreservesOriginalAnchor() {
        val anchor = zdtMs(2025, 5, 10, 9, 0)
        val note = baseNote(dueMs = anchor, anchorMs = anchor, repeat = RepeatOption.DAILY)

        val snoozed1 = ReminderEngine.onSnoozeOneHour(note, nowMs = anchor)
        assertEquals(anchor, snoozed1.reminderAnchorAtMs)
        assertEquals(anchor + ReminderEngine.ONE_HOUR_MS, snoozed1.reminderDueAtMs)
        assertTrue(ReminderEngine.isSnoozed(snoozed1, utc))

        val snoozed2 = ReminderEngine.onSnoozeOneHour(snoozed1, nowMs = anchor + ReminderEngine.ONE_HOUR_MS)
        assertEquals(anchor, snoozed2.reminderAnchorAtMs)
        assertEquals(anchor + 2 * ReminderEngine.ONE_HOUR_MS, snoozed2.reminderDueAtMs)
        assertTrue(ReminderEngine.isSnoozed(snoozed2, utc))

        // Once the snoozed alarm fires, it returns to tomorrow 09:00
        val afterFire = ReminderEngine.onReminderFired(snoozed2, nowMs = snoozed2.reminderDueAtMs!!, zoneId = utc)
        assertEquals(zdtMs(2025, 5, 11, 9, 0), afterFire.reminderDueAtMs)
        assertFalse(ReminderEngine.isSnoozed(afterFire, utc))
    }

    @Test
    fun onSnoozeOneHour_oneTimeUpdatesAnchorToNewDue() {
        val due = zdtMs(2025, 5, 10, 9, 0)
        val note = baseNote(dueMs = due, repeat = RepeatOption.NONE)
        val snoozed = ReminderEngine.onSnoozeOneHour(note, nowMs = due)
        assertEquals(due + ReminderEngine.ONE_HOUR_MS, snoozed.reminderDueAtMs)
        assertEquals(due + ReminderEngine.ONE_HOUR_MS, snoozed.reminderAnchorAtMs)
        assertFalse(ReminderEngine.isSnoozed(snoozed, utc))
    }

    @Test
    fun onSnoozeTomorrow_preservesOriginalScheduleForRepeatingAndHandlesDst() {
        val anchor = zdtMs(2025, 3, 29, 14, 30, madrid)
        val repeating = baseNote(dueMs = anchor, anchorMs = anchor, repeat = RepeatOption.DAILY)

        val snoozed = ReminderEngine.onSnoozeTomorrow(repeating, nowMs = anchor, zoneId = madrid)
        assertEquals(zdtMs(2025, 3, 30, 9, 0, madrid), snoozed.reminderDueAtMs)
        assertEquals(anchor, snoozed.reminderAnchorAtMs)
        assertTrue(ReminderEngine.isSnoozed(snoozed, madrid))

        val fired = ReminderEngine.onReminderFired(snoozed, nowMs = snoozed.reminderDueAtMs!!, zoneId = madrid)
        assertEquals(zdtMs(2025, 3, 30, 14, 30, madrid), fired.reminderDueAtMs)
        assertFalse(ReminderEngine.isSnoozed(fired, madrid))
    }

    @Test
    fun onComplete_oneTimeAndArchivedAndDoubleAdvanceProtection() {
        val due = zdtMs(2025, 5, 10, 9, 0)
        val oneTime = baseNote(dueMs = due, repeat = RepeatOption.NONE)
        assertTrue(ReminderEngine.onComplete(oneTime, nowMs = due, zoneId = utc).reminderCompleted)

        val archived = baseNote(dueMs = due, repeat = RepeatOption.NONE, archived = true)
        assertFalse(ReminderEngine.onComplete(archived, nowMs = due, zoneId = utc).reminderCompleted)

        val alreadyAdvanced = baseNote(
            dueMs = zdtMs(2025, 5, 11, 9, 0),
            anchorMs = due,
            repeat = RepeatOption.DAILY
        )
        val completed = ReminderEngine.onComplete(
            note = alreadyAdvanced,
            nowMs = due + 60_000L,
            firedOccurrenceMs = due,
            zoneId = utc
        )
        assertEquals(zdtMs(2025, 5, 11, 9, 0), completed.reminderDueAtMs)
        assertEquals(due, completed.reminderAnchorAtMs)
        assertFalse(completed.reminderCompleted)
    }

    @Test
    fun onComplete_consecutiveCompletionsFromUiStayAlignedToAnchor() {
        val anchor = zdtMs(2025, 1, 31, 9, 0)
        var note = baseNote(dueMs = anchor, anchorMs = anchor, repeat = RepeatOption.MONTHLY)

        note = ReminderEngine.onComplete(note, nowMs = anchor, zoneId = utc)
        assertEquals(zdtMs(2025, 2, 28, 9, 0), note.reminderDueAtMs)

        note = ReminderEngine.onComplete(note, nowMs = zdtMs(2025, 2, 28, 9, 0), zoneId = utc)
        assertEquals(zdtMs(2025, 3, 31, 9, 0), note.reminderDueAtMs)
        assertEquals(anchor, note.reminderAnchorAtMs)
    }

    @Test
    fun onComplete_whileSnoozedRestoresOriginalSchedule() {
        val anchor = zdtMs(2025, 5, 10, 9, 0)
        val snoozed = baseNote(
            dueMs = anchor + ReminderEngine.ONE_HOUR_MS,
            anchorMs = anchor,
            repeat = RepeatOption.DAILY
        )

        val completed = ReminderEngine.onComplete(snoozed, nowMs = anchor + 30 * 60_000L, zoneId = utc)
        assertEquals(anchor, completed.reminderAnchorAtMs)
        assertEquals(zdtMs(2025, 5, 11, 9, 0), completed.reminderDueAtMs)
        assertFalse(ReminderEngine.isSnoozed(completed, utc))
    }

    @Test
    fun onBootReschedule_coversMissedFutureSnoozeOneTimeAndCorruptStrayFields() {
        val anchor = zdtMs(2025, 5, 10, 9, 0)
        val repeating = baseNote(dueMs = anchor, anchorMs = anchor, repeat = RepeatOption.DAILY)

        // Missed 3 days while phone off
        val rescheduled = ReminderEngine.onBootReschedule(repeating, nowMs = zdtMs(2025, 5, 13, 11, 0), zoneId = utc)
        assertEquals(anchor, rescheduled.reminderAnchorAtMs)
        assertEquals(zdtMs(2025, 5, 14, 9, 0), rescheduled.reminderDueAtMs)

        // Future snooze kept with anchor
        val snoozeDue = anchor + ReminderEngine.ONE_HOUR_MS
        val snoozed = baseNote(dueMs = snoozeDue, anchorMs = anchor, repeat = RepeatOption.DAILY)
        val kept = ReminderEngine.onBootReschedule(snoozed, nowMs = anchor + 10 * 60_000L, zoneId = utc)
        assertEquals(snoozeDue, kept.reminderDueAtMs)
        assertEquals(anchor, kept.reminderAnchorAtMs)

        // Past one-time remains overdue
        val oneTimePast = baseNote(dueMs = anchor, repeat = RepeatOption.NONE)
        val keptOneTime = ReminderEngine.onBootReschedule(oneTimePast, nowMs = zdtMs(2025, 5, 12, 9, 0), zoneId = utc)
        assertEquals(anchor, keptOneTime.reminderDueAtMs)
        assertFalse(keptOneTime.reminderCompleted)

        // Corrupt note with null due but stray anchor/repeat/completed gets cleaned
        val corrupt = NoteEntity(
            id = "corrupt",
            title = "Rota",
            content = "",
            reminderDueAtMs = null,
            reminderAnchorAtMs = anchor,
            reminderRepeat = RepeatOption.WEEKLY.value,
            reminderCompleted = true
        )
        val cleaned = ReminderEngine.onBootReschedule(corrupt, nowMs = anchor, zoneId = utc)
        assertNull(cleaned.reminderAnchorAtMs)
        assertEquals(RepeatOption.NONE.value, cleaned.reminderRepeat)
        assertFalse(cleaned.reminderCompleted)
    }

    @Test
    fun setCustomAndClearReminder_normalizeInvalidRepeatAndResetAnchor() {
        val initial = baseNote(dueMs = null)
        val customDue = zdtMs(2025, 6, 1, 18, 0)

        val set = ReminderEngine.setCustomReminder(initial, customDue, RepeatOption.WEEKLY.value, nowMs = 100L)
        assertEquals(customDue, set.reminderDueAtMs)
        assertEquals(customDue, set.reminderAnchorAtMs)
        assertEquals(RepeatOption.WEEKLY.value, set.reminderRepeat)
        assertFalse(set.reminderCompleted)

        val setBad = ReminderEngine.setCustomReminder(initial, customDue, "yearly", nowMs = 120L)
        assertEquals(RepeatOption.NONE.value, setBad.reminderRepeat)

        val cleared = ReminderEngine.clearReminder(set, nowMs = 200L)
        assertNull(cleared.reminderDueAtMs)
        assertNull(cleared.reminderAnchorAtMs)
        assertEquals(RepeatOption.NONE.value, cleared.reminderRepeat)
        assertFalse(cleared.reminderCompleted)
    }

    @Test
    fun trashedNote_isIgnoredAcrossEngineMethods() {
        val due = zdtMs(2025, 5, 10, 9, 0)
        val trashed = baseNote(dueMs = due, anchorMs = due, repeat = RepeatOption.DAILY)
            .copy(deletedAtMs = due - 1_000L)

        assertFalse(ReminderEngine.shouldNotifyForAlarm(trashed, firedOccurrenceMs = due, nowMs = due))
        assertEquals(trashed, ReminderEngine.onReminderFired(trashed, nowMs = due + 1_000L, firedOccurrenceMs = due, zoneId = utc))
        assertEquals(trashed, ReminderEngine.onComplete(trashed, nowMs = due + 1_000L, firedOccurrenceMs = due, zoneId = utc))
        assertEquals(trashed, ReminderEngine.onBootReschedule(trashed, nowMs = due + 5 * 86_400_000L, zoneId = utc))
    }
}
