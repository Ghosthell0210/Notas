package com.claridad.notes

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.claridad.notes.data.local.AppDatabase
import com.claridad.notes.data.local.Converters
import com.claridad.notes.data.repository.NotesRepository

class ClaridadApp : Application() {
    lateinit var repository: NotesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        Converters.onDecodeError = { field, err ->
            Log.w("ClaridadDB", "Failed decoding Room JSON field=$field", err)
        }
        createReminderChannel()
        val db = AppDatabase.getInstance(this)
        repository = NotesRepository(this, db.noteDao())
    }

    private fun createReminderChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                REMINDER_CHANNEL_ID,
                "Recordatorios",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alertas de recordatorios de Claridad Notes"
                enableVibration(true)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val REMINDER_CHANNEL_ID = "claridad_reminders"
    }
}
