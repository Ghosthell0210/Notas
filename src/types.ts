export type RepeatOption = 'none' | 'daily' | 'weekly' | 'monthly';

export interface NoteTask {
  id: string;
  text: string;
  done: boolean;
}

export interface NoteReminder {
  dueAt: string; // ISO string
  completed: boolean;
  notified: boolean;
  repeat: RepeatOption;
}

export interface Note {
  id: string;
  ownerId: string;
  title: string;
  content: string;
  originalContent?: string;
  summary?: string;
  category: string;
  tags: string[];
  tasks: NoteTask[];
  ideas: string[];
  pinned: boolean;
  archived: boolean;
  aiEnhanced: boolean;
  reminder?: NoteReminder | null;
  createdAt: string;
  updatedAt: string;
}

export interface SpellingFix {
  before: string;
  after: string;
}

export interface DetectedReminder {
  hasReminder: boolean;
  dueAt: string;
  reason: string;
}

export interface AiAnalysisResult {
  suggestedTitle: string;
  formattedContent: string;
  category: string;
  tags: string[];
  summary: string;
  tasks: string[];
  ideas: string[];
  spellingFixes: SpellingFix[];
  detectedReminder: DetectedReminder;
}

export type QuickAiAction =
  | 'fix_spelling'
  | 'structure'
  | 'summarize'
  | 'generate_ideas'
  | 'extract_tasks';

export interface QuickAiResult {
  action: QuickAiAction;
  formattedContent: string;
  summary: string;
  ideas: string[];
  tasks: string[];
  spellingFixes: SpellingFix[];
}

export interface SemanticSearchMatch {
  noteId: string;
  reason: string;
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  createdAt: string;
}

export interface UserSettings {
  ownerId: string;
  defaultCategory: string;
  browserNotifications: boolean;
  localMigrated: boolean;
  updatedAt: string;
}

export type SidebarView = 'all' | 'reminders' | 'calendar' | 'pinned' | 'archived' | 'category';
export type ListFilter = 'all' | 'reminders' | 'tasks';
