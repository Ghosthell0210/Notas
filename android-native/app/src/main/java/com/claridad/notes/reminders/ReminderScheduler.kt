package com.claridad.notes.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.diag.AppLogger

object ReminderScheduler {
    private const val TAG = "ClaridadScheduler"
    const val EXTRA_NOTE_ID = "extra_note_id"
    const val EXTRA_NOTE_TITLE = "extra_note_title"
    const val EXTRA_NOTE_BODY = "extra_note_body"
    const val EXTRA_OCCURRENCE_MS = "extra_occurrence_ms"

    fun schedule(context: Context, note: NoteEntity) {
        val dueMs = note.reminderDueAtMs
        if (dueMs == null || note.reminderCompleted || note.archived || note.deletedAtMs != null || dueMs <= System.currentTimeMillis()) {
            cancel(context, note.id)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_NOTE_ID, note.id)
            putExtra(EXTRA_NOTE_TITLE, note.title.ifBlank { "Recordatorio" })
            putExtra(EXTRA_NOTE_BODY, note.summary.ifBlank { note.content.take(120) })
            putExtra(EXTRA_OCCURRENCE_MS, dueMs)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            note.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueMs, pendingIntent)
                AppLogger.i(TAG, "Scheduled EXACT alarm id=${note.id} dueMs=$dueMs repeat=${note.reminderRepeat}")
                return
            } catch (err: SecurityException) {
                AppLogger.w(TAG, "Exact alarm denied id=${note.id}, falling back to inexact alarm", err)
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueMs, pendingIntent)
        AppLogger.i(TAG, "Scheduled INEXACT alarm id=${note.id} dueMs=$dueMs repeat=${note.reminderRepeat} canExact=$canExact")
    }

    fun cancel(context: Context, noteId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            noteId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            AppLogger.d(TAG, "Cancelled alarm id=$noteId")
        }
    }
}
