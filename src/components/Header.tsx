import { OctagonX } from 'lucide-react';
import type { AppTab } from '../lib/types';

interface HeaderProps {
  activeTab: AppTab;
  onSelectTab: (tab: AppTab) => void;
  onEmergencyStop: () => void;
  isActiveSession: boolean;
}

// Audit tab intentionally hidden from navigation per user request.
const NAV_ITEMS: Array<{ id: AppTab; label: string }> = [
  { id: 'assistant', label: 'Assistant' },
  { id: 'blueprint', label: 'Blueprint' },
  { id: 'settings', label: 'Settings' },
];

export function Header({ activeTab, onSelectTab, onEmergencyStop, isActiveSession }: HeaderProps) {
  return (
    <header className="sticky top-0 z-30 border-b border-[var(--border-hairline)] bg-[var(--bg-surface)]/92 backdrop-blur-md">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between gap-4 px-4 sm:gap-8 sm:px-6">
        <button
          type="button"
          onClick={() => onSelectTab('assistant')}
          className="font-display text-lg font-bold tracking-tight text-[var(--text-primary)] whitespace-nowrap shrink-0 cursor-pointer"
        >
          RV Assistant
        </button>

        <nav aria-label="Primary navigation" className="hidden md:flex items-center gap-6">
          {NAV_ITEMS.map((item) => {
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectTab(item.id)}
                aria-current={active ? 'page' : undefined}
                className={`relative py-2 text-sm font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                  active
                    ? 'text-[var(--accent-primary)]'
                    : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                {item.label}
                {active && (
                  <span className="absolute inset-x-0 -bottom-[17px] h-0.5 bg-[var(--accent-primary)] shadow-[0_0_8px_rgba(56,189,248,0.65)]" />
                )}
              </button>
            );
          })}
        </nav>

        <button
          type="button"
          onClick={onEmergencyStop}
          aria-label="Emergency Stop"
          className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-semibold transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
            isActiveSession
              ? 'bg-[var(--danger-primary)] text-[#09111c] hover:bg-red-300'
              : 'border border-[var(--danger-border)] bg-[var(--danger-soft)] text-[var(--danger-primary)] hover:bg-[#3f2027]'
          }`}
        >
          <OctagonX className="h-3.5 w-3.5 shrink-0" />
          <span>Emergency Stop</span>
        </button>
      </div>

      <nav
        aria-label="Mobile navigation"
        className="flex md:hidden items-center justify-around border-t border-[var(--border-hairline)] bg-[var(--bg-surface)] px-2"
      >
        {NAV_ITEMS.map((item) => {
          const active = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTab(item.id)}
              aria-current={active ? 'page' : undefined}
              className={`min-h-[44px] px-4 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                active
                  ? 'text-[var(--accent-primary)] border-b-2 border-[var(--accent-primary)]'
                  : 'text-[var(--text-secondary)]'
              }`}
            >
              {item.label}
            </button>
          );
        })}
      </nav>
    </header>
  );
}
