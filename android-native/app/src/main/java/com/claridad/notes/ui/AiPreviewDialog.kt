package com.claridad.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.claridad.notes.ui.theme.ClaridadColors

@Composable
fun AiPreviewDialog(
    state: PreviewState,
    originalContent: String,
    onDismiss: () -> Unit,
    onApply: (
        applyTitle: Boolean,
        applyContent: Boolean,
        applyCategory: Boolean,
        applySummary: Boolean,
        applyTasks: Boolean,
        applyIdeas: Boolean,
        applyReminder: Boolean
    ) -> Unit
) {
    var applyTitle by remember { mutableStateOf(true) }
    var applyContent by remember { mutableStateOf(true) }
    var applyCategory by remember { mutableStateOf(true) }
    var applySummary by remember { mutableStateOf(true) }
    var applyTasks by remember { mutableStateOf(true) }
    var applyIdeas by remember { mutableStateOf(true) }
    var applyReminder by remember { mutableStateOf(true) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClaridadColors.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, ClaridadColors.Line, RoundedCornerShape(16.dp))
                .padding(18.dp)
        ) {
            Text(
                "Vista previa de cambios IA",
                color = ClaridadColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Elige qué mejoras quieres aplicar antes de guardar.",
                color = ClaridadColors.InkMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(14.dp))

            when {
                state.loading -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = ClaridadColors.Accent)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Ordenando y corrigiendo tu nota...",
                            color = ClaridadColors.InkMuted,
                            fontSize = 13.sp
                        )
                    }
                }
                state.error != null -> {
                    Text(state.error, color = ClaridadColors.Danger, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onDismiss) { Text("Cerrar") }
                }
                state.result != null -> {
                    val res = state.result
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PreviewCheckRow(
                            checked = applyTitle,
                            label = "Título sugerido",
                            body = res.suggestedTitle,
                            onToggle = { applyTitle = !applyTitle }
                        )
                        PreviewCheckRow(
                            checked = applyCategory,
                            label = "Categoría y etiquetas",
                            body = "${res.category} · ${res.tags.joinToString(", ")}",
                            onToggle = { applyCategory = !applyCategory }
                        )
                        PreviewCheckRow(
                            checked = applyContent,
                            label = "Texto ordenado y corregido",
                            body = res.formattedContent.ifBlank { originalContent },
                            onToggle = { applyContent = !applyContent }
                        )
                        if (res.spellingFixes.isNotEmpty()) {
                            Text(
                                "Correcciones: " + res.spellingFixes.joinToString(" · ") { "${it.before} → ${it.after}" },
                                color = ClaridadColors.Ok,
                                fontSize = 11.sp
                            )
                        }
                        if (res.summary.isNotBlank()) {
                            PreviewCheckRow(
                                checked = applySummary,
                                label = "Resumen breve",
                                body = res.summary,
                                onToggle = { applySummary = !applySummary }
                            )
                        }
                        if (res.tasks.isNotEmpty()) {
                            PreviewCheckRow(
                                checked = applyTasks,
                                label = "Tareas (${res.tasks.size})",
                                body = res.tasks.joinToString("\n") { "• $it" },
                                onToggle = { applyTasks = !applyTasks }
                            )
                        }
                        if (res.ideas.isNotEmpty()) {
                            PreviewCheckRow(
                                checked = applyIdeas,
                                label = "Ideas (${res.ideas.size})",
                                body = res.ideas.joinToString("\n") { "· $it" },
                                onToggle = { applyIdeas = !applyIdeas }
                            )
                        }
                        if (res.detectedReminder.hasReminder && res.detectedReminder.dueAt.isNotBlank()) {
                            PreviewCheckRow(
                                checked = applyReminder,
                                label = "Recordatorio detectado",
                                body = "${res.detectedReminder.dueAt}\n${res.detectedReminder.reason}",
                                onToggle = { applyReminder = !applyReminder }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Descartar", color = ClaridadColors.InkMuted, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                onApply(
                                    applyTitle,
                                    applyContent,
                                    applyCategory,
                                    applySummary,
                                    applyTasks,
                                    applyIdeas,
                                    applyReminder
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
                        ) {
                            Text("Aplicar", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewCheckRow(
    checked: Boolean,
    label: String,
    body: String,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(10.dp))
            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
            .clickable { onToggle() }
            .padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.padding(start = 6.dp, top = 4.dp)) {
            Text(label, color = ClaridadColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(body, color = ClaridadColors.Ink, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
