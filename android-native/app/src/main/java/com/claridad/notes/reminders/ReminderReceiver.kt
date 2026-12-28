package com.claridad.notes.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.claridad.notes.ClaridadApp
import com.claridad.notes.MainActivity
import com.claridad.notes.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_ID) ?: return
        val action = intent.action

        if (action == ACTION_COMPLETE || action == ACTION_SNOOZE_1H) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = AppDatabase.getInstance(context).noteDao()
                    val note = dao.getById(noteId)
                    if (note != null) {
                        if (action == ACTION_COMPLETE) {
                            dao.upsert(note.copy(reminderCompleted = true, updatedAtMs = System.currentTimeMillis()))
                            ReminderScheduler.cancel(context, noteId)
                        } else {
                            val snoozeMs = System.currentTimeMillis() + 60 * 60 * 1000L
                            val updated = note.copy(
                                reminderDueAtMs = snoozeMs,
                                reminderCompleted = false,
                                updatedAtMs = System.currentTimeMillis()
                            )
                            dao.upsert(updated)
                            ReminderScheduler.schedule(context, updated)
                        }
                    }
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(noteId.hashCode())
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val title = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_TITLE) ?: "Recordatorio"
        val body = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_BODY).orEmpty()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            noteId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completeIntent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = ACTION_COMPLETE
            putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
        }
        val completePending = PendingIntent.getBroadcast(
            context,
            (noteId + "_done").hashCode(),
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = ACTION_SNOOZE_1H
            putExtra(ReminderScheduler.EXTRA_NOTE_ID, noteId)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            (noteId + "_snooze").hashCode(),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ClaridadApp.REMINDER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body.ifBlank { "Toca para abrir tu nota." })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "Completar", completePending)
            .addAction(0, "+1 hora", snoozePending)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(noteId.hashCode(), notification)
    }

    companion object {
        const val ACTION_COMPLETE = "com.claridad.notes.ACTION_COMPLETE_REMINDER"
        const val ACTION_SNOOZE_1H = "com.claridad.notes.ACTION_SNOOZE_1H"
    }
}
