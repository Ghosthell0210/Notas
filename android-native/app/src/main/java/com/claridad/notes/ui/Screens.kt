package com.claridad.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.ui.theme.ClaridadColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private fun formatDate(ms: Long): String =
    SimpleDateFormat("d MMM, HH:mm", Locale("es", "ES")).format(Date(ms))

@Composable
fun NotesListScreen(
    notes: List<NoteEntity>,
    onOpenNote: (NoteEntity) -> Unit
) {
    val active = notes.filter { !it.archived }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text("Claridad Notes", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("${active.size} notas activas", color = ClaridadColors.InkMuted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))

        if (active.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Crea tu primera nota con el botón +",
                    color = ClaridadColors.InkMuted,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(active, key = { it.id }) { note ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                            .clickable { onOpenNote(note) }
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                note.title.ifBlank { "Nota sin título" },
                                color = ClaridadColors.Ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (note.pinned) {
                                Icon(
                                    Icons.Default.PushPin,
                                    contentDescription = "Fijada",
                                    tint = ClaridadColors.InkMuted,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }
                        val preview = note.summary.ifBlank { note.content }
                        if (preview.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                preview,
                                color = ClaridadColors.InkMuted,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "${note.category} · ${formatDate(note.updatedAtMs)}" +
                                if (note.tasks.isNotEmpty()) " · ${note.tasks.count { it.done }}/${note.tasks.size} tareas" else "",
                            color = ClaridadColors.InkMuted,
                            fontSize = 11.sp
                        )
                        note.reminderDueAtMs?.let { due ->
                            val isOverdue = !note.reminderCompleted && due < System.currentTimeMillis()
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (note.reminderCompleted) "Recordatorio completado"
                                else if (isOverdue) "Vencido · ${formatDate(due)}"
                                else "Recordatorio · ${formatDate(due)}",
                                color = when {
                                    note.reminderCompleted -> ClaridadColors.Ok
                                    isOverdue -> ClaridadColors.Danger
                                    else -> ClaridadColors.Warn
                                },
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

@Composable
fun NoteEditorScreen(
    note: NoteEntity,
    quickBusy: QuickAiAction?,
    onBack: () -> Unit,
    onChange: ((NoteEntity) -> NoteEntity) -> Unit,
    onAnalyze: () -> Unit,
    onQuickAction: (QuickAiAction) -> Unit,
    onDelete: () -> Unit
) {
    var newTask by remember { mutableStateOf("") }
    var showOriginal by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClaridadColors.Surface)
                .border(1.dp, ClaridadColors.Line)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = ClaridadColors.Ink)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onAnalyze,
                enabled = note.content.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("Analizar IA", color = Color.White, fontSize = 12.sp)
            }
            IconButton(onClick = { onChange { it.copy(pinned = !it.pinned) } }) {
                Icon(
                    Icons.Default.PushPin,
                    contentDescription = "Fijar",
                    tint = if (note.pinned) ClaridadColors.Ink else ClaridadColors.InkMuted
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = ClaridadColors.InkMuted)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = note.title,
                onValueChange = { v -> onChange { it.copy(title = v.take(160)) } },
                placeholder = { Text("Título de la nota...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ClaridadColors.Accent,
                    unfocusedBorderColor = ClaridadColors.Line,
                    focusedTextColor = ClaridadColors.Ink,
                    unfocusedTextColor = ClaridadColors.Ink
                )
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickAiAction.entries.forEach { act ->
                    OutlinedButton(
                        onClick = { onQuickAction(act) },
                        enabled = note.content.isNotBlank() && quickBusy == null
                    ) {
                        Text(
                            if (quickBusy == act) "Procesando..." else act.label,
                            color = ClaridadColors.InkSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (note.summary.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClaridadColors.Surface, RoundedCornerShape(10.dp))
                        .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text("Resumen IA", color = ClaridadColors.InkMuted, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(note.summary, color = ClaridadColors.InkSecondary, fontSize = 13.sp)
                }
            }

            OutlinedTextField(
                value = note.content,
                onValueChange = { v -> onChange { it.copy(content = v.take(20000)) } },
                placeholder = { Text("Escribe libremente (ej: llamar al dentista mañana a las 10)...") },
                modifier = Modifier.fillMaxWidth().height(220.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ClaridadColors.Accent,
                    unfocusedBorderColor = ClaridadColors.Line,
                    focusedTextColor = ClaridadColors.Ink,
                    unfocusedTextColor = ClaridadColors.Ink
                )
            )

            if (note.originalContent != null && note.originalContent != note.content) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { showOriginal = !showOriginal }) {
                        Text(if (showOriginal) "Ocultar original" else "Ver original", fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        onChange { it.copy(content = it.originalContent ?: it.content, originalContent = null) }
                    }) {
                        Text("Revertir", fontSize = 12.sp)
                    }
                }
                if (showOriginal) {
                    Text(
                        note.originalContent,
                        color = ClaridadColors.InkMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClaridadColors.Surface, RoundedCornerShape(10.dp))
                            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    )
                }
            }

            // Reminder quick controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Notifications, null, tint = ClaridadColors.Warn)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        note.reminderDueAtMs?.let { "Recordatorio · ${formatDate(it)}" }
                            ?: "Sin recordatorio",
                        color = ClaridadColors.Ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        onChange {
                            it.copy(
                                reminderDueAtMs = System.currentTimeMillis() + 3_600_000L,
                                reminderCompleted = false
                            )
                        }
                    }) { Text("+1 hora", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        onChange {
                            it.copy(
                                reminderDueAtMs = System.currentTimeMillis() + 86_400_000L,
                                reminderCompleted = false
                            )
                        }
                    }) { Text("Mañana", fontSize = 12.sp) }
                    if (note.reminderDueAtMs != null) {
                        TextButton(onClick = { onChange { it.copy(reminderDueAtMs = null, reminderCompleted = false) } }) {
                            Text("Quitar", color = ClaridadColors.Danger, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Checklist tasks
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Tareas", color = ClaridadColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                note.tasks.forEach { task ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onChange { cur ->
                                    cur.copy(tasks = cur.tasks.map { if (it.id == task.id) it.copy(done = !it.done) else it })
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Check,
                            null,
                            tint = if (task.done) ClaridadColors.Ok else ClaridadColors.Line
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            task.text,
                            color = if (task.done) ClaridadColors.InkMuted else ClaridadColors.Ink,
                            fontSize = 13.sp,
                            textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTask,
                        onValueChange = { newTask = it },
                        placeholder = { Text("Nueva tarea...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    IconButton(onClick = {
                        val clean = newTask.trim()
                        if (clean.isNotEmpty()) {
                            onChange { cur ->
                                cur.copy(tasks = (cur.tasks + NoteTask(UUID.randomUUID().toString(), clean)).take(30))
                            }
                            newTask = ""
                        }
                    }) {
                        Icon(Icons.Default.Add, "Añadir tarea", tint = ClaridadColors.Accent)
                    }
                }
            }

            if (note.ideas.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                        .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Ideas sugeridas", color = ClaridadColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    note.ideas.forEach { idea ->
                        Text("· $idea", color = ClaridadColors.InkSecondary, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun RemindersScreen(
    notes: List<NoteEntity>,
    onOpenNote: (NoteEntity) -> Unit,
    onToggleComplete: (NoteEntity) -> Unit,
    onSnooze: (NoteEntity) -> Unit
) {
    val withRem = notes.filter { !it.archived && it.reminderDueAtMs != null }
        .sortedBy { it.reminderDueAtMs }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(16.dp)
    ) {
        Text("Recordatorios", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (withRem.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No hay recordatorios programados.", color = ClaridadColors.InkMuted, fontSize = 14.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(withRem, key = { it.id }) { note ->
                    val due = note.reminderDueAtMs ?: 0L
                    val overdue = !note.reminderCompleted && due < System.currentTimeMillis()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                            .clickable { onOpenNote(note) }
                            .padding(14.dp)
                    ) {
                        Text(
                            note.title.ifBlank { "Recordatorio" },
                            color = if (note.reminderCompleted) ClaridadColors.InkMuted else ClaridadColors.Ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (note.reminderCompleted) TextDecoration.LineThrough else TextDecoration.None
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            formatDate(due),
                            color = when {
                                note.reminderCompleted -> ClaridadColors.Ok
                                overdue -> ClaridadColors.Danger
                                else -> ClaridadColors.Warn
                            },
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onToggleComplete(note) }) {
                                Text(if (note.reminderCompleted) "Reabrir" else "Completar", fontSize = 12.sp)
                            }
                            if (!note.reminderCompleted) {
                                OutlinedButton(onClick = { onSnooze(note) }) {
                                    Text("+1 hora", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiChatScreen(
    notes: List<NoteEntity>,
    messages: List<ChatMessage>,
    chatBusy: Boolean,
    searchMatches: List<SemanticSearchMatch>?,
    searchBusy: Boolean,
    geminiConfigured: Boolean,
    onSendChat: (String) -> Unit,
    onSemanticSearch: (String) -> Unit,
    onOpenNote: (NoteEntity) -> Unit,
    onSaveReplyAsNote: (String) -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(16.dp)
    ) {
        Text("IA y búsqueda", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        if (!geminiConfigured) {
            Text(
                "Aviso: compila con el Secret GEMINI_API_KEY en GitHub Actions para activar las funciones de IA.",
                color = ClaridadColors.Warn,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { searchMode = false },
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (!searchMode) ClaridadColors.AccentSoft else Color.Transparent
                )
            ) { Text("Chat con notas", color = ClaridadColors.Ink, fontSize = 12.sp) }
            OutlinedButton(
                onClick = { searchMode = true },
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (searchMode) ClaridadColors.AccentSoft else Color.Transparent
                )
            ) { Text("Búsqueda IA", color = ClaridadColors.Ink, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(12.dp))

        if (searchMode) {
            val noteMap = notes.associateBy { it.id }
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (searchBusy) {
                    item { Text("Buscando por significado...", color = ClaridadColors.InkMuted, fontSize = 13.sp) }
                } else {
                    items(searchMatches.orEmpty()) { m ->
                        val n = noteMap[m.noteId] ?: return@items
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ClaridadColors.Surface, RoundedCornerShape(10.dp))
                                .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                                .clickable { onOpenNote(n) }
                                .padding(12.dp)
                        ) {
                            Text(n.title.ifBlank { "Sin título" }, color = ClaridadColors.Ink, fontWeight = FontWeight.SemiBold)
                            Text(m.reason, color = ClaridadColors.InkMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(messages, key = { it.id }) { msg ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (msg.isUser) ClaridadColors.AccentSoft else ClaridadColors.Surface,
                                RoundedCornerShape(12.dp)
                            )
                            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(msg.text, color = ClaridadColors.Ink, fontSize = 13.sp, lineHeight = 19.sp)
                        if (!msg.isUser) {
                            TextButton(onClick = { onSaveReplyAsNote(msg.text) }) {
                                Text("Guardar como nota", fontSize = 11.sp)
                            }
                        }
                    }
                }
                if (chatBusy) {
                    item { Text("Pensando...", color = ClaridadColors.InkMuted, fontSize = 12.sp) }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = { Text(if (searchMode) "Qué idea o nota buscas..." else "Pregunta sobre tus notas...") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ClaridadColors.Accent,
                    unfocusedBorderColor = ClaridadColors.Line,
                    focusedTextColor = ClaridadColors.Ink,
                    unfocusedTextColor = ClaridadColors.Ink
                )
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val q = prompt.trim()
                    if (q.isNotEmpty()) {
                        if (searchMode) onSemanticSearch(q) else onSendChat(q)
                        prompt = ""
                    }
                },
                enabled = prompt.isNotBlank() && !chatBusy && !searchBusy
            ) {
                Icon(
                    if (searchMode) Icons.Default.Search else Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Enviar",
                    tint = ClaridadColors.Accent
                )
            }
        }
    }
}
