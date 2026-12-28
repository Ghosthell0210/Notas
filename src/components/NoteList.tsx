import { Bell, Menu, Pin, Plus, Search, Sparkles, X } from 'lucide-react';
import type { ListFilter, Note, SemanticSearchMatch } from '../types';
import { formatRelativeDate, formatReminderDateTime, getReminderBucket } from '../lib/reminderUtils';

interface NoteListProps {
  title: string;
  notes: Note[];
  selectedId: string | null;
  searchQuery: string;
  semanticMode: boolean;
  semanticLoading: boolean;
  semanticMatches: SemanticSearchMatch[] | null;
  listFilter: ListFilter;
  onSearchChange: (q: string) => void;
  onToggleSemanticMode: () => void;
  onRunSemanticSearch: () => void;
  onClearSearch: () => void;
  onChangeFilter: (f: ListFilter) => void;
  onSelectNote: (id: string) => void;
  onNewNote: () => void;
  onOpenMobileMenu: () => void;
}

export function NoteList({
  title,
  notes,
  selectedId,
  searchQuery,
  semanticMode,
  semanticLoading,
  semanticMatches,
  listFilter,
  onSearchChange,
  onToggleSemanticMode,
  onRunSemanticSearch,
  onClearSearch,
  onChangeFilter,
  onSelectNote,
  onNewNote,
  onOpenMobileMenu,
}: NoteListProps) {
  const reasonMap = new Map<string, string>();
  if (semanticMatches) {
    for (const m of semanticMatches) reasonMap.set(m.noteId, m.reason);
  }

  return (
    <section className="w-full lg:w-[320px] xl:w-[344px] h-full bg-[#0F1216] border-r border-[#232A33] flex flex-col shrink-0">
      {/* Header */}
      <div className="h-14 px-4 border-b border-[#232A33] flex items-center justify-between gap-2 shrink-0">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onOpenMobileMenu}
            aria-label="Abrir menú"
            className="lg:hidden p-1.5 -ml-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
          >
            <Menu className="w-4 h-4" />
          </button>
          <h2 className="text-sm font-semibold text-[#F1F5F9] truncate">{title}</h2>
          <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
            {notes.length}
          </span>
        </div>
        <button
          type="button"
          onClick={onNewNote}
          aria-label="Crear nota"
          className="p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22] rounded-md transition-colors"
        >
          <Plus className="w-4 h-4" />
        </button>
      </div>

      {/* Search + Filters */}
      <div className="p-3 space-y-2.5 border-b border-[#232A33] shrink-0">
        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (semanticMode && searchQuery.trim()) onRunSemanticSearch();
          }}
          className="relative"
        >
          <Search className="w-3.5 h-3.5 text-[#8B97A8] absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => onSearchChange(e.target.value)}
            placeholder={semanticMode ? 'Pregunta qué buscas...' : 'Buscar notas...'}
            className="w-full pl-9 pr-16 py-2 text-sm bg-[#171C22] text-[#F1F5F9] placeholder:text-[#8B97A8]/70 border border-[#232A33] rounded-lg focus:outline-none focus:border-[#6366F1] transition-colors"
          />
          <div className="absolute right-1.5 top-1/2 -translate-y-1/2 flex items-center gap-1">
            {searchQuery && (
              <button
                type="button"
                onClick={onClearSearch}
                aria-label="Limpiar búsqueda"
                className="p-1 text-[#8B97A8] hover:text-[#F1F5F9] rounded"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
            <button
              type="button"
              onClick={onToggleSemanticMode}
              title={semanticMode ? 'Búsqueda inteligente activada' : 'Activar búsqueda inteligente con IA'}
              aria-label="Alternar búsqueda inteligente con IA"
              className={`px-2 py-1 text-[11px] font-medium rounded-md flex items-center gap-1 transition-colors whitespace-nowrap ${
                semanticMode
                  ? 'bg-[#6366F1] text-white'
                  : 'text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#232A33]'
              }`}
            >
              <Sparkles className="w-3 h-3" />
              <span>IA</span>
            </button>
          </div>
        </form>

        {semanticMode && (
          <div className="flex items-center justify-between gap-2 px-1">
            <span className="text-[11px] text-[#8B97A8] truncate">
              Búsqueda por significado con IA
            </span>
            <button
              type="button"
              disabled={!searchQuery.trim() || semanticLoading}
              onClick={onRunSemanticSearch}
              className="text-[11px] font-medium text-[#6366F1] hover:text-[#7577F4] disabled:opacity-40 whitespace-nowrap"
            >
              {semanticLoading ? 'Buscando...' : 'Buscar'}
            </button>
          </div>
        )}

        {/* Segmented Filter */}
        <div className="flex items-center gap-1 p-1 bg-[#12161B] rounded-lg">
          {(
            [
              { id: 'all', label: 'Todas' },
              { id: 'reminders', label: 'Recordatorios' },
              { id: 'tasks', label: 'Tareas' },
            ] as const
          ).map((tab) => (
            <button
              key={tab.id}
              type="button"
              onClick={() => onChangeFilter(tab.id)}
              className={`flex-1 px-2 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap ${
                listFilter === tab.id
                  ? 'bg-[#171C22] text-[#F1F5F9]'
                  : 'text-[#8B97A8] hover:text-[#F1F5F9]'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* Notes */}
      <div className="flex-1 overflow-y-auto divide-y divide-[#1B2129]">
        {semanticLoading ? (
          <div className="p-4 space-y-3">
            {[1, 2, 3].map((k) => (
              <div key={k} className="space-y-2 animate-pulse">
                <div className="h-4 w-2/3 bg-[#171C22] rounded" />
                <div className="h-3 w-full bg-[#171C22] rounded" />
                <div className="h-3 w-1/2 bg-[#171C22] rounded" />
              </div>
            ))}
          </div>
        ) : notes.length === 0 ? (
          <div className="p-6 text-center space-y-3">
            <p className="text-sm text-[#B8C2D1]">
              {searchQuery ? 'No encontramos notas que coincidan.' : 'Todavía no hay notas aquí.'}
            </p>
            <p className="text-xs text-[#8B97A8] leading-relaxed">
              {searchQuery
                ? 'Prueba con otras palabras o cambia al modo de búsqueda inteligente con IA.'
                : 'Crea una nota rápida y deja que la IA la ordene y categorice por ti.'}
            </p>
            {!searchQuery && (
              <button
                type="button"
                onClick={onNewNote}
                className="px-4 py-2 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors"
              >
                Crear primera nota
              </button>
            )}
          </div>
        ) : (
          notes.map((note) => {
            const active = note.id === selectedId;
            const bucket = getReminderBucket(note.reminder);
            const doneTasks = note.tasks.filter((t) => t.done).length;
            const totalTasks = note.tasks.length;
            const reason = reasonMap.get(note.id);
            const preview = note.summary || note.content.replace(/\s+/g, ' ').trim();

            return (
              <button
                key={note.id}
                type="button"
                onClick={() => onSelectNote(note.id)}
                className={`w-full text-left px-4 py-3.5 transition-colors space-y-1.5 ${
                  active ? 'bg-[#171C22]' : 'hover:bg-[#14181E]'
                }`}
              >
                <div className="flex items-start justify-between gap-2">
                  <h3 className="text-sm font-semibold text-[#F1F5F9] line-clamp-1">
                    {note.title || 'Nota sin título'}
                  </h3>
                  {note.pinned && (
                    <Pin className="w-3.5 h-3.5 text-[#8B97A8] shrink-0 mt-0.5" />
                  )}
                </div>

                {preview && (
                  <p className="text-xs text-[#8B97A8] line-clamp-2 leading-relaxed">
                    {preview}
                  </p>
                )}

                {reason && (
                  <p className="text-[11px] text-[#B8C2D1] line-clamp-1">
                    Relevancia IA: {reason}
                  </p>
                )}

                {/* Zero-pill clean metadata row */}
                <div className="flex items-center flex-wrap gap-x-2 gap-y-0.5 text-[11px] text-[#8B97A8] pt-0.5">
                  <span>{note.category}</span>
                  <span aria-hidden="true">·</span>
                  <span className="font-mono tabular-nums">
                    {formatRelativeDate(note.updatedAt)}
                  </span>
                  {totalTasks > 0 && (
                    <>
                      <span aria-hidden="true">·</span>
                      <span className="font-mono tabular-nums">
                        {doneTasks}/{totalTasks} tareas
                      </span>
                    </>
                  )}
                </div>

                {note.reminder && (
                  <div
                    className={`flex items-center gap-1.5 text-[11px] font-mono tabular-nums pt-0.5 ${
                      bucket === 'overdue'
                        ? 'text-[#EF4444]'
                        : bucket === 'today'
                        ? 'text-[#F59E0B]'
                        : bucket === 'completed'
                        ? 'text-[#10B981]'
                        : 'text-[#8B97A8]'
                    }`}
                  >
                    <Bell className="w-3 h-3 shrink-0" />
                    <span>
                      {bucket === 'completed'
                        ? 'Recordatorio completado'
                        : bucket === 'overdue'
                        ? `Vencido · ${formatReminderDateTime(note.reminder.dueAt)}`
                        : formatReminderDateTime(note.reminder.dueAt)}
                    </span>
                  </div>
                )}
              </button>
            );
          })
        )}
      </div>
    </section>
  );
}
