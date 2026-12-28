package com.claridad.notes

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.claridad.notes.data.local.AppDatabase
import com.claridad.notes.data.local.Converters
import com.claridad.notes.data.repository.NotesRepository
import com.claridad.notes.diag.AppLogger

class ClaridadApp : Application() {
    lateinit var repository: NotesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        Converters.onDecodeError = { field, err ->
            AppLogger.w("DB", "Failed decoding Room JSON field=$field", err)
        }
        createReminderChannel()
        val db = AppDatabase.getInstance(this)
        repository = NotesRepository(this, db.noteDao())
        AppLogger.i("App", "ClaridadApp initialized")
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
