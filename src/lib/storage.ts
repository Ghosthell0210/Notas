import {
  collection,
  deleteDoc,
  doc,
  limit,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
  writeBatch,
  type Timestamp,
  type Unsubscribe,
} from 'firebase/firestore';
import type { Note, NoteReminder, NoteTask, UserSettings } from '../types';
import { db, handleFirestoreError, OperationType } from './firebase';
import { createSafeId, sanitizeNote } from './validation';

const LOCAL_NOTES_KEY = 'claridad_notes_v1';
const LOCAL_SETTINGS_KEY = 'claridad_settings_v1';

export function buildStarterNotes(): Note[] {
  const now = new Date();
  const soon = new Date(now.getTime() + 2 * 60 * 60 * 1000).toISOString();
  const isoNow = now.toISOString();
  return [
    {
      id: 'welcome-claridad',
      ownerId: 'local',
      title: 'Bienvenido a Claridad Notes',
      content:
        'Escribe tus ideas tal como te salgan, incluso rápido o con errores. Cuando pulses «Analizar con IA», verás una vista previa donde podrás aprobar o descartar cada cambio:\n\n- Corrección ortográfica y redacción clara\n- Título, categoría y etiquetas automáticas\n- Resumen breve, tareas accionables e ideas nuevas\n- Detección automática de fechas para recordatorios\n\nAdemás puedes iniciar sesión con tu cuenta de Google para sincronizar estas notas con la app nativa de Android.',
      summary: 'Guía rápida para usar la vista previa de IA, los recordatorios y la sincronización híbrida.',
      category: 'General',
      tags: ['guia', 'inicio'],
      tasks: [
        { id: 't-welcome-1', text: 'Crear una nota con texto desordenado y pulsar Analizar con IA', done: false },
        { id: 't-welcome-2', text: 'Probar el chat inteligente sobre todas tus notas', done: false },
      ],
      ideas: [
        'Activa las notificaciones del navegador para recibir alertas de recordatorios.',
        'Conecta tu cuenta de Google para mantener copias en la nube.',
      ],
      pinned: true,
      archived: false,
      aiEnhanced: true,
      reminder: null,
      createdAt: isoNow,
      updatedAt: isoNow,
    },
    {
      id: 'sample-reminder',
      ownerId: 'local',
      title: 'Revisar pendientes de la semana',
      content:
        'Dedicar 15 minutos hoy a repasar prioridades, cerrar llamadas pendientes y dejar organizadas las metas del mes.\n\n- Revisar agenda y citas confirmadas\n- Anotar ideas para mejorar el flujo diario',
      summary: 'Revisión rápida de prioridades y tareas semanales.',
      category: 'Personal',
      tags: ['recordatorio', 'semana'],
      tasks: [
        { id: 't-rem-1', text: 'Priorizar las 3 tareas más importantes', done: false },
        { id: 't-rem-2', text: 'Confirmar horarios pendientes', done: false },
      ],
      ideas: ['Agrupar tareas similares en un mismo bloque de tiempo.'],
      pinned: false,
      archived: false,
      aiEnhanced: true,
      reminder: {
        dueAt: soon,
        completed: false,
        notified: false,
        repeat: 'none',
      },
      createdAt: isoNow,
      updatedAt: isoNow,
    },
  ];
}

export function loadLocalNotes(): Note[] {
  try {
    const raw = localStorage.getItem(LOCAL_NOTES_KEY);
    if (!raw) {
      const starter = buildStarterNotes();
      saveLocalNotes(starter);
      return starter;
    }
    const parsed = JSON.parse(raw) as Note[];
    if (!Array.isArray(parsed)) return [];
    return parsed.map((n) => sanitizeNote(n, n.ownerId || 'local'));
  } catch {
    return [];
  }
}

export function saveLocalNotes(notes: Note[]): void {
  try {
    localStorage.setItem(LOCAL_NOTES_KEY, JSON.stringify(notes));
  } catch (err) {
    console.warn('No se pudieron guardar las notas en localStorage:', err);
  }
}

export function loadLocalSettings(): UserSettings {
  const now = new Date().toISOString();
  try {
    const raw = localStorage.getItem(LOCAL_SETTINGS_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as UserSettings;
      return {
        ownerId: parsed.ownerId || 'local',
        defaultCategory: parsed.defaultCategory || 'General',
        browserNotifications: Boolean(parsed.browserNotifications),
        localMigrated: Boolean(parsed.localMigrated),
        updatedAt: parsed.updatedAt || now,
      };
    }
  } catch {
    // ignore corrupt local settings
  }
  return {
    ownerId: 'local',
    defaultCategory: 'General',
    browserNotifications: false,
    localMigrated: false,
    updatedAt: now,
  };
}

export function saveLocalSettings(settings: UserSettings): void {
  try {
    localStorage.setItem(LOCAL_SETTINGS_KEY, JSON.stringify(settings));
  } catch (err) {
    console.warn('No se pudieron guardar preferencias locales:', err);
  }
}

function timestampToIso(value: unknown): string {
  if (typeof value === 'string') return value;
  if (value && typeof value === 'object' && 'toDate' in value && typeof (value as Timestamp).toDate === 'function') {
    return (value as Timestamp).toDate().toISOString();
  }
  return new Date().toISOString();
}

function mapDocToNote(data: Record<string, unknown>, id: string): Note {
  const rawReminder = data.reminder as NoteReminder | null | undefined;
  return {
    id,
    ownerId: String(data.ownerId || ''),
    title: String(data.title || ''),
    content: String(data.content || ''),
    ...(typeof data.originalContent === 'string' ? { originalContent: data.originalContent } : {}),
    ...(typeof data.summary === 'string' ? { summary: data.summary } : {}),
    category: String(data.category || 'General'),
    tags: Array.isArray(data.tags) ? data.tags.map(String) : [],
    tasks: Array.isArray(data.tasks) ? (data.tasks as NoteTask[]) : [],
    ideas: Array.isArray(data.ideas) ? data.ideas.map(String) : [],
    pinned: Boolean(data.pinned),
    archived: Boolean(data.archived),
    aiEnhanced: Boolean(data.aiEnhanced),
    reminder: rawReminder
      ? {
          dueAt: String(rawReminder.dueAt),
          completed: Boolean(rawReminder.completed),
          notified: Boolean(rawReminder.notified),
          repeat: rawReminder.repeat || 'none',
        }
      : null,
    createdAt: timestampToIso(data.createdAt),
    updatedAt: timestampToIso(data.updatedAt),
  };
}

function buildFirestorePayload(note: Note, uid: string, isCreate: boolean) {
  const clean = sanitizeNote(note, uid);
  const payload: Record<string, unknown> = {
    title: clean.title,
    content: clean.content,
    category: clean.category,
    tags: clean.tags,
    tasks: clean.tasks,
    ideas: clean.ideas,
    pinned: clean.pinned,
    archived: clean.archived,
    aiEnhanced: clean.aiEnhanced,
    updatedAt: serverTimestamp(),
  };

  if (clean.originalContent !== undefined) {
    payload.originalContent = clean.originalContent;
  }
  if (clean.summary !== undefined) {
    payload.summary = clean.summary;
  }
  if (clean.reminder !== undefined) {
    payload.reminder = clean.reminder;
  }

  if (isCreate) {
    payload.id = clean.id;
    payload.ownerId = uid;
    payload.createdAt = serverTimestamp();
  }
  return { clean, payload };
}

export function subscribeUserNotes(
  uid: string,
  onData: (notes: Note[]) => void,
  onError: (err: unknown) => void
): Unsubscribe {
  const path = `users/${uid}/notes`;
  const q = query(
    collection(db, path),
    where('ownerId', '==', uid),
    limit(150)
  );
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs
        .map((d) => mapDocToNote(d.data() as Record<string, unknown>, d.id))
        .sort((a, b) => new Date(b.updatedAt).getTime() - new Date(a.updatedAt).getTime());
      onData(items);
    },
    (error) => {
      try {
        handleFirestoreError(error, OperationType.LIST, path);
      } catch (wrapped) {
        onError(wrapped);
      }
    }
  );
}

export async function saveCloudNote(
  uid: string,
  note: Note,
  mode: 'create' | 'update' = 'update'
): Promise<Note> {
  const safeId = note.id || createSafeId('note');
  const noteWithId = { ...note, id: safeId, ownerId: uid };
  const docPath = `users/${uid}/notes/${safeId}`;
  const ref = doc(db, 'users', uid, 'notes', safeId);
  try {
    if (mode === 'create') {
      const { clean, payload } = buildFirestorePayload(noteWithId, uid, true);
      await setDoc(ref, payload);
      return clean;
    }
    try {
      const { clean, payload } = buildFirestorePayload(noteWithId, uid, false);
      await updateDoc(ref, payload);
      return clean;
    } catch (err) {
      const code = (err as { code?: string })?.code;
      if (code === 'not-found') {
        const { clean, payload } = buildFirestorePayload(noteWithId, uid, true);
        await setDoc(ref, payload);
        return clean;
      }
      throw err;
    }
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, docPath);
  }
}

export async function deleteCloudNote(uid: string, noteId: string): Promise<void> {
  const docPath = `users/${uid}/notes/${noteId}`;
  try {
    await deleteDoc(doc(db, 'users', uid, 'notes', noteId));
  } catch (error) {
    handleFirestoreError(error, OperationType.DELETE, docPath);
  }
}

export async function migrateLocalNotesToCloud(uid: string, notes: Note[]): Promise<number> {
  if (notes.length === 0) return 0;
  const path = `users/${uid}/notes`;
  const batch = writeBatch(db);
  let count = 0;

  for (const n of notes.slice(0, 100)) {
    const ref = doc(db, path, n.id);
    const { payload } = buildFirestorePayload(n, uid, true);
    batch.set(ref, payload);
    count++;
  }

  try {
    await batch.commit();
    return count;
  } catch (error) {
    handleFirestoreError(error, OperationType.WRITE, path);
  }
}
