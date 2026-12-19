import { Mic, MicOff } from 'lucide-react';

export type SiriOrbMode = 'idle' | 'wake_standby' | 'listening' | 'speaking' | 'thinking';

interface SiriOrbProps {
  mode: SiriOrbMode;
  onClick: () => void;
  ariaLabel: string;
  ariaPressed: boolean;
}

/**
 * Siri-inspired glowing dark/light-blue interactive voice orb.
 * Animates overlapping conic/radial fluid layers purely via GPU-composited transforms & opacity.
 */
export function SiriOrb({ mode, onClick, ariaLabel, ariaPressed }: SiriOrbProps) {
  const isActive = mode === 'listening' || mode === 'speaking';
  const isStandby = mode === 'wake_standby';
  const isThinking = mode === 'thinking';

  const outerRingClass = isActive
    ? 'siri-spin-fast'
    : isThinking
      ? 'siri-spin-fast'
      : isStandby
        ? 'siri-spin'
        : '';

  const innerRingClass = isActive
    ? 'siri-spin-reverse-fast'
    : isThinking
      ? 'siri-spin-reverse'
      : isStandby
        ? 'siri-spin-reverse'
        : '';

  const glowScaleClass = isActive
    ? 'siri-breathe-fast opacity-95'
    : isStandby || isThinking
      ? 'siri-breathe opacity-75'
      : 'opacity-40';

  return (
    <div className="relative flex h-32 w-32 items-center justify-center">
      {/* Expanding ripple rings during active listening, speaking, or wake standby */}
      {(isActive || isStandby) && (
        <>
          <span
            aria-hidden="true"
            className={`pointer-events-none absolute inset-4 rounded-full border border-[var(--accent-primary)]/45 ${
              isActive ? 'siri-ripple' : 'opacity-25'
            }`}
          />
          {isActive && (
            <span
              aria-hidden="true"
              className="pointer-events-none absolute inset-4 rounded-full border border-[var(--accent-ice)]/35 siri-ripple-delayed"
            />
          )}
        </>
      )}

      {/* Ambient diffuse halo */}
      <span
        aria-hidden="true"
        className={`pointer-events-none absolute inset-2 rounded-full transition-opacity duration-300 ${glowScaleClass}`}
        style={{
          background: isActive
            ? 'radial-gradient(circle, rgba(125,211,252,0.52) 0%, rgba(56,189,248,0.28) 42%, rgba(29,78,216,0.08) 70%, transparent 100%)'
            : 'radial-gradient(circle, rgba(56,189,248,0.38) 0%, rgba(37,99,235,0.16) 52%, transparent 78%)',
          filter: 'blur(12px)',
        }}
      />

      {/* Outer rotating Siri fluid ribbon */}
      <span
        aria-hidden="true"
        className={`pointer-events-none absolute inset-3 rounded-full transition-opacity duration-300 ${outerRingClass} ${
          isActive ? 'opacity-100' : isStandby || isThinking ? 'opacity-85' : 'opacity-45'
        }`}
        style={{
          background:
            'conic-gradient(from 0deg, rgba(56,189,248,0.95), rgba(125,211,252,0.22), rgba(37,99,235,0.88), rgba(186,230,253,0.92), rgba(14,165,233,0.2), rgba(56,189,248,0.95))',
          maskImage: 'radial-gradient(circle, transparent 54%, black 57%, black 100%)',
          WebkitMaskImage: 'radial-gradient(circle, transparent 54%, black 57%, black 100%)',
        }}
      />

      {/* Counter-rotating soft light-blue inner wave */}
      <span
        aria-hidden="true"
        className={`pointer-events-none absolute inset-[18px] rounded-full transition-opacity duration-300 ${innerRingClass} ${
          isActive ? 'opacity-95' : isStandby || isThinking ? 'opacity-70' : 'opacity-30'
        }`}
        style={{
          background:
            'conic-gradient(from 140deg, transparent 0deg, rgba(186,230,253,0.9) 85deg, transparent 170deg, rgba(56,189,248,0.85) 265deg, transparent 360deg)',
          filter: 'blur(1px)',
        }}
      />

      {/* Interactive tactile dark-glass orb button */}
      <button
        type="button"
        onClick={onClick}
        aria-label={ariaLabel}
        aria-pressed={ariaPressed}
        className="relative z-10 flex h-20 w-20 items-center justify-center rounded-full border border-[var(--accent-ice)]/50 shadow-lg transition-transform duration-150 hover:scale-105 active:scale-95 focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[var(--accent-primary)] cursor-pointer"
        style={{
          background: isActive
            ? 'radial-gradient(circle at 32% 28%, #bae6fd 0%, #38bdf8 34%, #0284c7 72%, #0c2444 100%)'
            : 'radial-gradient(circle at 32% 28%, #38bdf8 0%, #0e3a66 48%, #07162a 100%)',
          boxShadow: isActive
            ? '0 0 28px rgba(56, 189, 248, 0.55), inset 0 1px 10px rgba(224, 242, 254, 0.65)'
            : '0 0 18px rgba(56, 189, 248, 0.25), inset 0 1px 8px rgba(125, 211, 252, 0.35)',
        }}
      >
        {mode === 'listening' ? (
          <MicOff className="h-8 w-8 text-[#061322] drop-shadow-sm" />
        ) : (
          <Mic className={`h-8 w-8 ${isActive ? 'text-[#061322]' : 'text-[#eaf4ff]'} drop-shadow-sm`} />
        )}
      </button>
    </div>
  );
}
