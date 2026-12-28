import {
  Archive,
  Bell,
  Calendar,
  FileText,
  Folder,
  LogIn,
  LogOut,
  MessageSquare,
  Pin,
  Plus,
  X,
} from 'lucide-react';
import type { User } from 'firebase/auth';
import type { SidebarView } from '../types';

interface SidebarProps {
  activeView: SidebarView;
  activeCategory: string | null;
  categories: { name: string; count: number }[];
  counts: {
    all: number;
    remindersPending: number;
    overdue: number;
    pinned: number;
    archived: number;
  };
  user: User | null;
  authLoading: boolean;
  onSelectView: (view: SidebarView, category?: string) => void;
  onNewNote: () => void;
  onOpenChat: () => void;
  onSignIn: () => void;
  onSignOut: () => void;
  mobileOpen: boolean;
  onCloseMobile: () => void;
}

export function Sidebar({
  activeView,
  activeCategory,
  categories,
  counts,
  user,
  authLoading,
  onSelectView,
  onNewNote,
  onOpenChat,
  onSignIn,
  onSignOut,
  mobileOpen,
  onCloseMobile,
}: SidebarProps) {
  const navItemClass = (active: boolean) =>
    `w-full flex items-center justify-between gap-2 px-3 py-2 text-sm rounded-lg transition-colors whitespace-nowrap shrink-0 ${
      active
        ? 'bg-[#171C22] text-[#F1F5F9] font-medium'
        : 'text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22]/60'
    }`;

  const content = (
    <aside className="h-full w-[248px] bg-[#12161B] border-r border-[#232A33] flex flex-col justify-between select-none">
      <div className="flex flex-col min-h-0 flex-1">
        {/* Brand */}
        <div className="h-14 px-4 border-b border-[#232A33] flex items-center justify-between shrink-0">
          <span className="font-display text-base font-semibold tracking-tight text-[#F1F5F9] whitespace-nowrap">
            Claridad
          </span>
          <button
            type="button"
            onClick={onCloseMobile}
            aria-label="Cerrar menú"
            className="lg:hidden p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Primary actions */}
        <div className="p-3 space-y-2 shrink-0">
          <button
            type="button"
            onClick={() => {
              onNewNote();
              onCloseMobile();
            }}
            className="w-full flex items-center justify-center gap-2 px-4 py-2 text-sm font-medium bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors whitespace-nowrap"
          >
            <Plus className="w-4 h-4 shrink-0" />
            <span>Nueva nota</span>
          </button>
          <button
            type="button"
            onClick={() => {
              onOpenChat();
              onCloseMobile();
            }}
            className="w-full flex items-center justify-center gap-2 px-3 py-2 text-sm font-medium text-[#B8C2D1] hover:text-[#F1F5F9] bg-[#171C22] hover:bg-[#1C222A] border border-[#232A33] rounded-lg transition-colors whitespace-nowrap"
          >
            <MessageSquare className="w-4 h-4 shrink-0" />
            <span>Chat con notas</span>
          </button>
        </div>

        {/* Navigation */}
        <div className="px-3 py-2 overflow-y-auto flex-1 space-y-6">
          <nav className="space-y-0.5" aria-label="Vistas principales">
            <button
              type="button"
              onClick={() => {
                onSelectView('all');
                onCloseMobile();
              }}
              className={navItemClass(activeView === 'all')}
            >
              <span className="flex items-center gap-2.5 truncate">
                <FileText className="w-4 h-4 shrink-0 opacity-80" />
                <span>Todas</span>
              </span>
              <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                {counts.all}
              </span>
            </button>

            <button
              type="button"
              onClick={() => {
                onSelectView('reminders');
                onCloseMobile();
              }}
              className={navItemClass(activeView === 'reminders')}
            >
              <span className="flex items-center gap-2.5 truncate">
                <Bell className="w-4 h-4 shrink-0 opacity-80" />
                <span>Recordatorios</span>
              </span>
              <span
                className={`font-mono text-xs tabular-nums ${
                  counts.overdue > 0 ? 'text-[#EF4444]' : 'text-[#8B97A8]'
                }`}
              >
                {counts.remindersPending}
              </span>
            </button>

            <button
              type="button"
              onClick={() => {
                onSelectView('calendar');
                onCloseMobile();
              }}
              className={navItemClass(activeView === 'calendar')}
            >
              <span className="flex items-center gap-2.5 truncate">
                <Calendar className="w-4 h-4 shrink-0 opacity-80" />
                <span>Google Calendar</span>
              </span>
            </button>

            <button
              type="button"
              onClick={() => {
                onSelectView('pinned');
                onCloseMobile();
              }}
              className={navItemClass(activeView === 'pinned')}
            >
              <span className="flex items-center gap-2.5 truncate">
                <Pin className="w-4 h-4 shrink-0 opacity-80" />
                <span>Fijadas</span>
              </span>
              <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                {counts.pinned}
              </span>
            </button>

            <button
              type="button"
              onClick={() => {
                onSelectView('archived');
                onCloseMobile();
              }}
              className={navItemClass(activeView === 'archived')}
            >
              <span className="flex items-center gap-2.5 truncate">
                <Archive className="w-4 h-4 shrink-0 opacity-80" />
                <span>Archivo</span>
              </span>
              <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                {counts.archived}
              </span>
            </button>
          </nav>

          {/* Dynamic categories */}
          <div>
            <div className="px-3 mb-2 text-xs font-medium text-[#8B97A8]">
              Categorías
            </div>
            {categories.length === 0 ? (
              <p className="px-3 text-xs text-[#8B97A8]/70">
                Sin categorías todavía
              </p>
            ) : (
              <div className="space-y-0.5">
                {categories.map((cat) => (
                  <button
                    key={cat.name}
                    type="button"
                    onClick={() => {
                      onSelectView('category', cat.name);
                      onCloseMobile();
                    }}
                    className={navItemClass(
                      activeView === 'category' && activeCategory === cat.name
                    )}
                  >
                    <span className="flex items-center gap-2.5 min-w-0">
                      <Folder className="w-3.5 h-3.5 shrink-0 opacity-70" />
                      <span className="truncate">{cat.name}</span>
                    </span>
                    <span className="font-mono text-xs tabular-nums text-[#8B97A8]">
                      {cat.count}
                    </span>
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Account / Storage */}
      <div className="p-3 border-t border-[#232A33] shrink-0">
        {user ? (
          <div className="space-y-2">
            <div className="px-2 flex items-center gap-2.5 min-w-0">
              {user.photoURL ? (
                <img
                  src={user.photoURL}
                  alt={user.displayName || 'Usuario'}
                  referrerPolicy="no-referrer"
                  className="w-7 h-7 rounded-full object-cover shrink-0 border border-[#232A33]"
                />
              ) : (
                <div className="w-7 h-7 rounded-full bg-[#1E213D] text-[#F1F5F9] text-xs font-semibold flex items-center justify-center shrink-0">
                  {(user.displayName || user.email || 'U').slice(0, 1).toUpperCase()}
                </div>
              )}
              <div className="min-w-0 flex-1">
                <p className="text-xs font-medium text-[#F1F5F9] truncate">
                  {user.displayName || 'Cuenta Google'}
                </p>
                <p className="text-[11px] text-[#8B97A8] truncate">
                  Sincronizado en la nube
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={onSignOut}
              className="w-full flex items-center justify-center gap-2 px-3 py-1.5 text-xs font-medium text-[#8B97A8] hover:text-[#F1F5F9] hover:bg-[#171C22] rounded-lg transition-colors whitespace-nowrap"
            >
              <LogOut className="w-3.5 h-3.5" />
              <span>Cerrar sesión</span>
            </button>
          </div>
        ) : (
          <div className="space-y-2">
            <p className="px-2 text-[11px] text-[#8B97A8] leading-snug">
              Guardado local activo. Conecta Google para sincronizar tus notas.
            </p>
            <button
              type="button"
              disabled={authLoading}
              onClick={onSignIn}
              className="w-full flex items-center justify-center gap-2 px-3 py-2 text-xs font-medium text-[#F1F5F9] bg-[#171C22] hover:bg-[#1C222A] border border-[#232A33] rounded-lg transition-colors disabled:opacity-50 whitespace-nowrap"
            >
              <LogIn className="w-3.5 h-3.5 shrink-0" />
              <span>{authLoading ? 'Conectando...' : 'Entrar con Google'}</span>
            </button>
          </div>
        )}
      </div>
    </aside>
  );

  return (
    <>
      {/* Desktop sidebar */}
      <div className="hidden lg:block h-full shrink-0">{content}</div>
      {/* Mobile drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-50 lg:hidden flex">
          <div
            className="fixed inset-0 bg-black/60 backdrop-blur-[1px]"
            onClick={onCloseMobile}
          />
          <div className="relative z-10 h-full">{content}</div>
        </div>
      )}
    </>
  );
}
