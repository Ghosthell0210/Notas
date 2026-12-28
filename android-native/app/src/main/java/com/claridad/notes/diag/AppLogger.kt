package com.claridad.notes.diag

import android.app.ActivityManager
import android.app.AlarmManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.claridad.notes.BuildConfig
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class LogStats(
    val fileBytes: Long,
    val totalLines: Int,
    val warnCount: Int,
    val errorCount: Int,
    val fatalCount: Int
)

/**
 * Persistent rotating diagnostic logger stored strictly inside app-private filesDir/logs/.
 * Captures INFO/WARN/ERROR/FATAL events and uncaught exceptions synchronously so crashes
 * can be exported and inspected without relying on adb/logcat.
 */
object AppLogger {
    private const val INTERNAL_TAG = "ClaridadLog"
    private const val LOG_DIR_NAME = "logs"
    private const val CURRENT_LOG_NAME = "claridad_debug.log"
    private const val PREV_LOG_NAME = "claridad_debug.prev.log"
    private const val EXPORT_LOG_NAME = "claridad_export.txt"
    private const val MAX_FILE_BYTES = 512L * 1024L
    private const val MAX_MEMORY_LINES = 60

    private val lock = Any()
    private val recentBuffer = ArrayDeque<String>(MAX_MEMORY_LINES)
    private val writerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "claridad-log-writer").apply { isDaemon = true }
    }
    private var logDir: File? = null
    private var currentFile: File? = null
    private var prevFile: File? = null
    private var exportFile: File? = null
    private var extraSecrets: List<String> = emptyList()
    private var crashHandlerInstalled = false
    private var initialized = false

    fun init(context: Context) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            if (initialized) return
            try {
                val dir = File(appCtx.filesDir, LOG_DIR_NAME).apply { mkdirs() }
                logDir = dir
                currentFile = File(dir, CURRENT_LOG_NAME)
                prevFile = File(dir, PREV_LOG_NAME)
                exportFile = File(dir, EXPORT_LOG_NAME)
                extraSecrets = buildList {
                    val key = BuildConfig.GEMINI_API_KEY
                    if (key.isNotBlank()) add(key)
                }
                preloadTailLocked()
                initialized = true
            } catch (err: Exception) {
                Log.w(INTERNAL_TAG, "Failed initializing persistent logger", err)
            }
        }
        installCrashHandler()
        i("App", buildDeviceBanner(appCtx))
    }

    private fun installCrashHandler() {
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    writeEntrySync("FATAL", "Crash", thread.name, "Uncaught exception", throwable)
                } catch (err: Exception) {
                    Log.e(INTERNAL_TAG, "Failed writing crash log", err)
                }
                previous?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    fun d(tag: String, message: String) {
        Log.d(tag, LogSanitizer.sanitize(message, extraSecrets))
        enqueueEntry("DEBUG", tag, Thread.currentThread().name, message, null)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, LogSanitizer.sanitize(message, extraSecrets))
        enqueueEntry("INFO", tag, Thread.currentThread().name, message, null)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        val safeMsg = LogSanitizer.sanitize(message, extraSecrets)
        if (throwable != null) Log.w(tag, safeMsg, throwable) else Log.w(tag, safeMsg)
        enqueueEntry("WARN", tag, Thread.currentThread().name, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val safeMsg = LogSanitizer.sanitize(message, extraSecrets)
        if (throwable != null) Log.e(tag, safeMsg, throwable) else Log.e(tag, safeMsg)
        enqueueEntry("ERROR", tag, Thread.currentThread().name, message, throwable)
    }

    private fun enqueueEntry(
        level: String,
        tag: String,
        threadName: String,
        message: String,
        throwable: Throwable?
    ) {
        val timestampMs = System.currentTimeMillis()
        val entry = LogSanitizer.formatEntry(
            timestampMs = timestampMs,
            level = level,
            tag = tag,
            threadName = threadName,
            message = message,
            throwable = throwable,
            extraSecrets = extraSecrets
        )
        synchronized(lock) {
            appendRecentLocked(entry.lineSequence().firstOrNull() ?: entry)
        }
        try {
            writerExecutor.execute { appendToDisk(entry) }
        } catch (err: Exception) {
            Log.w(INTERNAL_TAG, "Failed enqueueing async log entry", err)
        }
    }

    private fun writeEntrySync(
        level: String,
        tag: String,
        threadName: String,
        message: String,
        throwable: Throwable?
    ) {
        val entry = LogSanitizer.formatEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            threadName = threadName,
            message = message,
            throwable = throwable,
            extraSecrets = extraSecrets
        )
        synchronized(lock) {
            appendRecentLocked(entry.lineSequence().firstOrNull() ?: entry)
        }
        appendToDisk(entry)
    }

    private fun appendToDisk(entry: String) {
        synchronized(lock) {
            val file = currentFile ?: return
            try {
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val backup = prevFile
                    if (backup != null) {
                        if (backup.exists()) backup.delete()
                        file.renameTo(backup)
                    } else {
                        file.writeText("", Charsets.UTF_8)
                    }
                }
                file.appendText(entry + "\n", Charsets.UTF_8)
            } catch (err: Exception) {
                Log.w(INTERNAL_TAG, "Failed appending log entry", err)
            }
        }
    }

    private fun awaitPendingWrites() {
        try {
            writerExecutor.submit {}.get(2, TimeUnit.SECONDS)
        } catch (err: Exception) {
            Log.w(INTERNAL_TAG, "Timed out waiting for log writer flush", err)
        }
    }

    private fun preloadTailLocked() {
        val file = currentFile ?: return
        if (!file.exists()) return
        try {
            val tail = file.readLines(Charsets.UTF_8).takeLast(MAX_MEMORY_LINES)
            recentBuffer.clear()
            for (line in tail) {
                recentBuffer.addLast(line)
            }
        } catch (err: Exception) {
            Log.w(INTERNAL_TAG, "Failed reading tail of log file", err)
        }
    }

    private fun appendRecentLocked(line: String) {
        if (recentBuffer.size >= MAX_MEMORY_LINES) {
            recentBuffer.removeFirst()
        }
        recentBuffer.addLast(line)
    }

    fun getRecentLines(maxLines: Int = 12): List<String> = synchronized(lock) {
        val list = recentBuffer.toList()
        if (list.size <= maxLines) list else list.takeLast(maxLines)
    }

    fun getStats(): LogStats {
        awaitPendingWrites()
        return synchronized(lock) {
            val cur = currentFile
            val prev = prevFile
            val bytes = (cur?.takeIf { it.exists() }?.length() ?: 0L) +
                (prev?.takeIf { it.exists() }?.length() ?: 0L)
            val lines = try {
                val all = mutableListOf<String>()
                if (prev != null && prev.exists()) all.addAll(prev.readLines(Charsets.UTF_8))
                if (cur != null && cur.exists()) all.addAll(cur.readLines(Charsets.UTF_8))
                all
            } catch (err: Exception) {
                Log.w(INTERNAL_TAG, "Failed computing log stats", err)
                recentBuffer.toList()
            }
            val summary = LogSanitizer.buildSummary(lines)
            LogStats(
                fileBytes = bytes,
                totalLines = summary.totalLines,
                warnCount = summary.warnCount,
                errorCount = summary.errorCount,
                fatalCount = summary.fatalCount
            )
        }
    }

    fun buildExportText(context: Context): String {
        awaitPendingWrites()
        val header = buildString {
            appendLine("=== CLARIDAD NOTES DIAGNOSTIC LOG ===")
            appendLine(buildDeviceBanner(context.applicationContext))
            appendLine("=====================================")
            appendLine()
        }
        val body = synchronized(lock) {
            try {
                buildString {
                    val prev = prevFile
                    val cur = currentFile
                    if (prev != null && prev.exists()) {
                        appendLine("--- Log anterior ---")
                        append(prev.readText(Charsets.UTF_8))
                        if (!endsWith("\n")) appendLine()
                    }
                    if (cur != null && cur.exists()) {
                        appendLine("--- Log actual ---")
                        append(cur.readText(Charsets.UTF_8))
                    } else {
                        appendLine("(Sin entradas registradas todavía)")
                    }
                }
            } catch (err: Exception) {
                Log.w(INTERNAL_TAG, "Failed reading export log text", err)
                "(Error leyendo el archivo de log: ${err.message})"
            }
        }
        return LogSanitizer.sanitize(header + body, extraSecrets)
    }

    fun buildExportFile(context: Context): File {
        val text = buildExportText(context)
        return synchronized(lock) {
            val dir = logDir ?: File(context.applicationContext.filesDir, LOG_DIR_NAME).apply { mkdirs() }
            val out = exportFile ?: File(dir, EXPORT_LOG_NAME).also { exportFile = it }
            out.writeText(text, Charsets.UTF_8)
            out
        }
    }

    fun clear(context: Context) {
        awaitPendingWrites()
        synchronized(lock) {
            recentBuffer.clear()
            listOf(currentFile, prevFile, exportFile).forEach { file ->
                try {
                    if (file != null && file.exists()) file.delete()
                } catch (err: Exception) {
                    Log.w(INTERNAL_TAG, "Failed deleting log file=${file?.name}", err)
                }
            }
        }
        i("App", "Log reiniciado por el usuario (${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE})")
    }

    private fun buildDeviceBanner(context: Context): String {
        val notifEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
        val exactAlarms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
            }.getOrDefault(false)
        } else {
            true
        }
        val freeStorageMb = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            (stat.availableBytes / (1024L * 1024L)).toString()
        }.getOrDefault("?")
        val memInfo = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            "${info.availMem / (1024L * 1024L)}/${info.totalMem / (1024L * 1024L)}MB"
        }.getOrDefault("?")

        return buildString {
            append("session_start ")
            append("app=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) ")
            append("debug=${BuildConfig.DEBUG} ")
            append("device=${Build.MANUFACTURER} ${Build.MODEL} ")
            append("android=${Build.VERSION.RELEASE}(SDK ${Build.VERSION.SDK_INT}) ")
            append("locale=${Locale.getDefault().toLanguageTag()} ")
            append("tz=${TimeZone.getDefault().id} ")
            append("geminiConfigured=${BuildConfig.GEMINI_API_KEY.isNotBlank()} ")
            append("model=${BuildConfig.GEMINI_MODEL} ")
            append("notifEnabled=$notifEnabled ")
            append("exactAlarms=$exactAlarms ")
            append("freeStorageMB=$freeStorageMb ")
            append("ram=$memInfo")
        }
    }
}
