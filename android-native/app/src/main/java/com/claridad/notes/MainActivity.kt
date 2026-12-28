package com.claridad.notes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: NotesViewModel by viewModels()
    private var pendingImportReplaceAll: Boolean = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully by Android */ }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        handleDeepLink(intent)

        setContent {
            ClaridadTheme {
                val notes by viewModel.notes.collectAsState()
                val selectedNote by viewModel.selectedNote.collectAsState()
                val preview by viewModel.preview.collectAsState()
                val status by viewModel.statusMessage.collectAsState()
                val quickBusy by viewModel.quickBusy.collectAsState()
                val chatMessages by viewModel.chatMessages.collectAsState()
                val chatBusy by viewModel.chatBusy.collectAsState()
                val semanticMatches by viewModel.semanticMatches.collectAsState()
                val searchBusy by viewModel.searchBusy.collectAsState()

                var tab by remember { mutableIntStateOf(0) }
                var showBackupDialog by remember { mutableStateOf(false) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(status) {
                    status?.let {
                        snackbarHostState.showSnackbar(it)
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
                                    onClick = { tab = 0 },
                                    icon = { Icon(Icons.Default.Description, contentDescription = null) },
                                    label = { Text("Notas") }
                                )
                                NavigationBarItem(
                                    selected = tab == 1,
                                    onClick = { tab = 1 },
                                    icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                                    label = { Text("Recordatorios") }
                                )
                                NavigationBarItem(
                                    selected = tab == 2,
                                    onClick = { tab = 2 },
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
                                0 -> NotesListScreen(
                                    notes = notes,
                                    onOpenNote = { viewModel.openNote(it) },
                                    onCreateNote = { viewModel.createNewNote() },
                                    onOpenBackup = { showBackupDialog = true }
                                )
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
                                    onSaveReplyAsNote = { viewModel.saveTextAsNote(it) }
                                )
                            }
                        }
                    }

                    if (showBackupDialog) {
                        val archivedCount = notes.count { it.archived }
                        val pendingRemCount = notes.count {
                            !it.archived && it.reminderDueAtMs != null && !it.reminderCompleted
                        }
                        BackupDialog(
                            totalNotes = notes.size,
                            archivedNotes = archivedCount,
                            pendingReminders = pendingRemCount,
                            geminiConfigured = viewModel.geminiConfigured,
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val noteId = intent?.getStringExtra(ReminderScheduler.EXTRA_NOTE_ID) ?: return
        viewModel.openNoteById(noteId)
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
                viewModel.postMessage("Copia de seguridad exportada correctamente.")
            }.onFailure { err ->
                Log.w(TAG, "Backup export failed", err)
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
                viewModel.importBackupJson(rawJson, replaceAll)
            }.onFailure { err ->
                Log.w(TAG, "Backup import read failed", err)
                viewModel.postMessage("No se pudo leer la copia: ${err.message ?: "error inesperado"}")
            }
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
