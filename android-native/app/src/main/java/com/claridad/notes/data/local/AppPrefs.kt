package com.claridad.notes.data.local

import android.content.Context

class AppPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var lastBackupExportMs: Long
        get() = prefs.getLong(KEY_LAST_BACKUP_MS, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_BACKUP_MS, value).apply() }

    var backupReminderDismissedUntilMs: Long
        get() = prefs.getLong(KEY_BACKUP_DISMISSED_UNTIL, 0L)
        set(value) { prefs.edit().putLong(KEY_BACKUP_DISMISSED_UNTIL, value).apply() }

    var biometricLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_LOCK, false)
        set(value) { prefs.edit().putBoolean(KEY_BIOMETRIC_LOCK, value).apply() }

    companion object {
        private const val PREFS_NAME = "claridad_prefs"
        private const val KEY_LAST_BACKUP_MS = "last_backup_export_ms"
        private const val KEY_BACKUP_DISMISSED_UNTIL = "backup_reminder_dismissed_until_ms"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
    }
}
