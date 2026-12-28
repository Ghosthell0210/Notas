import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { type User } from 'firebase/auth';
import { Bell, CheckCircle2, Info, X } from 'lucide-react';
import type {
  AiAnalysisResult,
  ListFilter,
  Note,
  QuickAiAction,
  SemanticSearchMatch,
  SidebarView,
} from './types';
import {
  clearAccessToken,
  googleSignIn,
  initAuth,
  signOutAccount,
} from './lib/firebase';
import {
  CalendarApiError,
  createCalendarEvent,
  noteToCalendarEventInput,
  type CalendarEvent,
} from './lib/googleCalendar';
import {
  deleteCloudNote,
  loadLocalNotes,
  loadLocalSettings,
  migrateLocalNotesToCloud,
  saveCloudNote,
  saveLocalNotes,
  saveLocalSettings,
  subscribeUserNotes,
} from './lib/storage';
import {
  analyzeNoteWithAi,
  runQuickAiAction,
  runSemanticSearch,
} from './lib/aiClient';
import {
  canUseBrowserNotifications,
  countPendingReminders,
  fireBrowserNotification,
  getNextRepeatIso,
  requestNotificationPermission,
} from './lib/reminderUtils';
import { createSafeId, sanitizeNote } from './lib/validation';
import { Sidebar } from './components/Sidebar';
import { NoteList } from './components/NoteList';
import { NoteEditor } from './components/NoteEditor';
import { AiPreviewModal, type AiPreviewSelection } from './components/AiPreviewModal';
import { RemindersView } from './components/RemindersView';
import { AiChatDrawer } from './components/AiChatDrawer';
import { MigrationModal } from './components/MigrationModal';
import {
  CalendarView,
  ConfirmSendReminderModal,
} from './components/CalendarPanel';

interface ToastMessage {
  id: string;
  text: string;
  tone: 'info' | 'ok' | 'error';
}

export default function App() {
  const [user, setUser] = useState<User | null>(null);
  const [calendarToken, setCalendarToken] = useState<string | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [authLoading, setAuthLoading] = useState(false);
  const [calendarNoteToSend, setCalendarNoteToSend] = useState<Note | null>(null);
  const [calendarSending, setCalendarSending] = useState(false);

  const initialLocalRef = useRef<Note[] | null>(null);
  if (initialLocalRef.current === null) {
    initialLocalRef.current = loadLocalNotes();
  }
  const [notes, setNotes] = useState<Note[]>(() => initialLocalRef.current || []);
  const [selectedId, setSelectedId] = useState<string | null>(
    () => initialLocalRef.current?.[0]?.id ?? null
  );
  const [mobileShowEditor, setMobileShowEditor] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const [activeView, setActiveView] = useState<SidebarView>('all');
  const [activeCategory, setActiveCategory] = useState<string | null>(null);
  const [listFilter, setListFilter] = useState<ListFilter>('all');

  const [searchQuery, setSearchQuery] = useState('');
  const [semanticMode, setSemanticMode] = useState(false);
  const [semanticLoading, setSemanticLoading] = useState(false);
  const [semanticMatches, setSemanticMatches] = useState<SemanticSearchMatch[] | null>(null);

  const [saveStatus, setSaveStatus] = useState<'saved' | 'saving' | 'error'>('saved');
  const [quickAiLoading, setQuickAiLoading] = useState<QuickAiAction | null>(null);

  const [previewOpen, setPreviewOpen] = useState(false);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [previewAnalysis, setPreviewAnalysis] = useState<AiAnalysisResult | null>(null);

  const [chatOpen, setChatOpen] = useState(false);
  const [toasts, setToasts] = useState<ToastMessage[]>([]);

  const [migrationPending, setMigrationPending] = useState<Note[] | null>(null);
  const [migrating, setMigrating] = useState(false);

  const [notificationPermission, setNotificationPermission] = useState<
    NotificationPermission | 'unsupported'
  >(() => (canUseBrowserNotifications() ? Notification.permission : 'unsupported'));

  const pendingWritesRef = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());
  const notesRef = useRef<Note[]>(notes);
  notesRef.current = notes;

  const notify = useCallback((text: string, tone: ToastMessage['tone'] = 'info') => {
    const id = createSafeId('toast');
    setToasts((prev) => [...prev.slice(-3), { id, text, tone }]);
    setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4500);
  }, []);

  // Auth listener (keeps Google Calendar access token strictly in memory)
  useEffect(() => {
    const unsub = initAuth((currentUser, accessToken) => {
      setUser(currentUser);
      setCalendarToken(accessToken);
      setAuthReady(true);
    });
    return unsub;
  }, []);

  // Sync Firestore when signed in, else load localStorage
  useEffect(() => {
    if (!authReady) return;
    if (!user) {
      const local = loadLocalNotes();
      setNotes(local);
      setSelectedId((prev) =>
        prev && local.some((n) => n.id === prev) ? prev : local[0]?.id ?? null
      );
      setMigrationPending(null);
      return;
    }

    const uid = user.uid;
    let firstSnap = true;
    const unsub = subscribeUserNotes(
      uid,
      (cloudNotes) => {
        setNotes(cloudNotes);
        setSelectedId((prev) =>
          prev && cloudNotes.some((n) => n.id === prev)
            ? prev
            : cloudNotes[0]?.id ?? null
        );
        if (firstSnap) {
          firstSnap = false;
          const settings = loadLocalSettings();
          const localNotes = loadLocalNotes();
          const cloudIds = new Set(cloudNotes.map((n) => n.id));
          const unmigrated = localNotes.filter(
            (n) => n.ownerId === 'local' && !cloudIds.has(n.id)
          );
          if (!settings.localMigrated && unmigrated.length > 0) {
            setMigrationPending(unmigrated);
          }
        }
      },
      (err) => {
        console.error(err);
        notify('No se pudo sincronizar con la nube. Revisa tus permisos o conexión.', 'error');
      }
    );

    return unsub;
  }, [authReady, user, notify]);

  // Persist local notes when offline/anonymous
  useEffect(() => {
    if (!authReady || user) return;
    saveLocalNotes(notes);
  }, [notes, authReady, user]);

  // Reminder checker (runs purely in client memory every 30s)
  useEffect(() => {
    const check = () => {
      const now = Date.now();
      for (const note of notesRef.current) {
        if (note.archived || !note.reminder || note.reminder.completed || note.reminder.notified) {
          continue;
        }
        const dueMs = new Date(note.reminder.dueAt).getTime();
        if (!Number.isNaN(dueMs) && dueMs <= now) {
          const title = note.title || 'Recordatorio';
          notify(`Recordatorio: ${title}`, 'info');
          fireBrowserNotification('Claridad Notes', title);
          const updated: Note = {
            ...note,
            reminder: { ...note.reminder, notified: true },
            updatedAt: new Date().toISOString(),
          };
          setNotes((prev) => prev.map((n) => (n.id === note.id ? updated : n)));
          if (user) {
            void saveCloudNote(user.uid, updated).catch((err) => console.error(err));
          }
        }
      }
    };
    const timer = setInterval(check, 30000);
    return () => clearInterval(timer);
  }, [notify, user]);

  // Cleanup pending debounce timers on unmount
  useEffect(() => {
    const timers = pendingWritesRef.current;
    return () => {
      timers.forEach((t) => clearTimeout(t));
      timers.clear();
    };
  }, []);

  const scheduleCloudSave = useCallback(
    (note: Note) => {
      if (!user) {
        setSaveStatus('saved');
        return;
      }
      setSaveStatus('saving');
      const existingTimer = pendingWritesRef.current.get(note.id);
      if (existingTimer) clearTimeout(existingTimer);

      const timer = setTimeout(async () => {
        pendingWritesRef.current.delete(note.id);
        try {
          await saveCloudNote(user.uid, note);
          setSaveStatus('saved');
        } catch (err) {
          console.error(err);
          setSaveStatus('error');
          notify('No se pudo guardar el cambio en la nube.', 'error');
        }
      }, 1000);

      pendingWritesRef.current.set(note.id, timer);
    },
    [user, notify]
  );

  const selectedNote = useMemo(
    () => notes.find((n) => n.id === selectedId) ?? null,
    [notes, selectedId]
  );

  const categories = useMemo(() => {
    const map = new Map<string, number>();
    for (const n of notes) {
      if (n.archived) continue;
      const cat = n.category || 'General';
      map.set(cat, (map.get(cat) || 0) + 1);
    }
    return Array.from(map.entries())
      .map(([name, count]) => ({ name, count }))
      .sort((a, b) => b.count - a.count || a.name.localeCompare(b.name, 'es'));
  }, [notes]);

  const counts = useMemo(() => {
    const rem = countPendingReminders(notes);
    return {
      all: notes.filter((n) => !n.archived).length,
      remindersPending: rem.totalPending,
      overdue: rem.overdue,
      pinned: notes.filter((n) => !n.archived && n.pinned).length,
      archived: notes.filter((n) => n.archived).length,
    };
  }, [notes]);

  const listTitle = useMemo(() => {
    if (activeView === 'pinned') return 'Fijadas';
    if (activeView === 'archived') return 'Archivo';
    if (activeView === 'category' && activeCategory) return activeCategory;
    return 'Todas las notas';
  }, [activeView, activeCategory]);

  const filteredNotes = useMemo(() => {
    let base = notes.filter((n) => {
      if (activeView === 'archived') return n.archived;
      if (n.archived) return false;
      if (activeView === 'pinned') return n.pinned;
      if (activeView === 'category' && activeCategory) {
        return n.category === activeCategory;
      }
      return true;
    });

    if (listFilter === 'reminders') {
      base = base.filter((n) => Boolean(n.reminder?.dueAt));
    } else if (listFilter === 'tasks') {
      base = base.filter((n) => n.tasks.length > 0);
    }

    const q = searchQuery.trim().toLowerCase();
    if (q) {
      if (semanticMode && semanticMatches) {
        const order = new Map(semanticMatches.map((m, i) => [m.noteId, i]));
        return base
          .filter((n) => order.has(n.id))
          .sort((a, b) => (order.get(a.id) ?? 999) - (order.get(b.id) ?? 999));
      }
      if (!semanticMode) {
        base = base.filter(
          (n) =>
            n.title.toLowerCase().includes(q) ||
            n.content.toLowerCase().includes(q) ||
            n.category.toLowerCase().includes(q) ||
            n.tags.some((t) => t.toLowerCase().includes(q)) ||
            n.tasks.some((t) => t.text.toLowerCase().includes(q))
        );
      }
    }

    return [...base].sort((a, b) => {
      if (a.pinned !== b.pinned) return a.pinned ? -1 : 1;
      return new Date(b.updatedAt).getTime() - new Date(a.updatedAt).getTime();
    });
  }, [notes, activeView, activeCategory, listFilter, searchQuery, semanticMode, semanticMatches]);

  const updateNote = useCallback(
    (noteId: string, patch: Partial<Note>, immediateCloud = false) => {
      const current = notesRef.current.find((n) => n.id === noteId);
      if (!current) return;
      const nextNote = sanitizeNote(
        { ...current, ...patch, updatedAt: new Date().toISOString() },
        user ? user.uid : 'local'
      );
      setNotes((prev) => prev.map((n) => (n.id === noteId ? nextNote : n)));
      if (immediateCloud && user) {
        const pending = pendingWritesRef.current.get(noteId);
        if (pending) {
          clearTimeout(pending);
          pendingWritesRef.current.delete(noteId);
        }
        setSaveStatus('saving');
        void saveCloudNote(user.uid, nextNote, 'update')
          .then(() => setSaveStatus('saved'))
          .catch((err) => {
            console.error(err);
            setSaveStatus('error');
          });
      } else {
        scheduleCloudSave(nextNote);
      }
    },
    [user, scheduleCloudSave]
  );

  const handleCreateNote = useCallback(
    (overrides?: Partial<Note>) => {
      const now = new Date().toISOString();
      const newNote = sanitizeNote(
        {
          id: createSafeId('note'),
          ownerId: user ? user.uid : 'local',
          title: overrides?.title ?? '',
          content: overrides?.content ?? '',
          category:
            overrides?.category ||
            (activeView === 'category' && activeCategory ? activeCategory : 'General'),
          tags: overrides?.tags ?? [],
          tasks: overrides?.tasks ?? [],
          ideas: overrides?.ideas ?? [],
          pinned: false,
          archived: false,
          aiEnhanced: false,
          reminder: overrides?.reminder ?? null,
          createdAt: now,
          updatedAt: now,
        },
        user ? user.uid : 'local'
      );

      setNotes((prev) => [newNote, ...prev]);
      setSelectedId(newNote.id);
      if (
        activeView === 'reminders' ||
        activeView === 'archived' ||
        activeView === 'calendar'
      ) {
        setActiveView('all');
        setActiveCategory(null);
      }
      setMobileShowEditor(true);
      if (user) {
        void saveCloudNote(user.uid, newNote, 'create').catch((err) => {
          console.error(err);
          notify('No se pudo crear la nota en la nube.', 'error');
        });
      }
    },
    [user, activeView, activeCategory, notify]
  );

  const handleDeleteNote = useCallback(
    async (id: string) => {
      const timer = pendingWritesRef.current.get(id);
      if (timer) {
        clearTimeout(timer);
        pendingWritesRef.current.delete(id);
      }
      const remaining = notesRef.current.filter((n) => n.id !== id);
      setNotes(remaining);
      if (selectedId === id) {
        setSelectedId(remaining[0]?.id ?? null);
      }
      setMobileShowEditor(false);
      if (user) {
        try {
          await deleteCloudNote(user.uid, id);
        } catch (err) {
          console.error(err);
          notify('No se pudo eliminar la nota en la nube.', 'error');
        }
      }
      notify('Nota eliminada.', 'info');
    },
    [selectedId, user, notify]
  );

  const handleAnalyzeWithAi = useCallback(async () => {
    if (!selectedNote || !selectedNote.content.trim()) return;
    setPreviewOpen(true);
    setPreviewLoading(true);
    setPreviewError(null);
    setPreviewAnalysis(null);

    try {
      const result = await analyzeNoteWithAi({
        title: selectedNote.title,
        content: selectedNote.content,
        existingCategories: categories.map((c) => c.name),
      });
      setPreviewAnalysis(result);
    } catch (err) {
      setPreviewError(
        err instanceof Error ? err.message : 'Error al analizar la nota con IA.'
      );
    } finally {
      setPreviewLoading(false);
    }
  }, [selectedNote, categories]);

  const handleApplyPreview = useCallback(
    (selection: AiPreviewSelection) => {
      if (!selectedNote || !previewAnalysis) return;
      const patch: Partial<Note> = { aiEnhanced: true };

      if (selection.applyTitle && previewAnalysis.suggestedTitle) {
        patch.title = previewAnalysis.suggestedTitle;
      }
      if (selection.applyContent && previewAnalysis.formattedContent) {
        if (!selectedNote.originalContent) {
          patch.originalContent = selectedNote.content;
        }
        patch.content = previewAnalysis.formattedContent;
      }
      if (selection.applyCategoryAndTags) {
        if (previewAnalysis.category) patch.category = previewAnalysis.category;
        if (previewAnalysis.tags?.length) patch.tags = previewAnalysis.tags;
      }
      if (selection.applySummary && previewAnalysis.summary) {
        patch.summary = previewAnalysis.summary;
      }
      if (selection.applyTasks && previewAnalysis.tasks?.length) {
        const existingTexts = new Set(
          selectedNote.tasks.map((t) => t.text.toLowerCase().trim())
        );
        const added = previewAnalysis.tasks
          .filter((t) => !existingTexts.has(t.toLowerCase().trim()))
          .map((t) => ({ id: createSafeId('task'), text: t, done: false }));
        patch.tasks = [...selectedNote.tasks, ...added];
      }
      if (selection.applyIdeas && previewAnalysis.ideas?.length) {
        patch.ideas = previewAnalysis.ideas;
      }
      if (selection.applyReminder && selection.reminderDueAt) {
        patch.reminder = {
          dueAt: selection.reminderDueAt,
          completed: false,
          notified: false,
          repeat: selectedNote.reminder?.repeat || 'none',
        };
      }

      updateNote(selectedNote.id, patch, true);
      setPreviewOpen(false);
      notify('Cambios de IA aplicados y guardados.', 'ok');
    },
    [selectedNote, previewAnalysis, updateNote, notify]
  );

  const handleQuickAction = useCallback(
    async (action: QuickAiAction) => {
      if (!selectedNote || !selectedNote.content.trim()) return;
      const targetId = selectedNote.id;
      const sourceTitle = selectedNote.title;
      const sourceContent = selectedNote.content;
      setQuickAiLoading(action);
      try {
        const result = await runQuickAiAction({
          action,
          title: sourceTitle,
          content: sourceContent,
        });
        const latest = notesRef.current.find((n) => n.id === targetId);
        if (!latest) return;
        const patch: Partial<Note> = { aiEnhanced: true };
        if (action === 'fix_spelling' || action === 'structure') {
          if (result.formattedContent) {
            if (!latest.originalContent) {
              patch.originalContent = latest.content;
            }
            patch.content = result.formattedContent;
          }
          notify(
            action === 'fix_spelling'
              ? 'Ortografía corregida (puedes revertir al original cuando quieras).'
              : 'Texto ordenado con claridad.',
            'ok'
          );
        } else if (action === 'summarize' && result.summary) {
          patch.summary = result.summary;
          notify('Resumen generado.', 'ok');
        } else if (action === 'generate_ideas' && result.ideas?.length) {
          patch.ideas = result.ideas;
          notify('Nuevas ideas añadidas a la nota.', 'ok');
        } else if (action === 'extract_tasks' && result.tasks?.length) {
          const existing = new Set(latest.tasks.map((t) => t.text.toLowerCase().trim()));
          const added = result.tasks
            .map((t) => t.trim())
            .filter((t) => t && !existing.has(t.toLowerCase()))
            .map((t) => ({ id: createSafeId('task'), text: t, done: false }));
          patch.tasks = [...latest.tasks, ...added];
          notify(`${added.length} tareas añadidas.`, 'ok');
        }
        updateNote(targetId, patch, true);
      } catch (err) {
        notify(
          err instanceof Error ? err.message : 'No se pudo ejecutar la acción de IA.',
          'error'
        );
      } finally {
        setQuickAiLoading(null);
      }
    },
    [selectedNote, updateNote, notify]
  );

  const handleRunSemanticSearch = useCallback(async () => {
    const q = searchQuery.trim();
    if (!q) return;
    setSemanticLoading(true);
    try {
      const matches = await runSemanticSearch(q, notes);
      setSemanticMatches(matches);
      if (matches.length === 0) {
        notify('La IA no encontró notas relacionadas con tu búsqueda.', 'info');
      }
    } catch (err) {
      notify(err instanceof Error ? err.message : 'Error en búsqueda inteligente.', 'error');
    } finally {
      setSemanticLoading(false);
    }
  }, [searchQuery, notes, notify]);

  const handleUpdateReminder = useCallback(
    (note: Note, patch: Partial<NonNullable<Note['reminder']>>) => {
      if (!note.reminder) return;
      const nextCompleted = patch.completed ?? note.reminder.completed;
      if (nextCompleted && !note.reminder.completed && note.reminder.repeat !== 'none') {
        const nextIso = getNextRepeatIso(note.reminder.dueAt, note.reminder.repeat);
        if (nextIso) {
          updateNote(
            note.id,
            {
              reminder: {
                ...note.reminder,
                dueAt: nextIso,
                completed: false,
                notified: false,
              },
            },
            true
          );
          notify('Recordatorio repetitivo reprogramado.', 'ok');
          return;
        }
      }
      updateNote(
        note.id,
        { reminder: { ...note.reminder, ...patch } },
        true
      );
    },
    [updateNote, notify]
  );

  const handleSignIn = async () => {
    setAuthLoading(true);
    try {
      const result = await googleSignIn();
      setUser(result.user);
      setCalendarToken(result.accessToken);
      notify('Sesión iniciada con Google y Google Calendar.', 'ok');
    } catch (err) {
      notify(
        err instanceof Error ? err.message : 'No se pudo iniciar sesión con Google.',
        'error'
      );
    } finally {
      setAuthLoading(false);
    }
  };

  const handleTokenExpired = useCallback(() => {
    clearAccessToken();
    setCalendarToken(null);
  }, []);

  const handleCreateNoteFromEvent = useCallback(
    (ev: CalendarEvent) => {
      const startRaw = ev.start?.dateTime || ev.start?.date;
      const parsedStart = startRaw ? new Date(startRaw) : null;
      const validDue =
        parsedStart && !Number.isNaN(parsedStart.getTime())
          ? parsedStart.toISOString()
          : null;
      const contentParts: string[] = [];
      if (ev.description?.trim()) contentParts.push(ev.description.trim());
      if (ev.location?.trim()) contentParts.push(`Ubicación: ${ev.location.trim()}`);
      handleCreateNote({
        title: ev.summary?.trim() || 'Evento de Calendar',
        content: contentParts.join('\n\n'),
        category: 'Agenda',
        reminder: validDue
          ? { dueAt: validDue, completed: false, notified: false, repeat: 'none' }
          : null,
      });
      notify('Nota creada desde el evento de Calendar.', 'ok');
    },
    [handleCreateNote, notify]
  );

  const handleConfirmSendNoteToCalendar = async () => {
    if (!calendarNoteToSend || !calendarToken) return;
    const input = noteToCalendarEventInput(calendarNoteToSend);
    if (!input) {
      setCalendarNoteToSend(null);
      return;
    }
    setCalendarSending(true);
    try {
      await createCalendarEvent(calendarToken, input, 'primary');
      setCalendarNoteToSend(null);
      notify('Recordatorio añadido a Google Calendar.', 'ok');
    } catch (err) {
      if (err instanceof CalendarApiError && err.status === 401) {
        handleTokenExpired();
      }
      notify(
        err instanceof Error ? err.message : 'No se pudo añadir el evento a Google Calendar.',
        'error'
      );
    } finally {
      setCalendarSending(false);
    }
  };

  const handleSignOut = async () => {
    try {
      await signOutAccount();
      setCalendarToken(null);
      notify('Sesión cerrada. Volviste al modo local.', 'info');
    } catch (err) {
      console.error(err);
    }
  };

  const handleImportLocal = async () => {
    if (!user || !migrationPending) return;
    setMigrating(true);
    try {
      const count = await migrateLocalNotesToCloud(user.uid, migrationPending);
      const settings = loadLocalSettings();
      saveLocalSettings({ ...settings, localMigrated: true });
      setMigrationPending(null);
      notify(`${count} notas locales importadas a tu cuenta.`, 'ok');
    } catch (err) {
      console.error(err);
      notify('Error al importar notas locales.', 'error');
    } finally {
      setMigrating(false);
    }
  };

  const handleSkipMigration = () => {
    const settings = loadLocalSettings();
    saveLocalSettings({ ...settings, localMigrated: true });
    setMigrationPending(null);
  };

  const handleRequestNotifications = async () => {
    const perm = await requestNotificationPermission();
    setNotificationPermission(perm);
    if (perm === 'granted') {
      notify('Alertas de recordatorios activadas.', 'ok');
    } else if (perm === 'denied') {
      notify('Las notificaciones están bloqueadas en el navegador.', 'info');
    }
  };

  return (
    <div className="h-screen w-screen overflow-hidden bg-[#0B0D10] text-[#F1F5F9] flex">
      <Sidebar
        activeView={activeView}
        activeCategory={activeCategory}
        categories={categories}
        counts={counts}
        user={user}
        authLoading={authLoading}
        onSelectView={(view, category) => {
          setActiveView(view);
          setActiveCategory(category ?? null);
          setMobileShowEditor(false);
        }}
        onNewNote={() => handleCreateNote()}
        onOpenChat={() => setChatOpen(true)}
        onSignIn={() => void handleSignIn()}
        onSignOut={() => void handleSignOut()}
        mobileOpen={mobileMenuOpen}
        onCloseMobile={() => setMobileMenuOpen(false)}
      />

      {activeView === 'reminders' ? (
        <RemindersView
          notes={notes}
          onOpenNote={(id) => {
            setSelectedId(id);
            setActiveView('all');
            setMobileShowEditor(true);
          }}
          onUpdateReminder={handleUpdateReminder}
          onNewReminderNote={() =>
            handleCreateNote({
              reminder: {
                dueAt: new Date(Date.now() + 3600000).toISOString(),
                completed: false,
                notified: false,
                repeat: 'none',
              },
            })
          }
          onOpenMobileMenu={() => setMobileMenuOpen(true)}
          notificationPermission={notificationPermission}
          onRequestNotifications={() => void handleRequestNotifications()}
          onSendToCalendar={(note) => setCalendarNoteToSend(note)}
        />
      ) : activeView === 'calendar' ? (
        <CalendarView
          accessToken={calendarToken}
          authLoading={authLoading}
          onConnectGoogle={() => void handleSignIn()}
          onTokenExpired={handleTokenExpired}
          onCreateNoteFromEvent={handleCreateNoteFromEvent}
          onOpenMobileMenu={() => setMobileMenuOpen(true)}
          onNotify={notify}
        />
      ) : (
        <div className="flex-1 flex min-w-0 h-full">
          <div className={`${mobileShowEditor ? 'hidden lg:flex' : 'flex'} w-full lg:w-auto h-full`}>
            <NoteList
              title={listTitle}
              notes={filteredNotes}
              selectedId={selectedId}
              searchQuery={searchQuery}
              semanticMode={semanticMode}
              semanticLoading={semanticLoading}
              semanticMatches={semanticMatches}
              listFilter={listFilter}
              onSearchChange={(q) => {
                setSearchQuery(q);
                if (!q.trim()) setSemanticMatches(null);
              }}
              onToggleSemanticMode={() => {
                setSemanticMode((prev) => !prev);
                setSemanticMatches(null);
              }}
              onRunSemanticSearch={() => void handleRunSemanticSearch()}
              onClearSearch={() => {
                setSearchQuery('');
                setSemanticMatches(null);
              }}
              onChangeFilter={setListFilter}
              onSelectNote={(id) => {
                setSelectedId(id);
                setMobileShowEditor(true);
              }}
              onNewNote={() => handleCreateNote()}
              onOpenMobileMenu={() => setMobileMenuOpen(true)}
            />
          </div>

          <div className={`${mobileShowEditor ? 'flex' : 'hidden lg:flex'} flex-1 min-w-0 h-full`}>
            <NoteEditor
              note={selectedNote}
              saveStatus={saveStatus}
              quickAiLoading={quickAiLoading}
              onChange={(patch) => {
                if (selectedNote) updateNote(selectedNote.id, patch);
              }}
              onAnalyzeWithAi={() => void handleAnalyzeWithAi()}
              onQuickAction={(action) => void handleQuickAction(action)}
              onDelete={(id) => void handleDeleteNote(id)}
              onBackMobile={() => setMobileShowEditor(false)}
              onNewNote={() => handleCreateNote()}
              onNotify={notify}
            />
          </div>
        </div>
      )}

      {previewOpen && selectedNote && (
        <AiPreviewModal
          originalTitle={selectedNote.title}
          originalContent={selectedNote.content}
          analysis={previewAnalysis}
          loading={previewLoading}
          error={previewError}
          onApply={handleApplyPreview}
          onClose={() => setPreviewOpen(false)}
        />
      )}

      <AiChatDrawer
        open={chatOpen}
        notes={notes}
        onClose={() => setChatOpen(false)}
        onOpenNote={(id) => {
          setSelectedId(id);
          setActiveView('all');
          setMobileShowEditor(true);
        }}
        onCreateNoteFromText={(text) =>
          handleCreateNote({
            title: 'Nota desde Chat IA',
            content: text,
            category: 'Ideas',
          })
        }
      />

      {migrationPending && (
        <MigrationModal
          localCount={migrationPending.length}
          migrating={migrating}
          onImport={() => void handleImportLocal()}
          onSkip={handleSkipMigration}
        />
      )}

      {calendarNoteToSend && (
        <ConfirmSendReminderModal
          note={calendarNoteToSend}
          hasToken={Boolean(calendarToken)}
          authLoading={authLoading}
          submitting={calendarSending}
          onConnectGoogle={() => void handleSignIn()}
          onConfirm={() => void handleConfirmSendNoteToCalendar()}
          onCancel={() => setCalendarNoteToSend(null)}
        />
      )}

      {/* Toast Stack */}
      <div className="fixed bottom-4 right-4 z-[60] flex flex-col gap-2 max-w-sm w-full pointer-events-none px-4 sm:px-0">
        {toasts.map((toast) => (
          <div
            key={toast.id}
            className={`pointer-events-auto flex items-start gap-2.5 px-4 py-3 rounded-xl border text-xs leading-snug bg-[#171C22] ${
              toast.tone === 'ok'
                ? 'border-[#10B981]/40 text-[#F1F5F9]'
                : toast.tone === 'error'
                ? 'border-[#EF4444]/40 text-[#F1F5F9]'
                : 'border-[#232A33] text-[#F1F5F9]'
            }`}
          >
            {toast.tone === 'ok' ? (
              <CheckCircle2 className="w-4 h-4 text-[#10B981] shrink-0" />
            ) : toast.tone === 'error' ? (
              <Bell className="w-4 h-4 text-[#EF4444] shrink-0" />
            ) : (
              <Info className="w-4 h-4 text-[#6366F1] shrink-0" />
            )}
            <span className="flex-1">{toast.text}</span>
            <button
              type="button"
              onClick={() => setToasts((prev) => prev.filter((t) => t.id !== toast.id))}
              aria-label="Cerrar aviso"
              className="text-[#8B97A8] hover:text-[#F1F5F9]"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        ))}
      </div>
    </div>
  );
}
