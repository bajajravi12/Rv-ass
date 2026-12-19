import {
  CheckCircle2,
  ExternalLink,
  Loader2,
  Radio,
  Send,
  ShieldAlert,
  Square,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { QUICK_COMMANDS } from '../data/virtualScreens';
import type {
  AccessibilityNode,
  AndroidAppId,
  AssistantSettings,
  ConversationMessage,
  PendingConfirmation,
  VirtualDeviceState,
} from '../lib/types';
import { VirtualAndroid } from './VirtualAndroid';
import { PWAInstallButton } from './PWAInstallBanner';
import { SiriOrb } from './SiriOrb';
import { VoiceVisualizer } from './VoiceVisualizer';

interface AssistantViewProps {
  messages: ConversationMessage[];
  settings: AssistantSettings;
  device: VirtualDeviceState;
  isListening: boolean;
  isSpeaking: boolean;
  isThinking: boolean;
  liveTranscript: string;
  speechSupported: boolean;
  voiceError: string | null;
  pendingConfirmation: PendingConfirmation | null;
  onSendCommand: (text: string) => void;
  onToggleMic: () => void;
  onStopSpeaking: () => void;
  onToggleWakeWord: () => void;
  onToggleNodes: () => void;
  onNavigateApp: (app: AndroidAppId) => void;
  onTapNode: (node: AccessibilityNode) => void;
  onConfirmAction: () => void;
  onCancelAction: () => void;
  onClearError: () => void;
}

export function AssistantView({
  messages,
  settings,
  device,
  isListening,
  isSpeaking,
  isThinking,
  liveTranscript,
  speechSupported,
  voiceError,
  pendingConfirmation,
  onSendCommand,
  onToggleMic,
  onStopSpeaking,
  onToggleWakeWord,
  onToggleNodes,
  onNavigateApp,
  onTapNode,
  onConfirmAction,
  onCancelAction,
  onClearError,
}: AssistantViewProps) {
  const [input, setInput] = useState('');
  const endRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [messages.length, isThinking]);

  const visualMode = isListening
    ? 'listening'
    : isSpeaking
      ? 'speaking'
      : isThinking
        ? 'thinking'
        : settings.wakeWordEnabled
          ? 'wake_standby'
          : 'idle';

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = input.trim();
    if (!cleaned || isThinking) return;
    setInput('');
    onSendCommand(cleaned);
  };

  return (
    <div className="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:py-8">
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_368px] lg:items-start">
        {/* Left: Primary Voice & Conversation Workbench */}
        <section className="flex flex-col gap-5">
          {/* Voice Control Focal Anchor */}
          <div className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
            <div className="flex flex-col gap-5 sm:flex-row sm:items-center sm:justify-between">
              <div className="flex items-center gap-4">
                <div className="relative h-14 w-14 shrink-0 overflow-hidden rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-subtle)]">
                  <img
                    src="/src/assets/images/rv_assistant_icon_1797657380108.jpg"
                    alt="RV Assistant emblem"
                    referrerPolicy="no-referrer"
                    className="h-full w-full scale-[1.22] object-cover"
                    onError={(e) => {
                      e.currentTarget.style.display = 'none';
                    }}
                  />
                </div>
                <div>
                  <h1 className="font-display text-2xl font-bold tracking-tight text-[var(--text-primary)]">
                    Hello, RV Assistant
                  </h1>
                  <p className="mt-0.5 text-sm text-[var(--text-secondary)]">
                    Hindi, English &amp; Hinglish voice commands · Gemini tool execution
                  </p>
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2 shrink-0">
                <PWAInstallButton compact />
                <button
                  type="button"
                  onClick={onToggleWakeWord}
                  aria-pressed={settings.wakeWordEnabled}
                  className={`inline-flex items-center gap-1.5 rounded-lg border px-3 py-2 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                    settings.wakeWordEnabled
                      ? 'border-[var(--accent-primary)]/60 bg-[var(--accent-soft)] text-[var(--accent-ice)] shadow-[0_0_12px_rgba(56,189,248,0.2)]'
                      : 'border-[var(--border-hairline)] bg-[var(--bg-subtle)] text-[var(--text-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  <Radio className="h-3.5 w-3.5 shrink-0" />
                  <span>{settings.wakeWordEnabled ? `Wake: "${settings.wakeWordPhrase}"` : 'Wake Word Off'}</span>
                </button>
              </div>
            </div>

            <div className="relative mt-6 flex flex-col items-center justify-center overflow-hidden rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-4 py-6">
              {/* Siri-inspired animated light-blue wave ribbon along bottom edge */}
              <span
                aria-hidden="true"
                className={`pointer-events-none absolute inset-x-6 bottom-0 h-1 rounded-full transition-opacity duration-300 ${
                  visualMode === 'listening' || visualMode === 'speaking' || visualMode === 'wake_standby'
                    ? 'siri-ribbon opacity-100'
                    : 'opacity-20'
                }`}
                style={{
                  background:
                    'linear-gradient(90deg, transparent 0%, #1d4ed8 18%, #38bdf8 48%, #bae6fd 58%, #38bdf8 74%, transparent 100%)',
                  filter: 'blur(1px)',
                }}
              />

              <SiriOrb
                mode={visualMode}
                onClick={onToggleMic}
                ariaLabel={isListening ? 'Stop listening' : 'Start voice command'}
                ariaPressed={isListening}
              />

              <div className="mt-1">
                <VoiceVisualizer mode={visualMode} />
              </div>

              <p className="mt-1 text-center text-sm font-medium text-[var(--text-primary)]">
                {isListening
                  ? liveTranscript || 'Listening for Hindi, English, or Hinglish...'
                  : isSpeaking
                    ? 'Speaking response — tap Stop to interrupt'
                    : isThinking
                      ? 'Processing command with Gemini...'
                      : settings.wakeWordEnabled
                        ? `Listening locally for "${settings.wakeWordPhrase}"`
                        : 'Tap orb to speak or type a command below'}
              </p>

              <div className="mt-2 flex flex-wrap items-center justify-center gap-x-3 gap-y-1 text-xs text-[var(--text-muted)]">
                <span className="whitespace-nowrap">Model: {settings.model}</span>
                <span className="whitespace-nowrap">Language: {settings.language}</span>
                <span className="whitespace-nowrap tabular-nums">Speech: {settings.speechRate.toFixed(2)}x</span>
                {isSpeaking && (
                  <button
                    type="button"
                    onClick={onStopSpeaking}
                    className="inline-flex items-center gap-1 font-medium text-[var(--danger-primary)] hover:underline whitespace-nowrap cursor-pointer"
                  >
                    <Square className="h-3 w-3 fill-current" />
                    <span>Stop Speaking</span>
                  </button>
                )}
              </div>

              {!speechSupported && (
                <p className="mt-3 text-center text-xs text-[var(--warning-primary)]">
                  Browser SpeechRecognition is unavailable here. Use the command input below or test in Chrome on Android/desktop.
                </p>
              )}

              {voiceError && (
                <div className="mt-3 flex items-center gap-2 rounded-lg border border-[var(--warning-border)] bg-[var(--warning-soft)] px-3 py-1.5 text-xs text-[var(--warning-primary)]">
                  <span>{voiceError}</span>
                  <button
                    type="button"
                    onClick={onClearError}
                    aria-label="Dismiss voice notice"
                    className="cursor-pointer"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                </div>
              )}
            </div>

            {/* Quick Hindi / English / Hinglish Prompts */}
            <div className="mt-4 flex flex-wrap items-center gap-2">
              {QUICK_COMMANDS.map((cmd) => (
                <button
                  key={cmd.label}
                  type="button"
                  disabled={isThinking}
                  onClick={() => onSendCommand(cmd.prompt)}
                  className="rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-subtle)] px-3 py-1.5 text-xs font-medium text-[var(--text-secondary)] hover:border-[var(--accent-primary)] hover:text-[var(--accent-ice)] disabled:opacity-50 transition-colors cursor-pointer"
                >
                  {cmd.label}
                </button>
              ))}
            </div>
          </div>

          {/* Conversation History */}
          <div className="flex flex-col rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)]">
            <div className="flex flex-col gap-0.5 border-b border-[var(--border-hairline)] px-5 py-3.5 sm:flex-row sm:items-center sm:justify-between">
              <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">
                Conversation &amp; Action Trace
              </h2>
              <span className="text-xs text-[var(--text-muted)] tabular-nums">
                {messages.length} {messages.length === 1 ? 'message' : 'messages'} · Cloud Gemini required
              </span>
            </div>

            <div className="max-h-[420px] min-h-[240px] space-y-4 overflow-y-auto px-5 py-4">
              {messages.map((msg) => (
                <div
                  key={msg.id}
                  className={`flex flex-col ${
                    msg.role === 'user' ? 'items-end' : 'items-start'
                  }`}
                >
                  <div className="mb-1 flex items-center gap-2 text-[11px] text-[var(--text-muted)] tabular-nums">
                    <span className="font-medium text-[var(--text-secondary)]">
                      {msg.role === 'user' ? 'You' : msg.role === 'system' ? 'System' : 'RV Assistant'}
                    </span>
                    <span aria-hidden="true">·</span>
                    <span>{msg.timestamp}</span>
                  </div>

                  <div
                    className={`max-w-[88%] rounded-xl px-4 py-2.5 text-sm leading-relaxed ${
                      msg.role === 'user'
                        ? 'bg-[var(--accent-primary)] text-[var(--accent-on-primary)] font-medium'
                        : msg.error
                          ? 'border border-[var(--danger-border)] bg-[var(--danger-soft)] text-[var(--danger-primary)]'
                          : msg.role === 'system'
                            ? 'border border-[var(--border-hairline)] bg-[var(--bg-canvas)] text-[var(--text-secondary)]'
                            : 'border border-[var(--border-hairline)] bg-[var(--bg-subtle)] text-[var(--text-primary)]'
                    }`}
                  >
                    <p className="whitespace-pre-wrap">{msg.text}</p>

                    {msg.actions && msg.actions.length > 0 && (
                      <div className="mt-2.5 space-y-1.5 border-t border-[var(--border-hairline)] pt-2">
                        {msg.actions.map((act) => (
                          <div key={act.id} className="text-xs text-[var(--text-secondary)]">
                            <div className="flex flex-wrap items-center gap-1.5">
                              <CheckCircle2
                                className={`h-3.5 w-3.5 shrink-0 ${
                                  act.status === 'executed'
                                    ? 'text-[var(--success-primary)]'
                                    : act.status === 'awaiting_confirmation'
                                      ? 'text-[var(--warning-primary)]'
                                      : 'text-[var(--danger-primary)]'
                                }`}
                              />
                              <span className="font-mono font-medium text-[var(--text-primary)]">
                                {act.name}
                              </span>
                              <span aria-hidden="true">·</span>
                              <span>{act.status.replace('_', ' ')}</span>
                            </div>
                            <p className="mt-0.5 pl-5 text-[11px]">{act.summary}</p>
                            {act.externalUrl && (
                              <a
                                href={act.externalUrl}
                                target="_blank"
                                rel="noopener noreferrer"
                                className="mt-1 inline-flex items-center gap-1 pl-5 text-[11px] font-medium text-[var(--accent-primary)] hover:underline"
                              >
                                <span>Open external link</span>
                                <ExternalLink className="h-3 w-3" />
                              </a>
                            )}
                          </div>
                        ))}
                      </div>
                    )}

                    {msg.sources && msg.sources.length > 0 && (
                      <div className="mt-2.5 border-t border-[var(--border-hairline)] pt-2 text-[11px]">
                        <p className="font-medium text-[var(--text-secondary)] mb-1">Grounded sources</p>
                        <ul className="space-y-1">
                          {msg.sources.slice(0, 4).map((src, idx) => (
                            <li key={idx}>
                              <a
                                href={src.url}
                                target="_blank"
                                rel="noopener noreferrer"
                                className="inline-flex items-center gap-1 text-[var(--accent-primary)] hover:underline"
                              >
                                <span className="truncate max-w-[320px]">{src.title || src.url}</span>
                                <ExternalLink className="h-3 w-3 shrink-0" />
                              </a>
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}
                  </div>
                </div>
              ))}

              {isThinking && (
                <div className="flex items-center gap-2 text-xs text-[var(--text-muted)]">
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent-primary)]" />
                  <span>Thinking &amp; validating structured action...</span>
                </div>
              )}
              <div ref={endRef} />
            </div>

            <form
              onSubmit={handleSubmit}
              className="flex items-center gap-2 border-t border-[var(--border-hairline)] p-3"
            >
              <label htmlFor="rv-command-input" className="sr-only">
                Type a command in Hindi, English, or Hinglish
              </label>
              <input
                id="rv-command-input"
                type="text"
                value={input}
                onChange={(e) => setInput(e.target.value)}
                placeholder="Type command in Hindi / English..."
                disabled={isThinking}
                className="min-h-[42px] flex-1 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3.5 text-sm text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus:border-[var(--accent-primary)] focus:bg-[var(--bg-subtle)] focus:outline-none"
              />
              <button
                type="submit"
                disabled={isThinking || !input.trim()}
                aria-label="Send command"
                className="inline-flex min-h-[42px] items-center gap-1.5 rounded-lg bg-[var(--accent-primary)] px-4 text-sm font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)] disabled:opacity-50 transition-colors cursor-pointer whitespace-nowrap shrink-0"
              >
                <Send className="h-4 w-4" />
                <span>Send</span>
              </button>
              <button
                type="button"
                onClick={onStopSpeaking}
                aria-label={settings.autoSpeak ? 'Mute active speech' : 'Speech muted'}
                title="Stop speaking"
                className="inline-flex h-[42px] w-[42px] shrink-0 items-center justify-center rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-subtle)] text-[var(--text-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                {isSpeaking ? <Volume2 className="h-4 w-4 text-[var(--accent-primary)]" /> : <VolumeX className="h-4 w-4" />}
              </button>
            </form>
          </div>
        </section>

        {/* Right: Interactive Virtual Android Preview */}
        <VirtualAndroid
          device={device}
          screenShareEnabled={settings.permissions.screenShare}
          accessibilityEnabled={settings.permissions.accessibility}
          onToggleNodes={onToggleNodes}
          onNavigateApp={onNavigateApp}
          onTapNode={onTapNode}
        />
      </div>

      {/* Explicit Confirmation Dialog for Sensitive Actions (prepare_message) */}
      {pendingConfirmation && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4 backdrop-blur-xs"
          role="dialog"
          aria-modal="true"
          aria-labelledby="confirm-action-title"
        >
          <div className="w-full max-w-md rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] p-6 shadow-2xl">
            <div className="flex items-start gap-3">
              <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-[var(--warning-primary)]" />
              <div>
                <h3 id="confirm-action-title" className="font-display text-base font-bold text-[var(--text-primary)]">
                  Confirm Sensitive Action
                </h3>
                <p className="mt-1.5 text-sm text-[var(--text-secondary)]">
                  {pendingConfirmation.prompt}
                </p>
                <p className="mt-2 text-xs text-[var(--text-muted)]">
                  RV Assistant never sends messages automatically without explicit confirmation.
                </p>
              </div>
            </div>

            <div className="mt-5 flex items-center justify-end gap-2.5">
              <button
                type="button"
                onClick={onCancelAction}
                className="rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-subtle)] px-4 py-2 text-sm font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={onConfirmAction}
                className="rounded-lg bg-[var(--accent-primary)] px-4 py-2 text-sm font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)] cursor-pointer"
              >
                Approve &amp; Prepare
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
