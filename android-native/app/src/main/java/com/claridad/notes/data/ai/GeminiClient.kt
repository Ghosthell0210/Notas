package com.claridad.notes.data.ai

import com.claridad.notes.BuildConfig
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.QuickActionResponse
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.data.model.SemanticSearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class GeminiClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean = BuildConfig.GEMINI_API_KEY.isNotBlank()

    private suspend fun callInteractions(
        systemInstruction: String,
        input: String,
        responseSchema: JsonObject? = null
    ): String = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            throw IllegalStateException(
                "Falta GEMINI_API_KEY en BuildConfig. Añade el Secret GEMINI_API_KEY en GitHub Actions y vuelve a compilar el APK."
            )
        }

        val bodyObj = buildJsonObject {
            put("model", BuildConfig.GEMINI_MODEL)
            put("system_instruction", systemInstruction)
            put("input", input)
            put("store", false)
            put("generation_config", buildJsonObject { put("thinking_level", "low") })
            if (responseSchema != null) {
                put("response_format", buildJsonObject {
                    put("type", "text")
                    put("mime_type", "application/json")
                    put("schema", responseSchema)
                })
            }
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .addHeader("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
            .addHeader("Content-Type", "application/json")
            .post(bodyObj.toString().toRequestBody(mediaType))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Error Gemini (${response.code}): ${raw.take(260)}")
            }
            val parsed = json.parseToJsonElement(raw).jsonObject
            parsed["output_text"]?.jsonPrimitive?.contentOrNull
                ?: extractTrailingText(parsed)
                ?: throw IllegalStateException("Respuesta vacía de Gemini.")
        }
    }

    private fun extractTrailingText(root: JsonObject): String? {
        val steps = root["steps"]?.jsonArray ?: return null
        for (step in steps.reversed()) {
            val obj = step.jsonObject
            if (obj["type"]?.jsonPrimitive?.contentOrNull == "model_output") {
                val content = obj["content"]?.jsonArray ?: continue
                val text = content.mapNotNull {
                    val c = it.jsonObject
                    if (c["type"]?.jsonPrimitive?.contentOrNull == "text") {
                        c["text"]?.jsonPrimitive?.contentOrNull
                    } else null
                }.joinToString("")
                if (text.isNotBlank()) return text
            }
        }
        return null
    }

    private fun cleanJson(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        } else trimmed
    }

    suspend fun analyzeNote(
        title: String,
        content: String,
        existingCategories: List<String>
    ): AiAnalysisResult {
        val nowIso = Instant.now().toString()
        val tz = ZoneId.systemDefault().id
        val catHint = if (existingCategories.isNotEmpty()) {
            "Categorías existentes (reutiliza si encaja): ${existingCategories.joinToString(", ")}."
        } else {
            "Sugiere una categoría clara en español (Personal, Trabajo, Ideas, Salud, Finanzas, Estudio, Compras)."
        }

        val systemInstruction = """
            Eres el editor inteligente de Claridad Notes. Analiza la nota en español y propón una versión ordenada, corregida ortográficamente, categorizada y accionable SIN inventar hechos ni perder datos del usuario.
            Fecha actual de referencia: $nowIso (zona horaria: $tz).
            $catHint
            Si el texto menciona una fecha u hora para recordar algo, calcula dueAt en formato ISO 8601 UTC aproximado respecto a $nowIso y pon hasReminder=true; si no, hasReminder=false y dueAt="".
        """.trimIndent()

        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("suggestedTitle", buildJsonObject { put("type", "string") })
                put("formattedContent", buildJsonObject { put("type", "string") })
                put("category", buildJsonObject { put("type", "string") })
                put("tags", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("summary", buildJsonObject { put("type", "string") })
                put("tasks", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("ideas", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("spellingFixes", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("before", buildJsonObject { put("type", "string") })
                            put("after", buildJsonObject { put("type", "string") })
                        })
                        put("required", buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive("before"))
                            add(kotlinx.serialization.json.JsonPrimitive("after"))
                        })
                    })
                })
                put("detectedReminder", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("hasReminder", buildJsonObject { put("type", "boolean") })
                        put("dueAt", buildJsonObject { put("type", "string") })
                        put("reason", buildJsonObject { put("type", "string") })
                    })
                    put("required", buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("hasReminder"))
                        add(kotlinx.serialization.json.JsonPrimitive("dueAt"))
                        add(kotlinx.serialization.json.JsonPrimitive("reason"))
                    })
                })
            })
            put("required", buildJsonArray {
                listOf(
                    "suggestedTitle", "formattedContent", "category", "tags",
                    "summary", "tasks", "ideas", "spellingFixes", "detectedReminder"
                ).forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
        }

        val raw = callInteractions(
            systemInstruction = systemInstruction,
            input = "Título actual: ${title.ifBlank { "(sin título)" }}\n\nContenido:\n$content",
            responseSchema = schema
        )
        return json.decodeFromString(cleanJson(raw))
    }

    suspend fun quickAction(
        action: QuickAiAction,
        title: String,
        content: String
    ): QuickActionResponse {
        val task = when (action) {
            QuickAiAction.FIX_SPELLING -> "Corrige únicamente ortografía, acentos y puntuación manteniendo el estilo. Rellena formattedContent y spellingFixes."
            QuickAiAction.STRUCTURE -> "Reorganiza la nota en párrafos claros y viñetas \"- \" corrigiendo ortografía. Rellena formattedContent."
            QuickAiAction.SUMMARIZE -> "Genera un resumen conciso de 1 a 3 frases en summary."
            QuickAiAction.GENERATE_IDEAS -> "Propón entre 3 y 6 ideas o siguientes pasos útiles en ideas."
            QuickAiAction.EXTRACT_TASKS -> "Extrae tareas concretas y accionables en tasks."
        }
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("formattedContent", buildJsonObject { put("type", "string") })
                put("summary", buildJsonObject { put("type", "string") })
                put("ideas", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("tasks", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                })
                put("spellingFixes", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("before", buildJsonObject { put("type", "string") })
                            put("after", buildJsonObject { put("type", "string") })
                        })
                    })
                })
            })
            put("required", buildJsonArray {
                listOf("formattedContent", "summary", "ideas", "tasks", "spellingFixes")
                    .forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
        }
        val raw = callInteractions(
            systemInstruction = "Eres el asistente de edición de Claridad Notes. Responde en español. $task",
            input = "Título: ${title.ifBlank { "(sin título)" }}\n\nContenido:\n$content",
            responseSchema = schema
        )
        return json.decodeFromString(cleanJson(raw))
    }

    suspend fun semanticSearch(
        query: String,
        notes: List<NoteEntity>
    ): List<SemanticSearchMatch> {
        if (notes.isEmpty()) return emptyList()
        val catalog = notes.take(80).joinToString("\n---\n") { n ->
            "[ID:${n.id}] Título: ${n.title} | Categoría: ${n.category} | Etiquetas: ${n.tags.joinToString(", ")} | Contenido: ${n.content.take(500)}"
        }
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("matches", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("noteId", buildJsonObject { put("type", "string") })
                            put("reason", buildJsonObject { put("type", "string") })
                        })
                        put("required", buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive("noteId"))
                            add(kotlinx.serialization.json.JsonPrimitive("reason"))
                        })
                    })
                })
            })
            put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("matches")) })
        }
        val raw = callInteractions(
            systemInstruction = "Eres el buscador semántico de Claridad Notes. Devuelve los IDs de las notas relevantes ordenados por relevancia con una razón breve en español.",
            input = "Consulta: \"$query\"\n\nNotas:\n$catalog",
            responseSchema = schema
        )
        val parsed = json.decodeFromString<SemanticSearchResponse>(cleanJson(raw))
        val validIds = notes.map { it.id }.toSet()
        return parsed.matches.filter { it.noteId in validIds }
    }

    suspend fun chatWithNotes(
        message: String,
        history: List<ChatMessage>,
        notes: List<NoteEntity>
    ): String {
        val context = if (notes.isEmpty()) {
            "(No hay notas guardadas todavía.)"
        } else {
            notes.filter { !it.archived }.take(60).joinToString("\n\n---\n\n") { n ->
                val tasksText = if (n.tasks.isNotEmpty()) {
                    "\nTareas: " + n.tasks.joinToString(" | ") { "${if (it.done) "[x]" else "[ ]"} ${it.text}" }
                } else ""
                val remText = n.reminderDueAtMs?.let {
                    "\nRecordatorio epochMs=$it (${if (n.reminderCompleted) "completado" else "pendiente"})"
                } ?: ""
                "[ID:${n.id}] \"${n.title}\" (${n.category})\n${n.content.take(750)}$tasksText$remText"
            }
        }

        val histText = history.takeLast(8).joinToString("\n") {
            "${if (it.isUser) "Usuario" else "Asistente"}: ${it.text}"
        }

        val systemInstruction = """
            Eres Claridad IA, el asistente personal integrado en las notas y recordatorios del usuario.
            Fecha actual: ${Instant.now()}.
            Responde siempre en español con claridad y concisión.
            Cuando menciones una nota específica, cita su título entre comillas sin inventar datos que no estén en las notas.
        """.trimIndent()

        val input = "NOTAS:\n$context\n\n${if (histText.isNotBlank()) "HISTORIAL:\n$histText\n\n" else ""}PREGUNTA:\n$message"
        return callInteractions(systemInstruction, input, null)
    }
}
