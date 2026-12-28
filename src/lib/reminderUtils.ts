import type { Note, NoteReminder, RepeatOption } from '../types';

export type ReminderBucket = 'overdue' | 'today' | 'upcoming' | 'completed';

export function getReminderBucket(reminder?: NoteReminder | null): ReminderBucket | null {
  if (!reminder || !reminder.dueAt) return null;
  if (reminder.completed) return 'completed';
  const due = new Date(reminder.dueAt);
  if (Number.isNaN(due.getTime())) return null;
  const now = new Date();
  if (due.getTime() < now.getTime()) return 'overdue';
  const sameDay =
    due.getFullYear() === now.getFullYear() &&
    due.getMonth() === now.getMonth() &&
    due.getDate() === now.getDate();
  return sameDay ? 'today' : 'upcoming';
}

export function formatRelativeDate(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const now = new Date();
  const diffMs = now.getTime() - date.getTime();
  const diffMin = Math.floor(diffMs / 60000);
  if (diffMin < 1 && diffMin >= 0) return 'ahora';
  if (diffMin < 60 && diffMin >= 0) return `hace ${diffMin}m`;
  const diffHours = Math.floor(diffMin / 60);
  if (diffHours < 24 && diffHours >= 0) return `hace ${diffHours}h`;
  return date.toLocaleDateString('es-ES', {
    day: 'numeric',
    month: 'short',
  });
}

export function formatReminderDateTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const now = new Date();
  const tomorrow = new Date(now);
  tomorrow.setDate(now.getDate() + 1);
  const timeStr = date.toLocaleTimeString('es-ES', { hour: '2-digit', minute: '2-digit' });

  const isToday =
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate();
  const isTomorrow =
    date.getFullYear() === tomorrow.getFullYear() &&
    date.getMonth() === tomorrow.getMonth() &&
    date.getDate() === tomorrow.getDate();

  if (isToday) return `Hoy, ${timeStr}`;
  if (isTomorrow) return `Mañana, ${timeStr}`;
  return `${date.toLocaleDateString('es-ES', { day: 'numeric', month: 'short' })}, ${timeStr}`;
}

export function toLocalDateTimeInput(iso?: string | null): string {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function fromLocalDateTimeInput(value: string): string | null {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.toISOString();
}

export function computeSnoozeIso(minutes: number): string {
  return new Date(Date.now() + minutes * 60000).toISOString();
}

export function computeTomorrowMorningIso(): string {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  d.setHours(9, 0, 0, 0);
  return d.toISOString();
}

export function getNextRepeatIso(currentIso: string, repeat: RepeatOption): string | null {
  if (repeat === 'none') return null;
  const d = new Date(currentIso);
  if (Number.isNaN(d.getTime())) return null;
  if (repeat === 'daily') d.setDate(d.getDate() + 1);
  if (repeat === 'weekly') d.setDate(d.getDate() + 7);
  if (repeat === 'monthly') d.setMonth(d.getMonth() + 1);
  return d.toISOString();
}

export function repeatLabel(repeat: RepeatOption): string {
  switch (repeat) {
    case 'daily':
      return 'Diario';
    case 'weekly':
      return 'Semanal';
    case 'monthly':
      return 'Mensual';
    default:
      return 'Una vez';
  }
}

export function countPendingReminders(notes: Note[]): { overdue: number; today: number; totalPending: number } {
  let overdue = 0;
  let today = 0;
  let totalPending = 0;
  for (const n of notes) {
    if (n.archived || !n.reminder) continue;
    const bucket = getReminderBucket(n.reminder);
    if (bucket === 'overdue') {
      overdue++;
      totalPending++;
    } else if (bucket === 'today') {
      today++;
      totalPending++;
    } else if (bucket === 'upcoming') {
      totalPending++;
    }
  }
  return { overdue, today, totalPending };
}

export function canUseBrowserNotifications(): boolean {
  return typeof window !== 'undefined' && 'Notification' in window;
}

export async function requestNotificationPermission(): Promise<NotificationPermission | 'unsupported'> {
  if (!canUseBrowserNotifications()) return 'unsupported';
  if (Notification.permission === 'granted') return 'granted';
  return await Notification.requestPermission();
}

export function fireBrowserNotification(title: string, body: string): void {
  if (!canUseBrowserNotifications() || Notification.permission !== 'granted') return;
  try {
    new Notification(title, { body });
  } catch {
    // Some embedded iframes restrict direct Notification constructor
  }
}
