package com.claridad.notes.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.claridad.notes.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDatabase.getInstance(context).noteDao()
                val nowMs = System.currentTimeMillis()
                val pending = dao.getPendingReminders()
                for (note in pending) {
                    val reconciled = ReminderEngine.onBootReschedule(note, nowMs)
                    if (reconciled != note) {
                        dao.upsert(reconciled)
                    }
                    ReminderScheduler.schedule(context, reconciled)
                }
            } catch (err: Exception) {
                Log.w(TAG, "Failed rescheduling reminders on $action", err)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ClaridadBoot"
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED
        )
    }
}
