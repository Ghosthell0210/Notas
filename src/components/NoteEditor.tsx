import { useState } from 'react';
import {
  Archive,
  Bell,
  Check,
  ChevronLeft,
  Lightbulb,
  Pin,
  Plus,
  RotateCcw,
  Sparkles,
  Trash2,
} from 'lucide-react';
import type { Note, QuickAiAction, RepeatOption } from '../types';
import {
  canUseBrowserNotifications,
  formatReminderDateTime,
  fromLocalDateTimeInput,
  getReminderBucket,
  repeatLabel,
  requestNotificationPermission,
  toLocalDateTimeInput,
} from '../lib/reminderUtils';
import { createSafeId } from '../lib/validation';

interface NoteEditorProps {
  note: Note | null;
  saveStatus: 'saved' | 'saving' | 'error';
  quickAiLoading: QuickAiAction | null;
  onChange: (patch: Partial<Note>) => void;
  onAnalyzeWithAi: () => void;
  onQuickAction: (action: QuickAiAction) => void;
  onDelete: (id: string) => void;
  onBackMobile: () => void;
  onNewNote: () => void;
  onNotify: (msg: string, tone?: 'info' | 'ok' | 'error') => void;
}

export function NoteEditor({
  note,
  saveStatus,
  quickAiLoading,
  onChange,
  onAnalyzeWithAi,
  onQuickAction,
  onDelete,
  onBackMobile,
  onNewNote,
  onNotify,
}: NoteEditorProps) {
  const [newTaskText, setNewTaskText] = useState('');
  const [newTagText, setNewTagText] = useState('');
  const [showOriginal, setShowOriginal] = useState(false);

  if (!note) {
    return (
      <main className="flex-1 h-full bg-[#0B0D10] flex items-center justify-center p-8">
        <div className="max-w-sm text-center space-y-4">
          <h2 className="text-lg font-semibold text-[#F1F5F9]">
            Selecciona una nota o empieza una nueva
          </h2>
          <p className="text-sm text-[#8B97A8] leading-relaxed">
            Escribe libremente y pulsa «Analizar con IA» para ver una vista previa con estructura, ortografía corregida, categoría, tareas e ideas.
          </p>
          <button
            type="button"
            onClick={onNewNote}
            className="px-4 py-2 text-sm font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors"
          >
            Nueva nota
          </button>
        </div>
      </main>
    );
  }

  const bucket = getReminderBucket(note.reminder);

  const handleAddTask = (e: React.FormEvent) => {
    e.preventDefault();
    const clean = newTaskText.trim();
    if (!clean) return;
    onChange({
      tasks: [...note.tasks, { id: createSafeId('task'), text: clean, done: false }],
    });
    setNewTaskText('');
  };

  const handleAddTag = (e: React.FormEvent) => {
    e.preventDefault();
    const clean = newTagText.trim().replace(/^#+/, '').toLowerCase();
    if (!clean || note.tags.includes(clean)) {
      setNewTagText('');
      return;
    }
    onChange({ tags: [...note.tags, clean].slice(0, 10) });
    setNewTagText('');
  };

  const handleSetReminderDate = async (value: string) => {
    if (!value) {
      onChange({ reminder: null });
      return;
    }
    const iso = fromLocalDateTimeInput(value);
    if (!iso) return;
    onChange({
      reminder: {
        dueAt: iso,
        completed: false,
        notified: false,
        repeat: note.reminder?.repeat || 'none',
      },
    });
    if (canUseBrowserNotifications() && Notification.permission === 'default') {
      const perm = await requestNotificationPermission();
      if (perm === 'granted') {
        onNotify('Notificaciones de recordatorios activadas.', 'ok');
      }
    }
  };

  return (
    <main className="flex-1 h-full bg-[#0B0D10] flex flex-col min-w-0">
      {/* Top Editor Bar */}
      <header className="h-14 px-4 lg:px-6 border-b border-[#232A33] flex items-center justify-between gap-3 shrink-0">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onBackMobile}
            aria-label="Volver a la lista"
            className="lg:hidden p-1.5 -ml-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
          >
            <ChevronLeft className="w-4 h-4" />
          </button>
          <span className="text-xs text-[#8B97A8] whitespace-nowrap">
            {saveStatus === 'saving'
              ? 'Guardando...'
              : saveStatus === 'error'
              ? 'Error al guardar'
              : 'Guardado'}
          </span>
          {note.aiEnhanced && (
            <>
              <span aria-hidden="true" className="text-[#232A33]">·</span>
              <span className="text-xs text-[#B8C2D1] whitespace-nowrap">
                Mejorada con IA
              </span>
            </>
          )}
        </div>

        <div className="flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={onAnalyzeWithAi}
            disabled={!note.content.trim()}
            className="flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors disabled:opacity-40 whitespace-nowrap"
          >
            <Sparkles className="w-3.5 h-3.5 shrink-0" />
            <span>Analizar con IA</span>
          </button>
          <button
            type="button"
            onClick={() => onChange({ pinned: !note.pinned })}
            title={note.pinned ? 'Desfijar nota' : 'Fijar nota'}
            aria-label={note.pinned ? 'Desfijar nota' : 'Fijar nota'}
            className={`p-2 rounded-lg transition-colors ${
              note.pinned
                ? 'bg-[#171C22] text-[#F1F5F9]'
                : 'text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22]'
            }`}
          >
            <Pin className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => onChange({ archived: !note.archived })}
            title={note.archived ? 'Restaurar nota' : 'Archivar nota'}
            aria-label={note.archived ? 'Restaurar nota' : 'Archivar nota'}
            className="p-2 text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22] rounded-lg transition-colors"
          >
            <Archive className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => onDelete(note.id)}
            title="Eliminar nota"
            aria-label="Eliminar nota"
            className="p-2 text-[#8B97A8] hover:text-[#EF4444] hover:bg-[#171C22] rounded-lg transition-colors"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        </div>
      </header>

      {/* Scrollable Workspace */}
      <div className="flex-1 overflow-y-auto">
        <div className="max-w-3xl mx-auto px-5 lg:px-10 py-8 space-y-6">
          {/* Title */}
          <input
            type="text"
            value={note.title}
            onChange={(e) => onChange({ title: e.target.value })}
            placeholder="Título de la nota..."
            className="w-full bg-transparent text-2xl lg:text-3xl font-semibold text-[#F1F5F9] placeholder:text-[#8B97A8]/45 focus:outline-none"
          />

          {/* Category & Tags row */}
          <div className="flex flex-wrap items-center gap-x-3 gap-y-2 pb-4 border-b border-[#1B2129] text-xs">
            <label className="flex items-center gap-2 text-[#8B97A8]">
              <span>Categoría</span>
              <input
                type="text"
                value={note.category}
                onChange={(e) => onChange({ category: e.target.value })}
                className="w-28 bg-[#12161B] text-[#F1F5F9] px-2.5 py-1 rounded-md border border-[#232A33] focus:outline-none focus:border-[#6366F1]"
              />
            </label>

            <span aria-hidden="true" className="text-[#232A33]">·</span>

            <div className="flex flex-wrap items-center gap-2">
              {note.tags.map((tag) => (
                <button
                  key={tag}
                  type="button"
                  onClick={() => onChange({ tags: note.tags.filter((t) => t !== tag) })}
                  title="Quitar etiqueta"
                  className="text-[#8B97A8] hover:text-[#F1F5F9] transition-colors"
                >
                  {tag} ×
                </button>
              ))}
              <form onSubmit={handleAddTag} className="inline-flex">
                <input
                  type="text"
                  value={newTagText}
                  onChange={(e) => setNewTagText(e.target.value)}
                  placeholder="+ etiqueta"
                  className="w-24 bg-transparent text-[#B8C2D1] placeholder:text-[#8B97A8]/60 focus:outline-none"
                />
              </form>
            </div>
          </div>

          {/* Quick AI Toolbar */}
          <div className="flex items-center gap-2 overflow-x-auto pb-1">
            {(
              [
                { id: 'fix_spelling', label: 'Corregir ortografía' },
                { id: 'structure', label: 'Ordenar texto' },
                { id: 'summarize', label: 'Resumir' },
                { id: 'generate_ideas', label: 'Dar ideas' },
                { id: 'extract_tasks', label: 'Sacar tareas' },
              ] as const
            ).map((act) => {
              const busy = quickAiLoading === act.id;
              return (
                <button
                  key={act.id}
                  type="button"
                  disabled={!note.content.trim() || quickAiLoading !== null}
                  onClick={() => onQuickAction(act.id)}
                  className="px-3 py-1.5 text-xs font-medium text-[#B8C2D1] hover:text-[#F1F5F9] bg-[#12161B] hover:bg-[#171C22] border border-[#232A33] rounded-lg transition-colors disabled:opacity-40 whitespace-nowrap shrink-0"
                >
                  {busy ? 'Procesando...' : act.label}
                </button>
              );
            })}
          </div>

          {/* Summary */}
          {note.summary && (
            <div className="p-4 bg-[#12161B] border border-[#232A33] rounded-lg space-y-1">
              <div className="text-[11px] font-medium text-[#8B97A8]">Resumen IA</div>
              <p className="text-sm text-[#B8C2D1] leading-relaxed">{note.summary}</p>
            </div>
          )}

          {/* Main Content */}
          <div className="space-y-2">
            <textarea
              value={note.content}
              onChange={(e) => onChange({ content: e.target.value })}
              placeholder="Escribe libremente tus ideas, pendientes o recordatorios... (ej: llamar al dentista mañana a las 10 y comprar café)"
              rows={12}
              className="w-full min-h-[240px] bg-transparent text-[15px] text-[#F1F5F9] placeholder:text-[#8B97A8]/45 leading-[1.7] resize-y focus:outline-none"
            />

            {note.originalContent && note.originalContent !== note.content && (
              <div className="pt-2 space-y-2">
                <div className="flex items-center gap-3 text-xs">
                  <button
                    type="button"
                    onClick={() => setShowOriginal((v) => !v)}
                    className="text-[#8B97A8] hover:text-[#F1F5F9] transition-colors"
                  >
                    {showOriginal ? 'Ocultar borrador original' : 'Ver borrador original'}
                  </button>
                  <span aria-hidden="true" className="text-[#232A33]">·</span>
                  <button
                    type="button"
                    onClick={() => {
                      onChange({ content: note.originalContent, originalContent: undefined });
                      setShowOriginal(false);
                      onNotify('Se restauró el borrador original.', 'info');
                    }}
                    className="inline-flex items-center gap-1 text-[#8B97A8] hover:text-[#F1F5F9] transition-colors"
                  >
                    <RotateCcw className="w-3 h-3" />
                    <span>Revertir al original</span>
                  </button>
                </div>
                {showOriginal && (
                  <pre className="p-4 bg-[#12161B] border border-[#232A33] rounded-lg whitespace-pre-wrap font-sans text-xs text-[#8B97A8] leading-relaxed">
                    {note.originalContent}
                  </pre>
                )}
              </div>
            )}
          </div>

          {/* Reminder Section */}
          <div className="p-4 bg-[#12161B] border border-[#232A33] rounded-xl space-y-3">
            <div className="flex items-center justify-between gap-2 flex-wrap">
              <div className="flex items-center gap-2">
                <Bell
                  className={`w-4 h-4 ${
                    bucket === 'overdue'
                      ? 'text-[#EF4444]'
                      : bucket === 'today'
                      ? 'text-[#F59E0B]'
                      : bucket === 'completed'
                      ? 'text-[#10B981]'
                      : 'text-[#8B97A8]'
                  }`}
                />
                <h3 className="text-sm font-medium text-[#F1F5F9]">Recordatorio</h3>
                {note.reminder && (
                  <span
                    className={`text-xs font-mono tabular-nums ${
                      bucket === 'overdue'
                        ? 'text-[#EF4444]'
                        : bucket === 'today'
                        ? 'text-[#F59E0B]'
                        : bucket === 'completed'
                        ? 'text-[#10B981]'
                        : 'text-[#8B97A8]'
                    }`}
                  >
                    · {formatReminderDateTime(note.reminder.dueAt)}
                  </span>
                )}
              </div>

              {note.reminder && (
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() =>
                      onChange({
                        reminder: {
                          ...note.reminder!,
                          completed: !note.reminder!.completed,
                        },
                      })
                    }
                    className="text-xs font-medium text-[#10B981] hover:opacity-80 whitespace-nowrap"
                  >
                    {note.reminder.completed ? 'Reabrir' : 'Marcar completado'}
                  </button>
                  <button
                    type="button"
                    onClick={() => onChange({ reminder: null })}
                    className="text-xs text-[#8B97A8] hover:text-[#EF4444] whitespace-nowrap"
                  >
                    Quitar
                  </button>
                </div>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-3">
              <input
                type="datetime-local"
                value={toLocalDateTimeInput(note.reminder?.dueAt)}
                onChange={(e) => void handleSetReminderDate(e.target.value)}
                className="px-3 py-1.5 text-xs font-mono bg-[#171C22] text-[#F1F5F9] border border-[#232A33] rounded-lg focus:outline-none focus:border-[#6366F1]"
              />
              {note.reminder && (
                <select
                  value={note.reminder.repeat}
                  onChange={(e) =>
                    onChange({
                      reminder: {
                        ...note.reminder!,
                        repeat: e.target.value as RepeatOption,
                      },
                    })
                  }
                  aria-label="Frecuencia de repetición"
                  className="px-3 py-1.5 text-xs bg-[#171C22] text-[#F1F5F9] border border-[#232A33] rounded-lg focus:outline-none focus:border-[#6366F1]"
                >
                  {(['none', 'daily', 'weekly', 'monthly'] as RepeatOption[]).map((r) => (
                    <option key={r} value={r}>
                      {repeatLabel(r)}
                    </option>
                  ))}
                </select>
              )}
            </div>
          </div>

          {/* Checklist Tasks */}
          <div className="p-4 bg-[#12161B] border border-[#232A33] rounded-xl space-y-3">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-medium text-[#F1F5F9]">Tareas</h3>
              {note.tasks.length > 0 && (
                <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                  {note.tasks.filter((t) => t.done).length}/{note.tasks.length}
                </span>
              )}
            </div>

            {note.tasks.length > 0 && (
              <div className="space-y-2">
                {note.tasks.map((task) => (
                  <div key={task.id} className="flex items-start gap-2.5 group">
                    <button
                      type="button"
                      onClick={() =>
                        onChange({
                          tasks: note.tasks.map((t) =>
                            t.id === task.id ? { ...t, done: !t.done } : t
                          ),
                        })
                      }
                      aria-label={task.done ? 'Desmarcar tarea' : 'Completar tarea'}
                      className={`mt-0.5 w-4 h-4 rounded border flex items-center justify-center shrink-0 transition-colors ${
                        task.done
                          ? 'bg-[#10B981] border-[#10B981] text-[#0B0D10]'
                          : 'border-[#33404F] hover:border-[#6366F1]'
                      }`}
                    >
                      {task.done && <Check className="w-3 h-3" />}
                    </button>
                    <span
                      className={`flex-1 text-sm leading-snug ${
                        task.done ? 'line-through text-[#8B97A8]' : 'text-[#F1F5F9]'
                      }`}
                    >
                      {task.text}
                    </span>
                    <button
                      type="button"
                      onClick={() =>
                        onChange({ tasks: note.tasks.filter((t) => t.id !== task.id) })
                      }
                      aria-label="Eliminar tarea"
                      className="opacity-0 group-hover:opacity-100 text-xs text-[#8B97A8] hover:text-[#EF4444] transition-opacity"
                    >
                      ×
                    </button>
                  </div>
                ))}
              </div>
            )}

            <form onSubmit={handleAddTask} className="flex items-center gap-2 pt-1">
              <Plus className="w-4 h-4 text-[#8B97A8] shrink-0" />
              <input
                type="text"
                value={newTaskText}
                onChange={(e) => setNewTaskText(e.target.value)}
                placeholder="Añadir una tarea..."
                className="flex-1 bg-transparent text-sm text-[#F1F5F9] placeholder:text-[#8B97A8]/60 focus:outline-none"
              />
              {newTaskText.trim() && (
                <button
                  type="submit"
                  className="text-xs font-medium text-[#6366F1] hover:text-[#7577F4]"
                >
                  Añadir
                </button>
              )}
            </form>
          </div>

          {/* Ideas from AI */}
          {note.ideas.length > 0 && (
            <div className="p-4 bg-[#12161B] border border-[#232A33] rounded-xl space-y-3">
              <div className="flex items-center gap-2">
                <Lightbulb className="w-4 h-4 text-[#F59E0B]" />
                <h3 className="text-sm font-medium text-[#F1F5F9]">Ideas sugeridas</h3>
              </div>
              <ul className="space-y-2">
                {note.ideas.map((idea, idx) => (
                  <li
                    key={`${idea}-${idx}`}
                    className="flex items-start justify-between gap-3 text-sm text-[#B8C2D1] leading-relaxed"
                  >
                    <span className="flex-1">{idea}</span>
                    <button
                      type="button"
                      onClick={() =>
                        onChange({ ideas: note.ideas.filter((_, i) => i !== idx) })
                      }
                      aria-label="Quitar idea"
                      className="text-xs text-[#8B97A8] hover:text-[#F1F5F9] shrink-0"
                    >
                      ×
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      </div>
    </main>
  );
}
