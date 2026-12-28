package com.claridad.notes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.reminders.ReminderEngine
import com.claridad.notes.ui.components.formatReminderSmart
import com.claridad.notes.ui.theme.ClaridadColors
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@Composable
fun RemindersScreen(
    notes: List<NoteEntity>,
    onOpenNote: (NoteEntity) -> Unit,
    onToggleComplete: (NoteEntity) -> Unit,
    onSnooze: (NoteEntity) -> Unit,
    onSnoozeTomorrow: (NoteEntity) -> Unit
) {
    val nowMs = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val today = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone).toLocalDate()

    val (overdue, todayList, upcoming, completed) = remember(notes, today) {
        val withRem = notes.filter { it.deletedAtMs == null && !it.archived && it.reminderDueAtMs != null }
            .sortedBy { it.reminderDueAtMs }
        val over = mutableListOf<NoteEntity>()
        val tod = mutableListOf<NoteEntity>()
        val upc = mutableListOf<NoteEntity>()
        val done = mutableListOf<NoteEntity>()

        for (note in withRem) {
            val due = note.reminderDueAtMs ?: continue
            val dueDate = ZonedDateTime.ofInstant(Instant.ofEpochMilli(due), zone).toLocalDate()
            when {
                note.reminderCompleted -> done.add(note)
                due < nowMs -> over.add(note)
                dueDate == today -> tod.add(note)
                else -> upc.add(note)
            }
        }
        ReminderGroups(over, tod, upc, done)
    }

    val pendingCount = overdue.size + todayList.size + upcoming.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClaridadColors.Canvas)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text("Recordatorios", color = ClaridadColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (pendingCount == 0) "Sin recordatorios pendientes" else "$pendingCount pendientes",
            color = ClaridadColors.InkMuted,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(12.dp))

        if (pendingCount == 0 && completed.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No hay recordatorios programados.", color = ClaridadColors.InkMuted, fontSize = 14.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (overdue.isNotEmpty()) {
                    item(key = "header-overdue") {
                        SectionHeader("Vencidos", overdue.size, ClaridadColors.Danger)
                    }
                    items(overdue, key = { "over-${it.id}" }) { note ->
                        ReminderCard(note, isOverdue = true, onOpenNote, onToggleComplete, onSnooze, onSnoozeTomorrow)
                    }
                }
                if (todayList.isNotEmpty()) {
                    item(key = "header-today") {
                        SectionHeader("Hoy", todayList.size, ClaridadColors.Warn)
                    }
                    items(todayList, key = { "tod-${it.id}" }) { note ->
                        ReminderCard(note, isOverdue = false, onOpenNote, onToggleComplete, onSnooze, onSnoozeTomorrow)
                    }
                }
                if (upcoming.isNotEmpty()) {
                    item(key = "header-upcoming") {
                        SectionHeader("Próximos", upcoming.size, ClaridadColors.InkSecondary)
                    }
                    items(upcoming, key = { "upc-${it.id}" }) { note ->
                        ReminderCard(note, isOverdue = false, onOpenNote, onToggleComplete, onSnooze, onSnoozeTomorrow)
                    }
                }
                if (completed.isNotEmpty()) {
                    item(key = "header-completed") {
                        SectionHeader("Completados", completed.size, ClaridadColors.Ok)
                    }
                    items(completed, key = { "done-${it.id}" }) { note ->
                        ReminderCard(note, isOverdue = false, onOpenNote, onToggleComplete, onSnooze, onSnoozeTomorrow)
                    }
                }
                item { Spacer(Modifier.height(84.dp)) }
            }
        }
    }
}

private data class ReminderGroups(
    val overdue: List<NoteEntity>,
    val today: List<NoteEntity>,
    val upcoming: List<NoteEntity>,
    val completed: List<NoteEntity>
)

@Composable
private fun SectionHeader(title: String, count: Int, tint: androidx.compose.ui.graphics.Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text("$count", color = ClaridadColors.InkMuted, fontSize = 11.sp)
    }
}

@Composable
private fun ReminderCard(
    note: NoteEntity,
    isOverdue: Boolean,
    onOpenNote: (NoteEntity) -> Unit,
    onToggleComplete: (NoteEntity) -> Unit,
    onSnooze: (NoteEntity) -> Unit,
    onSnoozeTomorrow: (NoteEntity) -> Unit
) {
    val due = note.reminderDueAtMs ?: 0L
    val repeatOpt = RepeatOption.fromValue(note.reminderRepeat)
    val repeatLabel = if (repeatOpt != RepeatOption.NONE) " · ${repeatOpt.label}" else ""
    val snoozed = ReminderEngine.isSnoozed(note)
    val anchorMs = note.reminderAnchorAtMs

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
            formatReminderSmart(due) + repeatLabel,
            color = when {
                note.reminderCompleted -> ClaridadColors.Ok
                isOverdue -> ClaridadColors.Danger
                else -> ClaridadColors.Warn
            },
            fontSize = 12.sp
        )
        if (snoozed && anchorMs != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                "Horario original: ${formatReminderSmart(anchorMs)}",
                color = ClaridadColors.InkMuted,
                fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onToggleComplete(note) }) {
                Text(if (note.reminderCompleted) "Reabrir" else "Completar", fontSize = 12.sp)
            }
            if (!note.reminderCompleted) {
                OutlinedButton(onClick = { onSnooze(note) }) {
                    Text("+1 hora", fontSize = 12.sp)
                }
                OutlinedButton(onClick = { onSnoozeTomorrow(note) }) {
                    Text("Mañana", fontSize = 12.sp)
                }
            }
        }
    }
}
