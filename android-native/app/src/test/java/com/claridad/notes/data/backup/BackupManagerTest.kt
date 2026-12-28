package com.claridad.notes.data.backup

import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.NoteTask
import com.claridad.notes.data.model.RepeatOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    @Test
    fun exportAndParse_roundTripPreservesAllFieldsAndDeterministicOrder() {
        val older = NoteEntity(
            id = "b",
            title = "Normal vieja",
            content = "Contenido B",
            pinned = false,
            updatedAtMs = 100L,
            createdAtMs = 50L
        )
        val pinned = NoteEntity(
            id = "a",
            title = "Fijada",
            content = "Ir al dentista cada mes",
            originalContent = "ir al dentsta cada mes",
            summary = "Resumen breve",
            category = "Salud",
            tags = listOf("salud", "agenda"),
            tasks = listOf(NoteTask("t1", "Llevar seguro", done = true)),
            ideas = listOf("Añadir recordatorio previo"),
            pinned = true,
            archived = false,
            aiEnhanced = true,
            reminderDueAtMs = 1_700_003_600_000L,
            reminderAnchorAtMs = 1_700_000_000_000L,
            reminderCompleted = false,
            reminderRepeat = "monthly",
            createdAtMs = 1_699_000_000_000L,
            updatedAtMs = 1_700_003_600_000L
        )
        val newer = NoteEntity(
            id = "c",
            title = "Normal nueva",
            content = "Contenido C",
            pinned = false,
            updatedAtMs = 500L,
            createdAtMs = 400L
        )

        val json = BackupManager.exportToJson(listOf(older, newer, pinned), nowMs = 1_700_004_000_000L)
        val parsed = BackupManager.parseBackupJson(json)
        assertEquals(listOf("a", "c", "b"), parsed.map { it.id })

        val roundTrip = parsed[0]
        assertEquals(pinned.title, roundTrip.title)
        assertEquals(pinned.originalContent, roundTrip.originalContent)
        assertEquals(pinned.summary, roundTrip.summary)
        assertEquals(pinned.reminderAnchorAtMs, roundTrip.reminderAnchorAtMs)
        assertEquals(pinned.reminderDueAtMs, roundTrip.reminderDueAtMs)
        assertEquals("monthly", roundTrip.reminderRepeat)
        assertEquals(1, roundTrip.tasks.size)
        assertTrue(roundTrip.tasks[0].done)
    }

    @Test
    fun export_clearsStrayReminderMetadataWhenDueIsNull() {
        val stray = NoteEntity(
            id = "stray",
            title = "Nota",
            content = "Texto",
            reminderDueAtMs = null,
            reminderAnchorAtMs = 1_700_000_000_000L,
            reminderCompleted = true,
            reminderRepeat = "daily"
        )
        val parsed = BackupManager.parseBackupJson(BackupManager.exportToJson(listOf(stray)))
        assertNull(parsed[0].reminderDueAtMs)
        assertNull(parsed[0].reminderAnchorAtMs)
        assertEquals(RepeatOption.NONE.value, parsed[0].reminderRepeat)
        assertFalse(parsed[0].reminderCompleted)
    }

    @Test
    fun parseBackupJson_sanitizesFieldsDeduplicatesIdsAndNormalizesTags() {
        val raw = """
            {
              "version": 1,
              "exportedAtMs": 1700000000000,
              "extraFutureField": true,
              "notes": [
                {
                  "id": "dup",
                  "title": "Vieja",
                  "updatedAtMs": 100
                },
                {
                  "id": "dup",
                  "title": "Nueva",
                  "category": "   ",
                  "tags": ["#Trabajo", "trabajo", "  Ideas ", ""],
                  "tasks": [{"id": " ", "text": "  Hacer compra  ", "done": false}, {"id": "t2", "text": "   "}],
                  "ideas": ["  Idea 1 ", ""],
                  "reminderDueAtMs": -5,
                  "reminderAnchorAtMs": 999,
                  "reminderRepeat": "daily",
                  "reminderCompleted": true,
                  "createdAtMs": 9000,
                  "updatedAtMs": 500
                },
                {
                  "id": "   ",
                  "title": "Sin ID"
                }
              ]
            }
        """.trimIndent()

        val parsed = BackupManager.parseBackupJson(raw, fallbackNowMs = 1234L)
        assertEquals(2, parsed.size)

        val dup = parsed.first { it.id == "dup" }
        assertEquals("Nueva", dup.title)
        assertEquals("General", dup.category)
        assertEquals(listOf("trabajo", "ideas"), dup.tags)
        assertEquals(1, dup.tasks.size)
        assertEquals("Hacer compra", dup.tasks[0].text)
        assertTrue(dup.tasks[0].id.isNotBlank())
        assertEquals(listOf("Idea 1"), dup.ideas)
        assertNull(dup.reminderDueAtMs)
        assertNull(dup.reminderAnchorAtMs)
        assertEquals("none", dup.reminderRepeat)
        assertFalse(dup.reminderCompleted)
        // createdAtMs clamped <= updatedAtMs
        assertEquals(500L, dup.createdAtMs)
        assertEquals(500L, dup.updatedAtMs)

        val generated = parsed.first { it.id != "dup" }
        assertTrue(generated.id.startsWith("note-"))
        assertEquals(1234L, generated.updatedAtMs)
    }

    @Test
    fun mergeNotesWithDelta_returnsOnlyNewAndNewerNotesInDelta() {
        val oldLocal = NoteEntity(id = "n1", title = "Vieja", content = "A", updatedAtMs = 100L)
        val newLocal = NoteEntity(id = "n2", title = "Local nueva", content = "B", updatedAtMs = 500L)
        val untouched = NoteEntity(id = "n4", title = "Intacta", content = "D", updatedAtMs = 300L)

        val newerIncoming = NoteEntity(id = "n1", title = "Importada nueva", content = "A2", updatedAtMs = 200L)
        val olderIncoming = NoteEntity(id = "n2", title = "Importada vieja", content = "B0", updatedAtMs = 300L)
        val brandNew = NoteEntity(id = "n3", title = "Nueva", content = "C", updatedAtMs = 400L)

        val (merged, delta, summary) = BackupManager.mergeNotesWithDelta(
            existing = listOf(oldLocal, newLocal, untouched),
            incoming = listOf(newerIncoming, olderIncoming, brandNew)
        )

        val map = merged.associateBy { it.id }
        assertEquals(4, merged.size)
        assertEquals("Importada nueva", map["n1"]?.title)
        assertEquals("Local nueva", map["n2"]?.title)
        assertEquals("Nueva", map["n3"]?.title)
        assertEquals("Intacta", map["n4"]?.title)

        // Delta should ONLY contain n1 and n3
        assertEquals(setOf("n1", "n3"), delta.map { it.id }.toSet())
        assertEquals(3, summary.totalInFile)
        assertEquals(2, summary.importedOrUpdated)
        assertEquals(1, summary.keptExisting)
    }

    @Test
    fun mergeNotes_equalTimestampPrefersIncoming() {
        val local = NoteEntity(id = "same", title = "Local", content = "A", updatedAtMs = 500L)
        val incoming = NoteEntity(id = "same", title = "Entrante", content = "B", updatedAtMs = 500L)
        val (merged, summary) = BackupManager.mergeNotes(listOf(local), listOf(incoming))
        assertEquals("Entrante", merged[0].title)
        assertEquals(1, summary.importedOrUpdated)
        assertEquals(0, summary.keptExisting)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsBlankInput() {
        BackupManager.parseBackupJson("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsInvalidJson() {
        BackupManager.parseBackupJson("{not valid json")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsEmptyObject() {
        BackupManager.parseBackupJson("{}")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsZeroVersion() {
        BackupManager.parseBackupJson("""{"version":0,"exportedAtMs":1,"notes":[]}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsUnsupportedFutureVersion() {
        BackupManager.parseBackupJson("""{"version":99,"exportedAtMs":1,"notes":[]}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBackupJson_rejectsExceedingMaxNotes() {
        val notesJson = (1..(BackupManager.MAX_BACKUP_NOTES + 1)).joinToString(",") {
            """{"id":"n$it"}"""
        }
        BackupManager.parseBackupJson("""{"version":1,"exportedAtMs":1,"notes":[$notesJson]}""")
    }

    @Test
    fun parseBackupJson_preservesDeletedAtMsAndDefaultsLegacyToNull() {
        val trashed = NoteEntity(
            id = "trash-1",
            title = "En papelera",
            content = "Texto",
            deletedAtMs = 1_700_002_000_000L,
            updatedAtMs = 1_700_002_000_000L
        )
        val json = BackupManager.exportToJson(listOf(trashed), nowMs = 1_700_003_000_000L)
        val parsed = BackupManager.parseBackupJson(json)
        assertEquals(1_700_002_000_000L, parsed[0].deletedAtMs)

        val legacyJson = """{"version":1,"exportedAtMs":1,"notes":[{"id":"legacy","title":"Vieja","updatedAtMs":10}]}"""
        val legacyParsed = BackupManager.parseBackupJson(legacyJson)
        assertNull(legacyParsed[0].deletedAtMs)

        val negativeJson = """{"version":1,"exportedAtMs":1,"notes":[{"id":"neg","deletedAtMs":-50,"updatedAtMs":10}]}"""
        assertNull(BackupManager.parseBackupJson(negativeJson)[0].deletedAtMs)
    }
}
