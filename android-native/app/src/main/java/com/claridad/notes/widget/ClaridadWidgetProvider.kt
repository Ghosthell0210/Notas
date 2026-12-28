package com.claridad.notes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.claridad.notes.MainActivity
import com.claridad.notes.R
import com.claridad.notes.data.local.AppDatabase
import com.claridad.notes.diag.AppLogger
import com.claridad.notes.ui.components.formatReminderSmart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ClaridadWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } catch (err: Exception) {
                AppLogger.e(TAG, "Widget update failed", err)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ClaridadWidget"
        const val EXTRA_QUICK_ACTION = "extra_quick_action"
        const val QUICK_NEW_NOTE = "new_note"
        const val QUICK_NEW_VOICE = "new_voice"

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, ClaridadWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    updateWidgets(appCtx, manager, ids)
                } catch (err: Exception) {
                    AppLogger.e(TAG, "Widget refresh failed", err)
                }
            }
        }

        private suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val dao = AppDatabase.getInstance(context).noteDao()
            val pending = dao.getPendingReminders().sortedBy { it.reminderDueAtMs ?: Long.MAX_VALUE }
            val summaryLine = when (pending.size) {
                0 -> "Sin recordatorios pendientes"
                1 -> "1 recordatorio pendiente"
                else -> "${pending.size} recordatorios pendientes"
            }
            val listText = if (pending.isEmpty()) {
                "Toca + Nota o + Voz para crear una nota rápida."
            } else {
                pending.take(3).joinToString("\n") { note ->
                    val time = note.reminderDueAtMs?.let { formatReminderSmart(it) } ?: ""
                    val title = note.title.ifBlank { "Recordatorio" }.take(28)
                    "• $title ($time)"
                }
            }

            val openAppIntent = PendingIntent.getActivity(
                context,
                9100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val newNoteIntent = PendingIntent.getActivity(
                context,
                9101,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_QUICK_ACTION, QUICK_NEW_NOTE)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val newVoiceIntent = PendingIntent.getActivity(
                context,
                9102,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_QUICK_ACTION, QUICK_NEW_VOICE)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_claridad).apply {
                    setTextViewText(R.id.widget_subtitle, summaryLine)
                    setTextViewText(R.id.widget_items, listText)
                    setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                    setOnClickPendingIntent(R.id.widget_btn_new, newNoteIntent)
                    setOnClickPendingIntent(R.id.widget_btn_voice, newVoiceIntent)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}
