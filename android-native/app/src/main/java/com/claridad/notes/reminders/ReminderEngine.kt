package com.claridad.notes.reminders

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.RepeatOption
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Pure JVM reminder scheduling logic (no Android framework dependencies)
 * so all repeating, snooze, completion, and reboot transitions can be unit tested.
 */
object ReminderEngine {
    const val ONE_HOUR_MS: Long = 60L * 60L * 1000L

    /**
     * Computes the next canonical occurrence strictly after [afterMs] anchored to [anchorMs].
     * Uses O(1) ChronoUnit jump before advancing at most a couple of steps, so very old
     * anchors (e.g., restored backups from years ago) never spin in long loops or fall short.
     * Always steps from the original [anchorMs] so monthly dates like Jan 31 preserve
     * day 31 in March (Jan 31 -> Feb 28 -> Mar 31) and original hour/minute across DST.
     */
    fun nextOccurrenceAfter(
        anchorMs: Long,
        repeatRaw: String,
        afterMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val repeat = RepeatOption.fromValue(repeatRaw)
        if (repeat == RepeatOption.NONE) return null

        if (anchorMs > afterMs) return anchorMs

        val anchor = ZonedDateTime.ofInstant(Instant.ofEpochMilli(anchorMs), zoneId)
        val after = ZonedDateTime.ofInstant(Instant.ofEpochMilli(afterMs), zoneId)

        var step = when (repeat) {
            RepeatOption.DAILY -> maxOf(1L, ChronoUnit.DAYS.between(anchor, after))
            RepeatOption.WEEKLY -> maxOf(1L, ChronoUnit.WEEKS.between(anchor, after))
            RepeatOption.MONTHLY -> maxOf(1L, ChronoUnit.MONTHS.between(anchor, after))
            RepeatOption.NONE -> return null
        }

        // Pull back by 1 when step > 1 to guarantee DST / month-length boundaries are never skipped
        if (step > 1L) step -= 1L

        var candidate = advanceBy(anchor, repeat, step)
        var guard = 0
        while (candidate.toInstant().toEpochMilli() <= afterMs && guard < 12) {
            step++
            guard++
            candidate = advanceBy(anchor, repeat, step)
        }
        return candidate.toInstant().toEpochMilli()
    }

    private fun advanceBy(anchor: ZonedDateTime, repeat: RepeatOption, step: Long): ZonedDateTime {
        return when (repeat) {
            RepeatOption.DAILY -> anchor.plusDays(step)
            RepeatOption.WEEKLY -> anchor.plusWeeks(step)
            RepeatOption.MONTHLY -> anchor.plusMonths(step)
            RepeatOption.NONE -> anchor
        }
    }

    /**
     * Returns true when the current [NoteEntity.reminderDueAtMs] differs from the canonical
     * schedule slot (i.e., it was snoozed with "+1 hora" or "Mañana").
     */
    fun isSnoozed(note: NoteEntity, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
        val dueMs = note.reminderDueAtMs ?: return false
        val anchorMs = note.reminderAnchorAtMs ?: return false
        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        if (repeat == RepeatOption.NONE) return false
        val canonicalForDue = nextOccurrenceAfter(anchorMs, note.reminderRepeat, dueMs - 1L, zoneId)
        return canonicalForDue != dueMs
    }

    /**
     * Called when an alarm fires and the notification is about to be shown.
     * - Archived or completed notes or notes without reminder: returns unchanged.
     * - Stale alarm check: if [firedOccurrenceMs] is provided and no longer matches
     *   [NoteEntity.reminderDueAtMs] while the current reminder is still in the future,
     *   returns unchanged so an old broadcast never clobbers a rescheduled reminder.
     * - One-time reminder: leaves state unchanged (remains overdue until completed or snoozed).
     * - Repeating reminder: immediately schedules the next canonical slot after [nowMs],
     *   preserving the original [NoteEntity.reminderAnchorAtMs] (hour/minute/day-of-month).
     */
    fun onReminderFired(
        note: NoteEntity,
        nowMs: Long,
        firedOccurrenceMs: Long? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): NoteEntity {
        val dueMs = note.reminderDueAtMs ?: return note
        if (note.reminderCompleted || note.archived || note.deletedAtMs != null) return note
        if (firedOccurrenceMs != null && firedOccurrenceMs != dueMs && dueMs > nowMs) {
            return note
        }

        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        if (repeat == RepeatOption.NONE) return note

        val anchorMs = note.reminderAnchorAtMs ?: dueMs
        val nextMs = nextOccurrenceAfter(
            anchorMs = anchorMs,
            repeatRaw = note.reminderRepeat,
            afterMs = maxOf(nowMs, dueMs),
            zoneId = zoneId
        ) ?: return note

        return note.copy(
            reminderAnchorAtMs = anchorMs,
            reminderDueAtMs = nextMs,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Returns true when a fired alarm broadcast should still notify the user.
     * Prevents ghost notifications for deleted, archived, completed, or rescheduled notes.
     */
    fun shouldNotifyForAlarm(
        note: NoteEntity?,
        firedOccurrenceMs: Long?,
        nowMs: Long
    ): Boolean {
        if (note == null || note.archived || note.deletedAtMs != null || note.reminderCompleted) return false
        val dueMs = note.reminderDueAtMs ?: return false
        if (firedOccurrenceMs != null && firedOccurrenceMs != dueMs && dueMs > nowMs) {
            return false
        }
        return true
    }

    /**
     * Called when the user taps "Completar".
     * - Archived note or note without reminder: returns unchanged.
     * - One-time reminder: marks [NoteEntity.reminderCompleted] = true.
     * - Repeating reminder from notification: if [firedOccurrenceMs] is older than the already
     *   auto-advanced [NoteEntity.reminderDueAtMs] (and not currently snoozed), keeps the
     *   already-scheduled next slot so it never double-advances.
     * - Repeating reminder from UI (or snoozed notification): advances cleanly to the next
     *   canonical slot after [nowMs] (or [dueMs] if completing a future canonical slot early).
     */
    fun onComplete(
        note: NoteEntity,
        nowMs: Long,
        firedOccurrenceMs: Long? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): NoteEntity {
        if (note.archived || note.deletedAtMs != null) return note
        val dueMs = note.reminderDueAtMs ?: return note
        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        if (repeat == RepeatOption.NONE) {
            return note.copy(
                reminderCompleted = true,
                updatedAtMs = nowMs
            )
        }

        val anchorMs = note.reminderAnchorAtMs ?: dueMs
        val currentlySnoozed = isSnoozed(note, zoneId)

        if (firedOccurrenceMs != null && !currentlySnoozed && firedOccurrenceMs < dueMs && dueMs > nowMs) {
            return note.copy(
                reminderAnchorAtMs = anchorMs,
                reminderCompleted = false,
                updatedAtMs = nowMs
            )
        }

        val afterMs = if (currentlySnoozed) {
            nowMs
        } else {
            maxOf(nowMs, dueMs)
        }

        val nextMs = nextOccurrenceAfter(
            anchorMs = anchorMs,
            repeatRaw = note.reminderRepeat,
            afterMs = afterMs,
            zoneId = zoneId
        ) ?: return note

        return note.copy(
            reminderAnchorAtMs = anchorMs,
            reminderDueAtMs = nextMs,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Called when the user taps "+1 hora".
     * Always preserves [NoteEntity.reminderAnchorAtMs] so the original recurring schedule
     * is never lost. For one-time reminders, updates the anchor to match the new time.
     */
    fun onSnoozeOneHour(
        note: NoteEntity,
        nowMs: Long
    ): NoteEntity {
        val nextDue = nowMs + ONE_HOUR_MS
        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        val anchorMs = if (repeat != RepeatOption.NONE) {
            note.reminderAnchorAtMs ?: note.reminderDueAtMs ?: nextDue
        } else {
            nextDue
        }
        return note.copy(
            reminderAnchorAtMs = anchorMs,
            reminderDueAtMs = nextDue,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Called when the user taps "Mañana" (09:00 local time next day).
     * Always preserves [NoteEntity.reminderAnchorAtMs] for repeating reminders so the
     * original recurring hour/minute/day-of-month is restored after tomorrow's snooze.
     */
    fun onSnoozeTomorrow(
        note: NoteEntity,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): NoteEntity {
        val tomorrowMs = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId)
            .toLocalDate()
            .plusDays(1)
            .atTime(9, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        val anchorMs = if (repeat != RepeatOption.NONE) {
            note.reminderAnchorAtMs ?: note.reminderDueAtMs ?: tomorrowMs
        } else {
            tomorrowMs
        }
        return note.copy(
            reminderAnchorAtMs = anchorMs,
            reminderDueAtMs = tomorrowMs,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Called after device reboot, app update, backup import, or clock/timezone change.
     * - One-time: keeps future alarms as-is; preserves past alarms untouched (shown as overdue).
     * - Repeating: if snoozed and still in the future, preserves the snooze alarm and original
     *   anchor; if past/missed while phone was off, jumps cleanly to the next canonical slot
     *   strictly after [nowMs] preserving original hour/minute/day-of-month.
     * - Normalizes missing anchor on active notes and clears stray repeat when due is null.
     */
    fun onBootReschedule(
        note: NoteEntity,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): NoteEntity {
        val dueMs = note.reminderDueAtMs ?: return if (
            note.reminderAnchorAtMs != null ||
            note.reminderRepeat != RepeatOption.NONE.value ||
            note.reminderCompleted
        ) {
            note.copy(
                reminderAnchorAtMs = null,
                reminderRepeat = RepeatOption.NONE.value,
                reminderCompleted = false
            )
        } else {
            note
        }

        if (note.archived || note.deletedAtMs != null || note.reminderCompleted) return note
        val repeat = RepeatOption.fromValue(note.reminderRepeat)
        if (repeat == RepeatOption.NONE) {
            return if (note.reminderAnchorAtMs != dueMs) {
                note.copy(reminderAnchorAtMs = dueMs)
            } else note
        }

        val anchorMs = note.reminderAnchorAtMs ?: dueMs
        if (dueMs > nowMs) {
            return if (note.reminderAnchorAtMs != anchorMs) {
                note.copy(reminderAnchorAtMs = anchorMs)
            } else note
        }

        val nextMs = nextOccurrenceAfter(
            anchorMs = anchorMs,
            repeatRaw = note.reminderRepeat,
            afterMs = nowMs,
            zoneId = zoneId
        ) ?: return note

        return note.copy(
            reminderAnchorAtMs = anchorMs,
            reminderDueAtMs = nextMs,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Sets a brand-new reminder date/time chosen by the user or AI, resetting the original anchor.
     */
    fun setCustomReminder(
        note: NoteEntity,
        dueAtMs: Long,
        repeatRaw: String,
        nowMs: Long = System.currentTimeMillis()
    ): NoteEntity {
        val repeat = RepeatOption.fromValue(repeatRaw).value
        return note.copy(
            reminderDueAtMs = dueAtMs,
            reminderAnchorAtMs = dueAtMs,
            reminderRepeat = repeat,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }

    /**
     * Clears the reminder and its anchor completely.
     */
    fun clearReminder(
        note: NoteEntity,
        nowMs: Long = System.currentTimeMillis()
    ): NoteEntity {
        return note.copy(
            reminderDueAtMs = null,
            reminderAnchorAtMs = null,
            reminderRepeat = RepeatOption.NONE.value,
            reminderCompleted = false,
            updatedAtMs = nowMs
        )
    }
}
