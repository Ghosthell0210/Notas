package com.claridad.notes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.claridad.notes.reminders.ReminderScheduler
import com.claridad.notes.ui.AiChatScreen
import com.claridad.notes.ui.AiPreviewDialog
import com.claridad.notes.ui.NoteEditorScreen
import com.claridad.notes.ui.NotesListScreen
import com.claridad.notes.ui.NotesViewModel
import com.claridad.notes.ui.RemindersScreen
import com.claridad.notes.ui.theme.ClaridadColors
import com.claridad.notes.ui.theme.ClaridadTheme

class MainActivity : ComponentActivity() {
    private val viewModel: NotesViewModel by viewModels()

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully by Android */ }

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
                                onBack = { viewModel.closeEditor() },
                                onChange = { viewModel.updateDraft(it) },
                                onAnalyze = { viewModel.analyzeCurrentNote() },
                                onQuickAction = { viewModel.runQuickAction(it) },
                                onDelete = { viewModel.deleteNote(active.id) }
                            )
                            if (preview.open) {
                                AiPreviewDialog(
                                    state = preview,
                                    originalContent = active.content,
                                    onDismiss = { viewModel.dismissPreview() },
                                    onApply = { t, c, cat, s, tasks, ideas, rem ->
                                        viewModel.applyPreview(t, c, cat, s, tasks, ideas, rem)
                                    }
                                )
                            }
                        } else {
                            when (tab) {
                                0 -> NotesListScreen(notes = notes, onOpenNote = { viewModel.openNote(it) })
                                1 -> RemindersScreen(
                                    notes = notes,
                                    onOpenNote = { viewModel.openNote(it) },
                                    onToggleComplete = { viewModel.toggleReminderCompleted(it) },
                                    onSnooze = { viewModel.snoozeReminderOneHour(it) }
                                )
                                2 -> AiChatScreen(
                                    notes = notes,
                                    messages = chatMessages,
                                    chatBusy = chatBusy,
                                    searchMatches = semanticMatches,
                                    searchBusy = searchBusy,
                                    geminiConfigured = viewModel.geminiConfigured,
                                    onSendChat = { viewModel.sendChatMessage(it) },
                                    onSemanticSearch = { viewModel.runSemanticSearch(it) },
                                    onOpenNote = { viewModel.openNote(it) },
                                    onSaveReplyAsNote = { viewModel.saveTextAsNote(it) }
                                )
                            }
                        }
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

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
