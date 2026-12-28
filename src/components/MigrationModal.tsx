import { CloudUpload } from 'lucide-react';

interface MigrationModalProps {
  localCount: number;
  migrating: boolean;
  onImport: () => void;
  onSkip: () => void;
}

export function MigrationModal({
  localCount,
  migrating,
  onImport,
  onSkip,
}: MigrationModalProps) {
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-[2px]">
      <div
        role="dialog"
        aria-modal="true"
        className="w-full max-w-md bg-[#12161B] border border-[#232A33] rounded-xl p-6 space-y-5"
      >
        <div className="flex items-start gap-3">
          <CloudUpload className="w-5 h-5 text-[#6366F1] shrink-0 mt-0.5" />
          <div className="space-y-1.5">
            <h2 className="text-base font-semibold text-[#F1F5F9]">
              ¿Importar tus notas locales a tu cuenta?
            </h2>
            <p className="text-sm text-[#8B97A8] leading-relaxed">
              Detectamos <span className="font-mono tabular-nums text-[#F1F5F9]">{localCount}</span>{' '}
              {localCount === 1 ? 'nota guardada' : 'notas guardadas'} en este navegador. Puedes subirlas a tu cuenta de Google para verlas en todos tus dispositivos.
            </p>
          </div>
        </div>

        <div className="flex items-center justify-end gap-2">
          <button
            type="button"
            disabled={migrating}
            onClick={onSkip}
            className="px-4 py-2 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] rounded-lg transition-colors"
          >
            Omitir por ahora
          </button>
          <button
            type="button"
            disabled={migrating}
            onClick={onImport}
            className="px-4 py-2 text-xs font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors disabled:opacity-50"
          >
            {migrating ? 'Importando...' : 'Importar notas'}
          </button>
        </div>
      </div>
    </div>
  );
}
