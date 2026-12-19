import { Download, Smartphone, WifiOff, X } from 'lucide-react';
import { useState } from 'react';
import { useOnlineStatus, usePWAInstall } from '../hooks/usePWAInstall';

interface PWAInstallButtonProps {
  compact?: boolean;
}

export function PWAInstallButton({ compact = false }: PWAInstallButtonProps) {
  const { isInstallable, isInstalled, isIOS, install } = usePWAInstall();
  const [showGuide, setShowGuide] = useState(false);

  if (isInstalled) {
    return null;
  }

  const handleClick = async () => {
    if (isInstallable) {
      await install();
      return;
    }
    setShowGuide(true);
  };

  return (
    <>
      <button
        type="button"
        onClick={handleClick}
        className={`inline-flex items-center gap-1.5 rounded-lg border transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
          compact
            ? 'border-[var(--accent-primary)]/40 bg-[var(--accent-soft)] px-3 py-2 text-xs font-medium text-[var(--accent-ice)] hover:bg-[#173958]'
            : 'bg-[var(--accent-primary)] border-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)]'
        }`}
      >
        {isInstallable ? <Download className="h-3.5 w-3.5 shrink-0" /> : <Smartphone className="h-3.5 w-3.5 shrink-0" />}
        <span>{isInstallable ? 'Install App' : 'Get App'}</span>
      </button>

      {showGuide && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm"
          role="dialog"
          aria-modal="true"
          aria-labelledby="install-app-title"
        >
          <div className="w-full max-w-md rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] p-6 shadow-2xl">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 id="install-app-title" className="font-display text-base font-bold text-[var(--text-primary)]">
                  Install RV Assistant on Your Phone
                </h3>
                <p className="mt-1 text-xs text-[var(--text-secondary)]">
                  Add it as a standalone app right now — or build the native Android APK from the Blueprint tab.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowGuide(false)}
                aria-label="Close install instructions"
                className="rounded-md p-1 text-[var(--text-muted)] hover:bg-[var(--bg-subtle)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {isIOS ? (
              <ol className="mt-4 space-y-2 text-sm text-[var(--text-secondary)] list-decimal pl-5">
                <li>Tap the <strong className="text-[var(--text-primary)]">Share</strong> button in Safari&apos;s toolbar.</li>
                <li>Scroll down and tap <strong className="text-[var(--text-primary)]">Add to Home Screen</strong>.</li>
                <li>Tap <strong className="text-[var(--text-primary)]">Add</strong> to launch RV Assistant full-screen.</li>
              </ol>
            ) : (
              <ol className="mt-4 space-y-2 text-sm text-[var(--text-secondary)] list-decimal pl-5">
                <li>Open the Shared App URL in <strong className="text-[var(--text-primary)]">Chrome on Android</strong>.</li>
                <li>Tap the <strong className="text-[var(--text-primary)]">⋮ Menu</strong> in the top-right corner.</li>
                <li>Choose <strong className="text-[var(--text-primary)]">Install app</strong> or <strong className="text-[var(--text-primary)]">Add to Home screen</strong>.</li>
                <li>For native Accessibility automation (.apk), use the <strong className="text-[var(--text-primary)]">GitHub Actions APK workflow</strong> in the Blueprint tab.</li>
              </ol>
            )}

            <div className="mt-5 flex justify-end">
              <button
                type="button"
                onClick={() => setShowGuide(false)}
                className="rounded-lg bg-[var(--accent-primary)] px-4 py-2 text-xs font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)] cursor-pointer"
              >
                Got it
              </button>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

export function OfflineIndicator() {
  const isOnline = useOnlineStatus();
  if (isOnline) return null;

  return (
    <div
      role="status"
      className="fixed bottom-4 left-4 z-40 inline-flex items-center gap-2 rounded-lg border border-[var(--warning-border)] bg-[var(--warning-soft)] px-3 py-2 text-xs font-medium text-[var(--warning-primary)] shadow-lg"
    >
      <WifiOff className="h-3.5 w-3.5 shrink-0" />
      <span>Offline mode — UI cached, cloud Gemini requires internet.</span>
    </div>
  );
}
