package com.claridad.notes.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.claridad.notes.diag.LogStats
import com.claridad.notes.ui.theme.ClaridadColors

@Composable
fun BackupDialog(
    totalNotes: Int,
    archivedNotes: Int,
    trashedNotes: Int,
    pendingReminders: Int,
    lastBackupExportMs: Long,
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    onToggleBiometric: (Boolean) -> Unit,
    geminiConfigured: Boolean,
    exactAlarmsEnabled: Boolean,
    onOpenExactAlarmSettings: () -> Unit,
    logStats: LogStats,
    recentLogLines: List<String>,
    onShareLog: () -> Unit,
    onSaveLog: () -> Unit,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: (replaceAll: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var replaceAll by remember { mutableStateOf(false) }
    var showLogPreview by remember { mutableStateOf(false) }
    val sizeKb = (logStats.fileBytes / 1024.0)
    val sizeLabel = if (sizeKb < 1.0) "${logStats.fileBytes} B" else String.format("%.1f KB", sizeKb)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .background(ClaridadColors.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, ClaridadColors.Line, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Ajustes y copias de seguridad",
                color = ClaridadColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Todas tus notas se guardan en el teléfono con Room (SQLite) y se conservan al actualizar la app.",
                color = ClaridadColors.InkMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(10.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Notas: $totalNotes · Archivadas: $archivedNotes · Papelera: $trashedNotes",
                    color = ClaridadColors.Ink,
                    fontSize = 12.sp
                )
                Text(
                    "Recordatorios activos: $pendingReminders",
                    color = ClaridadColors.InkSecondary,
                    fontSize = 12.sp
                )
                Text(
                    if (lastBackupExportMs > 0L) "Última copia: ${formatNoteDate(lastBackupExportMs)}"
                    else "Última copia: todavía no exportada",
                    color = if (lastBackupExportMs > 0L) ClaridadColors.InkSecondary else ClaridadColors.Warn,
                    fontSize = 12.sp
                )
                Text(
                    if (geminiConfigured) "IA de Gemini: configurada" else "IA de Gemini: sin GEMINI_API_KEY en el build",
                    color = if (geminiConfigured) ClaridadColors.Ok else ClaridadColors.Warn,
                    fontSize = 12.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (exactAlarmsEnabled) "Alarmas exactas: activadas"
                        else "Alarmas exactas: desactivadas (pueden retrasarse)",
                        color = if (exactAlarmsEnabled) ClaridadColors.Ok else ClaridadColors.Warn,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (!exactAlarmsEnabled) {
                        TextButton(onClick = onOpenExactAlarmSettings) {
                            Text("Activar", color = ClaridadColors.Accent, fontSize = 11.sp)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        "Bloquear con huella o PIN",
                        color = ClaridadColors.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (biometricAvailable) "Protege tus notas al abrir la app."
                        else "Configura un PIN o huella en los ajustes del teléfono.",
                        color = ClaridadColors.InkMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = biometricEnabled && biometricAvailable,
                    enabled = biometricAvailable,
                    onCheckedChange = onToggleBiometric
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        "Reemplazar todo al importar",
                        color = ClaridadColors.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (replaceAll) "Borra las notas actuales y restaura solo el archivo."
                        else "Fusiona por ID manteniendo la versión más reciente.",
                        color = ClaridadColors.InkMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(checked = replaceAll, onCheckedChange = { replaceAll = it })
            }

            Spacer(Modifier.height(2.dp))

            Button(
                onClick = onExportBackup,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
            ) {
                Text("Exportar copia (.json)", color = Color.White, fontSize = 13.sp)
            }

            OutlinedButton(
                onClick = { onImportBackup(replaceAll) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (replaceAll) "Importar y reemplazar" else "Importar y fusionar",
                    color = ClaridadColors.Ink,
                    fontSize = 13.sp
                )
            }

            HorizontalDivider(color = ClaridadColors.Line)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClaridadColors.SurfaceElevated, RoundedCornerShape(10.dp))
                    .border(1.dp, ClaridadColors.Line, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Registro de diagnóstico (Log)",
                        color = ClaridadColors.Ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = { showLogPreview = !showLogPreview }) {
                        Text(
                            if (showLogPreview) "Ocultar" else "Ver últimos",
                            color = ClaridadColors.Accent,
                            fontSize = 11.sp
                        )
                    }
                }
                Text(
                    "Tamaño: $sizeLabel · Líneas: ${logStats.totalLines} · Avisos: ${logStats.warnCount} · Errores: ${logStats.errorCount} · Crashes: ${logStats.fatalCount}",
                    color = if (logStats.errorCount + logStats.fatalCount > 0) ClaridadColors.Warn else ClaridadColors.InkMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                Text(
                    "Guarda fallos y eventos técnicos sin incluir claves ni el texto completo de tus notas.",
                    color = ClaridadColors.InkMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )

                if (showLogPreview) {
                    val previewText = if (recentLogLines.isEmpty()) "(Sin entradas aún)"
                    else recentLogLines.joinToString("\n")
                    Text(
                        text = previewText,
                        color = ClaridadColors.InkSecondary,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClaridadColors.Canvas, RoundedCornerShape(8.dp))
                            .border(1.dp, ClaridadColors.Line, RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onShareLog,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ClaridadColors.Accent)
                    ) {
                        Text("Compartir log", color = Color.White, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onSaveLog,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Guardar .txt", color = ClaridadColors.Ink, fontSize = 12.sp)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onCopyLog) {
                        Text("Copiar log", color = ClaridadColors.InkSecondary, fontSize = 12.sp)
                    }
                    TextButton(onClick = onClearLog) {
                        Text("Limpiar log", color = ClaridadColors.Danger, fontSize = 12.sp)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text("Cerrar", color = ClaridadColors.InkMuted)
                }
            }
        }
    }
}
