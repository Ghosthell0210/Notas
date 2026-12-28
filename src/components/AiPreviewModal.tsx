import { useState } from 'react';
import { Bell, Check, Sparkles, X } from 'lucide-react';
import type { AiAnalysisResult } from '../types';
import { formatReminderDateTime } from '../lib/reminderUtils';

export interface AiPreviewSelection {
  applyTitle: boolean;
  applyContent: boolean;
  applyCategoryAndTags: boolean;
  applySummary: boolean;
  applyTasks: boolean;
  applyIdeas: boolean;
  applyReminder: boolean;
  reminderDueAt: string;
}

interface AiPreviewModalProps {
  originalTitle: string;
  originalContent: string;
  analysis: AiAnalysisResult | null;
  loading: boolean;
  error: string | null;
  onApply: (selection: AiPreviewSelection) => void;
  onClose: () => void;
}

export function AiPreviewModal({
  originalTitle,
  originalContent,
  analysis,
  loading,
  error,
  onApply,
  onClose,
}: AiPreviewModalProps) {
  const [viewTab, setViewTab] = useState<'compare' | 'original'>('compare');
  const [applyTitle, setApplyTitle] = useState(true);
  const [applyContent, setApplyContent] = useState(true);
  const [applyCategoryAndTags, setApplyCategoryAndTags] = useState(true);
  const [applySummary, setApplySummary] = useState(true);
  const [applyTasks, setApplyTasks] = useState(true);
  const [applyIdeas, setApplyIdeas] = useState(true);
  const [applyReminder, setApplyReminder] = useState(true);

  const hasReminder = Boolean(analysis?.detectedReminder?.hasReminder && analysis?.detectedReminder?.dueAt);

  const selectedCount = [
    applyTitle && Boolean(analysis?.suggestedTitle),
    applyContent && Boolean(analysis?.formattedContent),
    applyCategoryAndTags && Boolean(analysis?.category),
    applySummary && Boolean(analysis?.summary),
    applyTasks && Boolean(analysis?.tasks?.length),
    applyIdeas && Boolean(analysis?.ideas?.length),
    applyReminder && hasReminder,
  ].filter(Boolean).length;

  const handleConfirm = (all = false) => {
    if (!analysis) return;
    onApply({
      applyTitle: all ? true : applyTitle,
      applyContent: all ? true : applyContent,
      applyCategoryAndTags: all ? true : applyCategoryAndTags,
      applySummary: all ? true : applySummary,
      applyTasks: all ? true : applyTasks,
      applyIdeas: all ? true : applyIdeas,
      applyReminder: (all ? true : applyReminder) && hasReminder,
      reminderDueAt: analysis.detectedReminder?.dueAt || '',
    });
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-[2px]">
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="ai-preview-title"
        className="w-full max-w-4xl max-h-[90vh] bg-[#12161B] border border-[#232A33] rounded-xl flex flex-col overflow-hidden"
      >
        {/* Header */}
        <div className="px-6 py-4 border-b border-[#232A33] flex items-center justify-between gap-4 shrink-0">
          <div className="flex items-center gap-2.5 min-w-0">
            <Sparkles className="w-4 h-4 text-[#6366F1] shrink-0" />
            <div className="min-w-0">
              <h2 id="ai-preview-title" className="text-base font-semibold text-[#F1F5F9]">
                Vista previa de mejoras con IA
              </h2>
              <p className="text-xs text-[#8B97A8]">
                Revisa y elige qué cambios quieres aplicar antes de guardar.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Cerrar vista previa"
            className="p-2 text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22] rounded-lg transition-colors"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-6 space-y-6">
          {loading ? (
            <div className="space-y-4 animate-pulse">
              <div className="h-5 w-1/3 bg-[#171C22] rounded" />
              <div className="grid md:grid-cols-2 gap-4">
                <div className="h-44 bg-[#171C22] rounded-lg" />
                <div className="h-44 bg-[#171C22] rounded-lg" />
              </div>
              <div className="h-20 bg-[#171C22] rounded-lg" />
              <p className="text-xs text-[#8B97A8]">
                Ordenando estructura, corrigiendo ortografía y detectando tareas...
              </p>
            </div>
          ) : error ? (
            <div className="p-4 bg-[#171C22] border border-[#EF4444]/40 rounded-lg space-y-2">
              <p className="text-sm font-medium text-[#EF4444]">No se pudo analizar la nota</p>
              <p className="text-xs text-[#B8C2D1] leading-relaxed">{error}</p>
            </div>
          ) : analysis ? (
            <>
              {/* Title + Category */}
              <div className="grid md:grid-cols-2 gap-4">
                <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#232A33] rounded-lg cursor-pointer hover:border-[#33404F] transition-colors">
                  <input
                    type="checkbox"
                    checked={applyTitle}
                    onChange={(e) => setApplyTitle(e.target.checked)}
                    className="mt-0.5 accent-[#6366F1]"
                  />
                  <div className="min-w-0 flex-1 space-y-1">
                    <span className="text-xs font-medium text-[#8B97A8]">Título sugerido</span>
                    <p className="text-sm font-semibold text-[#F1F5F9]">
                      {analysis.suggestedTitle || originalTitle || 'Sin título'}
                    </p>
                    {originalTitle && originalTitle !== analysis.suggestedTitle && (
                      <p className="text-[11px] text-[#8B97A8] line-through truncate">
                        Antes: {originalTitle}
                      </p>
                    )}
                  </div>
                </label>

                <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#232A33] rounded-lg cursor-pointer hover:border-[#33404F] transition-colors">
                  <input
                    type="checkbox"
                    checked={applyCategoryAndTags}
                    onChange={(e) => setApplyCategoryAndTags(e.target.checked)}
                    className="mt-0.5 accent-[#6366F1]"
                  />
                  <div className="min-w-0 flex-1 space-y-1">
                    <span className="text-xs font-medium text-[#8B97A8]">Categoría y etiquetas</span>
                    <p className="text-sm font-medium text-[#F1F5F9]">{analysis.category}</p>
                    {analysis.tags.length > 0 && (
                      <p className="text-xs text-[#8B97A8]">
                        {analysis.tags.join(' · ')}
                      </p>
                    )}
                  </div>
                </label>
              </div>

              {/* Content comparison */}
              <div className="bg-[#171C22] border border-[#232A33] rounded-lg overflow-hidden">
                <div className="px-4 py-3 border-b border-[#232A33] flex items-center justify-between gap-4 flex-wrap">
                  <label className="flex items-center gap-2.5 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={applyContent}
                      onChange={(e) => setApplyContent(e.target.checked)}
                      className="accent-[#6366F1]"
                    />
                    <span className="text-xs font-medium text-[#F1F5F9]">
                      Texto estructurado y ortografía corregida
                    </span>
                  </label>
                  <div className="flex items-center gap-1 p-0.5 bg-[#12161B] rounded-md">
                    <button
                      type="button"
                      onClick={() => setViewTab('compare')}
                      className={`px-2.5 py-1 text-[11px] font-medium rounded transition-colors ${
                        viewTab === 'compare'
                          ? 'bg-[#171C22] text-[#F1F5F9]'
                          : 'text-[#8B97A8] hover:text-[#F1F5F9]'
                      }`}
                    >
                      Comparar
                    </button>
                    <button
                      type="button"
                      onClick={() => setViewTab('original')}
                      className={`px-2.5 py-1 text-[11px] font-medium rounded transition-colors ${
                        viewTab === 'original'
                          ? 'bg-[#171C22] text-[#F1F5F9]'
                          : 'text-[#8B97A8] hover:text-[#F1F5F9]'
                      }`}
                    >
                      Solo original
                    </button>
                  </div>
                </div>

                {viewTab === 'compare' ? (
                  <div className="grid md:grid-cols-2 divide-y md:divide-y-0 md:divide-x divide-[#232A33]">
                    <div className="p-4 space-y-2">
                      <div className="text-[11px] font-medium text-[#8B97A8]">Tu borrador original</div>
                      <pre className="whitespace-pre-wrap font-sans text-xs text-[#8B97A8] leading-relaxed">
                        {originalContent}
                      </pre>
                    </div>
                    <div className="p-4 space-y-2">
                      <div className="text-[11px] font-medium text-[#10B981]">Propuesta ordenada por IA</div>
                      <pre className="whitespace-pre-wrap font-sans text-sm text-[#F1F5F9] leading-relaxed">
                        {analysis.formattedContent}
                      </pre>
                    </div>
                  </div>
                ) : (
                  <div className="p-4">
                    <pre className="whitespace-pre-wrap font-sans text-sm text-[#B8C2D1] leading-relaxed">
                      {originalContent}
                    </pre>
                  </div>
                )}

                {analysis.spellingFixes.length > 0 && (
                  <div className="px-4 py-3 border-t border-[#232A33] bg-[#12161B]/60 space-y-1.5">
                    <p className="text-[11px] font-medium text-[#8B97A8]">
                      Correcciones detectadas ({analysis.spellingFixes.length})
                    </p>
                    <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs">
                      {analysis.spellingFixes.slice(0, 8).map((fix, idx) => (
                        <span key={`${fix.before}-${idx}`} className="text-[#8B97A8]">
                          <span className="line-through text-[#EF4444]/80">{fix.before}</span>
                          {' → '}
                          <span className="text-[#10B981]">{fix.after}</span>
                        </span>
                      ))}
                    </div>
                  </div>
                )}
              </div>

              {/* Summary */}
              {analysis.summary && (
                <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#232A33] rounded-lg cursor-pointer hover:border-[#33404F] transition-colors">
                  <input
                    type="checkbox"
                    checked={applySummary}
                    onChange={(e) => setApplySummary(e.target.checked)}
                    className="mt-0.5 accent-[#6366F1]"
                  />
                  <div className="space-y-1">
                    <span className="text-xs font-medium text-[#8B97A8]">Resumen breve</span>
                    <p className="text-sm text-[#B8C2D1] leading-relaxed">{analysis.summary}</p>
                  </div>
                </label>
              )}

              {/* Tasks & Ideas */}
              <div className="grid md:grid-cols-2 gap-4">
                {analysis.tasks.length > 0 && (
                  <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#232A33] rounded-lg cursor-pointer hover:border-[#33404F] transition-colors">
                    <input
                      type="checkbox"
                      checked={applyTasks}
                      onChange={(e) => setApplyTasks(e.target.checked)}
                      className="mt-0.5 accent-[#6366F1]"
                    />
                    <div className="space-y-2 flex-1">
                      <span className="text-xs font-medium text-[#8B97A8]">
                        Tareas sugeridas ({analysis.tasks.length})
                      </span>
                      <ul className="space-y-1.5 text-xs text-[#F1F5F9]">
                        {analysis.tasks.map((t, i) => (
                          <li key={`${t}-${i}`} className="flex items-start gap-2">
                            <span className="text-[#8B97A8] font-mono">—</span>
                            <span>{t}</span>
                          </li>
                        ))}
                      </ul>
                    </div>
                  </label>
                )}

                {analysis.ideas.length > 0 && (
                  <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#232A33] rounded-lg cursor-pointer hover:border-[#33404F] transition-colors">
                    <input
                      type="checkbox"
                      checked={applyIdeas}
                      onChange={(e) => setApplyIdeas(e.target.checked)}
                      className="mt-0.5 accent-[#6366F1]"
                    />
                    <div className="space-y-2 flex-1">
                      <span className="text-xs font-medium text-[#8B97A8]">
                        Ideas relacionadas ({analysis.ideas.length})
                      </span>
                      <ul className="space-y-1.5 text-xs text-[#B8C2D1]">
                        {analysis.ideas.map((idea, i) => (
                          <li key={`${idea}-${i}`} className="flex items-start gap-2">
                            <span className="text-[#6366F1] font-mono">·</span>
                            <span>{idea}</span>
                          </li>
                        ))}
                      </ul>
                    </div>
                  </label>
                )}
              </div>

              {/* Detected Reminder */}
              {hasReminder && (
                <label className="flex items-start gap-3 p-4 bg-[#171C22] border border-[#F59E0B]/40 rounded-lg cursor-pointer">
                  <input
                    type="checkbox"
                    checked={applyReminder}
                    onChange={(e) => setApplyReminder(e.target.checked)}
                    className="mt-0.5 accent-[#6366F1]"
                  />
                  <div className="space-y-1">
                    <div className="flex items-center gap-2 text-xs font-medium text-[#F59E0B]">
                      <Bell className="w-3.5 h-3.5" />
                      <span>Recordatorio detectado automáticamente</span>
                    </div>
                    <p className="text-sm font-mono tabular-nums text-[#F1F5F9]">
                      {formatReminderDateTime(analysis.detectedReminder.dueAt)}
                    </p>
                    {analysis.detectedReminder.reason && (
                      <p className="text-xs text-[#8B97A8]">{analysis.detectedReminder.reason}</p>
                    )}
                  </div>
                </label>
              )}
            </>
          ) : null}
        </div>

        {/* Footer */}
        <div className="px-6 py-4 border-t border-[#232A33] flex items-center justify-between gap-3 shrink-0 flex-wrap">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22] rounded-lg transition-colors whitespace-nowrap"
          >
            Descartar cambios
          </button>
          {!loading && !error && analysis && (
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={selectedCount === 0}
                onClick={() => handleConfirm(false)}
                className="px-4 py-2 text-xs font-medium text-[#F1F5F9] bg-[#171C22] hover:bg-[#1C222A] border border-[#232A33] rounded-lg transition-colors disabled:opacity-40 whitespace-nowrap"
              >
                Aplicar seleccionados ({selectedCount})
              </button>
              <button
                type="button"
                onClick={() => handleConfirm(true)}
                className="flex items-center gap-1.5 px-4 py-2 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors whitespace-nowrap"
              >
                <Check className="w-3.5 h-3.5" />
                <span>Aplicar todo</span>
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
