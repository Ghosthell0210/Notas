package com.claridad.notes.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.domain.AppPolicies
import com.claridad.notes.ui.components.stripNoteCitationTokens
import com.claridad.notes.ui.theme.ClaridadColors

private val citationRegex = Regex("""\[\[nota:([a-zA-Z0-9_-]+)]]""")

private val starterPrompts = listOf(
    "Resume mis pendientes de esta semana",
    "¿Qué recordatorios tengo próximos?",
    "Dame ideas conectando mis notas",
    "¿Qué tareas siguen sin completar?"
)

private data class PendingTaskImport(
    val tasks: List<String>,
    val suggestedNoteId: String?
)

@Composable
fun AiChatScreen(
    notes: List<NoteEntity>,
    messages: List<ChatMessage>,
    chatBusy: Boolean,
    searchMatches: List<SemanticSearchMatch>?,
    searchBusy: Boolean,
    geminiConfigured: Boolean,
    onSendChat: (String) -> Unit,
    onClearChat: () -> Unit,
    onSemanticSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenNote: (NoteEntity) -> Unit,
    onSaveReplyAsNote: (String) -> Unit,
    onAppendTasksToNote: (noteId: String, tasks: List<String>) -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PendingTaskImport?>(null) }

    val activeNotes = remember(notes) { notes.filter { it.deletedAtMs == null && !it.archived } }
    val noteMap = remember(activeNotes) { activeNotes.associateBy { it.id } }
    val digest = remember(activeNotes) { AppPolicies.buildDailyDigest(activeNotes, System.currentTimeMillis()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("IA y búsqueda", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (!searchMode && messages.isNotEmpty()) {
                IconButton(onClick = onClearChat) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Limpiar conversación",
                        tint = ClaridadColors.InkMuted
                    )
                }
            } else if (searchMode && searchMatches != null) {
                IconButton(onClick = onClearSearch) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Limpiar resultados",
                        tint = ClaridadColors.InkMuted
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (!geminiConfigured) {
            Text(
                "Aviso: compila con el Secret GEMINI_API_KEY en GitHub Actions para activar las funciones de IA.",
                color = ClaridadColors.Warn,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
        }

        // Daily digest card (works offline for stats + on-demand AI priorities)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClaridadColors.Surface, RoundedCornerShape(10.dp))
                .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Resumen del día", color = ClaridadColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${digest.overdueCount} venc. · ${digest.todayCount} hoy · ${digest.upcomingWeekCount} próx. 7d · ${digest.openTasksCount} tareas",
                    color = ClaridadColors.InkMuted,
                    fontSize = 11.sp
                )
            }
            TextButton(
                onClick = {
                    searchMode = false
                    onSendChat(digest.buildAiPrompt())
                },
                enabled = geminiConfigured && !chatBusy
            ) {
                Text("Prioridades IA", color = ClaridadColors.Accent, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(10.dp))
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
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    searchBusy -> item {
                        Text("Buscando por significado...", color = ClaridadColors.InkMuted, fontSize = 13.sp)
                    }
                    searchMatches == null -> item {
                        Text(
                            "Describe la idea, tema o recuerdo que buscas aunque no recuerdes las palabras exactas.",
                            color = ClaridadColors.InkMuted,
                            fontSize = 13.sp
                        )
                    }
                    searchMatches.isEmpty() -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No se encontraron notas relacionadas.", color = ClaridadColors.InkMuted, fontSize = 13.sp)
                            TextButton(onClick = onClearSearch) {
                                Text("Limpiar búsqueda", color = ClaridadColors.Accent, fontSize = 12.sp)
                            }
                        }
                    }
                    else -> items(searchMatches) { m ->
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
                            Spacer(Modifier.height(2.dp))
                            Text(m.reason, color = ClaridadColors.InkMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (messages.isEmpty() && !chatBusy) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Pregúntale cualquier cosa a tus notas guardadas. Prueba con:",
                                color = ClaridadColors.InkMuted,
                                fontSize = 13.sp
                            )
                            starterPrompts.forEach { starter ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(ClaridadColors.Surface, RoundedCornerShape(10.dp))
                                        .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                                        .clickable(enabled = geminiConfigured) { onSendChat(starter) }
                                        .padding(12.dp)
                                ) {
                                    Text(starter, color = ClaridadColors.InkSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    val citedNotes = remember(msg.text, noteMap) {
                        if (msg.isUser) emptyList()
                        else citationRegex.findAll(msg.text)
                            .mapNotNull { noteMap[it.groupValues[1]] }
                            .distinctBy { it.id }
                            .toList()
                    }
                    val extractedTasks = remember(msg.text) {
                        if (msg.isUser) emptyList() else AppPolicies.extractTasksFromText(msg.text)
                    }
                    val displayText = if (msg.isUser) msg.text else stripNoteCitationTokens(msg.text)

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
                        Text(displayText, color = ClaridadColors.Ink, fontSize = 13.sp, lineHeight = 19.sp)
                        if (citedNotes.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Notas citadas", color = ClaridadColors.InkMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                citedNotes.forEach { cited ->
                                    Box(
                                        modifier = Modifier
                                            .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                            .border(1.dp, ClaridadColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .clickable { onOpenNote(cited) }
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            cited.title.ifBlank { "Nota sin título" },
                                            color = ClaridadColors.Ink,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                        if (!msg.isUser) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onSaveReplyAsNote(msg.text) }) {
                                    Text("Guardar como nota", fontSize = 11.sp)
                                }
                                if (extractedTasks.isNotEmpty() && activeNotes.isNotEmpty()) {
                                    TextButton(onClick = {
                                        pendingImport = PendingTaskImport(
                                            tasks = extractedTasks,
                                            suggestedNoteId = citedNotes.firstOrNull()?.id
                                        )
                                    }) {
                                        Text("Añadir tareas (${extractedTasks.size})", color = ClaridadColors.Ok, fontSize = 11.sp)
                                    }
                                }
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

    pendingImport?.let { imp ->
        val ordered = remember(activeNotes, imp.suggestedNoteId) {
            activeNotes.sortedByDescending { it.id == imp.suggestedNoteId }
        }
        Dialog(onDismissRequest = { pendingImport = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.Surface, RoundedCornerShape(16.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Añadir ${imp.tasks.size} tarea(s) a una nota",
                    color = ClaridadColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LazyColumn(
                    modifier = Modifier.height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(ordered, key = { it.id }) { target ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (target.id == imp.suggestedNoteId) ClaridadColors.Accent else ClaridadColors.Line,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onAppendTasksToNote(target.id, imp.tasks)
                                    pendingImport = null
                                }
                                .padding(10.dp)
                        ) {
                            Text(
                                target.title.ifBlank { "Nota sin título" },
                                color = ClaridadColors.Ink,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { pendingImport = null }) {
                        Text("Cancelar", color = ClaridadColors.InkMuted)
                    }
                }
            }
        }
    }
}
