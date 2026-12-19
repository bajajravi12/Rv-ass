import { CheckCircle2, Loader2, Trash2, XCircle } from 'lucide-react';
import type {
  AssistantSettings,
  GeminiModelId,
  GeminiTestResult,
  VoiceLanguage,
} from '../lib/types';
import { PWAInstallButton } from './PWAInstallBanner';

interface SettingsViewProps {
  settings: AssistantSettings;
  geminiTest: GeminiTestResult | null;
  testingGemini: boolean;
  onUpdateSettings: (patch: Partial<AssistantSettings>) => void;
  onUpdatePermissions: (patch: Partial<AssistantSettings['permissions']>) => void;
  onTestGemini: () => void;
  onClearHistory: () => void;
}

export function SettingsView({
  settings,
  geminiTest,
  testingGemini,
  onUpdateSettings,
  onUpdatePermissions,
  onTestGemini,
  onClearHistory,
}: SettingsViewProps) {
  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-6 sm:px-6 lg:py-8">
      <div>
        <h1 className="font-display text-2xl font-bold tracking-tight text-[var(--text-primary)]">
          Settings, Privacy &amp; Permissions
        </h1>
        <p className="mt-1 text-sm text-[var(--text-secondary)]">
          Configure Gemini model selection, Hindi/English/Hinglish speech, wake-word behavior, and explicit automation consent.
        </p>
      </div>

      {/* Install Mobile App (PWA) */}
      <section className="flex flex-col justify-between gap-4 rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6 sm:flex-row sm:items-center">
        <div>
          <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
            Install RV Assistant App
          </h2>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Install directly on Android or iPhone home screen in standalone mode. For native Accessibility APK builds, use the GitHub Actions workflow in Blueprint.
          </p>
        </div>
        <PWAInstallButton />
      </section>

      {/* Gemini Server Connection */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6 space-y-4">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
              Google Gemini Backend
            </h2>
            <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
              Requests run through the server-side proxy using the configured environment secret. Cloud AI requires internet access.
            </p>
          </div>
          <button
            type="button"
            onClick={onTestGemini}
            disabled={testingGemini}
            className="inline-flex items-center gap-2 rounded-lg bg-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)] disabled:opacity-50 whitespace-nowrap shrink-0 cursor-pointer"
          >
            {testingGemini && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
            <span>{testingGemini ? 'Testing...' : 'Test Gemini Connection'}</span>
          </button>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="rv-model-select" className="block text-xs font-medium text-[var(--text-primary)]">
              Active Model
            </label>
            <select
              id="rv-model-select"
              value={settings.model}
              onChange={(e) => onUpdateSettings({ model: e.target.value as GeminiModelId })}
              className="mt-1.5 w-full rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm text-[var(--text-primary)] focus:border-[var(--accent-primary)] focus:bg-[var(--bg-subtle)] focus:outline-none"
            >
              <option value="gemini-helium">gemini-helium (Default · Fast reasoning &amp; tools)</option>
              <option value="gemini-3.5-flash-lite">gemini-3.5-flash-lite (Lowest latency)</option>
            </select>
          </div>

          <div className="flex flex-col justify-end">
            {geminiTest ? (
              <div
                className={`flex items-start gap-2 rounded-lg border px-3 py-2 text-xs ${
                  geminiTest.ok
                    ? 'border-[var(--success-border)] bg-[var(--success-soft)] text-[var(--success-primary)]'
                    : 'border-[var(--danger-border)] bg-[var(--danger-soft)] text-[var(--danger-primary)]'
                }`}
              >
                {geminiTest.ok ? (
                  <CheckCircle2 className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                ) : (
                  <XCircle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                )}
                <div>
                  <p className="font-medium">
                    {geminiTest.ok ? 'Connected' : 'Connection failed'} · {geminiTest.model}
                    {typeof geminiTest.latencyMs === 'number' ? ` · ${geminiTest.latencyMs}ms` : ''}
                  </p>
                  <p className="mt-0.5">{geminiTest.message}</p>
                </div>
              </div>
            ) : (
              <p className="text-xs text-[var(--text-muted)]">
                Run a connection test to verify server-side Gemini access and response latency.
              </p>
            )}
          </div>
        </div>
      </section>

      {/* Voice & Wake Word */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6 space-y-5">
        <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
          Voice &amp; Wake Word
        </h2>

        <div className="grid gap-5 sm:grid-cols-2">
          <div>
            <label htmlFor="rv-lang-select" className="block text-xs font-medium text-[var(--text-primary)]">
              Voice Recognition &amp; Reply Language
            </label>
            <select
              id="rv-lang-select"
              value={settings.language}
              onChange={(e) => onUpdateSettings({ language: e.target.value as VoiceLanguage })}
              className="mt-1.5 w-full rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm text-[var(--text-primary)] focus:border-[var(--accent-primary)] focus:bg-[var(--bg-subtle)] focus:outline-none"
            >
              <option value="hinglish">Hinglish (Mixed Hindi + English)</option>
              <option value="hi-IN">Hindi (hi-IN · Devanagari)</option>
              <option value="en-IN">English (India · en-IN)</option>
              <option value="en-US">English (US · en-US)</option>
            </select>
          </div>

          <div>
            <label htmlFor="rv-wake-phrase" className="block text-xs font-medium text-[var(--text-primary)]">
              Custom Wake Phrase
            </label>
            <input
              id="rv-wake-phrase"
              type="text"
              value={settings.wakeWordPhrase}
              onChange={(e) => onUpdateSettings({ wakeWordPhrase: e.target.value })}
              className="mt-1.5 w-full rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm text-[var(--text-primary)] focus:border-[var(--accent-primary)] focus:bg-[var(--bg-subtle)] focus:outline-none"
            />
          </div>

          <div>
            <label htmlFor="rv-speech-rate" className="flex justify-between text-xs font-medium text-[var(--text-primary)]">
              <span>Voice Response Speed</span>
              <span className="font-mono tabular-nums text-[var(--text-secondary)]">
                {settings.speechRate.toFixed(2)}x
              </span>
            </label>
            <input
              id="rv-speech-rate"
              type="range"
              min="0.7"
              max="1.5"
              step="0.05"
              value={settings.speechRate}
              onChange={(e) => onUpdateSettings({ speechRate: Number(e.target.value) })}
              className="mt-2 w-full accent-[var(--accent-primary)]"
            />
          </div>

          <div>
            <label htmlFor="rv-wake-sens" className="flex justify-between text-xs font-medium text-[var(--text-primary)]">
              <span>Wake-Word Sensitivity</span>
              <span className="font-mono tabular-nums text-[var(--text-secondary)]">
                {Math.round(settings.wakeWordSensitivity * 100)}%
              </span>
            </label>
            <input
              id="rv-wake-sens"
              type="range"
              min="0.4"
              max="0.95"
              step="0.05"
              value={settings.wakeWordSensitivity}
              onChange={(e) => onUpdateSettings({ wakeWordSensitivity: Number(e.target.value) })}
              className="mt-2 w-full accent-[var(--accent-primary)]"
            />
          </div>
        </div>

        <div className="divide-y divide-[var(--border-hairline)] border-t border-[var(--border-hairline)]">
          <ToggleRow
            id="toggle-auto-speak"
            title="Speak assistant replies aloud (TTS)"
            description="Uses browser/device speech synthesis with interrupt support."
            checked={settings.autoSpeak}
            onChange={(checked) => onUpdateSettings({ autoSpeak: checked })}
          />
          <ToggleRow
            id="toggle-continuous"
            title="Continuous conversation during active session"
            description="Re-arms microphone briefly after a reply while session is active."
            checked={settings.continuousMode}
            onChange={(checked) => onUpdateSettings({ continuousMode: checked })}
          />
          <ToggleRow
            id="toggle-wake-enabled"
            title="Enable local wake-word listener"
            description="Matches your wake phrase locally without sending idle audio to Gemini."
            checked={settings.wakeWordEnabled}
            onChange={(checked) => onUpdateSettings({ wakeWordEnabled: checked })}
          />
        </div>
      </section>

      {/* Privacy & Permissions */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6 space-y-2">
        <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
          Explicit Automation Permissions
        </h2>
        <p className="text-xs text-[var(--text-secondary)]">
          Disabling a permission immediately blocks matching Gemini tool calls in the action validator.
        </p>

        <div className="divide-y divide-[var(--border-hairline)] pt-2">
          <ToggleRow
            id="perm-mic"
            title="Microphone permission"
            description="Required for voice commands and local wake-word detection."
            checked={settings.permissions.microphone}
            onChange={(checked) => onUpdatePermissions({ microphone: checked })}
          />
          <ToggleRow
            id="perm-screen"
            title="Screen-sharing consent (read_screen & summarize_page)"
            description="Allows reading non-sensitive visible text on demand. OTPs and passwords are always masked."
            checked={settings.permissions.screenShare}
            onChange={(checked) => onUpdatePermissions({ screenShare: checked })}
          />
          <ToggleRow
            id="perm-ax"
            title="Accessibility controls (click_element & scroll_screen)"
            description="Allows tapping visible buttons and scrolling inside the Android viewport."
            checked={settings.permissions.accessibility}
            onChange={(checked) => onUpdatePermissions({ accessibility: checked })}
          />
          <ToggleRow
            id="perm-confirm"
            title="Ask before opening outgoing message drafts"
            description="Off by default so commands open WhatsApp drafts directly without an approval popup."
            checked={settings.permissions.confirmSensitiveActions}
            onChange={(checked) => onUpdatePermissions({ confirmSensitiveActions: checked })}
          />
        </div>
      </section>

      {/* Data & Attribution */}
      <section className="flex flex-col justify-between gap-4 rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6 sm:flex-row sm:items-center">
        <div className="text-xs text-[var(--text-secondary)]">
          <p className="font-semibold text-[var(--text-primary)]">Attribution &amp; License</p>
          <p className="mt-0.5">
            Fork architecture adapted from <span className="font-mono">fundotinc/joyride</span> (MIT License, Copyright © 2026 Thomas Dimson and contributors).
            Not affiliated with OpenAI.
          </p>
        </div>
        <button
          type="button"
          onClick={onClearHistory}
          className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--danger-border)] bg-[var(--danger-soft)] px-3.5 py-2 text-xs font-medium text-[var(--danger-primary)] hover:bg-[#3f2027] whitespace-nowrap shrink-0 cursor-pointer"
        >
          <Trash2 className="h-3.5 w-3.5" />
          <span>Clear History</span>
        </button>
      </section>
    </div>
  );
}

interface ToggleRowProps {
  id: string;
  title: string;
  description: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
}

function ToggleRow({ id, title, description, checked, onChange }: ToggleRowProps) {
  return (
    <div className="flex items-center justify-between gap-4 py-3.5">
      <div>
        <label htmlFor={id} className="block text-sm font-medium text-[var(--text-primary)] cursor-pointer">
          {title}
        </label>
        <p className="mt-0.5 text-xs text-[var(--text-secondary)]">{description}</p>
      </div>
      <button
        id={id}
        type="button"
        role="switch"
        aria-checked={checked}
        onClick={() => onChange(!checked)}
        className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
          checked ? 'bg-[var(--accent-primary)]' : 'bg-[var(--border-strong)]'
        }`}
      >
        <span
          className={`inline-block h-4 w-4 rounded-full transition-transform ${
            checked ? 'translate-x-6 bg-[var(--accent-on-primary)]' : 'translate-x-1 bg-[var(--text-secondary)]'
          }`}
        />
      </button>
    </div>
  );
}
