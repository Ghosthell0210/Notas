package com.claridad.notes.data.ai

import com.claridad.notes.BuildConfig
import com.claridad.notes.data.local.NoteEntity
import com.claridad.notes.data.model.AiAnalysisResult
import com.claridad.notes.data.model.ChatMessage
import com.claridad.notes.data.model.QuickActionResponse
import com.claridad.notes.data.model.QuickAiAction
import com.claridad.notes.data.model.SemanticSearchMatch
import com.claridad.notes.diag.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    private val primaryClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val fallbackClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean = BuildConfig.GEMINI_API_KEY.isNotBlank()

    private fun candidateModels(): List<String> =
        listOf(BuildConfig.GEMINI_MODEL, FALLBACK_MODEL)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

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

        val models = candidateModels()
        var lastError: IllegalStateException? = null

        for ((index, model) in models.withIndex()) {
            val hasNext = index < models.lastIndex
            val httpClient = if (index == 0 && hasNext) primaryClient else fallbackClient
            val bodyObj = buildJsonObject {
                put("model", model)
                put("system_instruction", systemInstruction)
                put("input", input)
                put("store", false)
                put("generation_config", buildJsonObject { put("thinking_level", "minimal") })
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
            AppLogger.i(
                "Gemini",
                "op=$op start model=$model attempt=${index + 1}/${models.size} inputChars=${input.length} reqBytes=${requestBodyStr.length}"
            )

            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/interactions")
                .addHeader("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
                .addHeader("Content-Type", "application/json")
                .post(requestBodyStr.toRequestBody(mediaType))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    val elapsedMs = System.currentTimeMillis() - startMs
                    if (!response.isSuccessful) {
                        AppLogger.e(
                            "Gemini",
                            "op=$op model=$model http=${response.code} elapsedMs=$elapsedMs bodyChars=${raw.length} snippet=${raw.take(240)}"
                        )
                        val mapped = IllegalStateException(GeminiResponseParser.mapHttpError(response.code))
                        if (hasNext && GeminiResponseParser.shouldRetryHttpStatus(response.code)) {
                            lastError = mapped
                            AppLogger.w("Gemini", "op=$op retrying with fallback model=${models[index + 1]} after http=${response.code}")
                            delay(RETRY_BACKOFF_MS)
                            return@use
                        }
                        throw mapped
                    }
                    val text = GeminiResponseParser.extractInteractionText(raw)
                    if (text == null) {
                        AppLogger.e(
                            "Gemini",
                            "op=$op model=$model http=${response.code} elapsedMs=$elapsedMs empty/unparsed text rawChars=${raw.length} snippet=${raw.take(240)}"
                        )
                        throw IllegalStateException("Gemini devolvió una respuesta vacía. Inténtalo de nuevo.")
                    }
                    AppLogger.i("Gemini", "op=$op ok model=$model http=${response.code} elapsedMs=$elapsedMs textChars=${text.length}")
                    return@withContext text
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: IllegalStateException) {
                throw err
            } catch (err: Exception) {
                val elapsedMs = System.currentTimeMillis() - startMs
                AppLogger.e("Gemini", "op=$op model=$model networkError elapsedMs=$elapsedMs type=${err.javaClass.simpleName}", err)
                val mapped = IllegalStateException(GeminiResponseParser.mapNetworkError(err), err)
                if (hasNext && GeminiResponseParser.shouldRetryThrowable(err)) {
                    lastError = mapped
                    AppLogger.w("Gemini", "op=$op retrying with fallback model=${models[index + 1]} after ${err.javaClass.simpleName}")
                    delay(RETRY_BACKOFF_MS)
                } else {
                    throw mapped
                }
            }
        }

        throw lastError ?: IllegalStateException("No se pudo obtener respuesta de Gemini.")
    }

    private companion object {
        const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        const val RETRY_BACKOFF_MS = 450L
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
