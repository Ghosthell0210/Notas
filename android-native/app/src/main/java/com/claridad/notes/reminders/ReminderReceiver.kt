package com.claridad.notes.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.claridad.notes.ClaridadApp
import com.claridad.notes.MainActivity
import com.claridad.notes.data.local.AppDatabase
import com.claridad.notes.diag.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_ID) ?: return
        val action = intent.action
        val firedOccurrenceMs = intent.getLongExtra(ReminderScheduler.EXTRA_OCCURRENCE_MS, -1L)
            .takeIf { it > 0L }

        val pendingResult = goAsync()
        AppLogger.i(TAG, "onReceive action=${action ?: "ALARM_FIRE"} noteId=$noteId occ=$firedOccurrenceMs")
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppLogger.init(context)
                val dao = AppDatabase.getInstance(context).noteDao()
                val note = dao.getById(noteId)
                val nowMs = System.currentTimeMillis()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                if (action == ACTION_COMPLETE || action == ACTION_SNOOZE_1H) {
                    if (note != null) {
                        val updated = if (action == ACTION_COMPLETE) {
                            ReminderEngine.onComplete(
                                note = note,
                                nowMs = nowMs,
                                firedOccurrenceMs = firedOccurrenceMs
                            )
                        } else {
                            ReminderEngine.onSnoozeOneHour(note = note, nowMs = nowMs)
                        }
                        if (updated != note) {
                            dao.upsert(updated)
                            ReminderScheduler.schedule(context, updated)
                        }
                    } else {
                        AppLogger.w(TAG, "Action $action ignored: note not found id=$noteId")
                    }
                    nm.cancel(noteId.hashCode())
                    return@launch
                }

                // Alarm fired: verify note is still active and broadcast isn't stale before notifying
                if (!ReminderEngine.shouldNotifyForAlarm(note, firedOccurrenceMs, nowMs)) {
                    AppLogger.i(TAG, "Skipped stale/inactive alarm id=$noteId occ=$firedOccurrenceMs noteFound=${note != null}")
                    return@launch
                }

                val currentNote = note ?: return@launch
                val title = currentNote.title.ifBlank {
                    intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_TITLE) ?: "Recordatorio"
                }
                val body = currentNote.summary.ifBlank {
                    currentNote.content.take(120).ifBlank {
                        intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_BODY).orEmpty()
                    }
                }
                val notifEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
                AppLogger.i(TAG, "Showing notification id=$noteId notifEnabled=$notifEnabled")
                showNotification(context, nm, noteId, title, body, firedOccurrenceMs)

                val advanced = ReminderEngine.onReminderFired(
                    note = currentNote,
                    nowMs = nowMs,
                    firedOccurrenceMs = firedOccurrenceMs
                )
                if (advanced != currentNote) {
                    dao.upsert(advanced)
                    ReminderScheduler.schedule(context, advanced)
                }
            } catch (err: Exception) {
                AppLogger.e(TAG, "Failed handling reminder broadcast action=$action noteId=$noteId", err)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showNotification(
        context: Context,
        nm: NotificationManager,
        noteId: String,
        title: String,
        body: String,
        firedOccurrenceMs: Long?
    ) {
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
            firedOccurrenceMs?.let { putExtra(ReminderScheduler.EXTRA_OCCURRENCE_MS, it) }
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
            firedOccurrenceMs?.let { putExtra(ReminderScheduler.EXTRA_OCCURRENCE_MS, it) }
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

        nm.notify(noteId.hashCode(), notification)
    }

    companion object {
        private const val TAG = "ClaridadReminder"
        const val ACTION_COMPLETE = "com.claridad.notes.ACTION_COMPLETE_REMINDER"
        const val ACTION_SNOOZE_1H = "com.claridad.notes.ACTION_SNOOZE_1H"
    }
}
