package com.claridad.notes.data.ai

import com.claridad.notes.BuildConfig
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.QuickActionResponse
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.diag.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class GeminiClient {
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean = BuildConfig.GEMINI_API_KEY.isNotBlank()

    private suspend fun callInteractions(
        op: String,
        systemInstruction: String,
        input: String,
        responseSchema: JsonObject? = null
    ): String = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            AppLogger.w("Gemini", "op=$op aborted: GEMINI_API_KEY missing")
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

        val requestBodyStr = bodyObj.toString()
        val startMs = System.currentTimeMillis()
        AppLogger.i("Gemini", "op=$op start model=${BuildConfig.GEMINI_MODEL} inputChars=${input.length} reqBytes=${requestBodyStr.length}")

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .addHeader("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
            .addHeader("Content-Type", "application/json")
            .post(requestBodyStr.toRequestBody(mediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val elapsedMs = System.currentTimeMillis() - startMs
                if (!response.isSuccessful) {
                    AppLogger.e("Gemini", "op=$op http=${response.code} elapsedMs=$elapsedMs bodyChars=${raw.length} snippet=${raw.take(240)}")
                    throw IllegalStateException(GeminiResponseParser.mapHttpError(response.code))
                }
                val text = GeminiResponseParser.extractInteractionText(raw)
                if (text == null) {
                    AppLogger.e("Gemini", "op=$op http=${response.code} elapsedMs=$elapsedMs empty/unparsed text rawChars=${raw.length} snippet=${raw.take(240)}")
                    throw IllegalStateException("Gemini devolvió una respuesta vacía. Inténtalo de nuevo.")
                }
                AppLogger.i("Gemini", "op=$op ok http=${response.code} elapsedMs=$elapsedMs textChars=${text.length}")
                text
            }
        } catch (err: IllegalStateException) {
            throw err
        } catch (err: Exception) {
            val elapsedMs = System.currentTimeMillis() - startMs
            AppLogger.e("Gemini", "op=$op networkError elapsedMs=$elapsedMs type=${err.javaClass.simpleName}", err)
            throw IllegalStateException(GeminiResponseParser.mapNetworkError(err), err)
        }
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
            Si además indica repetición (por ejemplo "todos los días", "cada semana", "cada mes"), pon repeat en "daily", "weekly" o "monthly"; en caso contrario pon "none".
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
                            add(JsonPrimitive("before"))
                            add(JsonPrimitive("after"))
                        })
                    })
                })
                put("detectedReminder", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("hasReminder", buildJsonObject { put("type", "boolean") })
                        put("dueAt", buildJsonObject { put("type", "string") })
                        put("reason", buildJsonObject { put("type", "string") })
                        put("repeat", buildJsonObject { put("type", "string") })
                    })
                    put("required", buildJsonArray {
                        add(JsonPrimitive("hasReminder"))
                        add(JsonPrimitive("dueAt"))
                        add(JsonPrimitive("reason"))
                        add(JsonPrimitive("repeat"))
                    })
                })
            })
            put("required", buildJsonArray {
                listOf(
                    "suggestedTitle", "formattedContent", "category", "tags",
                    "summary", "tasks", "ideas", "spellingFixes", "detectedReminder"
                ).forEach { add(JsonPrimitive(it)) }
            })
        }

        val raw = callInteractions(
            op = "analyzeNote",
            systemInstruction = systemInstruction,
            input = "Título actual: ${title.ifBlank { "(sin título)" }}\n\nContenido:\n$content",
            responseSchema = schema
        )
        return GeminiResponseParser.parseAnalysisResult(raw)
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
                    .forEach { add(JsonPrimitive(it)) }
            })
        }
        val raw = callInteractions(
            op = "quickAction:${action.name}",
            systemInstruction = "Eres el asistente de edición de Claridad Notes. Responde en español. $task",
            input = "Título: ${title.ifBlank { "(sin título)" }}\n\nContenido:\n$content",
            responseSchema = schema
        )
        return GeminiResponseParser.parseQuickActionResponse(raw)
    }

    suspend fun semanticSearch(
        query: String,
        notes: List<NoteEntity>
    ): List<SemanticSearchMatch> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || notes.isEmpty()) return emptyList()
        val activeNotes = notes.filter { !it.archived && it.deletedAtMs == null }
        if (activeNotes.isEmpty()) return emptyList()

        val catalog = activeNotes.take(80).joinToString("\n---\n") { n ->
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
                            add(JsonPrimitive("noteId"))
                            add(JsonPrimitive("reason"))
                        })
                    })
                })
            })
            put("required", buildJsonArray { add(JsonPrimitive("matches")) })
        }
        val raw = callInteractions(
            op = "semanticSearch",
            systemInstruction = "Eres el buscador semántico de Claridad Notes. Devuelve los IDs de las notas relevantes ordenados por relevancia con una razón breve en español.",
            input = "Consulta: \"$cleanQuery\"\n\nNotas:\n$catalog",
            responseSchema = schema
        )
        val validIds = activeNotes.map { it.id }.toSet()
        return GeminiResponseParser.parseSemanticSearchMatches(raw, validIds)
    }

    suspend fun chatWithNotes(
        message: String,
        history: List<ChatMessage>,
        notes: List<NoteEntity>
    ): String {
        val context = GeminiResponseParser.buildChatNotesContext(notes)
        val histText = history.takeLast(8).joinToString("\n") {
            "${if (it.isUser) "Usuario" else "Asistente"}: ${it.text}"
        }

        val systemInstruction = """
            Eres Claridad IA, el asistente personal integrado en las notas y recordatorios del usuario.
            Fecha actual: ${Instant.now()} (zona horaria: ${ZoneId.systemDefault().id}).
            Responde siempre en español con claridad y concisión.
            Cuando menciones o te bases en una nota específica, cita su ID usando exactamente el formato [[nota:ID]] (por ejemplo: [[nota:welcome-android]]) para que la app muestre un enlace clicable.
            No inventes datos que no estén en las notas del usuario.
        """.trimIndent()

        val input = "NOTAS:\n$context\n\n${if (histText.isNotBlank()) "HISTORIAL:\n$histText\n\n" else ""}PREGUNTA:\n$message"
        return callInteractions("chatWithNotes", systemInstruction, input, null)
    }
}
