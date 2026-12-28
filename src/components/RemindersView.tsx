import { Bell, CalendarPlus, Check, Clock, Menu, Plus } from 'lucide-react';
import type { Note } from '../types';
import {
  computeSnoozeIso,
  computeTomorrowMorningIso,
  formatReminderDateTime,
  getReminderBucket,
  repeatLabel,
} from '../lib/reminderUtils';

interface RemindersViewProps {
  notes: Note[];
  onOpenNote: (id: string) => void;
  onUpdateReminder: (note: Note, patch: Partial<NonNullable<Note['reminder']>>) => void;
  onNewReminderNote: () => void;
  onOpenMobileMenu: () => void;
  notificationPermission: NotificationPermission | 'unsupported';
  onRequestNotifications: () => void;
  onSendToCalendar?: (note: Note) => void;
}

export function RemindersView({
  notes,
  onOpenNote,
  onUpdateReminder,
  onNewReminderNote,
  onOpenMobileMenu,
  notificationPermission,
  onRequestNotifications,
  onSendToCalendar,
}: RemindersViewProps) {
  const withReminders = notes.filter((n) => !n.archived && n.reminder?.dueAt);
  const groups = {
    overdue: [] as Note[],
    today: [] as Note[],
    upcoming: [] as Note[],
    completed: [] as Note[],
  };

  for (const n of withReminders) {
    const bucket = getReminderBucket(n.reminder);
    if (bucket) groups[bucket].push(n);
  }

  for (const key of Object.keys(groups) as Array<keyof typeof groups>) {
    groups[key].sort(
      (a, b) =>
        new Date(a.reminder!.dueAt).getTime() - new Date(b.reminder!.dueAt).getTime()
    );
  }

  const sections: {
    key: keyof typeof groups;
    title: string;
    color: string;
    items: Note[];
  }[] = [
    { key: 'overdue', title: 'Vencidos', color: 'text-[#EF4444]', items: groups.overdue },
    { key: 'today', title: 'Hoy', color: 'text-[#F59E0B]', items: groups.today },
    { key: 'upcoming', title: 'Próximos', color: 'text-[#B8C2D1]', items: groups.upcoming },
    { key: 'completed', title: 'Completados', color: 'text-[#10B981]', items: groups.completed },
  ];

  return (
    <main className="flex-1 h-full bg-[#0B0D10] flex flex-col min-w-0">
      <header className="h-14 px-4 lg:px-8 border-b border-[#232A33] flex items-center justify-between gap-3 shrink-0">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onOpenMobileMenu}
            aria-label="Abrir menú"
            className="lg:hidden p-1.5 -ml-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
          >
            <Menu className="w-4 h-4" />
          </button>
          <h1 className="text-base font-semibold text-[#F1F5F9] truncate">
            Recordatorios
          </h1>
          <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
            {groups.overdue.length + groups.today.length + groups.upcoming.length} pendientes
          </span>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          {notificationPermission === 'default' && (
            <button
              type="button"
              onClick={onRequestNotifications}
              className="px-3 py-1.5 text-xs font-medium text-[#B8C2D1] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg transition-colors whitespace-nowrap"
            >
              Activar alertas
            </button>
          )}
          <button
            type="button"
            onClick={onNewReminderNote}
            className="flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors whitespace-nowrap"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>Nuevo recordatorio</span>
          </button>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto px-5 lg:px-8 py-6">
        <div className="max-w-3xl mx-auto space-y-8">
          {withReminders.length === 0 ? (
            <div className="p-8 bg-[#12161B] border border-[#232A33] rounded-xl text-center space-y-3">
              <Bell className="w-6 h-6 text-[#8B97A8] mx-auto" />
              <h2 className="text-base font-semibold text-[#F1F5F9]">
                No tienes recordatorios programados
              </h2>
              <p className="text-sm text-[#8B97A8] max-w-md mx-auto leading-relaxed">
                Escribe una fecha en cualquier nota (por ejemplo, «pagar internet el viernes a las 9») y la IA te propondrá crear el recordatorio automáticamente.
              </p>
              <button
                type="button"
                onClick={onNewReminderNote}
                className="px-4 py-2 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors"
              >
                Crear recordatorio
              </button>
            </div>
          ) : (
            sections.map((section) => {
              if (section.items.length === 0) return null;
              return (
                <section key={section.key} className="space-y-2.5">
                  <div className="flex items-center justify-between px-1">
                    <h2 className={`text-sm font-semibold ${section.color}`}>
                      {section.title}
                    </h2>
                    <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                      {section.items.length}
                    </span>
                  </div>

                  <div className="bg-[#12161B] border border-[#232A33] rounded-xl divide-y divide-[#1B2129]">
                    {section.items.map((note) => {
                      const rem = note.reminder!;
                      return (
                        <div
                          key={note.id}
                          className="p-4 flex items-start justify-between gap-4 hover:bg-[#171C22]/50 transition-colors"
                        >
                          <div className="flex items-start gap-3 min-w-0 flex-1">
                            <button
                              type="button"
                              onClick={() =>
                                onUpdateReminder(note, { completed: !rem.completed })
                              }
                              aria-label={
                                rem.completed ? 'Reabrir recordatorio' : 'Completar recordatorio'
                              }
                              className={`mt-0.5 w-4 h-4 rounded-full border flex items-center justify-center shrink-0 transition-colors ${
                                rem.completed
                                  ? 'bg-[#10B981] border-[#10B981] text-[#0B0D10]'
                                  : 'border-[#33404F] hover:border-[#6366F1]'
                              }`}
                            >
                              {rem.completed && <Check className="w-3 h-3" />}
                            </button>

                            <button
                              type="button"
                              onClick={() => onOpenNote(note.id)}
                              className="text-left min-w-0 flex-1 space-y-1"
                            >
                              <p
                                className={`text-sm font-medium truncate ${
                                  rem.completed
                                    ? 'line-through text-[#8B97A8]'
                                    : 'text-[#F1F5F9]'
                                }`}
                              >
                                {note.title || 'Nota sin título'}
                              </p>
                              <div className="flex items-center flex-wrap gap-x-2 text-xs text-[#8B97A8]">
                                <span className={`font-mono tabular-nums ${section.color}`}>
                                  {formatReminderDateTime(rem.dueAt)}
                                </span>
                                <span aria-hidden="true">·</span>
                                <span>{note.category}</span>
                                {rem.repeat !== 'none' && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span>{repeatLabel(rem.repeat)}</span>
                                  </>
                                )}
                              </div>
                            </button>
                          </div>

                          {!rem.completed && (
                            <div className="flex items-center gap-1.5 shrink-0">
                              <button
                                type="button"
                                onClick={() =>
                                  onUpdateReminder(note, {
                                    dueAt: computeSnoozeIso(60),
                                    notified: false,
                                  })
                                }
                                title="Posponer 1 hora"
                                className="inline-flex items-center gap-1 px-2 py-1 text-[11px] font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-md transition-colors whitespace-nowrap"
                              >
                                <Clock className="w-3 h-3" />
                                <span>+1h</span>
                              </button>
                              <button
                                type="button"
                                onClick={() =>
                                  onUpdateReminder(note, {
                                    dueAt: computeTomorrowMorningIso(),
                                    notified: false,
                                  })
                                }
                                className="px-2 py-1 text-[11px] font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-md transition-colors whitespace-nowrap"
                              >
                                Mañana
                              </button>
                              {onSendToCalendar && (
                                <button
                                  type="button"
                                  onClick={() => onSendToCalendar(note)}
                                  title="Añadir a Google Calendar"
                                  aria-label="Añadir a Google Calendar"
                                  className="p-1.5 text-[#8B97A8] hover:text-[#6366F1] bg-[#171C22] border border-[#232A33] rounded-md transition-colors"
                                >
                                  <CalendarPlus className="w-3.5 h-3.5" />
                                </button>
                              )}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                </section>
              );
            })
          )}
        </div>
      </div>
    </main>
  );
}
