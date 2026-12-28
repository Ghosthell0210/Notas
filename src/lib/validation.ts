import type { Note, NoteReminder, NoteTask, RepeatOption } from '../types';

export const LIMITS = {
  ID_MAX: 128,
  ID_REGEX: /^[a-zA-Z0-9_-]+$/,
  TITLE_MAX: 160,
  CONTENT_MAX: 20000,
  SUMMARY_MAX: 800,
  CATEGORY_MAX: 60,
  TAGS_MAX: 10,
  TAG_MAX_LEN: 40,
  TASKS_MAX: 30,
  TASK_ID_MAX: 64,
  TASK_TEXT_MAX: 300,
  IDEAS_MAX: 8,
  IDEA_TEXT_MAX: 300,
} as const;

export const VALID_REPEATS: RepeatOption[] = ['none', 'daily', 'weekly', 'monthly'];

export function createSafeId(prefix = 'note'): string {
  const rand =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID().replace(/-/g, '').slice(0, 16)
      : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
  const raw = `${prefix}-${rand}`;
  return raw.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, LIMITS.ID_MAX);
}

export function clampStr(value: string | undefined, max: number): string {
  if (!value) return '';
  return value.slice(0, max);
}

export function sanitizeTags(tags: string[]): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const tag of tags) {
    const clean = tag.trim().replace(/^#+/, '').toLowerCase().slice(0, LIMITS.TAG_MAX_LEN);
    if (!clean || seen.has(clean)) continue;
    seen.add(clean);
    out.push(clean);
    if (out.length >= LIMITS.TAGS_MAX) break;
  }
  return out;
}

export function sanitizeTasks(tasks: NoteTask[]): NoteTask[] {
  return tasks
    .filter((t) => t.text && t.text.trim().length > 0)
    .slice(0, LIMITS.TASKS_MAX)
    .map((t) => ({
      id: (t.id || createSafeId('task')).replace(/[^a-zA-Z0-9_-]/g, '').slice(0, LIMITS.TASK_ID_MAX),
      text: t.text.trim().slice(0, LIMITS.TASK_TEXT_MAX),
      done: Boolean(t.done),
    }));
}

export function sanitizeIdeas(ideas: string[]): string[] {
  return ideas
    .map((i) => i.trim().slice(0, LIMITS.IDEA_TEXT_MAX))
    .filter(Boolean)
    .slice(0, LIMITS.IDEAS_MAX);
}

export function sanitizeReminder(reminder?: NoteReminder | null): NoteReminder | null {
  if (!reminder || !reminder.dueAt) return null;
  const parsed = new Date(reminder.dueAt);
  if (Number.isNaN(parsed.getTime())) return null;
  return {
    dueAt: parsed.toISOString(),
    completed: Boolean(reminder.completed),
    notified: Boolean(reminder.notified),
    repeat: VALID_REPEATS.includes(reminder.repeat) ? reminder.repeat : 'none',
  };
}

export function sanitizeNote(note: Note, ownerIdOverride?: string): Note {
  const now = new Date().toISOString();
  const safeId = LIMITS.ID_REGEX.test(note.id) ? note.id.slice(0, LIMITS.ID_MAX) : createSafeId('note');
  const category = clampStr(note.category?.trim() || 'General', LIMITS.CATEGORY_MAX) || 'General';
  return {
    id: safeId,
    ownerId: ownerIdOverride || note.ownerId || 'local',
    title: clampStr(note.title?.trim() || '', LIMITS.TITLE_MAX),
    content: clampStr(note.content ?? '', LIMITS.CONTENT_MAX),
    ...(note.originalContent !== undefined
      ? { originalContent: clampStr(note.originalContent, LIMITS.CONTENT_MAX) }
      : {}),
    ...(note.summary !== undefined ? { summary: clampStr(note.summary, LIMITS.SUMMARY_MAX) } : {}),
    category,
    tags: sanitizeTags(note.tags || []),
    tasks: sanitizeTasks(note.tasks || []),
    ideas: sanitizeIdeas(note.ideas || []),
    pinned: Boolean(note.pinned),
    archived: Boolean(note.archived),
    aiEnhanced: Boolean(note.aiEnhanced),
    reminder: sanitizeReminder(note.reminder),
    createdAt: note.createdAt || now,
    updatedAt: now,
  };
}
