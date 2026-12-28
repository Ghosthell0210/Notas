import type {
  AiAnalysisResult,
  ChatMessage,
  Note,
  QuickAiAction,
  QuickAiResult,
  SemanticSearchMatch,
} from '../types';

function compactNotesForAi(notes: Note[]) {
  return notes
    .filter((n) => !n.archived)
    .slice(0, 80)
    .map((n) => ({
      id: n.id,
      title: n.title || 'Sin título',
      content: n.content.slice(0, 1000),
      category: n.category,
      tags: n.tags.slice(0, 10),
      tasks: n.tasks.slice(0, 15).map((t) => `${t.done ? '[x]' : '[ ]'} ${t.text}`),
      reminderDueAt: n.reminder?.dueAt ?? null,
      reminderCompleted: n.reminder?.completed ?? false,
    }));
}

async function readErrorMessage(res: Response): Promise<string> {
  try {
    const data = (await res.json()) as { error?: string };
    if (data?.error) return data.error;
  } catch {
    // ignore JSON error
  }
  return `Error del servidor (${res.status}).`;
}

export async function analyzeNoteWithAi(params: {
  title: string;
  content: string;
  existingCategories: string[];
}): Promise<AiAnalysisResult> {
  const res = await fetch('/api/ai/analyze-note', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      title: params.title,
      content: params.content,
      existingCategories: params.existingCategories,
      currentDateIso: new Date().toISOString(),
      timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
    }),
  });
  if (!res.ok) {
    throw new Error(await readErrorMessage(res));
  }
  return (await res.json()) as AiAnalysisResult;
}

export async function runQuickAiAction(params: {
  action: QuickAiAction;
  title: string;
  content: string;
}): Promise<QuickAiResult> {
  const res = await fetch('/api/ai/quick-action', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(params),
  });
  if (!res.ok) {
    throw new Error(await readErrorMessage(res));
  }
  return (await res.json()) as QuickAiResult;
}

export async function runSemanticSearch(
  query: string,
  notes: Note[]
): Promise<SemanticSearchMatch[]> {
  const res = await fetch('/api/ai/semantic-search', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      query,
      notes: compactNotesForAi(notes),
    }),
  });
  if (!res.ok) {
    throw new Error(await readErrorMessage(res));
  }
  const data = (await res.json()) as { matches: SemanticSearchMatch[] };
  return data.matches || [];
}

export async function streamNotesChat(params: {
  message: string;
  history: ChatMessage[];
  notes: Note[];
  onDelta: (chunk: string) => void;
}): Promise<void> {
  const res = await fetch('/api/ai/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      message: params.message,
      history: params.history.map((m) => ({ role: m.role, text: m.text })),
      notes: compactNotesForAi(params.notes),
      currentDateIso: new Date().toISOString(),
    }),
  });

  if (!res.ok || !res.body) {
    throw new Error(await readErrorMessage(res));
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const parts = buffer.split('\n\n');
    buffer = parts.pop() || '';
    for (const part of parts) {
      const line = part.trim();
      if (!line.startsWith('data:')) continue;
      const jsonText = line.slice(5).trim();
      if (!jsonText) continue;
      const event = JSON.parse(jsonText) as { delta?: string; error?: string; done?: boolean };
      if (event.error) {
        throw new Error(event.error);
      }
      if (event.delta) {
        params.onDelta(event.delta);
      }
    }
  }
}
