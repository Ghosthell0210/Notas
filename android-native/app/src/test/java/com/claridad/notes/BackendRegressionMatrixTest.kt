package com.claridad.notes

import com.claridad.notes.data.ai.GeminiResponseParser
import com.claridad.notes.data.backup.BackupManager
import com.claridad.notes.data.local.Converters
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.RepeatOption
import com.claridad.notes.reminders.ReminderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Deterministic regression matrix for pure-JVM backend logic.
 * Each parameter is reported by JUnit as an individual test case.
 */
@RunWith(Parameterized::class)
class BackendRegressionMatrixTest(private val scenario: Scenario) {
    data class Scenario(val label: String, val verify: () -> Unit) {
        override fun toString(): String = label
    }

    @Test
    fun backendRegressionCase() {
        scenario.verify()
    }

    companion object {
        private val utc = ZoneId.of("UTC")

        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun scenarios(): Collection<Array<Any>> {
            val cases = mutableListOf<Array<Any>>()
            fun add(label: String, verify: () -> Unit) {
                cases.add(arrayOf<Any>(Scenario(label, verify)))
            }

            // 40 JSON extraction/cleaning inputs.
            repeat(40) { index ->
                val payload = """{"case":$index,"text":"nota $index","valid":true}"""
                val raw = "Respuesta del modelo:  \n$payload\n  Fin."
                add("Gemini cleanJson preserves payload #$index") {
                    assertEquals(payload, GeminiResponseParser.cleanJson(raw))
                }
            }

            // 40 complete note backup round-trips, alternating reminder presence.
            repeat(40) { index ->
                val due = if (index % 2 == 0) 1_800_000_000_000L + index * 60_000L else null
                val note = NoteEntity(
                    id = "matrix-note-$index",
                    title = "Título $index – café",
                    content = "Contenido $index\nSegunda línea.",
                    originalContent = "Original $index",
                    summary = "Resumen $index",
                    category = if (index % 3 == 0) "Trabajo" else "Personal",
                    tags = listOf("tag$index", "backend"),
                    tasks = listOf(NoteTask("task-$index", "Completar tarea $index", index % 2 == 0)),
                    ideas = listOf("Idea $index"),
                    pinned = index % 4 == 0,
                    archived = index % 5 == 0,
                    aiEnhanced = index % 2 == 0,
                    reminderDueAtMs = due,
                    reminderAnchorAtMs = due?.minus(3_600_000L),
                    reminderCompleted = false,
                    reminderRepeat = if (due == null) "none" else "daily",
                    createdAtMs = 1_700_000_000_000L + index,
                    updatedAtMs = 1_700_100_000_000L + index
                )
                add("Backup round-trip preserves note #$index") {
                    val restored = BackupManager.parseBackupJson(
                        BackupManager.exportToJson(listOf(note), nowMs = 1_700_200_000_000L)
                    ).single()
                    assertEquals(note.id, restored.id)
                    assertEquals(note.title, restored.title)
                    assertEquals(note.content, restored.content)
                    assertEquals(note.originalContent, restored.originalContent)
                    assertEquals(note.summary, restored.summary)
                    assertEquals(note.category, restored.category)
                    assertEquals(note.tags, restored.tags)
                    assertEquals(note.tasks, restored.tasks)
                    assertEquals(note.ideas, restored.ideas)
                    assertEquals(note.pinned, restored.pinned)
                    assertEquals(note.archived, restored.archived)
                    assertEquals(note.aiEnhanced, restored.aiEnhanced)
                    assertEquals(due, restored.reminderDueAtMs)
                    assertEquals(due?.minus(3_600_000L), restored.reminderAnchorAtMs)
                    assertEquals(note.reminderRepeat, restored.reminderRepeat)
                    assertEquals(note.createdAtMs, restored.createdAtMs)
                    assertEquals(note.updatedAtMs, restored.updatedAtMs)
                }
            }

            // 15 Room String-list converter round-trips.
            repeat(15) { index ->
                val values = listOf(
                    "etiqueta-$index",
                    "acción y café",
                    "comillas \" y barra \\",
                    "línea uno\nlínea dos"
                )
                add("Room string-list converter round-trip #$index") {
                    assertEquals(values, Converters().toStringList(Converters().fromStringList(values)))
                }
            }

            // 15 Room task-list converter round-trips.
            repeat(15) { index ->
                val tasks = listOf(
                    NoteTask("task-a-$index", "Revisar documento $index", done = index % 2 == 0),
                    NoteTask("task-b-$index", "Enviar respuesta", done = index % 3 == 0)
                )
                add("Room task-list converter round-trip #$index") {
                    assertEquals(tasks, Converters().toTaskList(Converters().fromTaskList(tasks)))
                }
            }

            // 60 recurrence boundaries: daily, weekly and monthly.
            listOf(RepeatOption.DAILY, RepeatOption.WEEKLY, RepeatOption.MONTHLY).forEach { option ->
                repeat(20) { index ->
                    val anchor = ZonedDateTime.of(
                        2020 + index % 5, 1 + index % 12, 5 + index % 20,
                        9, 17, 0, 0, utc
                    )
                    val jumps = index + 1L
                    val expected = when (option) {
                        RepeatOption.DAILY -> anchor.plusDays(jumps)
                        RepeatOption.WEEKLY -> anchor.plusWeeks(jumps)
                        RepeatOption.MONTHLY -> anchor.plusMonths(jumps)
                        RepeatOption.NONE -> error("Unexpected repeat option")
                    }.toInstant().toEpochMilli()
                    add("Reminder ${option.value} recurrence boundary #$index") {
                        val actual = ReminderEngine.nextOccurrenceAfter(
                            anchor.toInstant().toEpochMilli(), option.value, expected - 1L, utc
                        )
                        assertEquals(expected, actual)
                        assertTrue(actual!! > expected - 1L)
                    }
                }
            }

            // 10 snooze transitions: recurring anchors must remain unchanged.
            repeat(10) { index ->
                val anchor = ZonedDateTime.of(2025, 4, 1, 8, 30, 0, 0, utc)
                    .plusDays(index.toLong()).toInstant().toEpochMilli()
                val now = anchor + index * 60_000L
                val note = NoteEntity(
                    id = "snooze-$index", title = "Recordatorio", content = "",
                    reminderDueAtMs = anchor, reminderAnchorAtMs = anchor,
                    reminderRepeat = RepeatOption.DAILY.value
                )
                add("Reminder one-hour snooze preserves anchor #$index") {
                    val updated = ReminderEngine.onSnoozeOneHour(note, now)
                    assertEquals(anchor, updated.reminderAnchorAtMs)
                    assertEquals(now + ReminderEngine.ONE_HOUR_MS, updated.reminderDueAtMs)
                    assertFalse(updated.reminderCompleted)
                    assertEquals(now, updated.updatedAtMs)
                }
            }

            // 10 reboot-recovery transitions: missed daily alarms jump to the next future slot.
            repeat(10) { index ->
                val anchor = ZonedDateTime.of(2025, 6, 1, 7, 45, 0, 0, utc)
                    .plusDays(index.toLong()).toInstant().toEpochMilli()
                val now = anchor + (index + 1L) * 86_400_000L + 2L * 60L * 60L * 1000L
                val note = NoteEntity(
                    id = "boot-$index", title = "Recuperar", content = "",
                    reminderDueAtMs = anchor, reminderAnchorAtMs = anchor,
                    reminderRepeat = RepeatOption.DAILY.value
                )
                add("Reminder boot recovery advances missed occurrence #$index") {
                    val updated = ReminderEngine.onBootReschedule(note, now, utc)
                    assertEquals(anchor, updated.reminderAnchorAtMs)
                    assertEquals(anchor + (index + 2L) * 86_400_000L, updated.reminderDueAtMs)
                    assertFalse(updated.reminderCompleted)
                }
            }

            // 10 notification-gating cases: exact broadcasts pass, stale ones are rejected.
            repeat(10) { index ->
                val now = 1_750_000_000_000L + index * 10_000L
                val due = now + 60_000L
                val note = NoteEntity(
                    id = "alarm-$index", title = "Alarma", content = "", reminderDueAtMs = due
                )
                val fired = if (index % 2 == 0) due else due - 1L
                val expected = index % 2 == 0
                add("Reminder notification stale-broadcast guard #$index") {
                    assertEquals(expected, ReminderEngine.shouldNotifyForAlarm(note, fired, now))
                }
            }

            check(cases.size == 200) {
                "Expected exactly 200 backend regression cases, found ${cases.size}"
            }
            return cases
        }
    }
}
