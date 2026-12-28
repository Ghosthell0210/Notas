import 'dotenv/config';
import express from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import { GoogleGenAI } from '@google/genai';
import { z } from 'zod';
import { createServer as createViteServer } from 'vite';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT) || 3000;
const MODEL = 'gemini-helium';
const FALLBACK_MODEL = 'gemini-3.5-flash-lite';
const RETRY_BACKOFF_MS = 450;

const ai = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const app = express();
app.use(express.json({ limit: '1mb' }));

// Health check
app.get('/api/health', (_req, res) => {
  res.json({ ok: true });
});

const analyzeNoteSchema = z.object({
  title: z.string().max(160).optional().default(''),
  content: z.string().min(1).max(20000),
  existingCategories: z.array(z.string().max(60)).max(30).optional().default([]),
  currentDateIso: z.string().max(64).optional(),
  timezone: z.string().max(64).optional().default('UTC'),
});

const quickActionSchema = z.object({
  action: z.enum(['fix_spelling', 'structure', 'summarize', 'generate_ideas', 'extract_tasks']),
  title: z.string().max(160).optional().default(''),
  content: z.string().min(1).max(20000),
});

const noteIndexItemSchema = z.object({
  id: z.string().max(128),
  title: z.string().max(160),
  content: z.string().max(3000),
  category: z.string().max(60),
  tags: z.array(z.string().max(40)).max(10),
  tasks: z.array(z.string().max(200)).max(20).optional().default([]),
  reminderDueAt: z.string().max(64).nullable().optional(),
  reminderCompleted: z.boolean().optional(),
});

const semanticSearchSchema = z.object({
  query: z.string().min(1).max(300),
  notes: z.array(noteIndexItemSchema).max(100),
});

const chatHistoryMessageSchema = z.object({
  role: z.enum(['user', 'assistant']),
  text: z.string().max(4000),
});

const chatSchema = z.object({
  message: z.string().min(1).max(2000),
  history: z.array(chatHistoryMessageSchema).max(20).optional().default([]),
  notes: z.array(noteIndexItemSchema).max(80),
  currentDateIso: z.string().max(64).optional(),
});

function shouldRetryGeminiError(err: unknown): boolean {
  const raw = err instanceof Error ? err.message : String(err);
  return (
    raw.includes('429') ||
    raw.includes('500') ||
    raw.includes('502') ||
    raw.includes('503') ||
    raw.includes('504') ||
    raw.includes('UNAVAILABLE') ||
    raw.includes('RESOURCE_EXHAUSTED') ||
    raw.includes('DEADLINE_EXCEEDED') ||
    raw.toLowerCase().includes('high demand') ||
    raw.toLowerCase().includes('timeout')
  );
}

async function withModelFallback<T>(run: (model: string) => Promise<T>): Promise<T> {
  const models = [MODEL, FALLBACK_MODEL];
  let lastErr: unknown;
  for (let i = 0; i < models.length; i++) {
    try {
      return await run(models[i]);
    } catch (err) {
      lastErr = err;
      const hasNext = i < models.length - 1;
      if (hasNext && shouldRetryGeminiError(err)) {
        console.warn(`[ai] ${models[i]} failed transiently; retrying with ${models[i + 1]}`);
        await new Promise((resolve) => setTimeout(resolve, RETRY_BACKOFF_MS));
        continue;
      }
      throw err;
    }
  }
  throw lastErr;
}

function formatGeminiError(err: unknown): { status: number; message: string } {
  const raw = err instanceof Error ? err.message : String(err);
  if (!process.env.GEMINI_API_KEY) {
    return {
      status: 500,
      message: 'Falta la clave de API de Gemini en la configuración del servidor (Settings > Secrets).',
    };
  }
  if (raw.includes('API_KEY_INVALID') || raw.includes('PERMISSION_DENIED') || raw.includes('403')) {
    return {
      status: 403,
      message: 'La clave de Gemini no es válida o no tiene permisos. Revisa Settings > Secrets.',
    };
  }
  if (raw.includes('RESOURCE_EXHAUSTED') || raw.includes('429')) {
    return {
      status: 429,
      message: 'Se alcanzó el límite de cuota de la API de Gemini. Intenta nuevamente en unos segundos.',
    };
  }
  if (raw.includes('UNAVAILABLE') || raw.includes('503') || raw.toLowerCase().includes('high demand')) {
    return {
      status: 503,
      message: 'El servicio de IA está con alta demanda en este momento. Intenta nuevamente en unos segundos.',
    };
  }
  if (raw.includes('DEADLINE_EXCEEDED') || raw.includes('504') || raw.toLowerCase().includes('timeout')) {
    return {
      status: 504,
      message: 'La solicitud a la IA tardó demasiado en responder. Intenta nuevamente.',
    };
  }
  return {
    status: 500,
    message: `Error al comunicarse con el servicio de IA: ${raw.slice(0, 220)}`,
  };
}

function safeParseJson<T>(text: string | undefined, fallback: T): T {
  if (!text) return fallback;
  const trimmed = text.trim();
  const clean = trimmed.startsWith('```')
    ? trimmed.replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/, '').trim()
    : trimmed;
  return JSON.parse(clean) as T;
}

app.post('/api/ai/analyze-note', async (req, res) => {
  const parsed = analyzeNoteSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Datos de nota inválidos para analizar con IA.' });
    return;
  }

  const { title, content, existingCategories, currentDateIso, timezone } = parsed.data;
  const refDate = currentDateIso || new Date().toISOString();
  const categoriesHint = existingCategories.length
    ? `Categorías ya existentes del usuario (reutiliza una si encaja bien): ${existingCategories.join(', ')}.`
    : 'Sugiere una categoría clara en español (ej: Personal, Trabajo, Ideas, Finanzas, Salud, Estudio, Proyectos, Compras).';

  const systemInstruction = `Eres el editor inteligente de Claridad Notes. Tu trabajo es analizar una nota escrita en español (con posibles errores de ortografía, gramática, puntuación o desorden) y proponer una versión ordenada, limpia, categorizada y accionable SIN inventar hechos ni perder datos importantes del usuario.
Fecha y hora actual de referencia: ${refDate} (zona horaria: ${timezone}).
${categoriesHint}
Reglas:
- Conserva siempre el idioma español y la intención original del usuario.
- Corrige faltas ortográficas, acentos, puntuación y sintaxis en formattedContent.
- Estructura formattedContent con párrafos claros, viñetas limpias ("- ") o encabezados breves cuando ayude a leer mejor (sin HTML, solo texto limpio).
- Lista en spellingFixes los cambios ortográficos o de redacción más relevantes (máx. 8).
- Extrae tareas concretas y accionables en tasks (máx. 12). Si no hay tareas implícitas o explícitas, devuelve [].
- Propón entre 2 y 5 ideas útiles o siguientes pasos relevantes en ideas.
- Si el texto menciona una fecha, hora o plazo (ej: "mañana a las 10", "el viernes", "el 15 de mayo"), calcula dueAt en formato ISO 8601 UTC aproximado respecto a ${refDate} y rellena detectedReminder. Si NO hay ninguna fecha/hora, pon detectedReminder.hasReminder = false y dueAt = "".`;

  try {
    const interaction = await withModelFallback((model) =>
      ai.interactions.create({
        model,
        system_instruction: systemInstruction,
        input: `Título actual: ${title || '(sin título)'}\n\nTexto de la nota:\n${content}`,
        store: false,
        generation_config: { thinking_level: 'minimal' },
      response_format: {
        type: 'text',
        mime_type: 'application/json',
        schema: {
          type: 'object',
          properties: {
            suggestedTitle: { type: 'string', description: 'Título claro y conciso (máx. 80 caracteres).' },
            formattedContent: { type: 'string', description: 'Texto ordenado, estructurado y con ortografía corregida.' },
            category: { type: 'string', description: 'Una sola categoría principal clara en español.' },
            tags: {
              type: 'array',
              items: { type: 'string' },
              description: 'Entre 1 y 5 etiquetas breves en minúsculas sin #.',
            },
            summary: { type: 'string', description: 'Resumen ejecutivo de 1 a 2 frases.' },
            tasks: {
              type: 'array',
              items: { type: 'string' },
              description: 'Lista de tareas accionables concretas.',
            },
            ideas: {
              type: 'array',
              items: { type: 'string' },
              description: 'Ideas o sugerencias útiles relacionadas con la nota.',
            },
            spellingFixes: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  before: { type: 'string' },
                  after: { type: 'string' },
                },
                required: ['before', 'after'],
              },
              description: 'Principales correcciones ortográficas o de redacción.',
            },
            detectedReminder: {
              type: 'object',
              properties: {
                hasReminder: { type: 'boolean' },
                dueAt: { type: 'string', description: 'ISO 8601 UTC si existe, si no cadena vacía.' },
                reason: { type: 'string', description: 'Explicación breve de la fecha detectada.' },
              },
              required: ['hasReminder', 'dueAt', 'reason'],
            },
          },
          required: [
            'suggestedTitle',
            'formattedContent',
            'category',
            'tags',
            'summary',
            'tasks',
            'ideas',
            'spellingFixes',
            'detectedReminder',
          ],
        },
      },
    })
    );

    const result = safeParseJson(interaction.output_text, null);
    if (!result) {
      res.status(502).json({ error: 'La IA no devolvió una respuesta válida. Inténtalo de nuevo.' });
      return;
    }
    res.json(result);
  } catch (err) {
    console.error('[ai/analyze-note]', err);
    const { status, message } = formatGeminiError(err);
    res.status(status).json({ error: message });
  }
});

app.post('/api/ai/quick-action', async (req, res) => {
  const parsed = quickActionSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Solicitud inválida para acción rápida de IA.' });
    return;
  }

  const { action, title, content } = parsed.data;
  const actionPrompts: Record<typeof action, string> = {
    fix_spelling:
      'Corrige únicamente ortografía, acentos, gramática y puntuación manteniendo el estilo y estructura del autor. Rellena formattedContent y spellingFixes.',
    structure:
      'Reorganiza y estructura claramente la nota usando párrafos cortos y viñetas "- " donde convenga, corrigiendo también la ortografía sin inventar datos. Rellena formattedContent.',
    summarize:
      'Genera un resumen conciso y claro de 1 a 3 frases en summary.',
    generate_ideas:
      'Propón entre 3 y 6 ideas creativas, enfoques o siguientes pasos útiles relacionados con la nota en ideas.',
    extract_tasks:
      'Extrae tareas concretas y accionables derivadas de la nota en tasks.',
  };

  try {
    const interaction = await withModelFallback((model) =>
      ai.interactions.create({
        model,
        system_instruction:
          `Eres el asistente de edición de Claridad Notes. Responde siempre en español y devuelve JSON válido. Tarea específica: ${actionPrompts[action]}`,
        input: `Título: ${title || '(sin título)'}\n\nContenido:\n${content}`,
        store: false,
        generation_config: { thinking_level: 'minimal' },
      response_format: {
        type: 'text',
        mime_type: 'application/json',
        schema: {
          type: 'object',
          properties: {
            formattedContent: { type: 'string' },
            summary: { type: 'string' },
            ideas: { type: 'array', items: { type: 'string' } },
            tasks: { type: 'array', items: { type: 'string' } },
            spellingFixes: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  before: { type: 'string' },
                  after: { type: 'string' },
                },
                required: ['before', 'after'],
              },
            },
          },
          required: ['formattedContent', 'summary', 'ideas', 'tasks', 'spellingFixes'],
        },
      },
    })
    );

    const result = safeParseJson<Record<string, unknown> | null>(interaction.output_text, null);
    if (!result) {
      res.status(502).json({ error: 'La IA no devolvió una respuesta válida.' });
      return;
    }
    res.json({ action, ...result });
  } catch (err) {
    console.error('[ai/quick-action]', err);
    const { status, message } = formatGeminiError(err);
    res.status(status).json({ error: message });
  }
});

app.post('/api/ai/semantic-search', async (req, res) => {
  const parsed = semanticSearchSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Consulta de búsqueda inválida.' });
    return;
  }

  const { query, notes } = parsed.data;
  if (notes.length === 0) {
    res.json({ matches: [] });
    return;
  }

  const catalog = notes
    .map(
      (n) =>
        `[ID:${n.id}] Título: ${n.title} | Categoría: ${n.category} | Etiquetas: ${n.tags.join(', ')} | Contenido: ${n.content.slice(0, 600)}${n.tasks.length ? ` | Tareas: ${n.tasks.join('; ')}` : ''}${n.reminderDueAt ? ` | Recordatorio: ${n.reminderDueAt} (${n.reminderCompleted ? 'completado' : 'pendiente'})` : ''}`
    )
    .join('\n---\n');

  try {
    const interaction = await withModelFallback((model) =>
      ai.interactions.create({
        model,
        system_instruction:
          'Eres el motor de búsqueda semántica de Claridad Notes. Analiza la intención de la consulta en español y devuelve únicamente los IDs de las notas realmente relevantes, ordenados de mayor a menor relevancia, junto a una razón breve de 1 línea en español.',
        input: `Consulta del usuario: "${query}"\n\nNotas disponibles:\n${catalog}`,
        store: false,
        generation_config: { thinking_level: 'minimal' },
      response_format: {
        type: 'text',
        mime_type: 'application/json',
        schema: {
          type: 'object',
          properties: {
            matches: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  noteId: { type: 'string' },
                  reason: { type: 'string' },
                },
                required: ['noteId', 'reason'],
              },
            },
          },
          required: ['matches'],
        },
      },
    })
    );

    const result = safeParseJson<{ matches: { noteId: string; reason: string }[] }>(
      interaction.output_text,
      { matches: [] }
    );
    const validIds = new Set(notes.map((n) => n.id));
    const filtered = (result.matches || []).filter((m) => validIds.has(m.noteId));
    res.json({ matches: filtered });
  } catch (err) {
    console.error('[ai/semantic-search]', err);
    const { status, message } = formatGeminiError(err);
    res.status(status).json({ error: message });
  }
});

app.post('/api/ai/chat', async (req, res) => {
  const parsed = chatSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Mensaje de chat inválido.' });
    return;
  }

  const { message, history, notes, currentDateIso } = parsed.data;
  const refDate = currentDateIso || new Date().toISOString();

  const notesContext = notes.length
    ? notes
        .map(
          (n) =>
            `[ID:${n.id}] "${n.title}" (${n.category}${n.tags.length ? ` · ${n.tags.join(', ')}` : ''})\n${n.content.slice(0, 900)}${n.tasks.length ? `\nTareas: ${n.tasks.join(' | ')}` : ''}${n.reminderDueAt ? `\nRecordatorio: ${n.reminderDueAt} (${n.reminderCompleted ? 'completado' : 'pendiente'})` : ''}`
        )
        .join('\n\n---\n\n')
    : '(El usuario aún no tiene notas guardadas.)';

  const systemInstruction = `Eres Claridad IA, el asistente personal integrado en todas las notas y recordatorios del usuario.
Fecha y hora actual: ${refDate}.
Reglas:
- Responde siempre en español con claridad, concisión y utilidad práctica.
- Basa tus respuestas en las notas reales del usuario cuando sea pertinente; si algo no aparece en sus notas, dilo claramente sin inventarlo.
- Cuando menciones o te bases en una nota específica, cita su ID usando exactamente el formato [[nota:ID]] (por ejemplo: [[nota:n-123]]) para que la interfaz lo convierta en un enlace clicable.
- Puedes ayudar a resumir, encontrar pendientes, conectar ideas entre distintas notas, redactar borradores o proponer planes.`;

  const historyText = history
    .slice(-10)
    .map((h) => `${h.role === 'user' ? 'Usuario' : 'Asistente'}: ${h.text}`)
    .join('\n');

  const promptInput = `NOTAS DEL USUARIO:\n${notesContext}\n\n${historyText ? `CONVERSACIÓN PREVIA:\n${historyText}\n\n` : ''}PREGUNTA ACTUAL DEL USUARIO:\n${message}`;

  let clientClosed = false;
  req.on('close', () => {
    clientClosed = true;
  });

  res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
  res.setHeader('Cache-Control', 'no-cache, no-transform');
  res.setHeader('Connection', 'keep-alive');
  res.flushHeaders?.();

  try {
    const stream = await withModelFallback((model) =>
      ai.interactions.create({
        model,
        system_instruction: systemInstruction,
        input: promptInput,
        store: false,
        stream: true,
        generation_config: { thinking_level: 'minimal' },
      })
    );

    for await (const event of stream) {
      if (clientClosed) break;
      if (event.event_type === 'step.delta' && event.delta.type === 'text' && event.delta.text) {
        res.write(`data: ${JSON.stringify({ delta: event.delta.text })}\n\n`);
      }
    }
    if (!clientClosed) {
      res.write(`data: ${JSON.stringify({ done: true })}\n\n`);
      res.end();
    }
  } catch (err) {
    console.error('[ai/chat]', err);
    if (!clientClosed) {
      const { message: errMsg } = formatGeminiError(err);
      res.write(`data: ${JSON.stringify({ error: errMsg })}\n\n`);
      res.end();
    }
  }
});

async function startServer() {
  if (process.env.NODE_ENV !== 'production') {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distPath = path.resolve(__dirname, 'dist');
    app.use(express.static(distPath));
    app.get(/.*/, (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Claridad Notes server listening on http://localhost:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
