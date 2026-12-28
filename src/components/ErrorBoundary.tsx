import React from 'react';

interface State {
  hasError: boolean;
  message: string;
}

export class ErrorBoundary extends React.Component<{ children: React.ReactNode }, State> {
  state: State = { hasError: false, message: '' };

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message || 'Ocurrió un error inesperado.' };
  }

  componentDidCatch(error: Error): void {
    console.error('ErrorBoundary caught:', error);
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="min-h-screen bg-[#0B0D10] text-[#F1F5F9] flex items-center justify-center p-6">
          <div className="max-w-md w-full bg-[#12161B] border border-[#232A33] rounded-xl p-6 space-y-4">
            <h1 className="text-lg font-semibold">Algo salió mal</h1>
            <p className="text-sm text-[#8B97A8] leading-relaxed">
              Tus notas locales siguen guardadas. Puedes recargar la aplicación para continuar.
            </p>
            <button
              onClick={() => window.location.reload()}
              className="px-4 py-2 text-sm font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors"
            >
              Recargar aplicación
            </button>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}
