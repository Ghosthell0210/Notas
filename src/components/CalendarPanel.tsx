import { useCallback, useEffect, useState } from 'react';
import {
  Calendar,
  CalendarPlus,
  ExternalLink,
  FilePlus2,
  MapPin,
  Menu,
  Plus,
  RefreshCw,
  Trash2,
  X,
} from 'lucide-react';
import type { Note, RepeatOption } from '../types';
import {
  CalendarApiError,
  createCalendarEvent,
  deleteCalendarEvent,
  formatCalendarEventDateRange,
  isSafeExternalHttpsUrl,
  listCalendars,
  listUpcomingEvents,
  noteToCalendarEventInput,
  type CalendarEvent,
  type CalendarListEntry,
  type CreateCalendarEventInput,
} from '../lib/googleCalendar';
import { repeatLabel } from '../lib/reminderUtils';

interface GoogleSignInButtonProps {
  onClick: () => void;
  disabled?: boolean;
  label?: string;
}

export function GoogleSignInButton({
  onClick,
  disabled = false,
  label = 'Sign in with Google',
}: GoogleSignInButtonProps) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="inline-flex items-center justify-center gap-3 h-10 px-4 rounded-lg bg-white hover:bg-[#F1F5F9] text-[#1F1F1F] text-sm font-medium border border-[#DADCE0] transition-colors disabled:opacity-60 disabled:cursor-not-allowed whitespace-nowrap"
    >
      <svg
        version="1.1"
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 48 48"
        className="w-4 h-4 shrink-0 block"
        aria-hidden="true"
      >
        <path
          fill="#EA4335"
          d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
        />
        <path
          fill="#4285F4"
          d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
        />
        <path
          fill="#FBBC05"
          d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
        />
        <path
          fill="#34A853"
          d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
        />
        <path fill="none" d="M0 0h48v48H0z" />
      </svg>
      <span>{label}</span>
    </button>
  );
}

interface CalendarViewProps {
  accessToken: string | null;
  authLoading: boolean;
  onConnectGoogle: () => void;
  onTokenExpired: () => void;
  onCreateNoteFromEvent: (event: CalendarEvent) => void;
  onOpenMobileMenu: () => void;
  onNotify: (text: string, tone?: 'info' | 'ok' | 'error') => void;
}

function toLocalDateTimeInput(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(
    date.getHours()
  )}:${pad(date.getMinutes())}`;
}

export function CalendarView({
  accessToken,
  authLoading,
  onConnectGoogle,
  onTokenExpired,
  onCreateNoteFromEvent,
  onOpenMobileMenu,
  onNotify,
}: CalendarViewProps) {
  const [calendars, setCalendars] = useState<CalendarListEntry[]>([]);
  const [selectedCalendarId, setSelectedCalendarId] = useState<string>('primary');
  const [events, setEvents] = useState<CalendarEvent[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [needsReauth, setNeedsReauth] = useState(false);

  const [createOpen, setCreateOpen] = useState(false);
  const [draftTitle, setDraftTitle] = useState('');
  const [draftDescription, setDraftDescription] = useState('');
  const [draftLocation, setDraftLocation] = useState('');
  const [draftStart, setDraftStart] = useState(() => {
    const d = new Date(Date.now() + 60 * 60 * 1000);
    d.setMinutes(0, 0, 0);
    return toLocalDateTimeInput(d);
  });
  const [draftDurationMin, setDraftDurationMin] = useState(30);
  const [draftRepeat, setDraftRepeat] = useState<RepeatOption>('none');
  const [pendingCreate, setPendingCreate] = useState<CreateCalendarEventInput | null>(null);
  const [mutating, setMutating] = useState(false);

  const [eventToDelete, setEventToDelete] = useState<CalendarEvent | null>(null);

  const handleApiError = useCallback(
    (err: unknown, fallback: string) => {
      if (err instanceof CalendarApiError && err.status === 401) {
        setNeedsReauth(true);
        setError(err.message);
        onTokenExpired();
        return;
      }
      setError(err instanceof Error ? err.message : fallback);
    },
    [onTokenExpired]
  );

  const loadCalendarData = useCallback(
    async (token: string, calendarId: string) => {
      setLoading(true);
      setError(null);
      setNeedsReauth(false);
      try {
        const [calList, evList] = await Promise.all([
          listCalendars(token),
          listUpcomingEvents(token, { calendarId, maxResults: 30 }),
        ]);
        setCalendars(calList);
        setEvents(evList);
      } catch (err) {
        handleApiError(err, 'No se pudo cargar Google Calendar.');
      } finally {
        setLoading(false);
      }
    },
    [handleApiError]
  );

  useEffect(() => {
    if (!accessToken) {
      setCalendars([]);
      setEvents([]);
      setError(null);
      setNeedsReauth(false);
      return;
    }
    void loadCalendarData(accessToken, selectedCalendarId);
  }, [accessToken, selectedCalendarId, loadCalendarData]);

  const handlePrepareCreate = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmedTitle = draftTitle.trim();
    if (!trimmedTitle) {
      onNotify('Escribe un título para el evento.', 'error');
      return;
    }
    const startDate = new Date(draftStart);
    if (Number.isNaN(startDate.getTime())) {
      onNotify('Selecciona una fecha y hora válidas.', 'error');
      return;
    }
    const endDate = new Date(startDate.getTime() + draftDurationMin * 60 * 1000);
    setPendingCreate({
      summary: trimmedTitle,
      description: draftDescription.trim() || undefined,
      location: draftLocation.trim() || undefined,
      startIso: startDate.toISOString(),
      endIso: endDate.toISOString(),
      repeat: draftRepeat,
    });
  };

  const handleConfirmCreate = async () => {
    if (!accessToken || !pendingCreate) return;
    setMutating(true);
    try {
      await createCalendarEvent(accessToken, pendingCreate, selectedCalendarId);
      setPendingCreate(null);
      setCreateOpen(false);
      setDraftTitle('');
      setDraftDescription('');
      setDraftLocation('');
      setDraftRepeat('none');
      onNotify('Evento creado en Google Calendar.', 'ok');
      await loadCalendarData(accessToken, selectedCalendarId);
    } catch (err) {
      setPendingCreate(null);
      handleApiError(err, 'No se pudo crear el evento.');
      onNotify(
        err instanceof Error ? err.message : 'No se pudo crear el evento.',
        'error'
      );
    } finally {
      setMutating(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!accessToken || !eventToDelete) return;
    setMutating(true);
    try {
      await deleteCalendarEvent(accessToken, eventToDelete.id, selectedCalendarId);
      setEventToDelete(null);
      onNotify('Evento eliminado de Google Calendar.', 'ok');
      await loadCalendarData(accessToken, selectedCalendarId);
    } catch (err) {
      setEventToDelete(null);
      handleApiError(err, 'No se pudo eliminar el evento.');
      onNotify(
        err instanceof Error ? err.message : 'No se pudo eliminar el evento.',
        'error'
      );
    } finally {
      setMutating(false);
    }
  };

  const selectedCalendarName =
    calendars.find((c) => c.id === selectedCalendarId)?.summary ||
    (selectedCalendarId === 'primary' ? 'Calendario principal' : selectedCalendarId);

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
          <Calendar className="w-4 h-4 text-[#6366F1] shrink-0" />
          <h1 className="text-base font-semibold text-[#F1F5F9] truncate">
            Google Calendar
          </h1>
          {accessToken && !loading && (
            <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
              {events.length} próximos
            </span>
          )}
        </div>

        {accessToken && (
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => void loadCalendarData(accessToken, selectedCalendarId)}
              disabled={loading}
              aria-label="Actualizar eventos"
              className="p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg transition-colors disabled:opacity-50"
            >
              <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
            </button>
            <button
              type="button"
              onClick={() => setCreateOpen(true)}
              className="flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors whitespace-nowrap"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Nuevo evento</span>
            </button>
          </div>
        )}
      </header>

      <div className="flex-1 overflow-y-auto px-5 lg:px-8 py-6">
        <div className="max-w-3xl mx-auto space-y-6">
          {!accessToken ? (
            <div className="p-8 bg-[#12161B] border border-[#232A33] rounded-2xl text-center space-y-4">
              <div className="w-12 h-12 rounded-xl bg-[#171C22] border border-[#232A33] flex items-center justify-center mx-auto">
                <Calendar className="w-6 h-6 text-[#6366F1]" />
              </div>
              <div className="space-y-2 max-w-md mx-auto">
                <h2 className="text-lg font-semibold text-[#F1F5F9]">
                  Conecta tu Google Calendar
                </h2>
                <p className="text-sm text-[#8B97A8] leading-relaxed">
                  Al conectar tu cuenta podrás consultar tus próximos eventos, convertirlos en notas y enviar recordatorios de Claridad Notes a tu calendario con confirmación previa.
                </p>
              </div>
              <div className="pt-1 flex justify-center">
                <GoogleSignInButton
                  onClick={onConnectGoogle}
                  disabled={authLoading}
                  label={authLoading ? 'Conectando...' : 'Sign in with Google'}
                />
              </div>
            </div>
          ) : (
            <>
              {calendars.length > 1 && (
                <div className="flex items-center gap-3">
                  <label
                    htmlFor="calendar-select"
                    className="text-xs font-medium text-[#8B97A8] whitespace-nowrap"
                  >
                    Calendario
                  </label>
                  <select
                    id="calendar-select"
                    value={selectedCalendarId}
                    onChange={(e) => setSelectedCalendarId(e.target.value)}
                    className="px-3 py-1.5 text-xs bg-[#12161B] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                  >
                    {calendars.map((cal) => (
                      <option key={cal.id} value={cal.id}>
                        {cal.summary}
                        {cal.primary ? ' (Principal)' : ''}
                      </option>
                    ))}
                  </select>
                </div>
              )}

              {error && (
                <div className="p-4 bg-[#12161B] border border-[#EF4444]/40 rounded-xl flex flex-wrap items-center justify-between gap-3">
                  <p className="text-xs text-[#F1F5F9]">{error}</p>
                  <div className="flex items-center gap-2">
                    {needsReauth ? (
                      <GoogleSignInButton
                        onClick={onConnectGoogle}
                        disabled={authLoading}
                        label="Sign in with Google"
                      />
                    ) : (
                      <button
                        type="button"
                        onClick={() => void loadCalendarData(accessToken, selectedCalendarId)}
                        className="px-3 py-1.5 text-xs font-medium text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg hover:bg-[#1C222A]"
                      >
                        Reintentar
                      </button>
                    )}
                  </div>
                </div>
              )}

              {loading ? (
                <div className="bg-[#12161B] border border-[#232A33] rounded-xl divide-y divide-[#1B2129]">
                  {[0, 1, 2, 3].map((idx) => (
                    <div key={idx} className="p-4 space-y-2 animate-pulse">
                      <div className="h-4 w-48 bg-[#1C222A] rounded" />
                      <div className="h-3 w-32 bg-[#171C22] rounded" />
                    </div>
                  ))}
                </div>
              ) : events.length === 0 && !error ? (
                <div className="p-8 bg-[#12161B] border border-[#232A33] rounded-xl text-center space-y-3">
                  <CalendarPlus className="w-6 h-6 text-[#8B97A8] mx-auto" />
                  <h2 className="text-base font-semibold text-[#F1F5F9]">
                    No hay eventos próximos
                  </h2>
                  <p className="text-sm text-[#8B97A8] max-w-md mx-auto">
                    Tu calendario «{selectedCalendarName}» no tiene eventos pendientes desde hoy. Puedes crear uno aquí o enviar cualquier recordatorio desde la vista de Recordatorios.
                  </p>
                  <button
                    type="button"
                    onClick={() => setCreateOpen(true)}
                    className="px-4 py-2 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors"
                  >
                    Crear evento
                  </button>
                </div>
              ) : (
                events.length > 0 && (
                  <div className="bg-[#12161B] border border-[#232A33] rounded-xl divide-y divide-[#1B2129]">
                    {events.map((ev) => (
                      <div
                        key={ev.id}
                        className="p-4 flex items-start justify-between gap-4 hover:bg-[#171C22]/50 transition-colors"
                      >
                        <div className="min-w-0 flex-1 space-y-1">
                          <p className="text-sm font-medium text-[#F1F5F9] truncate">
                            {ev.summary || 'Evento sin título'}
                          </p>
                          <div className="flex items-center flex-wrap gap-x-2 gap-y-0.5 text-xs text-[#8B97A8]">
                            <span className="font-mono tabular-nums text-[#B8C2D1]">
                              {formatCalendarEventDateRange(ev)}
                            </span>
                            {ev.location && (
                              <>
                                <span aria-hidden="true">·</span>
                                <span className="inline-flex items-center gap-1 truncate max-w-[220px]">
                                  <MapPin className="w-3 h-3 shrink-0" />
                                  {ev.location}
                                </span>
                              </>
                            )}
                          </div>
                          {ev.description && (
                            <p className="text-xs text-[#8B97A8]/90 line-clamp-2 pt-0.5">
                              {ev.description}
                            </p>
                          )}
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0">
                          <button
                            type="button"
                            onClick={() => onCreateNoteFromEvent(ev)}
                            title="Crear nota desde este evento"
                            className="inline-flex items-center gap-1 px-2 py-1 text-[11px] font-medium text-[#B8C2D1] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-md transition-colors whitespace-nowrap"
                          >
                            <FilePlus2 className="w-3 h-3" />
                            <span>Nota</span>
                          </button>
                          {isSafeExternalHttpsUrl(ev.htmlLink) && (
                            <a
                              href={ev.htmlLink}
                              target="_blank"
                              rel="noopener noreferrer"
                              aria-label="Abrir en Google Calendar"
                              title="Abrir en Google Calendar"
                              className="p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-md transition-colors"
                            >
                              <ExternalLink className="w-3 h-3" />
                            </a>
                          )}
                          <button
                            type="button"
                            onClick={() => setEventToDelete(ev)}
                            aria-label="Eliminar evento"
                            title="Eliminar evento"
                            className="p-1.5 text-[#8B97A8] hover:text-[#EF4444] bg-[#171C22] border border-[#232A33] rounded-md transition-colors"
                          >
                            <Trash2 className="w-3 h-3" />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )
              )}
            </>
          )}
        </div>
      </div>

      {/* Create Event Modal */}
      {createOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70">
          <div className="w-full max-w-md bg-[#12161B] border border-[#232A33] rounded-2xl p-5 space-y-4">
            <div className="flex items-center justify-between">
              <h2 className="text-base font-semibold text-[#F1F5F9]">
                Nuevo evento en Google Calendar
              </h2>
              <button
                type="button"
                onClick={() => setCreateOpen(false)}
                aria-label="Cerrar"
                className="p-1 text-[#8B97A8] hover:text-[#F1F5F9]"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handlePrepareCreate} className="space-y-3">
              <div className="space-y-1">
                <label htmlFor="ev-title" className="text-xs font-medium text-[#B8C2D1]">
                  Título
                </label>
                <input
                  id="ev-title"
                  type="text"
                  required
                  value={draftTitle}
                  onChange={(e) => setDraftTitle(e.target.value)}
                  placeholder="Ej: Revisión con el dentista"
                  className="w-full px-3 py-2 text-sm bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                />
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="space-y-1">
                  <label htmlFor="ev-start" className="text-xs font-medium text-[#B8C2D1]">
                    Inicio
                  </label>
                  <input
                    id="ev-start"
                    type="datetime-local"
                    required
                    value={draftStart}
                    onChange={(e) => setDraftStart(e.target.value)}
                    className="w-full px-3 py-2 text-xs bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                  />
                </div>
                <div className="space-y-1">
                  <label htmlFor="ev-duration" className="text-xs font-medium text-[#B8C2D1]">
                    Duración
                  </label>
                  <select
                    id="ev-duration"
                    value={draftDurationMin}
                    onChange={(e) => setDraftDurationMin(Number(e.target.value))}
                    className="w-full px-3 py-2 text-xs bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                  >
                    <option value={15}>15 min</option>
                    <option value={30}>30 min</option>
                    <option value={60}>1 hora</option>
                    <option value={120}>2 horas</option>
                  </select>
                </div>
              </div>

              <div className="space-y-1">
                <label htmlFor="ev-repeat" className="text-xs font-medium text-[#B8C2D1]">
                  Repetición
                </label>
                <select
                  id="ev-repeat"
                  value={draftRepeat}
                  onChange={(e) => setDraftRepeat(e.target.value as RepeatOption)}
                  className="w-full px-3 py-2 text-xs bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                >
                  <option value="none">No repetir</option>
                  <option value="daily">Diario</option>
                  <option value="weekly">Semanal</option>
                  <option value="monthly">Mensual</option>
                </select>
              </div>

              <div className="space-y-1">
                <label htmlFor="ev-location" className="text-xs font-medium text-[#B8C2D1]">
                  Ubicación (opcional)
                </label>
                <input
                  id="ev-location"
                  type="text"
                  value={draftLocation}
                  onChange={(e) => setDraftLocation(e.target.value)}
                  placeholder="Dirección o enlace"
                  className="w-full px-3 py-2 text-xs bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                />
              </div>

              <div className="space-y-1">
                <label htmlFor="ev-desc" className="text-xs font-medium text-[#B8C2D1]">
                  Descripción (opcional)
                </label>
                <textarea
                  id="ev-desc"
                  rows={2}
                  value={draftDescription}
                  onChange={(e) => setDraftDescription(e.target.value)}
                  className="w-full px-3 py-2 text-xs bg-[#0B0D10] border border-[#232A33] rounded-lg text-[#F1F5F9] focus:outline-none focus:border-[#6366F1]"
                />
              </div>

              <div className="flex items-center justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setCreateOpen(false)}
                  className="px-3 py-1.5 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg"
                >
                  Cancelar
                </button>
                <button
                  type="submit"
                  className="px-3.5 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg"
                >
                  Revisar y crear
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Explicit Confirmation Modal: Create Event */}
      {pendingCreate && (
        <div className="fixed inset-0 z-[60] flex items-center justify-center p-4 bg-black/75">
          <div className="w-full max-w-sm bg-[#12161B] border border-[#232A33] rounded-2xl p-5 space-y-4">
            <h3 className="text-base font-semibold text-[#F1F5F9]">
              ¿Crear este evento en Google Calendar?
            </h3>
            <div className="p-3 rounded-lg bg-[#0B0D10] border border-[#232A33] text-xs space-y-1 text-[#B8C2D1]">
              <p className="font-medium text-[#F1F5F9]">{pendingCreate.summary}</p>
              <p>Calendario: {selectedCalendarName}</p>
              <p>
                Inicio:{' '}
                {new Date(pendingCreate.startIso).toLocaleString('es-ES', {
                  dateStyle: 'medium',
                  timeStyle: 'short',
                })}
              </p>
              {pendingCreate.repeat && pendingCreate.repeat !== 'none' && (
                <p>Repetición: {repeatLabel(pendingCreate.repeat)}</p>
              )}
            </div>
            <div className="flex items-center justify-end gap-2">
              <button
                type="button"
                disabled={mutating}
                onClick={() => setPendingCreate(null)}
                className="px-3 py-1.5 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg"
              >
                Cancelar
              </button>
              <button
                type="button"
                disabled={mutating}
                onClick={() => void handleConfirmCreate()}
                className="px-3.5 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg disabled:opacity-50"
              >
                {mutating ? 'Creando...' : 'Confirmar'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Explicit Confirmation Modal: Delete Event */}
      {eventToDelete && (
        <div className="fixed inset-0 z-[60] flex items-center justify-center p-4 bg-black/75">
          <div className="w-full max-w-sm bg-[#12161B] border border-[#232A33] rounded-2xl p-5 space-y-4">
            <h3 className="text-base font-semibold text-[#F1F5F9]">
              ¿Eliminar este evento de Google Calendar?
            </h3>
            <p className="text-xs text-[#8B97A8] leading-relaxed">
              Se eliminará permanentemente de «{selectedCalendarName}»:
            </p>
            <div className="p-3 rounded-lg bg-[#0B0D10] border border-[#232A33] text-xs space-y-1">
              <p className="font-medium text-[#F1F5F9]">
                {eventToDelete.summary || 'Evento sin título'}
              </p>
              <p className="text-[#8B97A8]">{formatCalendarEventDateRange(eventToDelete)}</p>
            </div>
            <div className="flex items-center justify-end gap-2">
              <button
                type="button"
                disabled={mutating}
                onClick={() => setEventToDelete(null)}
                className="px-3 py-1.5 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg"
              >
                Cancelar
              </button>
              <button
                type="button"
                disabled={mutating}
                onClick={() => void handleConfirmDelete()}
                className="px-3.5 py-1.5 text-xs font-medium bg-[#EF4444] hover:bg-[#DC2626] text-white rounded-lg disabled:opacity-50"
              >
                {mutating ? 'Eliminando...' : 'Eliminar evento'}
              </button>
            </div>
          </div>
        </div>
      )}
    </main>
  );
}

interface ConfirmSendReminderModalProps {
  note: Note;
  hasToken: boolean;
  authLoading: boolean;
  submitting: boolean;
  onConnectGoogle: () => void;
  onConfirm: () => void;
  onCancel: () => void;
}

export function ConfirmSendReminderModal({
  note,
  hasToken,
  authLoading,
  submitting,
  onConnectGoogle,
  onConfirm,
  onCancel,
}: ConfirmSendReminderModalProps) {
  const input = noteToCalendarEventInput(note);
  if (!input) return null;

  return (
    <div className="fixed inset-0 z-[60] flex items-center justify-center p-4 bg-black/75">
      <div className="w-full max-w-sm bg-[#12161B] border border-[#232A33] rounded-2xl p-5 space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-base font-semibold text-[#F1F5F9]">
            Añadir a Google Calendar
          </h3>
          <button
            type="button"
            onClick={onCancel}
            aria-label="Cerrar"
            className="p-1 text-[#8B97A8] hover:text-[#F1F5F9]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <p className="text-xs text-[#8B97A8] leading-relaxed">
          {hasToken
            ? 'Confirma que quieres crear este evento en tu calendario principal:'
            : 'Conecta tu cuenta de Google para añadir este recordatorio a tu calendario:'}
        </p>

        <div className="p-3 rounded-lg bg-[#0B0D10] border border-[#232A33] text-xs space-y-1 text-[#B8C2D1]">
          <p className="font-medium text-[#F1F5F9]">{input.summary}</p>
          <p>
            Fecha:{' '}
            {new Date(input.startIso).toLocaleString('es-ES', {
              dateStyle: 'medium',
              timeStyle: 'short',
            })}
          </p>
          <p>Duración: 30 minutos</p>
          {input.repeat && input.repeat !== 'none' && (
            <p>Repetición: {repeatLabel(input.repeat)}</p>
          )}
        </div>

        <div className="flex items-center justify-end gap-2">
          <button
            type="button"
            disabled={submitting}
            onClick={onCancel}
            className="px-3 py-1.5 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] bg-[#171C22] border border-[#232A33] rounded-lg"
          >
            Cancelar
          </button>
          {hasToken ? (
            <button
              type="button"
              disabled={submitting}
              onClick={onConfirm}
              className="px-3.5 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg disabled:opacity-50"
            >
              {submitting ? 'Añadiendo...' : 'Confirmar y añadir'}
            </button>
          ) : (
            <GoogleSignInButton
              onClick={onConnectGoogle}
              disabled={authLoading}
              label={authLoading ? 'Conectando...' : 'Sign in with Google'}
            />
          )}
        </div>
      </div>
    </div>
  );
}
