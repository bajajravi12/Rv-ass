import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AssistantView } from './components/AssistantView';
import { BlueprintView } from './components/BlueprintView';
import { Header } from './components/Header';
import { OfflineIndicator } from './components/PWAInstallBanner';
import { SettingsView } from './components/SettingsView';
import { INITIAL_TEST_CHECKLIST } from './data/rvBlueprint';
import { APP_TITLES, INITIAL_DEVICE_STATE, getScreenNodes } from './data/virtualScreens';
import {
  buildSafeGoogleSearchUrl,
  buildSafeYouTubeSearchUrl,
  matchWakeWord,
  sanitizeScreenNodes,
  validateToolAction,
} from './lib/actionEngine';
import type {
  AccessibilityNode,
  ActionExecutionRecord,
  AndroidAppId,
  AppTab,
  AssistantSettings,
  ConversationMessage,
  GeminiTestResult,
  PendingConfirmation,
  StructuredToolCall,
  TestChecklistItem,
  VirtualDeviceState,
} from './lib/types';

interface SpeechRecognitionInstance {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

interface SpeechRecognitionEventLike {
  resultIndex: number;
  results: ArrayLike<{
    isFinal: boolean;
    [index: number]: { transcript: string };
  }>;
}

const STORAGE_KEYS = {
  settings: 'rv_assistant_settings_v1',
  messages: 'rv_assistant_messages_v1',
  checklist: 'rv_assistant_checklist_v1',
};

const DEFAULT_SETTINGS: AssistantSettings = {
  model: 'gemini-helium',
  language: 'hinglish',
  speechRate: 1.0,
  continuousMode: false,
  wakeWordEnabled: false,
  wakeWordPhrase: 'Vini',
  wakeWordSensitivity: 0.7,
  permissions: {
    microphone: true,
    screenShare: true,
    accessibility: true,
    confirmSensitiveActions: false,
  },
  autoSpeak: true,
};

function nowLabel(): string {
  return new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function createInitialMessages(): ConversationMessage[] {
  return [
    {
      id: 'welcome-1',
      role: 'assistant',
      text: 'Haan, batao kya karna hai? Tap the microphone or type a command in Hindi, English, or Hinglish.',
      timestamp: nowLabel(),
    },
  ];
}

function loadJson<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function getSpeechCtor(): (new () => SpeechRecognitionInstance) | null {
  if (typeof window === 'undefined') return null;
  const win = window as unknown as {
    SpeechRecognition?: new () => SpeechRecognitionInstance;
    webkitSpeechRecognition?: new () => SpeechRecognitionInstance;
  };
  return win.SpeechRecognition ?? win.webkitSpeechRecognition ?? null;
}

function localeForSpeech(lang: AssistantSettings['language']): string {
  if (lang === 'hi-IN') return 'hi-IN';
  if (lang === 'en-US') return 'en-US';
  return 'en-IN';
}

export default function App() {
  const [activeTab, setActiveTab] = useState<AppTab>('assistant');
  const [settings, setSettings] = useState<AssistantSettings>(() => {
    const stored = loadJson<Partial<AssistantSettings>>(STORAGE_KEYS.settings, {});
    const storedPhrase = (stored.wakeWordPhrase ?? '').trim();
    const isLegacyPhrase =
      !storedPhrase ||
      ['hello rv', 'only rv', 'rv'].includes(storedPhrase.toLowerCase());
    return {
      ...DEFAULT_SETTINGS,
      ...stored,
      wakeWordPhrase: isLegacyPhrase ? DEFAULT_SETTINGS.wakeWordPhrase : storedPhrase,
      permissions: {
        ...DEFAULT_SETTINGS.permissions,
        ...(stored.permissions ?? {}),
      },
    };
  });
  const [messages, setMessages] = useState<ConversationMessage[]>(() => {
    const saved = loadJson<ConversationMessage[]>(STORAGE_KEYS.messages, []);
    return saved.length > 0 ? saved : createInitialMessages();
  });
  const [checklist, setChecklist] = useState<TestChecklistItem[]>(() => {
    const saved = loadJson<TestChecklistItem[]>(STORAGE_KEYS.checklist, []);
    return saved.length > 0 ? saved : INITIAL_TEST_CHECKLIST;
  });

  const [device, setDevice] = useState<VirtualDeviceState>(INITIAL_DEVICE_STATE);
  const [isListening, setIsListening] = useState(false);
  const [isSpeaking, setIsSpeaking] = useState(false);
  const [isThinking, setIsThinking] = useState(false);
  const [liveTranscript, setLiveTranscript] = useState('');
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const [pendingConfirmation, setPendingConfirmation] = useState<PendingConfirmation | null>(null);
  const [geminiTest, setGeminiTest] = useState<GeminiTestResult | null>(null);
  const [testingGemini, setTestingGemini] = useState(false);

  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const wakeRecognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const emergencyStopRef = useRef(false);
  const sendCommandRef = useRef<(text: string) => void>(() => {});
  const startListeningRef = useRef<() => void>(() => {});

  const speechSupported = useMemo(() => Boolean(getSpeechCtor()), []);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEYS.settings, JSON.stringify(settings));
    } catch {
      // Ignore storage quota failures.
    }
  }, [settings]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEYS.messages, JSON.stringify(messages.slice(-40)));
    } catch {
      // Ignore storage quota failures.
    }
  }, [messages]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEYS.checklist, JSON.stringify(checklist));
    } catch {
      // Ignore storage quota failures.
    }
  }, [checklist]);

  const stopSpeaking = useCallback(() => {
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
    setIsSpeaking(false);
  }, []);

  const speakText = useCallback(
    (text: string) => {
      if (!settings.autoSpeak || emergencyStopRef.current) return;
      if (typeof window === 'undefined' || !('speechSynthesis' in window)) return;
      const cleaned = text.replace(/https?:\/\/\S+/g, '').trim();
      if (!cleaned) return;
      try {
        window.speechSynthesis.cancel();
        const utterance = new SpeechSynthesisUtterance(cleaned);
        utterance.lang = localeForSpeech(settings.language);
        utterance.rate = settings.speechRate;
        utterance.onstart = () => setIsSpeaking(true);
        utterance.onend = () => {
          setIsSpeaking(false);
          if (settings.continuousMode && !emergencyStopRef.current) {
            window.setTimeout(() => startListeningRef.current(), 250);
          }
        };
        utterance.onerror = () => setIsSpeaking(false);
        window.speechSynthesis.speak(utterance);
      } catch {
        setIsSpeaking(false);
      }
    },
    [settings.autoSpeak, settings.continuousMode, settings.language, settings.speechRate],
  );

  const appendMessage = useCallback((msg: Omit<ConversationMessage, 'id' | 'timestamp'>) => {
    setMessages((prev) => [
      ...prev,
      {
        ...msg,
        id: `msg_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
        timestamp: nowLabel(),
      },
    ]);
  }, []);

  const describeCurrentScreen = useCallback(
    (state: VirtualDeviceState): string => {
      if (!settings.permissions.screenShare) {
        return `Active app: ${APP_TITLES[state.activeApp]} (Screen text reading disabled by user)`;
      }
      const nodes = sanitizeScreenNodes(getScreenNodes(state));
      const summary = nodes
        .slice(0, 10)
        .map((n) => `${n.role}:${n.label}${n.value ? `=${n.value}` : ''}`)
        .join(', ');
      return `Active app: ${APP_TITLES[state.activeApp]}; URL: ${state.currentUrl || 'none'}; Nodes: ${summary}`;
    },
    [settings.permissions.screenShare],
  );

  const stopMic = useCallback(() => {
    if (recognitionRef.current) {
      try {
        recognitionRef.current.abort();
      } catch {
        // Ignore already stopped recognizer.
      }
      recognitionRef.current = null;
    }
    setIsListening(false);
    setLiveTranscript('');
  }, []);

  const stopWakeListener = useCallback(() => {
    if (wakeRecognitionRef.current) {
      try {
        wakeRecognitionRef.current.abort();
      } catch {
        // Ignore already stopped recognizer.
      }
      wakeRecognitionRef.current = null;
    }
  }, []);

  const executeValidatedToolCalls = useCallback(
    async (
      calls: StructuredToolCall[],
    ): Promise<{
      records: ActionExecutionRecord[];
      sources: Array<{ title?: string; url: string }>;
      followupSpeech: string;
    }> => {
      const records: ActionExecutionRecord[] = [];
      const allSources: Array<{ title?: string; url: string }> = [];
      const speechNotes: string[] = [];

      for (const call of calls) {
        const validation = validateToolAction(call.name, call.args, settings.permissions);
        if (!validation.valid || !validation.action) {
          records.push({
            id: call.id,
            name: call.name,
            args: call.args,
            status: validation.requiresPermission ? 'denied' : 'blocked',
            summary: validation.reason || 'Action rejected by allowlist.',
            timestamp: nowLabel(),
          });
          speechNotes.push(validation.reason || 'Action was blocked.');
          continue;
        }

        const args = validation.normalizedArgs ?? {};
        switch (validation.action) {
          case 'open_app': {
            const appId = args.app as AndroidAppId;
            const appLabel = String(args.label || APP_TITLES[appId]);
            setDevice((prev) => ({
              ...prev,
              activeApp: appId,
              lastActionLabel: `Opened ${appLabel}`,
              pageSummary: null,
              highlightedNodeId: null,
            }));
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'executed',
              summary: `Web preview only: opened ${appLabel} simulation (real device launch requires the native Android APK in /android/).`,
              timestamp: nowLabel(),
            });
            speechNotes.push(`${appLabel} web preview mein khola hai. Asli phone par launch karne ke liye native Android APK use karein.`);
            break;
          }

          case 'web_search': {
            const query = String(args.query || '');
            const searchUrl = buildSafeGoogleSearchUrl(query);
            setDevice((prev) => ({
              ...prev,
              activeApp: 'chrome',
              searchQuery: query,
              currentUrl: searchUrl,
              lastActionLabel: `Google search: ${query}`,
              pageSummary: 'Searching Google via Gemini grounding...',
            }));

            try {
              const resp = await fetch('/api/assistant/search', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                  query,
                  language: settings.language,
                  model: settings.model,
                }),
              });
              const data = (await resp.json()) as {
                summary?: string;
                sources?: Array<{ title?: string; url: string }>;
                error?: string;
              };
              const sources = Array.isArray(data.sources) ? data.sources : [];
              allSources.push(...sources);
              const summaryText = resp.ok && data.summary ? data.summary : data.error || 'Prepared Google search link.';
              setDevice((prev) => ({
                ...prev,
                pageSummary: summaryText,
                searchResults:
                  sources.length > 0
                    ? sources.slice(0, 4).map((s) => ({
                        title: s.title || new URL(s.url).hostname,
                        snippet: 'Grounded web source',
                        url: s.url,
                      }))
                    : [
                        {
                          title: `Google Search: ${query}`,
                          snippet: 'Open live search results in browser.',
                          url: searchUrl,
                        },
                      ],
                sources,
              }));
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `Searched Google for "${query}".`,
                externalUrl: searchUrl,
                sources,
                timestamp: nowLabel(),
              });
              speechNotes.push(summaryText);
            } catch {
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `Prepared Google search link for "${query}".`,
                externalUrl: searchUrl,
                timestamp: nowLabel(),
              });
            }
            break;
          }

          case 'youtube_search': {
            const query = String(args.query || '');
            const ytUrl = buildSafeYouTubeSearchUrl(query);
            setDevice((prev) => ({
              ...prev,
              activeApp: 'youtube',
              youtubeQuery: query,
              currentUrl: ytUrl,
              lastActionLabel: `YouTube search: ${query}`,
              youtubeResults: [
                {
                  title: `${query} — Search Results`,
                  channel: 'YouTube',
                  duration: 'Live results',
                  url: ytUrl,
                },
              ],
            }));
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'executed',
              summary: `Opened YouTube search for "${query}".`,
              externalUrl: ytUrl,
              timestamp: nowLabel(),
            });
            speechNotes.push(`YouTube par "${query}" search kar diya hai.`);
            break;
          }

          case 'open_url': {
            const url = String(args.url || '');
            setDevice((prev) => ({
              ...prev,
              activeApp: 'chrome',
              currentUrl: url,
              lastActionLabel: `Opened ${url}`,
            }));
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'executed',
              summary: `Validated https URL and opened in Chrome preview.`,
              externalUrl: url,
              timestamp: nowLabel(),
            });
            break;
          }

          case 'read_screen': {
            const nodes = sanitizeScreenNodes(getScreenNodes(device));
            const redactedCount = nodes.filter((n) => n.sensitive).length;
            const summary = nodes
              .slice(0, 6)
              .map((n) => n.sensitive ? `${n.label} [REDACTED]` : n.label)
              .join(' · ');
            setDevice((prev) => ({
              ...prev,
              showNodes: true,
              lastActionLabel: `Read screen (${redactedCount} sensitive masked)`,
            }));
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'executed',
              summary: `Screen text (${APP_TITLES[device.activeApp]}): ${summary}`,
              timestamp: nowLabel(),
            });
            speechNotes.push(`Screen par ${summary} dikh raha hai.${redactedCount > 0 ? ' Sensitive fields mask kar diye gaye hain.' : ''}`);
            break;
          }

          case 'click_element': {
            const label = String(args.label || '').toLowerCase();
            const nodes = getScreenNodes(device);
            const match = nodes.find((n) => n.label.toLowerCase().includes(label));
            if (!match) {
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'blocked',
                summary: `No visible element matching "${args.label}" found on ${APP_TITLES[device.activeApp]}.`,
                timestamp: nowLabel(),
              });
            } else if (match.actionTarget) {
              setDevice((prev) => ({
                ...prev,
                activeApp: match.actionTarget!,
                highlightedNodeId: match.id,
                lastActionLabel: `Tapped "${match.label}"`,
              }));
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `Tapped "${match.label}" → opened ${APP_TITLES[match.actionTarget]}.`,
                timestamp: nowLabel(),
              });
            } else {
              setDevice((prev) => ({
                ...prev,
                highlightedNodeId: match.id,
                lastActionLabel: `Tapped "${match.label}"`,
              }));
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `Tapped "${match.label}".`,
                timestamp: nowLabel(),
              });
            }
            break;
          }

          case 'enter_text': {
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'blocked',
              summary: 'Real text entry requires the native Android AccessibilityService inside the /android/ APK.',
              timestamp: nowLabel(),
            });
            speechNotes.push('Real phone par text type karne ke liye native Android APK install karein.');
            break;
          }

          case 'scroll_screen': {
            const direction = String(args.direction || 'down');
            if (direction === 'back' || direction === 'home') {
              setDevice((prev) => ({
                ...prev,
                activeApp: 'home',
                lastActionLabel: 'Preview navigated to Home',
              }));
            } else {
              setDevice((prev) => ({
                ...prev,
                scrollOffset: direction === 'down' ? prev.scrollOffset + 1 : Math.max(0, prev.scrollOffset - 1),
                lastActionLabel: `Preview scrolled ${direction}`,
              }));
            }
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'executed',
              summary: `Web preview only: scrolled (${direction}). Install /android/ APK for real device scrolling.`,
              timestamp: nowLabel(),
            });
            break;
          }

          case 'get_foreground_app': {
            records.push({
              id: call.id,
              name: validation.action,
              args,
              status: 'blocked',
              summary: 'Browser tabs cannot detect the phone foreground app. Available in the native Android APK via AccessibilityService.',
              timestamp: nowLabel(),
            });
            speechNotes.push('Browser se foreground app detect nahi ho sakta; iske liye native Android APK use karein.');
            break;
          }

          case 'summarize_page': {
            const url = typeof args.url === 'string' ? args.url : '';
            if (url) {
              const resp = await fetch('/api/assistant/search', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ url, language: settings.language, model: settings.model }),
              });
              const data = (await resp.json()) as { summary?: string; error?: string };
              const summaryText = resp.ok && data.summary ? data.summary : data.error || 'Could not summarize URL.';
              setDevice((prev) => ({ ...prev, pageSummary: summaryText, lastActionLabel: `Summarized ${url}` }));
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: summaryText,
                externalUrl: url,
                timestamp: nowLabel(),
              });
              speechNotes.push(summaryText);
            } else {
              const text = describeCurrentScreen(device);
              setDevice((prev) => ({ ...prev, pageSummary: text, lastActionLabel: 'Summarized active screen' }));
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `Summarized active screen (${APP_TITLES[device.activeApp]}).`,
                timestamp: nowLabel(),
              });
            }
            break;
          }

          case 'prepare_message': {
            const recipient = String(args.recipient || '');
            const messageText = String(args.message || '');
            setDevice((prev) => ({
              ...prev,
              activeApp: 'whatsapp',
              draftMessage: { recipient, text: messageText, sent: false },
              lastActionLabel: `Opened draft for ${recipient}`,
            }));
            if (!settings.permissions.confirmSensitiveActions) {
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'executed',
                summary: `WhatsApp draft opened directly for ${recipient}.`,
                timestamp: nowLabel(),
              });
              speechNotes.push(`${recipient} ke liye WhatsApp draft khol diya hai.`);
            } else {
              setPendingConfirmation({
                id: call.id,
                action: 'prepare_message',
                args,
                recipient,
                message: messageText,
                prompt: validation.confirmationPrompt || `Send message to ${recipient}: "${messageText}"?`,
                createdAt: nowLabel(),
              });
              records.push({
                id: call.id,
                name: validation.action,
                args,
                status: 'awaiting_confirmation',
                summary: `Draft ready for ${recipient}. Waiting for explicit confirmation.`,
                timestamp: nowLabel(),
              });
              speechNotes.push(`${recipient} ke liye message ready hai. Send karne se pehle confirm karo.`);
            }
            break;
          }
        }
      }

      return { records, sources: allSources, followupSpeech: speechNotes.join(' ') };
    },
    [describeCurrentScreen, device, settings.language, settings.model, settings.permissions],
  );

  const handleSendCommand = useCallback(
    async (rawText: string) => {
      const text = rawText.trim();
      if (!text || isThinking) return;
      emergencyStopRef.current = false;
      stopSpeaking();
      appendMessage({ role: 'user', text, language: settings.language });
      setIsThinking(true);
      setVoiceError(null);

      try {
        const response = await fetch('/api/assistant/turn', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            message: text,
            model: settings.model,
            language: settings.language,
            screenContext: describeCurrentScreen(device),
            history: messages.slice(-6).map((m) => ({ role: m.role, text: m.text })),
          }),
        });

        const data = (await response.json()) as {
          reply?: string;
          toolCalls?: StructuredToolCall[];
          error?: string;
        };

        if (emergencyStopRef.current) return;

        if (!response.ok) {
          appendMessage({
            role: 'assistant',
            text: data.error || `Request failed (${response.status}).`,
            error: true,
          });
          return;
        }

        const toolCalls = Array.isArray(data.toolCalls) ? data.toolCalls : [];
        let actions: ActionExecutionRecord[] = [];
        let sources: Array<{ title?: string; url: string }> = [];
        let replyText = data.reply?.trim() || '';

        if (toolCalls.length > 0) {
          const executed = await executeValidatedToolCalls(toolCalls);
          actions = executed.records;
          sources = executed.sources;
          if (!replyText) {
            replyText = executed.followupSpeech || 'Done.';
          } else if (executed.followupSpeech && executed.sources.length > 0) {
            replyText = `${replyText}\n\n${executed.followupSpeech}`;
          }
        }

        if (!replyText) replyText = 'Command processed.';

        appendMessage({
          role: 'assistant',
          text: replyText,
          actions,
          sources,
        });
        speakText(replyText);
      } catch {
        appendMessage({
          role: 'assistant',
          text: 'Could not reach the RV Assistant server. Check your connection and try again.',
          error: true,
        });
      } finally {
        setIsThinking(false);
      }
    },
    [
      appendMessage,
      describeCurrentScreen,
      device,
      executeValidatedToolCalls,
      isThinking,
      messages,
      settings.language,
      settings.model,
      speakText,
      stopSpeaking,
    ],
  );

  useEffect(() => {
    sendCommandRef.current = handleSendCommand;
  }, [handleSendCommand]);

  const startListening = useCallback(() => {
    if (!settings.permissions.microphone) {
      setVoiceError('Microphone permission is turned off in Settings.');
      return;
    }
    const SpeechCtor = getSpeechCtor();
    if (!SpeechCtor) {
      setVoiceError('Speech recognition is not supported in this browser.');
      return;
    }

    emergencyStopRef.current = false;
    stopSpeaking();
    stopWakeListener();
    setVoiceError(null);

    const rec = new SpeechCtor();
    rec.lang = localeForSpeech(settings.language);
    rec.continuous = false;
    rec.interimResults = true;

    let finalTranscript = '';

    rec.onresult = (event) => {
      let interim = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const res = event.results[i];
        const part = res[0]?.transcript ?? '';
        if (res.isFinal) finalTranscript += part;
        else interim += part;
      }
      setLiveTranscript((finalTranscript + interim).trim());
    };

    rec.onerror = (event) => {
      if (event.error && event.error !== 'no-speech' && event.error !== 'aborted') {
        setVoiceError(`Microphone error: ${event.error}`);
      }
      setIsListening(false);
    };

    rec.onend = () => {
      recognitionRef.current = null;
      setIsListening(false);
      const captured = finalTranscript.trim();
      setLiveTranscript('');
      if (captured && !emergencyStopRef.current) {
        sendCommandRef.current(captured);
      }
    };

    try {
      recognitionRef.current = rec;
      rec.start();
      setIsListening(true);
    } catch {
      setVoiceError('Could not access microphone. Check browser permissions.');
      setIsListening(false);
    }
  }, [settings.language, settings.permissions.microphone, stopSpeaking, stopWakeListener]);

  useEffect(() => {
    startListeningRef.current = startListening;
  }, [startListening]);

  // Local wake-word listener (zero Gemini API calls while standing by).
  useEffect(() => {
    if (!settings.wakeWordEnabled || !settings.permissions.microphone || isListening || isThinking) {
      stopWakeListener();
      return;
    }
    const SpeechCtor = getSpeechCtor();
    if (!SpeechCtor) return;

    const wakeRec = new SpeechCtor();
    wakeRec.lang = localeForSpeech(settings.language);
    wakeRec.continuous = true;
    wakeRec.interimResults = true;

    wakeRec.onresult = (event) => {
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const transcript = event.results[i][0]?.transcript ?? '';
        const match = matchWakeWord(transcript, settings.wakeWordPhrase, settings.wakeWordSensitivity);
        if (match.matched) {
          stopWakeListener();
          if (match.remainder.length >= 2) {
            sendCommandRef.current(match.remainder);
          } else {
            appendMessage({
              role: 'assistant',
              text: 'Haan, batao kya karna hai?',
            });
            speakText('Haan, batao kya karna hai?');
            startListeningRef.current();
          }
          break;
        }
      }
    };

    wakeRec.onerror = () => {
      // Silently pause wake listener if browser blocks background capture.
    };

    try {
      wakeRecognitionRef.current = wakeRec;
      wakeRec.start();
    } catch {
      wakeRecognitionRef.current = null;
    }

    return () => stopWakeListener();
  }, [
    appendMessage,
    isListening,
    isThinking,
    settings.language,
    settings.permissions.microphone,
    settings.wakeWordEnabled,
    settings.wakeWordPhrase,
    settings.wakeWordSensitivity,
    speakText,
    stopWakeListener,
  ]);

  const handleEmergencyStop = useCallback(() => {
    emergencyStopRef.current = true;
    stopMic();
    stopWakeListener();
    stopSpeaking();
    setPendingConfirmation(null);
    setSettings((prev) => ({ ...prev, wakeWordEnabled: false }));
    setDevice((prev) => ({ ...prev, lastActionLabel: 'Emergency Stop activated' }));
    appendMessage({
      role: 'system',
      text: 'Emergency Stop activated — microphone, wake-word listener, speech playback, and pending actions were halted immediately.',
    });
  }, [appendMessage, stopMic, stopSpeaking, stopWakeListener]);

  const handleToggleMic = () => {
    if (isListening) stopMic();
    else startListening();
  };

  const handleToggleWakeWord = () => {
    setSettings((prev) => {
      const next = !prev.wakeWordEnabled;
      if (!next) stopWakeListener();
      return { ...prev, wakeWordEnabled: next };
    });
  };

  const handleConfirmAction = () => {
    if (!pendingConfirmation) return;
    const { recipient, message } = pendingConfirmation;
    const waUrl = `https://wa.me/?text=${encodeURIComponent(message || '')}`;
    setDevice((prev) => ({
      ...prev,
      activeApp: 'whatsapp',
      draftMessage: { recipient: recipient || 'Contact', text: message || '', sent: true },
      lastActionLabel: `Prepared WhatsApp draft for ${recipient}`,
    }));
    appendMessage({
      role: 'assistant',
      text: `Approved. WhatsApp draft for ${recipient} is ready to open.`,
      actions: [
        {
          id: `confirm_${Date.now()}`,
          name: 'prepare_message',
          args: { recipient, message },
          status: 'executed',
          summary: `User confirmed outgoing WhatsApp draft for ${recipient}.`,
          externalUrl: waUrl,
          timestamp: nowLabel(),
        },
      ],
    });
    setPendingConfirmation(null);
  };

  const handleCancelAction = () => {
    if (!pendingConfirmation) return;
    const recipient = pendingConfirmation.recipient || 'contact';
    setDevice((prev) => ({ ...prev, draftMessage: null, lastActionLabel: 'Cancelled message draft' }));
    appendMessage({
      role: 'system',
      text: `Cancelled WhatsApp message draft to ${recipient}. Nothing was sent.`,
    });
    setPendingConfirmation(null);
  };

  const handleTestGemini = async () => {
    setTestingGemini(true);
    try {
      const resp = await fetch('/api/assistant/test', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ model: settings.model }),
      });
      const data = (await resp.json()) as {
        ok?: boolean;
        model?: string;
        latencyMs?: number;
        message?: string;
      };
      setGeminiTest({
        ok: Boolean(resp.ok && data.ok),
        model: data.model || settings.model,
        latencyMs: data.latencyMs,
        message: data.message || (resp.ok ? 'Connected.' : 'Failed to connect.'),
        timestamp: nowLabel(),
      });
    } catch {
      setGeminiTest({
        ok: false,
        model: settings.model,
        message: 'Server connection error while testing Gemini API.',
        timestamp: nowLabel(),
      });
    } finally {
      setTestingGemini(false);
    }
  };

  const handleTapNode = (node: AccessibilityNode) => {
    if (!settings.permissions.accessibility) {
      setVoiceError('Enable Accessibility controls in Settings to tap simulated UI elements.');
      return;
    }
    if (node.actionTarget) {
      setDevice((prev) => ({
        ...prev,
        activeApp: node.actionTarget!,
        highlightedNodeId: node.id,
        lastActionLabel: `Tapped ${node.label}`,
      }));
    } else {
      setDevice((prev) => ({
        ...prev,
        highlightedNodeId: node.id,
        lastActionLabel: `Selected ${node.label}`,
      }));
    }
  };

  const handleCycleChecklistStatus = (id: string) => {
    setChecklist((prev) =>
      prev.map((item) => {
        if (item.id !== id) return item;
        const next: TestChecklistItem['status'] =
          item.status === 'untested' ? 'passed' : item.status === 'passed' ? 'blocked' : 'untested';
        return { ...item, status: next };
      }),
    );
  };

  const isActiveSession = isListening || isSpeaking || settings.wakeWordEnabled || Boolean(pendingConfirmation);

  return (
    <div className="min-h-screen bg-[var(--bg-canvas)] text-[var(--text-primary)]">
      <Header
        activeTab={activeTab}
        onSelectTab={(tab) => {
          setActiveTab(tab);
          window.scrollTo({ top: 0, behavior: 'auto' });
        }}
        onEmergencyStop={handleEmergencyStop}
        isActiveSession={isActiveSession}
      />

      <main>
        {activeTab === 'assistant' && (
          <AssistantView
            messages={messages}
            settings={settings}
            device={device}
            isListening={isListening}
            isSpeaking={isSpeaking}
            isThinking={isThinking}
            liveTranscript={liveTranscript}
            speechSupported={speechSupported}
            voiceError={voiceError}
            pendingConfirmation={pendingConfirmation}
            onSendCommand={handleSendCommand}
            onToggleMic={handleToggleMic}
            onStopSpeaking={stopSpeaking}
            onToggleWakeWord={handleToggleWakeWord}
            onToggleNodes={() => setDevice((prev) => ({ ...prev, showNodes: !prev.showNodes }))}
            onNavigateApp={(app) =>
              setDevice((prev) => ({
                ...prev,
                activeApp: app,
                highlightedNodeId: null,
                lastActionLabel: `Opened ${APP_TITLES[app]}`,
              }))
            }
            onTapNode={handleTapNode}
            onConfirmAction={handleConfirmAction}
            onCancelAction={handleCancelAction}
            onClearError={() => setVoiceError(null)}
          />
        )}

        {activeTab === 'blueprint' && (
          <BlueprintView checklist={checklist} onCycleChecklistStatus={handleCycleChecklistStatus} />
        )}

        {activeTab === 'settings' && (
          <SettingsView
            settings={settings}
            geminiTest={geminiTest}
            testingGemini={testingGemini}
            onUpdateSettings={(patch) => setSettings((prev) => ({ ...prev, ...patch }))}
            onUpdatePermissions={(patch) =>
              setSettings((prev) => ({
                ...prev,
                permissions: { ...prev.permissions, ...patch },
              }))
            }
            onTestGemini={handleTestGemini}
            onClearHistory={() => {
              setMessages(createInitialMessages());
              setDevice(INITIAL_DEVICE_STATE);
            }}
          />
        )}
      </main>

      <OfflineIndicator />
    </div>
  );
}
