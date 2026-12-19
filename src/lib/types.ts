export type AppTab = 'assistant' | 'audit' | 'blueprint' | 'settings';

export type VoiceLanguage = 'hi-IN' | 'en-IN' | 'en-US' | 'hinglish';

export type GeminiModelId = 'gemini-helium' | 'gemini-3.5-flash-lite';

export type AndroidAppId =
  | 'home'
  | 'chrome'
  | 'whatsapp'
  | 'youtube'
  | 'telegram'
  | 'instagram'
  | 'gmail'
  | 'spotify'
  | 'playstore'
  | 'files'
  | 'phone'
  | 'settings'
  | 'gallery'
  | 'camera'
  | 'maps'
  | 'calculator'
  | 'clock';

export type AllowedActionName =
  | 'open_app'
  | 'web_search'
  | 'youtube_search'
  | 'open_url'
  | 'read_screen'
  | 'click_element'
  | 'enter_text'
  | 'scroll_screen'
  | 'get_foreground_app'
  | 'summarize_page'
  | 'prepare_message';

export interface StructuredToolCall {
  id: string;
  name: AllowedActionName;
  args: Record<string, unknown>;
}

export interface ActionValidationResult {
  valid: boolean;
  action?: AllowedActionName;
  normalizedArgs?: Record<string, unknown>;
  requiresConfirmation?: boolean;
  confirmationPrompt?: string;
  requiresPermission?: 'screen_share' | 'accessibility';
  reason?: string;
}

export interface ActionExecutionRecord {
  id: string;
  name: string;
  args: Record<string, unknown>;
  status: 'executed' | 'awaiting_confirmation' | 'cancelled' | 'blocked' | 'denied';
  summary: string;
  externalUrl?: string;
  sources?: Array<{ title?: string; url: string }>;
  timestamp: string;
}

export interface ConversationMessage {
  id: string;
  role: 'user' | 'assistant' | 'system';
  text: string;
  timestamp: string;
  actions?: ActionExecutionRecord[];
  sources?: Array<{ title?: string; url: string }>;
  error?: boolean;
  language?: VoiceLanguage;
}

export interface PendingConfirmation {
  id: string;
  action: AllowedActionName;
  args: Record<string, unknown>;
  prompt: string;
  recipient?: string;
  message?: string;
  createdAt: string;
}

export interface AssistantSettings {
  model: GeminiModelId;
  language: VoiceLanguage;
  speechRate: number;
  continuousMode: boolean;
  wakeWordEnabled: boolean;
  wakeWordPhrase: string;
  wakeWordSensitivity: number;
  permissions: {
    microphone: boolean;
    screenShare: boolean;
    accessibility: boolean;
    confirmSensitiveActions: boolean;
  };
  autoSpeak: boolean;
}

export interface AccessibilityNode {
  id: string;
  label: string;
  role: 'button' | 'input' | 'link' | 'heading' | 'text' | 'list_item';
  sensitive?: boolean;
  value?: string;
  actionTarget?: AndroidAppId;
  externalUrl?: string;
  description?: string;
}

export interface VirtualDeviceState {
  activeApp: AndroidAppId;
  currentUrl: string;
  searchQuery: string;
  youtubeQuery: string;
  scrollOffset: number;
  highlightedNodeId: string | null;
  draftMessage: { recipient: string; text: string; sent: boolean } | null;
  pageSummary: string | null;
  lastActionLabel: string | null;
  showNodes: boolean;
  searchResults: Array<{ title: string; snippet: string; url: string }>;
  youtubeResults: Array<{ title: string; channel: string; duration: string; url: string }>;
  sources: Array<{ title?: string; url: string }>;
}

export interface GeminiTestResult {
  ok: boolean;
  model: string;
  latencyMs?: number;
  message: string;
  timestamp: string;
}

export interface AuditItem {
  id: string;
  category: 'voice' | 'automation' | 'auth' | 'build' | 'security';
  component: string;
  path: string;
  originalBehavior: string;
  disposition: 'preserve' | 'replace' | 'add' | 'remove';
  rvAssistantPlan: string;
  severity: 'info' | 'warning' | 'critical';
}

export interface BlueprintFile {
  id: string;
  filename: string;
  targetPath: string;
  language: 'kotlin' | 'xml' | 'gradle' | 'javascript' | 'markdown';
  phase: string;
  summary: string;
  content: string;
}

export interface TestChecklistItem {
  id: string;
  number: number;
  label: string;
  area: 'core' | 'voice' | 'automation' | 'security';
  note: string;
  status: 'untested' | 'passed' | 'blocked';
}
