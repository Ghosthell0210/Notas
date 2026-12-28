package com.claridad.notes

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.claridad.notes.data.local.AppPrefs
import com.claridad.notes.diag.AppLogger
import com.claridad.notes.diag.LogSanitizer
import com.claridad.notes.domain.AppPolicies
import com.claridad.notes.reminders.ReminderScheduler
import com.claridad.notes.ui.AiPreviewDialog
import com.claridad.notes.ui.NotesViewModel
import com.claridad.notes.ui.components.BackupDialog
import com.claridad.notes.ui.screens.AiChatScreen
import com.claridad.notes.ui.screens.NoteEditorScreen
import com.claridad.notes.ui.screens.NotesListScreen
import com.claridad.notes.ui.screens.RemindersScreen
import com.claridad.notes.ui.theme.ClaridadColors
import com.claridad.notes.ui.theme.ClaridadTheme
import com.claridad.notes.widget.ClaridadWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : FragmentActivity() {
    private val viewModel: NotesViewModel by viewModels()
    private lateinit var prefs: AppPrefs

    private var pendingImportReplaceAll: Boolean = false
    private var voiceTargetAppend: Boolean = false
    private var pendingIncomingIntent: Intent? = null
    private var lastBackupExportState by mutableLongStateOf(0L)
    private var backupDismissedUntilState by mutableLongStateOf(0L)
    private var biometricEnabledState by mutableStateOf(false)
    private var unlockedState by mutableStateOf(true)
    private var exactAlarmsEnabledState by mutableStateOf(true)

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        AppLogger.i(TAG, "POST_NOTIFICATIONS permission result granted=$granted")
    }

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val extraKeys = result.data?.extras?.keySet()?.sorted()?.joinToString(",").orEmpty()
        AppLogger.i(TAG, "speechLauncher resultCode=${result.resultCode} append=$voiceTargetAppend extraKeys=[$extraKeys]")
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            AppLogger.i(TAG, "speechLauncher textLen=${spoken.length}")
            if (spoken.isNotEmpty()) {
                if (voiceTargetAppend && viewModel.selectedNote.value != null) {
                    viewModel.appendDictatedText(spoken)
                } else {
                    viewModel.createNoteFromIncomingText(title = "", content = spoken, autoAnalyze = true)
                }
            } else {
                viewModel.postMessage("No se reconoció texto en el dictado.")
            }
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            writeBackupToUri(uri)
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            readBackupFromUri(uri, pendingImportReplaceAll)
        }
    }

    private val saveLogLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            writeLogToUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        lastBackupExportState = prefs.lastBackupExportMs
        backupDismissedUntilState = prefs.backupReminderDismissedUntilMs
        biometricEnabledState = prefs.biometricLockEnabled
        unlockedState = !(biometricEnabledState && isBiometricAvailable())
        exactAlarmsEnabledState = canScheduleExactAlarms()
        AppLogger.i(TAG, "onCreate savedInstance=${savedInstanceState != null} action=${intent?.action} biometricEnabled=$biometricEnabledState unlocked=$unlockedState exactAlarms=$exactAlarmsEnabledState")

        requestNotificationPermissionIfNeeded()
        if (unlockedState) {
            handleIncomingIntent(intent)
        } else {
            pendingIncomingIntent = intent
            AppLogger.i(TAG, "Deferred incoming intent until unlock action=${intent?.action}")
            promptBiometricUnlock()
        }

        setContent {
            ClaridadTheme {
                if (!unlockedState) {
                    LockScreen(onUnlock = { promptBiometricUnlock() })
                    return@ClaridadTheme
                }

                val notes by viewModel.notes.collectAsState()
                val selectedNote by viewModel.selectedNote.collectAsState()
                val preview by viewModel.preview.collectAsState()
                val notice by viewModel.notice.collectAsState()
                val quickBusy by viewModel.quickBusy.collectAsState()
                val chatMessages by viewModel.chatMessages.collectAsState()
                val chatBusy by viewModel.chatBusy.collectAsState()
                val semanticMatches by viewModel.semanticMatches.collectAsState()
                val searchBusy by viewModel.searchBusy.collectAsState()

                var tab by remember { mutableIntStateOf(0) }
                var showBackupDialog by remember { mutableStateOf(false) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(notice) {
                    notice?.let { current ->
                        val result = snackbarHostState.showSnackbar(
                            message = current.message,
                            actionLabel = current.undoLabel,
                            duration = if (current.undoLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            current.onUndo?.invoke()
                        }
                        viewModel.clearStatus()
                    }
                }

                Scaffold(
                    containerColor = ClaridadColors.Canvas,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        if (selectedNote == null && tab != 2) {
                            FloatingActionButton(
                                onClick = { viewModel.createNewNote(withReminderInOneHour = tab == 1) },
                                containerColor = ClaridadColors.Accent,
                                contentColor = Color.White
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Nueva nota")
                            }
                        }
                    },
                    bottomBar = {
                        if (selectedNote == null) {
                            NavigationBar(containerColor = ClaridadColors.Surface) {
                                NavigationBarItem(
                                    selected = tab == 0,
                                    onClick = { tab = 0; AppLogger.d(TAG, "Tab -> Notas") },
                                    icon = { Icon(Icons.Default.Description, contentDescription = null) },
                                    label = { Text("Notas") }
                                )
                                NavigationBarItem(
                                    selected = tab == 1,
                                    onClick = { tab = 1; AppLogger.d(TAG, "Tab -> Recordatorios") },
                                    icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                                    label = { Text("Recordatorios") }
                                )
                                NavigationBarItem(
                                    selected = tab == 2,
                                    onClick = { tab = 2; AppLogger.d(TAG, "Tab -> IA") },
                                    icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                    label = { Text("IA") }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding)) {
                        val active = selectedNote
                        if (active != null) {
                            NoteEditorScreen(
                                note = active,
                                quickBusy = quickBusy,
                                geminiConfigured = viewModel.geminiConfigured,
                                onBack = { viewModel.closeEditor() },
                                onChange = { viewModel.updateDraft(it) },
                                onAnalyze = { viewModel.analyzeCurrentNote() },
                                onStartDictation = { launchVoiceInput(appendToCurrent = true) },
                                onQuickAction = { viewModel.runQuickAction(it) },
                                onToggleArchive = { viewModel.toggleArchive(active) },
                                onSetReminder = { dueMs, repeatRaw -> viewModel.setReminder(dueMs, repeatRaw) },
                                onSetReminderRepeat = { repeatRaw -> viewModel.setReminderRepeat(repeatRaw) },
                                onClearReminder = { viewModel.clearReminder() },
                                onDelete = { viewModel.deleteNote(active.id) }
                            )
                            if (preview.open) {
                                AiPreviewDialog(
                                    state = preview,
                                    originalTitle = active.title,
                                    originalContent = active.content,
                                    onDismiss = { viewModel.dismissPreview() },
                                    onApply = { t, c, cat, s, tasks, ideas, rem ->
                                        viewModel.applyPreview(t, c, cat, s, tasks, ideas, rem)
                                    }
                                )
                            }
                        } else {
                            when (tab) {
                                0 -> {
                                    val nonDeletedCount = notes.count { it.deletedAtMs == null }
                                    val showBackupReminder = AppPolicies.shouldRemindBackup(
                                        lastExportMs = lastBackupExportState,
                                        nowMs = System.currentTimeMillis(),
                                        nonDeletedNotesCount = nonDeletedCount,
                                        dismissedUntilMs = backupDismissedUntilState
                                    )
                                    NotesListScreen(
                                        notes = notes,
                                        showBackupReminder = showBackupReminder,
                                        onDismissBackupReminder = {
                                            val until = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(7)
                                            prefs.backupReminderDismissedUntilMs = until
                                            backupDismissedUntilState = until
                                        },
                                        onOpenNote = { viewModel.openNote(it) },
                                        onCreateNote = { viewModel.createNewNote() },
                                        onStartVoiceNote = { launchVoiceInput(appendToCurrent = false) },
                                        onRestoreFromTrash = { viewModel.restoreFromTrash(it) },
                                        onDeletePermanently = { viewModel.deletePermanently(it) },
                                        onEmptyTrash = { viewModel.emptyTrash() },
                                        onOpenBackup = { showBackupDialog = true }
                                    )
                                }
                                1 -> RemindersScreen(
                                    notes = notes,
                                    onOpenNote = { viewModel.openNote(it) },
                                    onToggleComplete = { viewModel.toggleReminderCompleted(it) },
                                    onSnooze = { viewModel.snoozeReminderOneHour(it) },
                                    onSnoozeTomorrow = { viewModel.snoozeReminderTomorrow(it) }
                                )
                                2 -> AiChatScreen(
                                    notes = notes,
                                    messages = chatMessages,
                                    chatBusy = chatBusy,
                                    searchMatches = semanticMatches,
                                    searchBusy = searchBusy,
                                    geminiConfigured = viewModel.geminiConfigured,
                                    onSendChat = { viewModel.sendChatMessage(it) },
                                    onClearChat = { viewModel.clearChat() },
                                    onSemanticSearch = { viewModel.runSemanticSearch(it) },
                                    onClearSearch = { viewModel.clearSemanticSearch() },
                                    onOpenNote = { viewModel.openNote(it) },
                                    onSaveReplyAsNote = { viewModel.saveTextAsNote(it) },
                                    onAppendTasksToNote = { noteId, tasks -> viewModel.appendTasksToNote(noteId, tasks) }
                                )
                            }
                        }
                    }

                    if (showBackupDialog) {
                        val archivedCount = notes.count { it.deletedAtMs == null && it.archived }
                        val trashedCount = notes.count { it.deletedAtMs != null }
                        val pendingRemCount = notes.count {
                            it.deletedAtMs == null && !it.archived && it.reminderDueAtMs != null && !it.reminderCompleted
                        }
                        val bioAvailable = isBiometricAvailable()
                        var logRefreshTick by remember { mutableIntStateOf(0) }
                        val logStats = remember(logRefreshTick) { AppLogger.getStats() }
                        val recentLogs = remember(logRefreshTick) { AppLogger.getRecentLines(12) }
                        BackupDialog(
                            totalNotes = notes.count { it.deletedAtMs == null },
                            archivedNotes = archivedCount,
                            trashedNotes = trashedCount,
                            pendingReminders = pendingRemCount,
                            lastBackupExportMs = lastBackupExportState,
                            biometricAvailable = bioAvailable,
                            biometricEnabled = biometricEnabledState,
                            onToggleBiometric = { enabled ->
                                prefs.biometricLockEnabled = enabled
                                biometricEnabledState = enabled
                                AppLogger.i(TAG, "Biometric lock set to $enabled")
                                viewModel.postMessage(
                                    if (enabled) "Bloqueo con huella/PIN activado" else "Bloqueo desactivado"
                                )
                            },
                            geminiConfigured = viewModel.geminiConfigured,
                            exactAlarmsEnabled = exactAlarmsEnabledState,
                            onOpenExactAlarmSettings = { openExactAlarmSettings() },
                            logStats = logStats,
                            recentLogLines = recentLogs,
                            onShareLog = { shareDiagnosticLog() },
                            onSaveLog = {
                                val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
                                saveLogLauncher.launch("claridad-notes-log-$stamp.txt")
                            },
                            onCopyLog = { copyDiagnosticLog() },
                            onClearLog = {
                                AppLogger.clear(this@MainActivity)
                                logRefreshTick++
                                viewModel.postMessage("Registro de diagnóstico limpiado.")
                            },
                            onExportBackup = {
                                showBackupDialog = false
                                val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                exportBackupLauncher.launch("claridad-notes-backup-$stamp.json")
                            },
                            onImportBackup = { replaceAll ->
                                showBackupDialog = false
                                pendingImportReplaceAll = replaceAll
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onDismiss = { showBackupDialog = false }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        exactAlarmsEnabledState = canScheduleExactAlarms()
    }

    override fun onStop() {
        viewModel.flushPendingDraft()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (unlockedState) {
            handleIncomingIntent(intent)
        } else {
            pendingIncomingIntent = intent
            AppLogger.i(TAG, "Deferred onNewIntent until unlock action=${intent.action}")
            promptBiometricUnlock()
        }
    }

    private fun processPendingIntentIfAny() {
        val pending = pendingIncomingIntent ?: return
        pendingIncomingIntent = null
        handleIncomingIntent(pending)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        // Handle text shared from other apps (ACTION_SEND)
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val sharedTitle = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            AppLogger.i(TAG, "Incoming ACTION_SEND textLen=${sharedText.length} titleLen=${sharedTitle.length}")
            if (sharedText.isNotEmpty()) {
                viewModel.createNoteFromIncomingText(sharedTitle, sharedText, autoAnalyze = false)
                intent.action = null
            }
            return
        }

        // Handle quick actions from home screen widget
        when (val quick = intent.getStringExtra(ClaridadWidgetProvider.EXTRA_QUICK_ACTION)) {
            ClaridadWidgetProvider.QUICK_NEW_NOTE -> {
                AppLogger.i(TAG, "Widget quick action=$quick")
                viewModel.createNewNote()
                intent.removeExtra(ClaridadWidgetProvider.EXTRA_QUICK_ACTION)
                return
            }
            ClaridadWidgetProvider.QUICK_NEW_VOICE -> {
                AppLogger.i(TAG, "Widget quick action=$quick unlocked=$unlockedState")
                intent.removeExtra(ClaridadWidgetProvider.EXTRA_QUICK_ACTION)
                if (unlockedState) launchVoiceInput(appendToCurrent = false)
                return
            }
        }

        // Handle notification deep link
        val noteId = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE_ID) ?: return
        AppLogger.i(TAG, "Deep link noteId=$noteId")
        viewModel.openNoteById(noteId)
    }

    private fun launchVoiceInput(appendToCurrent: Boolean) {
        voiceTargetAppend = appendToCurrent
        AppLogger.i(TAG, "Launching speech recognizer append=$appendToCurrent")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (appendToCurrent) "Dictar texto..." else "Dictar nueva nota...")
        }
        runCatching {
            speechLauncher.launch(intent)
        }.onFailure { err ->
            AppLogger.w(TAG, "Speech recognizer unavailable", err)
            viewModel.postMessage("Este teléfono no tiene dictado por voz disponible.")
        }
    }

    private fun isBiometricAvailable(): Boolean {
        val manager = BiometricManager.from(this)
        val result = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun promptBiometricUnlock() {
        if (!isBiometricAvailable()) {
            AppLogger.w(TAG, "Biometric unavailable during unlock prompt; unlocking")
            unlockedState = true
            processPendingIntentIfAny()
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    AppLogger.i(TAG, "Biometric auth succeeded")
                    unlockedState = true
                    processPendingIntentIfAny()
                }

                override fun onAuthenticationFailed() {
                    AppLogger.w(TAG, "Biometric auth failed (attempt not recognized)")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    AppLogger.w(TAG, "Biometric auth error=$errorCode msg=$errString")
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Claridad Notes")
            .setSubtitle("Confirma tu identidad para abrir tus notas")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    private fun shareDiagnosticLog() {
        lifecycleScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) { AppLogger.buildExportFile(this@MainActivity) }
                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${applicationContext.packageName}.fileprovider",
                    file
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Claridad Notes — Log de diagnóstico")
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(sendIntent, "Compartir log de diagnóstico"))
            }.onFailure { err ->
                AppLogger.e(TAG, "Failed sharing diagnostic log", err)
                viewModel.postMessage("No se pudo compartir el log: ${err.message ?: "error inesperado"}")
            }
        }
    }

    private fun writeLogToUri(uri: Uri) {
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val logText = AppLogger.buildExportText(this@MainActivity)
                    val out = contentResolver.openOutputStream(uri)
                        ?: error("No se pudo abrir el archivo de destino.")
                    out.use { stream ->
                        stream.write(logText.toByteArray(Charsets.UTF_8))
                    }
                }
            }.onSuccess {
                AppLogger.i(TAG, "Diagnostic log saved to SAF URI")
                viewModel.postMessage("Log guardado correctamente. Ya puedes enviármelo.")
            }.onFailure { err ->
                AppLogger.e(TAG, "Diagnostic log save failed", err)
                viewModel.postMessage("No se pudo guardar el log: ${err.message ?: "error inesperado"}")
            }
        }
    }

    private fun copyDiagnosticLog() {
        lifecycleScope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    LogSanitizer.truncateForClipboard(AppLogger.buildExportText(this@MainActivity))
                }
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Claridad Notes Log", text))
            }.onSuccess {
                AppLogger.i(TAG, "Diagnostic log copied to clipboard")
                viewModel.postMessage("Log copiado al portapapeles.")
            }.onFailure { err ->
                AppLogger.e(TAG, "Diagnostic log copy failed", err)
                viewModel.postMessage("No se pudo copiar el log: ${err.message ?: "error inesperado"}")
            }
        }
    }

    private fun writeBackupToUri(uri: Uri) {
        lifecycleScope.launch {
            runCatching {
                val jsonPayload = viewModel.buildBackupJson()
                withContext(Dispatchers.IO) {
                    val out = contentResolver.openOutputStream(uri)
                        ?: error("No se pudo abrir el archivo de destino.")
                    out.use { stream ->
                        stream.write(jsonPayload.toByteArray(Charsets.UTF_8))
                    }
                }
            }.onSuccess {
                val now = System.currentTimeMillis()
                prefs.lastBackupExportMs = now
                lastBackupExportState = now
                AppLogger.i(TAG, "Backup exported successfully to SAF URI")
                viewModel.postMessage("Copia de seguridad exportada correctamente.")
            }.onFailure { err ->
                AppLogger.e(TAG, "Backup export failed", err)
                viewModel.postMessage("No se pudo exportar la copia: ${err.message ?: "error inesperado"}")
            }
        }
    }

    private fun readBackupFromUri(uri: Uri, replaceAll: Boolean) {
        lifecycleScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    val input = contentResolver.openInputStream(uri)
                        ?: error("No se pudo abrir el archivo seleccionado.")
                    input.bufferedReader(Charsets.UTF_8).use { reader ->
                        val text = reader.readText()
                        if (text.length > MAX_BACKUP_CHARS) {
                            error("El archivo supera el tamaño máximo permitido (10 MB).")
                        }
                        text
                    }
                }
                raw
            }.onSuccess { rawJson ->
                AppLogger.i(TAG, "Backup read ok chars=${rawJson.length} replaceAll=$replaceAll")
                viewModel.importBackupJson(rawJson, replaceAll)
            }.onFailure { err ->
                AppLogger.e(TAG, "Backup import read failed", err)
                viewModel.postMessage("No se pudo leer la copia: ${err.message ?: "error inesperado"}")
            }
        }
    }

    private fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return runCatching {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        }.getOrDefault(false)
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        AppLogger.i(TAG, "Opening exact alarm settings")
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }.onFailure { err ->
            AppLogger.w(TAG, "Could not open exact alarm settings", err)
            viewModel.postMessage("No se pudo abrir los ajustes de alarmas exactas.")
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private companion object {
        const val TAG = "ClaridadMain"
        const val MAX_BACKUP_CHARS = 10_000_000
    }
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Text("Claridad Notes", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Tus notas están bloqueadas.", color = ClaridadColors.InkMuted, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onUnlock,
                colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
            ) {
                Text("Desbloquear", color = Color.White, fontSize = 14.sp)
            }
        }
    }
}
