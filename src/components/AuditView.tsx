import { ExternalLink, Search } from 'lucide-react';
import { useMemo, useState } from 'react';
import {
  JOYRIDE_AUDIT_ITEMS,
  JOYRIDE_DEPENDENCIES,
  JOYRIDE_PERMISSIONS,
  JOYRIDE_REPO_META,
  WAKE_WORD_ENGINES,
} from '../data/joyrideAudit';
import type { AuditItem } from '../lib/types';

type FilterCategory = 'all' | AuditItem['category'];

const FILTER_TABS: Array<{ id: FilterCategory; label: string }> = [
  { id: 'all', label: 'All Findings' },
  { id: 'voice', label: 'Voice & Wake' },
  { id: 'automation', label: 'Automation' },
  { id: 'auth', label: 'Auth & AI' },
  { id: 'build', label: 'Build & Service' },
  { id: 'security', label: 'Security' },
];

export function AuditView() {
  const [filter, setFilter] = useState<FilterCategory>('all');
  const [query, setQuery] = useState('');

  const filteredItems = useMemo(() => {
    const q = query.trim().toLowerCase();
    return JOYRIDE_AUDIT_ITEMS.filter((item) => {
      if (filter !== 'all' && item.category !== filter) return false;
      if (!q) return true;
      return (
        item.component.toLowerCase().includes(q) ||
        item.path.toLowerCase().includes(q) ||
        item.originalBehavior.toLowerCase().includes(q) ||
        item.rvAssistantPlan.toLowerCase().includes(q)
      );
    });
  }, [filter, query]);

  const counts = useMemo(() => {
    return JOYRIDE_AUDIT_ITEMS.reduce(
      (acc, item) => {
        acc[item.disposition] += 1;
        return acc;
      },
      { preserve: 0, replace: 0, add: 0, remove: 0 },
    );
  }, []);

  return (
    <div className="mx-auto max-w-7xl space-y-6 px-4 py-6 sm:px-6 lg:py-8">
      {/* Header Summary */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-white p-6">
        <div className="flex flex-col gap-4 md:flex-row md:items-start md:justify-between">
          <div className="max-w-3xl">
            <h1 className="font-display text-2xl font-bold tracking-tight text-[var(--text-primary)]">
              Phase 1: Original Joyride Repository Audit
            </h1>
            <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">
              Direct source-code inspection of <span className="font-mono text-xs text-[var(--text-primary)]">fundotinc/joyride</span>{' '}
              v0.1.25 (commit <span className="font-mono text-xs text-[var(--text-primary)]">27703b04</span>).
              Joyride is a stock-Android prototype for OpenAI Skydive built on WebRTC, QuickJS, and Android AccessibilityService.
            </p>
          </div>
          <a
            href={JOYRIDE_REPO_META.repository}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-hairline)] bg-white px-3.5 py-2 text-xs font-medium text-[var(--text-primary)] hover:bg-[var(--bg-canvas)] whitespace-nowrap shrink-0"
          >
            <span>Open GitHub Repo</span>
            <ExternalLink className="h-3.5 w-3.5" />
          </a>
        </div>

        <div className="mt-6 grid grid-cols-2 gap-4 border-t border-[var(--border-hairline)] pt-5 sm:grid-cols-4">
          <div>
            <p className="text-xs text-[var(--text-muted)]">Preserve</p>
            <p className="mt-1 font-display text-2xl font-bold text-[var(--success-primary)] tabular-nums">
              {counts.preserve}
            </p>
            <p className="text-xs text-[var(--text-secondary)]">Voice bars, guards, lifecycle</p>
          </div>
          <div>
            <p className="text-xs text-[var(--text-muted)]">Replace</p>
            <p className="mt-1 font-display text-2xl font-bold text-[var(--accent-primary)] tabular-nums">
              {counts.replace}
            </p>
            <p className="text-xs text-[var(--text-secondary)]">OpenAI signaling &amp; QuickJS</p>
          </div>
          <div>
            <p className="text-xs text-[var(--text-muted)]">Add New</p>
            <p className="mt-1 font-display text-2xl font-bold text-[var(--warning-primary)] tabular-nums">
              {counts.add}
            </p>
            <p className="text-xs text-[var(--text-secondary)]">STT/TTS, Hindi, wake word</p>
          </div>
          <div>
            <p className="text-xs text-[var(--text-muted)]">Remove</p>
            <p className="mt-1 font-display text-2xl font-bold text-[var(--danger-primary)] tabular-nums">
              {counts.remove}
            </p>
            <p className="text-xs text-[var(--text-secondary)]">OpenAI PKCE login flow</p>
          </div>
        </div>

        <div className="mt-5 grid gap-2 border-t border-[var(--border-hairline)] pt-4 text-xs text-[var(--text-secondary)] sm:grid-cols-2 lg:grid-cols-3">
          <p><span className="font-medium text-[var(--text-primary)]">License:</span> {JOYRIDE_REPO_META.license}</p>
          <p><span className="font-medium text-[var(--text-primary)]">SDK:</span> {JOYRIDE_REPO_META.minSdk} · {JOYRIDE_REPO_META.compileSdk}</p>
          <p><span className="font-medium text-[var(--text-primary)]">Build:</span> {JOYRIDE_REPO_META.gradle}</p>
          <p><span className="font-medium text-[var(--text-primary)]">Original ID:</span> <span className="font-mono">{JOYRIDE_REPO_META.originalPackage}</span></p>
          <p><span className="font-medium text-[var(--text-primary)]">Fork ID:</span> <span className="font-mono">{JOYRIDE_REPO_META.targetPackage}</span></p>
          <p><span className="font-medium text-[var(--text-primary)]">Limits:</span> 10m session · 15s handshake · 10s hold</p>
        </div>
      </section>

      {/* Filterable Findings Table */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-white p-6">
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex flex-wrap items-center gap-1 rounded-lg bg-[var(--bg-subtle)] p-1">
            {FILTER_TABS.map((tab) => (
              <button
                key={tab.id}
                type="button"
                onClick={() => setFilter(tab.id)}
                className={`rounded-md px-3 py-1.5 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                  filter === tab.id
                    ? 'bg-white text-[var(--text-primary)] shadow-xs'
                    : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                }`}
              >
                {tab.label}
              </button>
            ))}
          </div>

          <div className="relative w-full sm:w-64">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--text-muted)]" />
            <label htmlFor="audit-search" className="sr-only">Filter audit findings</label>
            <input
              id="audit-search"
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search component or file..."
              className="w-full rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] py-1.5 pl-8 pr-3 text-xs text-[var(--text-primary)] focus:border-[var(--accent-primary)] focus:bg-white focus:outline-none"
            />
          </div>
        </div>

        <div className="mt-5 divide-y divide-[var(--border-hairline)]">
          {filteredItems.length === 0 ? (
            <p className="py-8 text-center text-sm text-[var(--text-muted)]">
              No audit findings match &ldquo;{query}&rdquo;.
            </p>
          ) : (
            filteredItems.map((item) => (
              <article key={item.id} className="grid gap-3 py-4 md:grid-cols-[240px_1fr_1fr]">
                <div>
                  <h3 className="font-display text-sm font-semibold text-[var(--text-primary)]">
                    {item.component}
                  </h3>
                  <p className="mt-0.5 break-all font-mono text-[11px] text-[var(--text-muted)]">
                    {item.path}
                  </p>
                  <p className="mt-1.5 text-xs font-medium capitalize text-[var(--text-secondary)]">
                    Action: <span className={
                      item.disposition === 'preserve'
                        ? 'text-[var(--success-primary)]'
                        : item.disposition === 'remove'
                          ? 'text-[var(--danger-primary)]'
                          : item.disposition === 'add'
                            ? 'text-[var(--warning-primary)]'
                            : 'text-[var(--accent-primary)]'
                    }>{item.disposition}</span>
                    <span aria-hidden="true"> · </span>
                    <span>{item.severity}</span>
                  </p>
                </div>
                <div>
                  <p className="text-[11px] font-medium text-[var(--text-muted)]">Original Joyride Behavior</p>
                  <p className="mt-1 text-xs leading-relaxed text-[var(--text-secondary)]">
                    {item.originalBehavior}
                  </p>
                </div>
                <div>
                  <p className="text-[11px] font-medium text-[var(--text-muted)]">RV Assistant Fork Plan</p>
                  <p className="mt-1 text-xs leading-relaxed text-[var(--text-primary)]">
                    {item.rvAssistantPlan}
                  </p>
                </div>
              </article>
            ))
          )}
        </div>
      </section>

      {/* Permissions & Dependencies */}
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-white p-6">
          <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
            Android Manifest Permissions
          </h2>
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-[var(--border-hairline)] text-[var(--text-muted)]">
                  <th className="pb-2 pr-3 font-medium">Permission</th>
                  <th className="pb-2 font-medium">RV Assistant Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--border-hairline)]">
                {JOYRIDE_PERMISSIONS.map((perm) => (
                  <tr key={perm.name}>
                    <td className="py-2.5 pr-3 align-top">
                      <p className="font-mono text-[11px] text-[var(--text-primary)]">{perm.name}</p>
                      <p className="mt-0.5 text-[11px] text-[var(--text-muted)]">{perm.usage}</p>
                    </td>
                    <td className="py-2.5 align-top text-[var(--text-secondary)]">{perm.rvStatus}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        <section className="rounded-2xl border border-[var(--border-hairline)] bg-white p-6">
          <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
            Gradle Dependencies
          </h2>
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-[var(--border-hairline)] text-[var(--text-muted)]">
                  <th className="pb-2 pr-3 font-medium">Dependency</th>
                  <th className="pb-2 font-medium">Disposition</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--border-hairline)]">
                {JOYRIDE_DEPENDENCIES.map((dep) => (
                  <tr key={dep.coord}>
                    <td className="py-2.5 pr-3 align-top">
                      <p className="font-mono text-[11px] text-[var(--text-primary)]">{dep.coord}</p>
                      <p className="mt-0.5 text-[11px] text-[var(--text-muted)]">{dep.role}</p>
                    </td>
                    <td className="py-2.5 align-top text-[var(--text-secondary)]">{dep.status}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </div>

      {/* Wake-Word Engine Evaluation */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-white p-6">
        <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
          Phase 5: Wake-Word Engine Evaluation (&ldquo;Hello RV&rdquo;)
        </h2>
        <p className="mt-1 text-xs text-[var(--text-secondary)]">
          Gemini API is never polled for continuous wake-word detection. Background wake-word reliability depends on Android OEM battery policies.
        </p>
        <div className="mt-4 overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead>
              <tr className="border-b border-[var(--border-hairline)] text-[var(--text-muted)]">
                <th className="pb-2 pr-4 font-medium">Engine</th>
                <th className="pb-2 pr-4 font-medium">License / Cost</th>
                <th className="pb-2 pr-4 font-medium">Custom Phrase</th>
                <th className="pb-2 pr-4 font-medium">Battery</th>
                <th className="pb-2 font-medium">Recommendation</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border-hairline)]">
              {WAKE_WORD_ENGINES.map((row) => (
                <tr key={row.engine}>
                  <td className="py-3 pr-4 align-top font-medium text-[var(--text-primary)]">
                    <p>{row.engine}</p>
                    <p className="mt-0.5 font-normal text-[11px] text-[var(--text-muted)]">{row.androidSupport}</p>
                  </td>
                  <td className="py-3 pr-4 align-top text-[var(--text-secondary)]">
                    {row.license} · {row.cost}
                  </td>
                  <td className="py-3 pr-4 align-top text-[var(--text-secondary)]">{row.customPhrase}</td>
                  <td className="py-3 pr-4 align-top text-[var(--text-secondary)] tabular-nums">{row.battery}</td>
                  <td className="py-3 align-top text-[var(--text-primary)]">{row.recommendation}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
