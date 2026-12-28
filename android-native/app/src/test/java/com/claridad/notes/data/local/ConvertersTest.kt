package com.claridad.notes.data.local

import com.claridad.notes.data.model.NoteTask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertersTest {
    private val converters = Converters()

    @After
    fun tearDown() {
        Converters.onDecodeError = null
    }

    @Test
    fun stringList_roundTripWithAccentsQuotesAndEmpty() {
        val original = listOf("acción", "café \"bueno\"", "línea1\nlínea2")
        val encoded = converters.fromStringList(original)
        assertEquals(original, converters.toStringList(encoded))

        assertEquals("[]", converters.fromStringList(emptyList()))
        assertEquals(emptyList<String>(), converters.toStringList(""))
        assertEquals(emptyList<String>(), converters.toStringList("   "))
        assertEquals(emptyList<String>(), converters.toStringList("[]"))
    }

    @Test
    fun taskList_roundTripAndIgnoresUnknownKeys() {
        val original = listOf(
            NoteTask("t1", "Revisar informe", done = true),
            NoteTask("t2", "Comprar fruta", done = false)
        )
        val encoded = converters.fromTaskList(original)
        assertEquals(original, converters.toTaskList(encoded))

        val withUnknown = """[{"id":"t9","text":"Tarea","done":true,"extra":"ok"}]"""
        val decoded = converters.toTaskList(withUnknown)
        assertEquals(1, decoded.size)
        assertEquals("t9", decoded[0].id)
        assertTrue(decoded[0].done)
    }

    @Test
    fun corruptedJson_reportsErrorHookAndReturnsEmptyList() {
        val reported = mutableListOf<String>()
        Converters.onDecodeError = { field, _ -> reported.add(field) }

        assertEquals(emptyList<String>(), converters.toStringList("{corrupt"))
        assertEquals(emptyList<NoteTask>(), converters.toTaskList("not-an-array"))
        assertEquals(listOf("tags/ideas", "tasks"), reported)
    }
}
