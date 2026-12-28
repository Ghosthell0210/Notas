import { useEffect, useRef, useState } from 'react';
import { FilePlus2, MessageSquare, Send, Trash2, X } from 'lucide-react';
import type { ChatMessage, Note } from '../types';
import { streamNotesChat } from '../lib/aiClient';
import { createSafeId } from '../lib/validation';

interface AiChatDrawerProps {
  open: boolean;
  notes: Note[];
  onClose: () => void;
  onOpenNote: (id: string) => void;
  onCreateNoteFromText: (text: string) => void;
}

const SUGGESTIONS = [
  '¿Qué pendientes tengo para esta semana?',
  'Resume mis notas más importantes',
  '¿Qué ideas puedo combinar entre mis notas?',
];

export function AiChatDrawer({
  open,
  notes,
  onClose,
  onOpenNote,
  onCreateNoteFromText,
}: AiChatDrawerProps) {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [input, setInput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const scrollRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [messages, streaming]);

  if (!open) return null;

  const notesById = new Map(notes.map((n) => [n.id, n]));

  const sendMessage = async (textOverride?: string) => {
    const query = (textOverride ?? input).trim();
    if (!query || streaming) return;
    setError(null);
    setInput('');

    const userMsg: ChatMessage = {
      id: createSafeId('msg'),
      role: 'user',
      text: query,
      createdAt: new Date().toISOString(),
    };
    const assistantId = createSafeId('msg');
    const assistantMsg: ChatMessage = {
      id: assistantId,
      role: 'assistant',
      text: '',
      createdAt: new Date().toISOString(),
    };

    const historySnapshot = [...messages, userMsg];
    setMessages([...historySnapshot, assistantMsg]);
    setStreaming(true);

    try {
      await streamNotesChat({
        message: query,
        history: historySnapshot.slice(-10),
        notes,
        onDelta: (chunk) => {
          setMessages((prev) =>
            prev.map((m) => (m.id === assistantId ? { ...m, text: m.text + chunk } : m))
          );
        },
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Error al chatear con tus notas.';
      setError(msg);
      setMessages((prev) => prev.filter((m) => m.id !== assistantId || m.text.length > 0));
    } finally {
      setStreaming(false);
    }
  };

  const renderMessageWithCitations = (text: string) => {
    const parts = text.split(/(\[\[nota:[a-zA-Z0-9_-]+\]\])/g);
    return parts.map((part, idx) => {
      const match = part.match(/^\[\[nota:([a-zA-Z0-9_-]+)\]\]$/);
      if (!match) return <span key={idx}>{part}</span>;
      const targetId = match[1];
      const targetNote = notesById.get(targetId);
      if (!targetNote) return null;
      return (
        <button
          key={idx}
          type="button"
          onClick={() => {
            onOpenNote(targetId);
            onClose();
          }}
          className="inline-flex items-center px-1.5 py-0.5 mx-0.5 text-[11px] font-medium text-[#6366F1] bg-[#1E213D] hover:bg-[#272B4F] rounded transition-colors"
        >
          {targetNote.title || 'Ver nota'}
        </button>
      );
    });
  };

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/50 backdrop-blur-[1px]">
      <div className="flex-1" onClick={onClose} />
      <aside
        role="dialog"
        aria-label="Chat con todas tus notas"
        className="w-full max-w-md h-full bg-[#12161B] border-l border-[#232A33] flex flex-col"
      >
        <div className="h-14 px-4 border-b border-[#232A33] flex items-center justify-between gap-2 shrink-0">
          <div className="flex items-center gap-2 min-w-0">
            <MessageSquare className="w-4 h-4 text-[#6366F1] shrink-0" />
            <h2 className="text-sm font-semibold text-[#F1F5F9] truncate">
              Chat con tus notas
            </h2>
          </div>
          <div className="flex items-center gap-1">
            {messages.length > 0 && (
              <button
                type="button"
                onClick={() => {
                  setMessages([]);
                  setError(null);
                }}
                title="Limpiar conversación"
                aria-label="Limpiar conversación"
                className="p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
              >
                <Trash2 className="w-4 h-4" />
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              aria-label="Cerrar chat"
              className="p-1.5 text-[#8B97A8] hover:text-[#F1F5F9] rounded-md"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        <div ref={scrollRef} className="flex-1 overflow-y-auto p-4 space-y-4">
          {messages.length === 0 ? (
            <div className="py-8 space-y-5">
              <div className="space-y-2">
                <h3 className="text-base font-semibold text-[#F1F5F9]">
                  Pregunta cualquier cosa sobre tu archivo
                </h3>
                <p className="text-xs text-[#8B97A8] leading-relaxed">
                  Consulto tus {notes.filter((n) => !n.archived).length} notas activas, tareas y recordatorios para responderte con citas directas.
                </p>
              </div>
              <div className="space-y-2">
                {SUGGESTIONS.map((s) => (
                  <button
                    key={s}
                    type="button"
                    onClick={() => void sendMessage(s)}
                    className="w-full text-left px-3.5 py-2.5 text-xs text-[#B8C2D1] hover:text-[#F1F5F9] bg-[#171C22] hover:bg-[#1C222A] border border-[#232A33] rounded-lg transition-colors"
                  >
                    {s}
                  </button>
                ))}
              </div>
            </div>
          ) : (
            messages.map((msg) => (
              <div
                key={msg.id}
                className={`space-y-1.5 ${msg.role === 'user' ? 'pl-8' : 'pr-4'}`}
              >
                <div
                  className={`p-3.5 rounded-xl text-sm leading-relaxed whitespace-pre-wrap ${
                    msg.role === 'user'
                      ? 'bg-[#1E213D] text-[#F1F5F9] ml-auto'
                      : 'bg-[#171C22] border border-[#232A33] text-[#F1F5F9]'
                  }`}
                >
                  {msg.role === 'assistant'
                    ? msg.text
                      ? renderMessageWithCitations(msg.text)
                      : streaming
                      ? 'Pensando...'
                      : ''
                    : msg.text}
                </div>
                {msg.role === 'assistant' && msg.text && !streaming && (
                  <button
                    type="button"
                    onClick={() => {
                      const clean = msg.text.replace(/\[\[nota:[a-zA-Z0-9_-]+\]\]/g, '').trim();
                      onCreateNoteFromText(clean);
                      onClose();
                    }}
                    className="inline-flex items-center gap-1.5 px-1 text-[11px] text-[#8B97A8] hover:text-[#F1F5F9] transition-colors"
                  >
                    <FilePlus2 className="w-3 h-3" />
                    <span>Guardar como nota</span>
                  </button>
                )}
              </div>
            ))
          )}

          {error && (
            <div className="p-3 bg-[#171C22] border border-[#EF4444]/40 rounded-lg text-xs text-[#EF4444]">
              {error}
            </div>
          )}
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            void sendMessage();
          }}
          className="p-3 border-t border-[#232A33] flex items-center gap-2 shrink-0"
        >
          <input
            type="text"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="Pregunta sobre tus notas..."
            disabled={streaming}
            className="flex-1 px-3 py-2 text-sm bg-[#171C22] text-[#F1F5F9] placeholder:text-[#8B97A8]/70 border border-[#232A33] rounded-lg focus:outline-none focus:border-[#6366F1]"
          />
          <button
            type="submit"
            disabled={!input.trim() || streaming}
            aria-label="Enviar pregunta"
            className="p-2.5 bg-[#6366F1] hover:bg-[#7577F4] text-white rounded-lg transition-colors disabled:opacity-40"
          >
            <Send className="w-4 h-4" />
          </button>
        </form>
      </aside>
    </div>
  );
}
