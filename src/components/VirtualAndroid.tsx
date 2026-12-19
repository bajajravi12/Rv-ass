import {
  ArrowLeft,
  Calculator,
  Camera,
  Clock,
  ExternalLink,
  Eye,
  EyeOff,
  FolderOpen,
  Globe,
  Home,
  Image as ImageIcon,
  Lock,
  Mail,
  MapPin,
  MessageSquare,
  Music,
  Phone,
  PlaySquare,
  Send,
  Settings as SettingsIcon,
  ShieldCheck,
  ShoppingBag,
} from 'lucide-react';
import type { ReactNode } from 'react';
import { APP_TITLES, getScreenNodes } from '../data/virtualScreens';
import { isSensitiveField } from '../lib/actionEngine';
import type { AccessibilityNode, AndroidAppId, VirtualDeviceState } from '../lib/types';

interface VirtualAndroidProps {
  device: VirtualDeviceState;
  screenShareEnabled: boolean;
  accessibilityEnabled: boolean;
  onToggleNodes: () => void;
  onNavigateApp: (app: AndroidAppId) => void;
  onTapNode: (node: AccessibilityNode) => void;
}

const APP_ICONS: Record<AndroidAppId, ReactNode> = {
  home: <Home className="h-4 w-4" />,
  chrome: <Globe className="h-4 w-4" />,
  whatsapp: <MessageSquare className="h-4 w-4" />,
  youtube: <PlaySquare className="h-4 w-4" />,
  telegram: <Send className="h-4 w-4" />,
  instagram: <Camera className="h-4 w-4" />,
  gmail: <Mail className="h-4 w-4" />,
  spotify: <Music className="h-4 w-4" />,
  playstore: <ShoppingBag className="h-4 w-4" />,
  files: <FolderOpen className="h-4 w-4" />,
  phone: <Phone className="h-4 w-4" />,
  settings: <SettingsIcon className="h-4 w-4" />,
  gallery: <ImageIcon className="h-4 w-4" />,
  camera: <Camera className="h-4 w-4" />,
  maps: <MapPin className="h-4 w-4" />,
  calculator: <Calculator className="h-4 w-4" />,
  clock: <Clock className="h-4 w-4" />,
};

export function VirtualAndroid({
  device,
  screenShareEnabled,
  accessibilityEnabled,
  onToggleNodes,
  onNavigateApp,
  onTapNode,
}: VirtualAndroidProps) {
  const nodes = getScreenNodes(device);

  return (
    <aside className="flex flex-col rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-4">
      <div className="mb-3 flex items-center justify-between gap-2">
        <div>
          <h2 className="font-display text-sm font-semibold text-[var(--text-primary)]">
            Web Preview (Simulated)
          </h2>
          <p className="text-xs text-[var(--text-muted)]">
            {APP_TITLES[device.activeApp]} · Not controlling your real phone
          </p>
        </div>
        <button
          type="button"
          onClick={onToggleNodes}
          aria-pressed={device.showNodes}
          className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-subtle)] px-2.5 py-1.5 text-xs font-medium text-[var(--text-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--text-primary)] cursor-pointer whitespace-nowrap shrink-0"
        >
          {device.showNodes ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
          <span>{device.showNodes ? 'Hide Nodes' : 'View Nodes'}</span>
        </button>
      </div>

      {/* Midnight blue-slate Android hardware frame */}
      <div className="mx-auto w-full max-w-[320px] rounded-[28px] border border-[var(--border-strong)] bg-[#040a14] p-2.5 shadow-xl">
        <div className="flex flex-col overflow-hidden rounded-[20px] bg-[var(--bg-canvas)] min-h-[430px] max-h-[480px]">
          {/* Android status bar */}
          <div className="flex items-center justify-between bg-[#060f1d] px-4 py-1.5 text-[11px] font-medium text-[var(--text-secondary)] tabular-nums">
            <span>{new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', hour12: false })}</span>
            <span className="h-2 w-12 rounded-full bg-[var(--bg-subtle)]" aria-hidden="true" />
            <span>5G · 92%</span>
          </div>

          {/* App top bar */}
          <div className="flex items-center justify-between border-b border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2">
            <button
              type="button"
              onClick={() => onNavigateApp('home')}
              aria-label="Go to Android home screen"
              className="inline-flex h-8 w-8 items-center justify-center rounded-md text-[var(--text-secondary)] hover:bg-[var(--bg-subtle)] hover:text-[var(--text-primary)] cursor-pointer"
            >
              <ArrowLeft className="h-4 w-4" />
            </button>
            <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--text-primary)]">
              {APP_ICONS[device.activeApp]}
              <span>{APP_TITLES[device.activeApp]}</span>
            </div>
            <span className="text-[11px] text-[var(--text-muted)]">
              {screenShareEnabled ? 'Share on' : 'Private'}
            </span>
          </div>

          {/* Screen content */}
          <div className="flex-1 overflow-y-auto p-3 space-y-2.5">
            {device.activeApp === 'home' ? (
              <div className="space-y-3">
                <div className="rounded-xl border border-[var(--accent-primary)]/25 bg-[var(--accent-soft)] p-3">
                  <p className="font-display text-xs font-semibold text-[var(--accent-ice)]">
                    RV Controls Ready
                  </p>
                  <p className="mt-0.5 text-[11px] text-[var(--text-secondary)]">
                    {accessibilityEnabled
                      ? 'Tap, scroll, and app intents enabled via allowlist.'
                      : 'Accessibility paused — enable in Settings to allow taps.'}
                  </p>
                </div>

                <div className="grid grid-cols-3 gap-2">
                  {(['chrome', 'whatsapp', 'youtube', 'settings', 'gallery', 'maps'] as AndroidAppId[]).map(
                    (appId) => (
                      <button
                        key={appId}
                        type="button"
                        onClick={() => onNavigateApp(appId)}
                        className="flex flex-col items-center justify-center gap-1.5 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] py-3 text-[11px] font-medium text-[var(--text-primary)] hover:border-[var(--accent-primary)] hover:bg-[var(--accent-soft)] transition-colors cursor-pointer"
                      >
                        <span className="text-[var(--accent-primary)]">{APP_ICONS[appId]}</span>
                        <span>{APP_TITLES[appId]}</span>
                      </button>
                    ),
                  )}
                </div>
              </div>
            ) : (
              <div className="space-y-2">
                {device.pageSummary && (
                  <div className="rounded-lg border border-[var(--accent-primary)]/30 bg-[var(--accent-soft)] p-2.5 text-[11px] leading-relaxed text-[var(--text-primary)]">
                    <p className="font-semibold text-[var(--accent-ice)] mb-1">Summary</p>
                    <p>{device.pageSummary}</p>
                  </div>
                )}

                {device.draftMessage && device.activeApp === 'whatsapp' && (
                  <div className="rounded-lg border border-[var(--success-border)] bg-[var(--success-soft)] p-2.5 text-[11px] text-[var(--text-primary)]">
                    <p className="font-semibold text-[var(--success-primary)]">
                      {device.draftMessage.sent ? 'Draft opened in WhatsApp' : 'Message awaiting approval'}
                    </p>
                    <p className="mt-1">To: {device.draftMessage.recipient}</p>
                    <p className="mt-0.5 text-[var(--text-secondary)]">&ldquo;{device.draftMessage.text}&rdquo;</p>
                  </div>
                )}

                {nodes.map((node) => {
                  const sensitive = isSensitiveField(node.label, node.sensitive);
                  const highlighted = device.highlightedNodeId === node.id;

                  return (
                    <div
                      key={node.id}
                      className={`rounded-lg border p-2.5 transition-colors ${
                        highlighted
                          ? 'border-[var(--accent-primary)] bg-[var(--accent-soft)]'
                          : sensitive
                            ? 'border-[var(--warning-border)] bg-[var(--warning-soft)]'
                            : 'border-[var(--border-hairline)] bg-[var(--bg-surface)]'
                      }`}
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <div className="flex items-center gap-1.5">
                            {sensitive && <Lock className="h-3 w-3 shrink-0 text-[var(--warning-primary)]" />}
                            <p className="truncate text-xs font-medium text-[var(--text-primary)]">
                              {node.label}
                            </p>
                          </div>
                          {device.showNodes && (
                            <p className="mt-0.5 font-mono text-[10px] text-[var(--text-muted)]">
                              node:{node.id} · role:{node.role}
                              {sensitive ? ' · redacted' : ''}
                            </p>
                          )}
                          {node.value && (
                            <p className="mt-1 font-mono text-[11px] text-[var(--text-secondary)]">
                              {sensitive ? '•••••• [Protected]' : node.value}
                            </p>
                          )}
                          {node.description && (
                            <p className="mt-1 text-[11px] leading-snug text-[var(--text-secondary)]">
                              {node.description}
                            </p>
                          )}
                        </div>

                        {node.externalUrl ? (
                          <a
                            href={node.externalUrl}
                            target="_blank"
                            rel="noopener noreferrer"
                            aria-label={`Open ${node.label}`}
                            className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-md text-[var(--accent-primary)] hover:bg-[var(--accent-soft)]"
                          >
                            <ExternalLink className="h-3.5 w-3.5" />
                          </a>
                        ) : !sensitive && node.role !== 'heading' ? (
                          <button
                            type="button"
                            onClick={() => onTapNode(node)}
                            className="rounded-md px-2 py-1 text-[11px] font-medium text-[var(--accent-ice)] hover:bg-[var(--accent-soft)] cursor-pointer shrink-0"
                          >
                            Tap
                          </button>
                        ) : null}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Android bottom gesture bar */}
          <div className="flex items-center justify-center border-t border-[var(--border-hairline)] bg-[var(--bg-surface)] py-2">
            <button
              type="button"
              onClick={() => onNavigateApp('home')}
              aria-label="Home gesture bar"
              className="h-1 w-20 rounded-full bg-[var(--border-strong)] hover:bg-[var(--accent-primary)] cursor-pointer"
            />
          </div>
        </div>
      </div>

      <div className="mt-3 flex items-start gap-2 border-t border-[var(--border-hairline)] pt-3 text-xs text-[var(--text-secondary)]">
        <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-[var(--success-primary)]" />
        <p>
          {device.lastActionLabel
            ? `Last action: ${device.lastActionLabel}`
            : 'OTPs, passwords, and PIN fields are automatically redacted before any screen read reaches Gemini.'}
        </p>
      </div>
    </aside>
  );
}
