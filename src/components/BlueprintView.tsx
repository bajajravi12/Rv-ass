import { Check, Copy, Download, ShieldCheck } from 'lucide-react';
import { useState } from 'react';
import {
  RV_BLUEPRINT_FILES,
  SECURITY_AUDIT_FINDINGS,
  TERMUX_SETUP_STEPS,
} from '../data/rvBlueprint';
import type { TestChecklistItem } from '../lib/types';

interface BlueprintViewProps {
  checklist: TestChecklistItem[];
  onCycleChecklistStatus: (id: string) => void;
}

export function BlueprintView({ checklist, onCycleChecklistStatus }: BlueprintViewProps) {
  const [selectedFileId, setSelectedFileId] = useState(RV_BLUEPRINT_FILES[0].id);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const activeFile = RV_BLUEPRINT_FILES.find((f) => f.id === selectedFileId) ?? RV_BLUEPRINT_FILES[0];

  const handleCopy = async (id: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedId(id);
      window.setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1600);
    } catch {
      // Clipboard unavailable in restricted browser contexts.
    }
  };

  const handleDownloadBundle = () => {
    const markdown = [
      '# RV Assistant Fork Blueprint (from fundotinc/joyride v0.1.25)',
      '',
      'MIT License Attribution preserved: Copyright (c) 2026 Thomas Dimson and contributors.',
      '',
      'NOTE: This web sandbox cannot execute Gradle or emit a signed Android APK.',
      'Build the APK using JDK 21 + Android SDK 37 on a Linux/Termux-compatible host or CI runner.',
      '',
      ...RV_BLUEPRINT_FILES.flatMap((file) => [
        `## ${file.targetPath}`,
        file.summary,
        '',
        '```' + file.language,
        file.content,
        '```',
        '',
      ]),
    ].join('\n');

    const blob = new Blob([markdown], { type: 'text/markdown;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'rv-assistant-fork-blueprint.md';
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  };

  const passedCount = checklist.filter((item) => item.status === 'passed').length;

  return (
    <div className="mx-auto max-w-7xl space-y-6 px-4 py-6 sm:px-6 lg:py-8">
      {/* Intro & APK Honesty Banner */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
        <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
          <div className="max-w-3xl">
            <h1 className="font-display text-2xl font-bold tracking-tight text-[var(--text-primary)]">
              Phases 2–10: Android Fork Blueprint &amp; Termux Proxy
            </h1>
            <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">
              Ready-to-drop-in Kotlin, Gradle, AccessibilityService, and local Termux Node.js proxy code adapted directly from
              <span className="font-mono text-xs text-[var(--text-primary)]"> fundotinc/joyride</span>.
            </p>
            <p className="mt-2 rounded-lg border border-[var(--warning-border)] bg-[var(--warning-soft)] px-3 py-2 text-xs text-[var(--warning-primary)]">
              Real native Android source code is now implemented in <span className="font-mono">/android/</span> (Kotlin, Jetpack Compose, AccessibilityService, DataStore, OkHttp, JUnit tests) with CI APK workflow at <span className="font-mono">.github/workflows/android-apk.yml</span>. This sandbox has no JDK/Android SDK, so compile the APK via GitHub Actions or Android Studio.
            </p>
          </div>
          <button
            type="button"
            onClick={handleDownloadBundle}
            className="inline-flex items-center gap-2 rounded-lg bg-[var(--accent-primary)] px-4 py-2.5 text-xs font-semibold text-[var(--accent-on-primary)] hover:bg-[var(--accent-primary-hover)] transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Download className="h-3.5 w-3.5" />
            <span>Download Fork Bundle</span>
          </button>
        </div>
      </section>

      {/* Code Module Explorer */}
      <section className="grid gap-4 rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-4 lg:grid-cols-[270px_minmax(0,1fr)] lg:p-6">
        <div className="flex flex-col gap-1.5">
          <h2 className="mb-1 px-2 font-display text-sm font-semibold text-[var(--text-primary)]">
            Fork Source Files
          </h2>
          {RV_BLUEPRINT_FILES.map((file) => {
            const active = file.id === activeFile.id;
            return (
              <button
                key={file.id}
                type="button"
                onClick={() => setSelectedFileId(file.id)}
                className={`rounded-xl px-3 py-2.5 text-left transition-colors cursor-pointer ${
                  active
                    ? 'bg-[var(--accent-soft)] text-[var(--accent-primary)]'
                    : 'text-[var(--text-secondary)] hover:bg-[var(--bg-canvas)] hover:text-[var(--text-primary)]'
                }`}
              >
                <p className="font-mono text-xs font-medium">{file.filename}</p>
                <p className="mt-0.5 text-[11px] opacity-80">{file.phase}</p>
              </button>
            );
          })}
        </div>

        <div className="min-w-0 flex flex-col rounded-xl border border-[var(--border-strong)] bg-[#040a14] text-slate-100">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-hairline)] px-4 py-3">
            <div className="min-w-0">
              <p className="truncate font-mono text-xs font-medium text-[var(--text-primary)]">{activeFile.targetPath}</p>
              <p className="mt-0.5 text-[11px] text-[var(--text-muted)]">{activeFile.summary}</p>
            </div>
            <button
              type="button"
              onClick={() => handleCopy(activeFile.id, activeFile.content)}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-strong)] bg-[var(--bg-subtle)] px-3 py-1.5 text-xs font-medium text-[var(--text-primary)] hover:border-[var(--accent-primary)] whitespace-nowrap shrink-0 cursor-pointer"
            >
              {copiedId === activeFile.id ? <Check className="h-3.5 w-3.5 text-[var(--success-primary)]" /> : <Copy className="h-3.5 w-3.5" />}
              <span>{copiedId === activeFile.id ? 'Copied' : 'Copy Code'}</span>
            </button>
          </div>
          <pre className="max-h-[480px] overflow-auto p-4 font-mono text-xs leading-relaxed text-[#cfe3f7]">
            <code>{activeFile.content}</code>
          </pre>
        </div>
      </section>

      {/* Termux Setup & Build Steps */}
      <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
        <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
          Termux &amp; Android Build Instructions
        </h2>
        <div className="mt-4 space-y-4">
          {TERMUX_SETUP_STEPS.map((step) => (
            <div key={step.title} className="border-t border-[var(--border-hairline)] pt-4 first:border-t-0 first:pt-0">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-sm font-semibold text-[var(--text-primary)]">{step.title}</h3>
                <button
                  type="button"
                  onClick={() => handleCopy(step.title, step.command)}
                  className="inline-flex items-center gap-1 text-xs font-medium text-[var(--accent-primary)] hover:underline cursor-pointer"
                >
                  {copiedId === step.title ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
                  <span>{copiedId === step.title ? 'Copied' : 'Copy command'}</span>
                </button>
              </div>
              <pre className="mt-2 overflow-x-auto rounded-lg bg-[var(--bg-subtle)] px-3.5 py-2.5 font-mono text-xs text-[var(--text-primary)]">
                {step.command}
              </pre>
              <p className="mt-1.5 text-xs text-[var(--text-secondary)]">{step.note}</p>
            </div>
          ))}
        </div>
      </section>

      {/* 14-Point Testing Checklist & Security Report */}
      <div className="grid gap-6 lg:grid-cols-2">
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
          <div className="flex items-center justify-between gap-2">
            <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
              Phase 10: 14-Point Test Checklist
            </h2>
            <span className="text-xs font-medium text-[var(--text-secondary)] tabular-nums">
              {passedCount} / {checklist.length} passed
            </span>
          </div>
          <p className="mt-1 text-xs text-[var(--text-muted)]">
            Click any row status to cycle between Untested, Passed, and Blocked. Saved locally.
          </p>
          <div className="mt-4 divide-y divide-[var(--border-hairline)]">
            {checklist.map((item) => (
              <div key={item.id} className="flex items-start justify-between gap-3 py-2.5">
                <div className="min-w-0">
                  <p className="text-xs font-medium text-[var(--text-primary)] tabular-nums">
                    {item.number}. {item.label}
                  </p>
                  <p className="mt-0.5 text-[11px] text-[var(--text-muted)]">{item.note}</p>
                </div>
                <button
                  type="button"
                  onClick={() => onCycleChecklistStatus(item.id)}
                  className={`rounded-md px-2.5 py-1 text-[11px] font-medium capitalize transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                    item.status === 'passed'
                      ? 'bg-[var(--success-soft)] text-[var(--success-primary)]'
                      : item.status === 'blocked'
                        ? 'bg-[var(--danger-soft)] text-[var(--danger-primary)]'
                        : 'bg-[var(--bg-subtle)] text-[var(--text-secondary)]'
                  }`}
                >
                  {item.status}
                </button>
              </div>
            ))}
          </div>
        </section>

        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-6">
          <h2 className="font-display text-base font-semibold text-[var(--text-primary)]">
            Security Audit Report
          </h2>
          <div className="mt-4 space-y-4">
            {SECURITY_AUDIT_FINDINGS.map((finding) => (
              <div key={finding.id} className="flex items-start gap-3 border-t border-[var(--border-hairline)] pt-3.5 first:border-t-0 first:pt-0">
                <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-[var(--success-primary)]" />
                <div>
                  <p className="text-xs font-semibold text-[var(--text-primary)]">
                    {finding.title}
                    <span className="ml-2 font-normal text-[var(--text-muted)]">· {finding.status}</span>
                  </p>
                  <p className="mt-1 text-xs leading-relaxed text-[var(--text-secondary)]">
                    {finding.detail}
                  </p>
                </div>
              </div>
            ))}
          </div>
        </section>
      </div>
    </div>
  );
}
