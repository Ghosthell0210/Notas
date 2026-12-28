package com.claridad.notes.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Unarchive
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.reminders.ReminderEngine
import com.claridad.notes.ui.components.formatReminderSmart
import com.claridad.notes.ui.theme.ClaridadColors
import java.util.Calendar
import java.util.UUID

@Composable
fun NoteEditorScreen(
    note: NoteEntity,
    quickBusy: QuickAiAction?,
    geminiConfigured: Boolean,
    onBack: () -> Unit,
    onChange: ((NoteEntity) -> NoteEntity) -> Unit,
    onAnalyze: () -> Unit,
    onStartDictation: () -> Unit,
    onQuickAction: (QuickAiAction) -> Unit,
    onToggleArchive: () -> Unit,
    onSetReminder: (dueAtMs: Long, repeatRaw: String) -> Unit,
    onSetReminderRepeat: (repeatRaw: String) -> Unit,
    onClearReminder: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var newTask by remember(note.id) { mutableStateOf("") }
    var newTag by remember(note.id) { mutableStateOf("") }
    var showOriginal by remember(note.id) { mutableStateOf(false) }

    val openDateTimePicker = {
        val baseCal = Calendar.getInstance().apply {
            timeInMillis = note.reminderDueAtMs ?: (System.currentTimeMillis() + ReminderEngine.ONE_HOUR_MS)
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val chosen = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        onSetReminder(chosen.timeInMillis, note.reminderRepeat)
                    },
                    baseCal.get(Calendar.HOUR_OF_DAY),
                    baseCal.get(Calendar.MINUTE),
                    true
                ).show()
            },
            baseCal.get(Calendar.YEAR),
            baseCal.get(Calendar.MONTH),
            baseCal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ClaridadColors.Accent,
        unfocusedBorderColor = ClaridadColors.Line,
        focusedTextColor = ClaridadColors.Ink,
        unfocusedTextColor = ClaridadColors.Ink
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
    ) {
        // Top action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClaridadColors.Surface)
                .border(1.dp, ClaridadColors.Line)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = ClaridadColors.Ink)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onAnalyze,
                enabled = note.content.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Analizar IA", color = Color.White, fontSize = 12.sp)
            }
            IconButton(onClick = onStartDictation) {
                Icon(Icons.Default.Mic, contentDescription = "Dictar", tint = ClaridadColors.Accent)
            }
            IconButton(onClick = { onChange { it.copy(pinned = !it.pinned) } }) {
                Icon(
                    Icons.Default.PushPin,
                    contentDescription = if (note.pinned) "Desfijar" else "Fijar",
                    tint = if (note.pinned) ClaridadColors.Ink else ClaridadColors.InkMuted
                )
            }
            IconButton(onClick = onToggleArchive) {
                Icon(
                    if (note.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                    contentDescription = if (note.archived) "Restaurar" else "Archivar",
                    tint = if (note.archived) ClaridadColors.Warn else ClaridadColors.InkMuted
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
            if (!geminiConfigured) {
                Text(
                    "Aviso: este APK no incluye GEMINI_API_KEY. Compila desde GitHub Actions con el secret configurado para usar la IA.",
                    color = ClaridadColors.Warn,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, ClaridadColors.Warn.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )
            }

            if (note.aiEnhanced) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = ClaridadColors.Accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Mejorada con IA", color = ClaridadColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }

            OutlinedTextField(
                value = note.title,
                onValueChange = { v -> onChange { it.copy(title = v.take(160)) } },
                placeholder = { Text("Título de la nota...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = fieldColors
            )

            // Category & tags editor
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = note.category,
                    onValueChange = { v -> onChange { it.copy(category = v.take(60)) } },
                    label = { Text("Categoría", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = fieldColors
                )

                if (note.tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        note.tags.forEach { tag ->
                            Row(
                                modifier = Modifier
                                    .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(8.dp))
                                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(8.dp))
                                    .clickable {
                                        onChange { cur -> cur.copy(tags = cur.tags.filterNot { it == tag }) }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#$tag", color = ClaridadColors.InkSecondary, fontSize = 11.sp)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Quitar etiqueta",
                                    tint = ClaridadColors.InkMuted,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTag,
                        onValueChange = { newTag = it.take(40) },
                        placeholder = { Text("Añadir etiqueta...", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        colors = fieldColors
                    )
                    IconButton(
                        onClick = {
                            val clean = newTag.trim().lowercase().removePrefix("#")
                            if (clean.isNotEmpty() && clean !in note.tags && note.tags.size < 10) {
                                onChange { cur -> cur.copy(tags = cur.tags + clean) }
                                newTag = ""
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Añadir etiqueta", tint = ClaridadColors.Accent)
                    }
                }
            }

            // Quick AI action row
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
                colors = fieldColors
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

            // Reminder section with Date/Time picker + RepeatOption selector + anchor visibility
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = ClaridadColors.Warn)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            note.reminderDueAtMs?.let { "Recordatorio · ${formatReminderSmart(it)}" }
                                ?: "Sin recordatorio",
                            color = ClaridadColors.Ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        val anchorMs = note.reminderAnchorAtMs
                        if (anchorMs != null && ReminderEngine.isSnoozed(note)) {
                            Text(
                                "Pospuesto · horario original: ${formatReminderSmart(anchorMs)}",
                                color = ClaridadColors.InkMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = openDateTimePicker) {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Elegir fecha y hora", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = {
                        val nowMs = System.currentTimeMillis()
                        if (note.reminderDueAtMs != null && note.reminderRepeat != RepeatOption.NONE.value) {
                            onChange { ReminderEngine.onSnoozeOneHour(it, nowMs) }
                        } else {
                            onSetReminder(nowMs + ReminderEngine.ONE_HOUR_MS, note.reminderRepeat)
                        }
                    }) { Text("+1 hora", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        onChange { ReminderEngine.onSnoozeTomorrow(it, System.currentTimeMillis()) }
                    }) { Text("Mañana", fontSize = 12.sp) }
                    if (note.reminderDueAtMs != null) {
                        TextButton(onClick = onClearReminder) {
                            Text("Quitar", color = ClaridadColors.Danger, fontSize = 12.sp)
                        }
                    }
                }

                if (note.reminderDueAtMs != null) {
                    Text("Repetición", color = ClaridadColors.InkMuted, fontSize = 11.sp)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RepeatOption.entries.forEach { option ->
                            val selected = RepeatOption.fromValue(note.reminderRepeat) == option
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
                                    .clickable { onSetReminderRepeat(option.value) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    option.label,
                                    color = if (selected) ClaridadColors.Ink else ClaridadColors.InkSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                )
                            }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Tareas", color = ClaridadColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (note.tasks.isNotEmpty()) {
                        Text(
                            "${note.tasks.count { it.done }}/${note.tasks.size}",
                            color = ClaridadColors.InkMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                note.tasks.forEach { task ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onChange { cur ->
                                    cur.copy(tasks = cur.tasks.map { if (it.id == task.id) it.copy(done = !it.done) else it })
                                }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = if (task.done) ClaridadColors.Ok else ClaridadColors.Line,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            task.text,
                            color = if (task.done) ClaridadColors.InkMuted else ClaridadColors.Ink,
                            fontSize = 13.sp,
                            textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                onChange { cur -> cur.copy(tasks = cur.tasks.filterNot { it.id == task.id }) }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Eliminar tarea",
                                tint = ClaridadColors.InkMuted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTask,
                        onValueChange = { newTask = it },
                        placeholder = { Text("Nueva tarea...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        colors = fieldColors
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
                        Icon(Icons.Default.Add, contentDescription = "Añadir tarea", tint = ClaridadColors.Accent)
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
                    note.ideas.forEachIndexed { idx, idea ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "· $idea",
                                color = ClaridadColors.InkSecondary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    onChange { cur ->
                                        cur.copy(ideas = cur.ideas.filterIndexed { i, _ -> i != idx })
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Quitar idea",
                                    tint = ClaridadColors.InkMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
