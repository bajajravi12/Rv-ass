import type {
  ActionValidationResult,
  AllowedActionName,
  AndroidAppId,
  AccessibilityNode,
} from './types';

export const ALLOWED_ACTIONS: readonly AllowedActionName[] = [
  'open_app',
  'web_search',
  'youtube_search',
  'open_url',
  'read_screen',
  'click_element',
  'enter_text',
  'scroll_screen',
  'get_foreground_app',
  'summarize_page',
  'prepare_message',
] as const;

export const ANDROID_APP_REGISTRY: Record<
  AndroidAppId,
  { label: string; packageName: string; aliases: string[] }
> = {
  home: {
    label: 'Home',
    packageName: 'com.android.launcher',
    aliases: ['home', 'launcher', 'desktop', 'home screen', 'होम'],
  },
  chrome: {
    label: 'Chrome',
    packageName: 'com.android.chrome',
    aliases: ['chrome', 'browser', 'google chrome', 'web', 'क्रोम', 'ब्राउज़र'],
  },
  whatsapp: {
    label: 'WhatsApp',
    packageName: 'com.whatsapp',
    aliases: ['whatsapp', 'whats app', 'wa', 'chat', 'व्हाट्सएप', 'व्हाट्सऐप'],
  },
  youtube: {
    label: 'YouTube',
    packageName: 'com.google.android.youtube',
    aliases: ['youtube', 'you tube', 'yt', 'videos', 'यूट्यूब'],
  },
  telegram: {
    label: 'Telegram',
    packageName: 'org.telegram.messenger',
    aliases: ['telegram', 'tg', 'tele', 'टेलीग्राम'],
  },
  instagram: {
    label: 'Instagram',
    packageName: 'com.instagram.android',
    aliases: ['instagram', 'insta', 'ig', 'इंस्टाग्राम'],
  },
  gmail: {
    label: 'Gmail',
    packageName: 'com.google.android.gm',
    aliases: ['gmail', 'email', 'mail', 'जीमेल', 'ईमेल'],
  },
  spotify: {
    label: 'Spotify',
    packageName: 'com.spotify.music',
    aliases: ['spotify', 'music', 'songs', 'स्पॉटिफाई'],
  },
  playstore: {
    label: 'Play Store',
    packageName: 'com.android.vending',
    aliases: ['play store', 'playstore', 'google play', 'store', 'प्ले स्टोर'],
  },
  files: {
    label: 'Files',
    packageName: 'com.google.android.apps.nbu.files',
    aliases: ['files', 'file manager', 'my files', 'downloads', 'फाइल्स'],
  },
  phone: {
    label: 'Phone',
    packageName: 'com.google.android.dialer',
    aliases: ['phone', 'dialer', 'call', 'calls', 'फोन'],
  },
  settings: {
    label: 'Settings',
    packageName: 'com.android.settings',
    aliases: ['settings', 'setting', 'system settings', 'preferences', 'सेटिंग', 'सेटिंग्स'],
  },
  gallery: {
    label: 'Gallery',
    packageName: 'com.google.android.apps.photos',
    aliases: ['gallery', 'photos', 'pictures', 'album', 'गैलरी', 'फोटो'],
  },
  camera: {
    label: 'Camera',
    packageName: 'com.android.camera2',
    aliases: ['camera', 'cam', 'कैमरा'],
  },
  maps: {
    label: 'Maps',
    packageName: 'com.google.android.apps.maps',
    aliases: ['maps', 'google maps', 'navigation', 'मैप्स', 'नक्शा'],
  },
  calculator: {
    label: 'Calculator',
    packageName: 'com.google.android.calculator',
    aliases: ['calculator', 'calc', 'कैलकुलेटर'],
  },
  clock: {
    label: 'Clock',
    packageName: 'com.google.android.deskclock',
    aliases: ['clock', 'alarm', 'timer', 'घड़ी', 'अलार्म'],
  },
};

export interface PermissionFlags {
  screenShare: boolean;
  accessibility: boolean;
  confirmSensitiveActions: boolean;
}

const SENSITIVE_FIELD_PATTERNS = [
  /password/i,
  /passcode/i,
  /\botp\b/i,
  /\bpin\b/i,
  /\bcvv\b/i,
  /card\s*number/i,
  /bank\s*account/i,
  /upi\s*pin/i,
  /secret\s*key/i,
  /api\s*key/i,
];

const PRIVATE_HOST_PATTERNS = [
  /^localhost$/i,
  /^127\./,
  /^10\./,
  /^192\.168\./,
  /^169\.254\./,
  /^172\.(1[6-9]|2\d|3[0-1])\./,
  /^0\./,
  /^\[::1\]$/,
  /\.local$/i,
];

export function resolveAndroidApp(rawName: unknown): AndroidAppId | null {
  if (typeof rawName !== 'string') return null;
  const cleaned = rawName.trim().toLowerCase();
  if (!cleaned) return null;

  for (const [appId, entry] of Object.entries(ANDROID_APP_REGISTRY) as Array<
    [AndroidAppId, { label: string; packageName: string; aliases: string[] }]
  >) {
    if (
      cleaned === appId ||
      cleaned === entry.packageName.toLowerCase() ||
      entry.aliases.includes(cleaned)
    ) {
      return appId;
    }
  }
  return null;
}

export function validateExternalUrl(rawUrl: unknown): { ok: boolean; url?: string; reason?: string } {
  if (typeof rawUrl !== 'string' || !rawUrl.trim()) {
    return { ok: false, reason: 'URL must be a non-empty string.' };
  }
  const trimmed = rawUrl.trim();
  if (trimmed.length > 1024) {
    return { ok: false, reason: 'URL exceeds maximum permitted length (1024 chars).' };
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return { ok: false, reason: 'URL format is invalid.' };
  }

  if (parsed.protocol !== 'https:') {
    return { ok: false, reason: `Only https:// URLs are permitted (blocked "${parsed.protocol}").` };
  }

  const hostname = parsed.hostname.toLowerCase();
  if (PRIVATE_HOST_PATTERNS.some((pattern) => pattern.test(hostname))) {
    return { ok: false, reason: `Private or local host "${hostname}" is blocked.` };
  }

  return { ok: true, url: parsed.toString() };
}

export function isSensitiveField(label: string, explicitFlag = false): boolean {
  if (explicitFlag) return true;
  return SENSITIVE_FIELD_PATTERNS.some((pattern) => pattern.test(label));
}

export function sanitizeScreenNodes(nodes: AccessibilityNode[]): AccessibilityNode[] {
  return nodes.map((node) => {
    const sensitive = isSensitiveField(node.label, node.sensitive);
    if (!sensitive) return node;
    return {
      ...node,
      sensitive: true,
      value: '[REDACTED — sensitive field protected]',
      description: 'Masked by RV Assistant privacy policy (modeled on SkydiveEditor.sensitive).',
    };
  });
}

function cleanText(value: unknown, maxLen: number): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim().replace(/\s+/g, ' ');
  if (!trimmed || trimmed.length > maxLen) return null;
  return trimmed;
}

export function validateToolAction(
  rawName: string,
  rawArgs: Record<string, unknown> | undefined,
  permissions: PermissionFlags,
): ActionValidationResult {
  const name = rawName.trim();
  if (!ALLOWED_ACTIONS.includes(name as AllowedActionName)) {
    return {
      valid: false,
      reason: `Action "${name}" is not in the RV Assistant allowlist. Unrestricted execution is blocked.`,
    };
  }

  const action = name as AllowedActionName;
  const args = rawArgs && typeof rawArgs === 'object' ? rawArgs : {};

  switch (action) {
    case 'open_app': {
      const appId = resolveAndroidApp(args.app ?? args.app_name);
      if (!appId) {
        const supported = Object.entries(ANDROID_APP_REGISTRY)
          .filter(([id]) => id !== 'home')
          .map(([, entry]) => entry.label)
          .join(', ');
        return {
          valid: false,
          action,
          reason: `Unsupported app "${String(args.app ?? args.app_name ?? '')}". Allowed: ${supported}.`,
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { app: appId, label: ANDROID_APP_REGISTRY[appId].label },
      };
    }

    case 'web_search': {
      const query = cleanText(args.query, 240);
      if (!query) {
        return { valid: false, action, reason: 'Search query must be 1–240 characters.' };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { query },
      };
    }

    case 'youtube_search': {
      const query = cleanText(args.query, 240);
      if (!query) {
        return { valid: false, action, reason: 'YouTube search query must be 1–240 characters.' };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { query },
      };
    }

    case 'open_url': {
      const check = validateExternalUrl(args.url);
      if (!check.ok || !check.url) {
        return { valid: false, action, reason: check.reason || 'Blocked URL.' };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { url: check.url },
      };
    }

    case 'read_screen': {
      if (!permissions.screenShare) {
        return {
          valid: false,
          action,
          requiresPermission: 'screen_share',
          reason: 'Screen-sharing permission is disabled. Enable it in Settings before reading visible screen text.',
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { redactSensitive: true },
      };
    }

    case 'click_element': {
      if (!permissions.accessibility) {
        return {
          valid: false,
          action,
          requiresPermission: 'accessibility',
          reason: 'Accessibility permission is disabled. Enable RV Controls in Settings before tapping UI elements.',
        };
      }
      const label = cleanText(args.element_label ?? args.label, 120);
      if (!label) {
        return { valid: false, action, reason: 'Element label must be 1–120 characters.' };
      }
      if (isSensitiveField(label)) {
        return {
          valid: false,
          action,
          reason: `Refused to tap sensitive element "${label}". Passwords, OTPs, and payment fields require direct user input.`,
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { label },
      };
    }

    case 'enter_text': {
      if (!permissions.accessibility) {
        return {
          valid: false,
          action,
          requiresPermission: 'accessibility',
          reason: 'Accessibility permission is disabled. Enable RV Controls before entering text.',
        };
      }
      const text = cleanText(args.text, 500);
      const fieldLabel = typeof args.field_label === 'string' ? args.field_label.trim() : '';
      if (!text) {
        return { valid: false, action, reason: 'Text input must be 1–500 characters.' };
      }
      if (fieldLabel && isSensitiveField(fieldLabel)) {
        return {
          valid: false,
          action,
          reason: `Refused to type into sensitive field "${fieldLabel}". Passwords, OTPs, and PINs require direct user input.`,
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { text, fieldLabel },
      };
    }

    case 'scroll_screen': {
      if (!permissions.accessibility) {
        return {
          valid: false,
          action,
          requiresPermission: 'accessibility',
          reason: 'Accessibility permission is disabled. Enable RV Controls in Settings before scrolling.',
        };
      }
      const direction = typeof args.direction === 'string' ? args.direction.toLowerCase().trim() : 'down';
      if (direction !== 'up' && direction !== 'down' && direction !== 'back' && direction !== 'home') {
        return { valid: false, action, reason: 'Scroll direction must be "up", "down", "back", or "home".' };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { direction },
      };
    }

    case 'get_foreground_app': {
      return {
        valid: true,
        action,
        normalizedArgs: {},
      };
    }

    case 'summarize_page': {
      if (args.url !== undefined && args.url !== '') {
        const check = validateExternalUrl(args.url);
        if (!check.ok || !check.url) {
          return { valid: false, action, reason: check.reason || 'Invalid URL for page summary.' };
        }
        return {
          valid: true,
          action,
          normalizedArgs: { url: check.url },
        };
      }
      if (!permissions.screenShare) {
        return {
          valid: false,
          action,
          requiresPermission: 'screen_share',
          reason: 'Screen-sharing permission is disabled. Enable it in Settings to summarize the active screen.',
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { source: 'active_screen' },
      };
    }

    case 'prepare_message': {
      const recipient = cleanText(args.recipient, 80);
      const message = cleanText(args.message, 500);
      if (!recipient || !message) {
        return {
          valid: false,
          action,
          reason: 'Message draft requires both a recipient (1–80 chars) and message body (1–500 chars).',
        };
      }
      return {
        valid: true,
        action,
        normalizedArgs: { recipient, message, platform: 'whatsapp' },
        requiresConfirmation: true,
        confirmationPrompt: `Send WhatsApp message to ${recipient}: "${message}"?`,
      };
    }
  }
}

export function matchWakeWord(
  transcript: string,
  wakePhrase = 'vini',
  sensitivity = 0.7,
): { matched: boolean; remainder: string; confidence: number } {
  const normalizedTranscript = transcript.trim().toLowerCase().replace(/[.,!?।]+/g, ' ').replace(/\s+/g, ' ');
  const normalizedPhrase = wakePhrase.trim().toLowerCase().replace(/[.,!?।]+/g, ' ').replace(/\s+/g, ' ');
  if (!normalizedTranscript || !normalizedPhrase) {
    return { matched: false, remainder: '', confidence: 0 };
  }

  const isDefaultVini = ['vini', 'vinny', 'vinnie', 'veeni', 'wini', 'winnie', 'विनी', 'वीनी'].includes(normalizedPhrase);
  const variants = new Set<string>([normalizedPhrase]);

  if (isDefaultVini) {
    ['vini', 'vinny', 'vinnie', 'veeni', 'wini', 'winnie', 'विनी', 'वीनी'].forEach((v) => variants.add(v));
    if (sensitivity >= 0.72) {
      ['veeny', 'veni', 'bini', 'binny', 'we knee'].forEach((v) => variants.add(v));
    }
  }

  for (const variant of variants) {
    const escaped = variant.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const match = new RegExp(`^${escaped}(?:\\s+(.*))?$`).exec(normalizedTranscript);
    if (match) {
      const remainder = (match[1] ?? '').trim();
      const confidence = variant === normalizedPhrase ? 1 : variant.startsWith('vin') ? 0.92 : 0.8;
      return { matched: true, remainder, confidence };
    }
  }

  return { matched: false, remainder: '', confidence: 0 };
}

export function buildSafeGoogleSearchUrl(query: string): string {
  return `https://www.google.com/search?q=${encodeURIComponent(query.trim())}`;
}

export function buildSafeYouTubeSearchUrl(query: string): string {
  return `https://www.youtube.com/results?search_query=${encodeURIComponent(query.trim())}`;
}

/**
 * Critically damped spring animation engine for 5 voice spectrum bars.
 * Ported directly from fundotinc/joyride's VoiceBars.kt (SPRING_TIME_MS = 52f).
 */
export const VOICE_BARS_COUNT = 5;
const SPRING_TIME_MS = 52;

export class VoiceBarsEngine {
  readonly heights: number[];
  private readonly targets: number[];
  private readonly velocities: number[];
  private lastUpdate = -1;

  constructor(count = VOICE_BARS_COUNT) {
    this.heights = new Array(count).fill(0);
    this.targets = new Array(count).fill(0);
    this.velocities = new Array(count).fill(0);
  }

  setLevels(bands: number[], nowMs: number): boolean {
    this.advance(nowMs);
    let changed = false;
    for (let i = 0; i < this.targets.length; i++) {
      const raw = bands[i] ?? 0;
      const next = Math.max(0, Math.min(1, Number.isFinite(raw) ? raw : 0));
      if (Math.abs(next - this.targets[i]) >= 0.04 || (next === 0 && this.targets[i] !== 0)) {
        this.targets[i] = next;
        changed = true;
      }
    }
    if (!changed || this.lastUpdate >= 0) return false;
    this.lastUpdate = nowMs;
    return true;
  }

  advance(nowMs: number): boolean {
    if (this.lastUpdate < 0) return false;
    if (nowMs <= this.lastUpdate) return true;
    const dt = (nowMs - this.lastUpdate) / SPRING_TIME_MS;
    const decay = Math.exp(-dt);
    let moving = false;

    for (let i = 0; i < this.heights.length; i++) {
      const offset = this.heights[i] - this.targets[i];
      const step = (this.velocities[i] + offset) * dt;
      const next = (offset + step) * decay;
      const velocity = (this.velocities[i] - step) * decay;
      if (Math.abs(next) < 0.005 && Math.abs(velocity) < 0.005) {
        this.heights[i] = this.targets[i];
        this.velocities[i] = 0;
      } else {
        this.heights[i] = this.targets[i] + next;
        this.velocities[i] = velocity;
        moving = true;
      }
    }

    this.lastUpdate = moving ? nowMs : -1;
    return moving;
  }

  reset(): void {
    this.heights.fill(0);
    this.targets.fill(0);
    this.velocities.fill(0);
    this.lastUpdate = -1;
  }
}
