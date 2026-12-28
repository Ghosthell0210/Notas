import type { Note, RepeatOption } from '../types';

const CALENDAR_API_BASE = 'https://www.googleapis.com/calendar/v3';

export interface CalendarListEntry {
  id: string;
  summary: string;
  primary?: boolean;
  accessRole?: string;
  backgroundColor?: string;
  timeZone?: string;
}

export interface CalendarEventDateTime {
  dateTime?: string;
  date?: string;
  timeZone?: string;
}

export interface CalendarEvent {
  id: string;
  summary?: string;
  description?: string;
  location?: string;
  htmlLink?: string;
  status?: string;
  start?: CalendarEventDateTime;
  end?: CalendarEventDateTime;
  recurrence?: string[];
}

export interface CreateCalendarEventInput {
  summary: string;
  description?: string;
  location?: string;
  startIso: string;
  endIso: string;
  repeat?: RepeatOption;
  timeZone?: string;
}

export class CalendarApiError extends Error {
  status: number;
  constructor(message: string, status: number) {
    super(message);
    this.name = 'CalendarApiError';
    this.status = status;
  }
}

function mapStatusMessage(status: number, fallback?: string): string {
  if (status === 401) {
    return 'Tu sesión de Google Calendar caducó. Vuelve a conectar tu cuenta.';
  }
  if (status === 403) {
    return 'No tienes permisos suficientes en este calendario.';
  }
  if (status === 404) {
    return 'No se encontró el calendario o el evento.';
  }
  if (status === 429) {
    return 'Se alcanzó el límite temporal de Google Calendar. Inténtalo en unos segundos.';
  }
  return fallback || `Error de Google Calendar (${status}).`;
}

async function calendarFetch<T>(
  path: string,
  accessToken: string,
  init: RequestInit = {}
): Promise<T> {
  if (!accessToken) {
    throw new CalendarApiError('Conecta tu cuenta de Google para acceder a Google Calendar.', 401);
  }
  const headers = new Headers(init.headers);
  headers.set('Authorization', `Bearer ${accessToken}`);
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  let res: Response;
  try {
    res = await fetch(`${CALENDAR_API_BASE}${path}`, {
      ...init,
      headers,
    });
  } catch {
    throw new CalendarApiError(
      'No se pudo conectar con Google Calendar. Comprueba tu conexión.',
      0
    );
  }

  if (!res.ok) {
    let apiMessage: string | undefined;
    try {
      const body = (await res.json()) as { error?: { message?: string } };
      apiMessage = body?.error?.message;
    } catch {
      apiMessage = undefined;
    }
    throw new CalendarApiError(
      mapStatusMessage(res.status, res.status >= 500 ? 'Google Calendar no respondió a tiempo.' : apiMessage),
      res.status
    );
  }

  if (res.status === 204) {
    return undefined as T;
  }
  return (await res.json()) as T;
}

export async function listCalendars(accessToken: string): Promise<CalendarListEntry[]> {
  const data = await calendarFetch<{ items?: CalendarListEntry[] }>(
    '/users/me/calendarList?minAccessRole=reader',
    accessToken
  );
  const items = Array.isArray(data.items) ? data.items : [];
  return [...items].sort((a, b) => {
    if (Boolean(a.primary) !== Boolean(b.primary)) return a.primary ? -1 : 1;
    return (a.summary || '').localeCompare(b.summary || '', 'es');
  });
}

export async function listUpcomingEvents(
  accessToken: string,
  options: {
    calendarId?: string;
    timeMin?: string;
    timeMax?: string;
    maxResults?: number;
  } = {}
): Promise<CalendarEvent[]> {
  const calendarId = options.calendarId || 'primary';
  const params = new URLSearchParams({
    singleEvents: 'true',
    orderBy: 'startTime',
    maxResults: String(options.maxResults ?? 30),
    timeMin: options.timeMin ?? new Date().toISOString(),
  });
  if (options.timeMax) {
    params.set('timeMax', options.timeMax);
  }
  const data = await calendarFetch<{ items?: CalendarEvent[] }>(
    `/calendars/${encodeURIComponent(calendarId)}/events?${params.toString()}`,
    accessToken
  );
  return Array.isArray(data.items)
    ? data.items.filter((ev) => ev.status !== 'cancelled')
    : [];
}

function repeatToRrule(repeat?: RepeatOption): string[] | undefined {
  if (repeat === 'daily') return ['RRULE:FREQ=DAILY'];
  if (repeat === 'weekly') return ['RRULE:FREQ=WEEKLY'];
  if (repeat === 'monthly') return ['RRULE:FREQ=MONTHLY'];
  return undefined;
}

export async function createCalendarEvent(
  accessToken: string,
  input: CreateCalendarEventInput,
  calendarId = 'primary'
): Promise<CalendarEvent> {
  const timeZone =
    input.timeZone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  const recurrence = repeatToRrule(input.repeat);
  const payload: Record<string, unknown> = {
    summary: input.summary.trim() || 'Recordatorio de Claridad Notes',
    description: input.description?.trim() || undefined,
    location: input.location?.trim() || undefined,
    start: { dateTime: input.startIso, timeZone },
    end: { dateTime: input.endIso, timeZone },
    ...(recurrence ? { recurrence } : {}),
  };

  return calendarFetch<CalendarEvent>(
    `/calendars/${encodeURIComponent(calendarId)}/events`,
    accessToken,
    {
      method: 'POST',
      body: JSON.stringify(payload),
    }
  );
}

export async function deleteCalendarEvent(
  accessToken: string,
  eventId: string,
  calendarId = 'primary'
): Promise<void> {
  await calendarFetch<void>(
    `/calendars/${encodeURIComponent(calendarId)}/events/${encodeURIComponent(eventId)}`,
    accessToken,
    { method: 'DELETE' }
  );
}

export function noteToCalendarEventInput(note: Note): CreateCalendarEventInput | null {
  if (!note.reminder?.dueAt) return null;
  const start = new Date(note.reminder.dueAt);
  if (Number.isNaN(start.getTime())) return null;
  const end = new Date(start.getTime() + 30 * 60 * 1000);
  const descriptionParts: string[] = [];
  if (note.summary?.trim()) descriptionParts.push(note.summary.trim());
  if (note.content?.trim()) descriptionParts.push(note.content.trim().slice(0, 1500));
  if (note.tasks.length > 0) {
    descriptionParts.push(
      'Tareas:\n' + note.tasks.map((t) => `${t.done ? '[x]' : '[ ]'} ${t.text}`).join('\n')
    );
  }
  return {
    summary: note.title?.trim() || 'Recordatorio de Claridad Notes',
    description: descriptionParts.join('\n\n'),
    startIso: start.toISOString(),
    endIso: end.toISOString(),
    repeat: note.reminder.repeat,
  };
}

export function isSafeExternalHttpsUrl(url?: string): boolean {
  if (!url) return false;
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

export function formatCalendarEventDateRange(event: CalendarEvent): string {
  const startRaw = event.start?.dateTime || event.start?.date;
  if (!startRaw) return 'Sin fecha';
  if (event.start?.date && !event.start?.dateTime) {
    const [y, m, d] = event.start.date.split('-').map(Number);
    const localDate = new Date(y, (m || 1) - 1, d || 1);
    return `${localDate.toLocaleDateString('es-ES', {
      weekday: 'short',
      day: 'numeric',
      month: 'short',
    })} · Todo el día`;
  }
  const startDate = new Date(startRaw);
  if (Number.isNaN(startDate.getTime())) return startRaw;
  const dateLabel = startDate.toLocaleDateString('es-ES', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  });
  const startTime = startDate.toLocaleTimeString('es-ES', {
    hour: '2-digit',
    minute: '2-digit',
  });
  const endRaw = event.end?.dateTime;
  if (!endRaw) return `${dateLabel}, ${startTime}`;
  const endDate = new Date(endRaw);
  if (Number.isNaN(endDate.getTime())) return `${dateLabel}, ${startTime}`;
  const endTime = endDate.toLocaleTimeString('es-ES', {
    hour: '2-digit',
    minute: '2-digit',
  });
  return `${dateLabel}, ${startTime}–${endTime}`;
}
