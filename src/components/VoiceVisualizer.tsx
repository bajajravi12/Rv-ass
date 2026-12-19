import { useEffect, useRef, useState } from 'react';
import { VOICE_BARS_COUNT, VoiceBarsEngine } from '../lib/actionEngine';

interface VoiceVisualizerProps {
  mode: 'idle' | 'wake_standby' | 'listening' | 'speaking' | 'thinking';
}

/**
 * 5-band critically damped spring visualizer ported from fundotinc/joyride's VoiceBars.kt.
 */
export function VoiceVisualizer({ mode }: VoiceVisualizerProps) {
  const engineRef = useRef<VoiceBarsEngine>(new VoiceBarsEngine(VOICE_BARS_COUNT));
  const [heights, setHeights] = useState<number[]>(() => new Array(VOICE_BARS_COUNT).fill(0.14));

  useEffect(() => {
    let rafId = 0;
    let tickTimer = 0;

    const pushLevels = () => {
      const now = performance.now();
      let levels: number[];
      if (mode === 'listening') {
        levels = Array.from({ length: VOICE_BARS_COUNT }, (_, i) => {
          const centerWeight = 1 - Math.abs(i - 2) * 0.16;
          return Math.min(1, 0.25 + Math.random() * 0.72 * centerWeight);
        });
      } else if (mode === 'speaking') {
        levels = Array.from({ length: VOICE_BARS_COUNT }, (_, i) => {
          const wave = 0.5 + 0.45 * Math.sin(now / 120 + i * 0.9);
          return Math.max(0.18, Math.min(0.95, wave));
        });
      } else if (mode === 'thinking') {
        levels = Array.from({ length: VOICE_BARS_COUNT }, (_, i) => {
          const phase = (now / 280 - i * 0.55) % (Math.PI * 2);
          return 0.18 + 0.26 * (0.5 + 0.5 * Math.sin(phase));
        });
      } else if (mode === 'wake_standby') {
        levels = [0.14, 0.2, 0.26, 0.2, 0.14];
      } else {
        levels = [0.12, 0.16, 0.22, 0.16, 0.12];
      }
      engineRef.current.setLevels(levels, now);
    };

    const loop = () => {
      const now = performance.now();
      engineRef.current.advance(now);
      setHeights([...engineRef.current.heights]);
      rafId = requestAnimationFrame(loop);
    };

    pushLevels();
    const intervalMs = mode === 'idle' ? 900 : mode === 'wake_standby' ? 600 : 85;
    tickTimer = window.setInterval(pushLevels, intervalMs);
    rafId = requestAnimationFrame(loop);

    return () => {
      clearInterval(tickTimer);
      cancelAnimationFrame(rafId);
    };
  }, [mode]);

  const barColor =
    mode === 'listening'
      ? 'bg-[var(--accent-ice)] shadow-[0_0_8px_rgba(125,211,252,0.75)]'
      : mode === 'speaking'
        ? 'bg-[var(--accent-primary)] shadow-[0_0_8px_rgba(56,189,248,0.6)]'
        : mode === 'thinking'
          ? 'bg-sky-500/80'
          : mode === 'wake_standby'
            ? 'bg-sky-400/70'
            : 'bg-[var(--border-strong)]';

  return (
    <div
      className="flex h-10 items-center justify-center gap-1.5"
      role="img"
      aria-label={`Voice activity visualizer: ${mode.replace('_', ' ')}`}
    >
      {heights.map((h, i) => (
        <span
          key={i}
          className={`w-1.5 rounded-full transition-colors duration-150 ${barColor}`}
          style={{
            height: '36px',
            transform: `scaleY(${Math.max(0.14, Math.min(1, h)).toFixed(3)})`,
            transformOrigin: 'center',
          }}
        />
      ))}
    </div>
  );
}
