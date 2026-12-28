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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.ui.components.formatNoteDate
import com.claridad.notes.ui.components.formatReminderSmart
import com.claridad.notes.ui.theme.ClaridadColors

private enum class ListViewMode(val label: String) {
    ALL("Todas"),
    PINNED("Fijadas"),
    ARCHIVE("Archivo")
}

private enum class ContentFilter(val label: String) {
    ALL("Todas"),
    REMINDERS("Recordatorios"),
    TASKS("Tareas")
}

@Composable
fun NotesListScreen(
    notes: List<NoteEntity>,
    onOpenNote: (NoteEntity) -> Unit,
    onCreateNote: () -> Unit,
    onOpenBackup: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var viewMode by remember { mutableStateOf(ListViewMode.ALL) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var contentFilter by remember { mutableStateOf(ContentFilter.ALL) }

    val activeNotes = remember(notes) { notes.filter { !it.archived } }
    val pinnedNotes = remember(activeNotes) { activeNotes.filter { it.pinned } }
    val archivedNotes = remember(notes) { notes.filter { it.archived } }
    val categories = remember(activeNotes) {
        activeNotes.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val effectiveCategory = selectedCategory?.takeIf { it in categories }

    val filtered = remember(notes, searchQuery, viewMode, effectiveCategory, contentFilter) {
        val base = when (viewMode) {
            ListViewMode.ALL -> activeNotes
            ListViewMode.PINNED -> pinnedNotes
            ListViewMode.ARCHIVE -> archivedNotes
        }
        val byCategory = if (viewMode != ListViewMode.ARCHIVE && effectiveCategory != null) {
            base.filter { it.category.equals(effectiveCategory, ignoreCase = true) }
        } else {
            base
        }
        val byContent = when (contentFilter) {
            ContentFilter.ALL -> byCategory
            ContentFilter.REMINDERS -> byCategory.filter { it.reminderDueAtMs != null && !it.reminderCompleted }
            ContentFilter.TASKS -> byCategory.filter { it.tasks.isNotEmpty() }
        }
        val q = searchQuery.trim().lowercase()
        val byQuery = if (q.isEmpty()) {
            byContent
        } else {
            byContent.filter { n ->
                n.title.lowercase().contains(q) ||
                    n.content.lowercase().contains(q) ||
                    n.summary.lowercase().contains(q) ||
                    n.category.lowercase().contains(q) ||
                    n.tags.any { it.lowercase().contains(q) } ||
                    n.tasks.any { it.text.lowercase().contains(q) }
            }
        }
        byQuery.sortedWith(compareByDescending<NoteEntity> { it.pinned }.thenByDescending { it.updatedAtMs })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Claridad Notes",
                    color = ClaridadColors.Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${activeNotes.size} notas · ${pinnedNotes.size} fijadas · ${archivedNotes.size} archivadas",
                    color = ClaridadColors.InkMuted,
                    fontSize = 12.sp
                )
            }
            IconButton(onClick = onOpenBackup) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "Copias de seguridad",
                    tint = ClaridadColors.InkSecondary
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Buscar título, texto, etiqueta o tarea...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = ClaridadColors.InkMuted) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda", tint = ClaridadColors.InkMuted)
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClaridadColors.Accent,
                unfocusedBorderColor = ClaridadColors.Line,
                focusedTextColor = ClaridadColors.Ink,
                unfocusedTextColor = ClaridadColors.Ink,
                focusedContainerColor = ClaridadColors.Surface,
                unfocusedContainerColor = ClaridadColors.Surface
            )
        )

        Spacer(Modifier.height(10.dp))

        // View tabs: Todas / Fijadas / Archivo
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ListViewMode.entries.forEach { mode ->
                val count = when (mode) {
                    ListViewMode.ALL -> activeNotes.size
                    ListViewMode.PINNED -> pinnedNotes.size
                    ListViewMode.ARCHIVE -> archivedNotes.size
                }
                val selected = viewMode == mode
                FilterTabChip(
                    label = "${mode.label} ($count)",
                    selected = selected,
                    onClick = {
                        viewMode = mode
                        if (mode == ListViewMode.ARCHIVE) selectedCategory = null
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Segmented content filter: Todas / Recordatorios / Tareas
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ContentFilter.entries.forEach { filter ->
                SmallChoiceChip(
                    label = filter.label,
                    selected = contentFilter == filter,
                    onClick = { contentFilter = filter }
                )
            }
        }

        if (viewMode != ListViewMode.ARCHIVE && categories.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallChoiceChip(
                    label = "Todas las categorías",
                    selected = effectiveCategory == null,
                    onClick = { selectedCategory = null }
                )
                categories.forEach { category ->
                    SmallChoiceChip(
                        label = category,
                        selected = effectiveCategory == category,
                        onClick = {
                            selectedCategory = if (effectiveCategory == category) null else category
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    val emptyMsg = when {
                        activeNotes.isEmpty() && viewMode == ListViewMode.ALL ->
                            "Todavía no tienes notas guardadas."
                        viewMode == ListViewMode.ARCHIVE ->
                            "No hay notas archivadas."
                        viewMode == ListViewMode.PINNED ->
                            "No hay notas fijadas."
                        else ->
                            "No hay notas que coincidan con el filtro."
                    }
                    Text(emptyMsg, color = ClaridadColors.InkMuted, fontSize = 14.sp)
                    if (viewMode == ListViewMode.ALL && searchQuery.isBlank() && contentFilter == ContentFilter.ALL) {
                        Button(
                            onClick = onCreateNote,
                            colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Crear primera nota", color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { note ->
                    NoteCard(note = note, onClick = { onOpenNote(note) })
                }
                item { Spacer(Modifier.height(84.dp)) }
            }
        }
    }
}

@Composable
private fun NoteCard(
    note: NoteEntity,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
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
            if (note.aiEnhanced) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = "Mejorada con IA",
                    tint = ClaridadColors.Accent,
                    modifier = Modifier.padding(start = 6.dp).size(16.dp)
                )
            }
            if (note.pinned) {
                Icon(
                    Icons.Default.PushPin,
                    contentDescription = "Fijada",
                    tint = ClaridadColors.InkMuted,
                    modifier = Modifier.padding(start = 6.dp).size(16.dp)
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

        if (note.tags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                note.tags.take(4).joinToString(" · ") { "#$it" },
                color = ClaridadColors.InkSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            buildString {
                append(note.category.ifBlank { "General" })
                append(" · ")
                append(formatNoteDate(note.updatedAtMs))
                if (note.tasks.isNotEmpty()) {
                    append(" · ${note.tasks.count { it.done }}/${note.tasks.size} tareas")
                }
            },
            color = ClaridadColors.InkMuted,
            fontSize = 11.sp
        )

        note.reminderDueAtMs?.let { due ->
            val isOverdue = !note.reminderCompleted && due < System.currentTimeMillis()
            val repeatOpt = RepeatOption.fromValue(note.reminderRepeat)
            val repeatSuffix = if (repeatOpt != RepeatOption.NONE) " · ${repeatOpt.label}" else ""
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Notifications,
                    contentDescription = null,
                    tint = when {
                        note.reminderCompleted -> ClaridadColors.Ok
                        isOverdue -> ClaridadColors.Danger
                        else -> ClaridadColors.Warn
                    },
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (note.reminderCompleted) "Recordatorio completado"
                    else if (isOverdue) "Vencido · ${formatReminderSmart(due)}$repeatSuffix"
                    else "${formatReminderSmart(due)}$repeatSuffix",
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
}

@Composable
private fun FilterTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(
                if (selected) ClaridadColors.AccentSoft else ClaridadColors.Surface,
                RoundedCornerShape(8.dp)
            )
            .border(
                1.dp,
                if (selected) ClaridadColors.Accent else ClaridadColors.Line,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) ClaridadColors.Ink else ClaridadColors.InkMuted,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SmallChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .background(
                if (selected) ClaridadColors.AccentSoft else ClaridadColors.SurfaceElevated,
                RoundedCornerShape(8.dp)
            )
            .border(
                1.dp,
                if (selected) ClaridadColors.Accent else ClaridadColors.Line,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            color = if (selected) ClaridadColors.Ink else ClaridadColors.InkSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}
