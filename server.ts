import dotenv from 'dotenv';
import express from 'express';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import { GoogleGenAI } from '@google/genai';

dotenv.config();

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT || 3000);
const isProduction = process.env.NODE_ENV === 'production';

function getGeminiClient(): GoogleGenAI | null {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey || !apiKey.trim()) return null;
  return new GoogleGenAI({
    apiKey: apiKey.trim(),
    httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
  });
}

function resolveModel(requested: unknown): 'gemini-helium' | 'gemini-3.5-flash-lite' {
  return requested === 'gemini-3.5-flash-lite' ? 'gemini-3.5-flash-lite' : 'gemini-helium';
}

const RV_TOOLS = [
  {
    type: 'function' as const,
    name: 'open_app',
    description: 'Open an approved Android application on the user device.',
    parameters: {
      type: 'object',
      properties: {
        app: {
          type: 'string',
          enum: [
            'home',
            'chrome',
            'whatsapp',
            'youtube',
            'telegram',
            'instagram',
            'gmail',
            'spotify',
            'playstore',
            'files',
            'phone',
            'settings',
            'gallery',
            'camera',
            'maps',
            'calculator',
            'clock',
          ],
          description: 'Normalized Android app identifier.',
        },
      },
      required: ['app'],
    },
  },
  {
    type: 'function' as const,
    name: 'web_search',
    description: 'Search Google for up-to-date information, exam notifications, syllabi, or web results.',
    parameters: {
      type: 'object',
      properties: {
        query: { type: 'string', description: 'Concise search query text.' },
      },
      required: ['query'],
    },
  },
  {
    type: 'function' as const,
    name: 'youtube_search',
    description: 'Search YouTube for a video, tutorial, lecture, or topic.',
    parameters: {
      type: 'object',
      properties: {
        query: { type: 'string', description: 'YouTube search query.' },
      },
      required: ['query'],
    },
  },
  {
    type: 'function' as const,
    name: 'open_url',
    description: 'Open a specific public https:// URL in the browser.',
    parameters: {
      type: 'object',
      properties: {
        url: { type: 'string', description: 'Full https:// URL.' },
      },
      required: ['url'],
    },
  },
  {
    type: 'function' as const,
    name: 'read_screen',
    description: 'Read visible non-sensitive UI text on the currently active Android screen.',
    parameters: {
      type: 'object',
      properties: {
        reason: { type: 'string', description: 'Short reason why screen text is needed.' },
      },
    },
  },
  {
    type: 'function' as const,
    name: 'click_element',
    description: 'Tap a visible non-sensitive button or item by its accessible label.',
    parameters: {
      type: 'object',
      properties: {
        label: { type: 'string', description: 'Visible text label of the button or item to tap.' },
      },
      required: ['label'],
    },
  },
  {
    type: 'function' as const,
    name: 'enter_text',
    description: 'Type text into a visible non-sensitive editable input field on the active Android screen.',
    parameters: {
      type: 'object',
      properties: {
        field_label: { type: 'string', description: 'Optional visible hint or label of the target input field.' },
        text: { type: 'string', description: 'Plain text to type into the field (never passwords or OTPs).' },
      },
      required: ['text'],
    },
  },
  {
    type: 'function' as const,
    name: 'scroll_screen',
    description: 'Scroll the active Android screen up, down, navigate back, or return home.',
    parameters: {
      type: 'object',
      properties: {
        direction: { type: 'string', enum: ['up', 'down', 'back', 'home'], description: 'Scroll or navigation direction.' },
      },
      required: ['direction'],
    },
  },
  {
    type: 'function' as const,
    name: 'get_foreground_app',
    description: 'Detect which Android application is currently in the foreground.',
    parameters: {
      type: 'object',
      properties: {},
    },
  },
  {
    type: 'function' as const,
    name: 'summarize_page',
    description: 'Summarize the currently visible screen or an explicit public https:// URL.',
    parameters: {
      type: 'object',
      properties: {
        url: { type: 'string', description: 'Optional https:// URL to summarize.' },
      },
    },
  },
  {
    type: 'function' as const,
    name: 'prepare_message',
    description: 'Prepare a WhatsApp message draft. Always requires explicit user confirmation before sending.',
    parameters: {
      type: 'object',
      properties: {
        recipient: { type: 'string', description: 'Contact name.' },
        message: { type: 'string', description: 'Exact message text to draft.' },
      },
      required: ['recipient', 'message'],
    },
  },
];

function buildSystemInstruction(language: string, screenContext: string): string {
  const langGuide =
    language === 'hi-IN'
      ? 'Respond naturally in concise Hindi (Devanagari script).'
      : language === 'en-US' || language === 'en-IN'
        ? 'Respond naturally in concise English.'
        : 'Respond naturally in friendly Hinglish (Hindi written in Roman script mixed with clear English terms), mirroring the user language if they write Devanagari or pure English.';

  return [
    'You are RV Assistant, an independent Android voice assistant forked from Joyride and powered by Google Gemini.',
    langGuide,
    'Keep spoken replies crisp and helpful (1–3 short sentences) unless the user asks for a detailed summary.',
    'When the user requests an Android action (open app, web search, YouTube search, open URL, read screen, tap button, enter text, scroll/back/home, check foreground app, summarize page, or prepare a WhatsApp message), invoke the matching structured tool immediately.',
    'Never claim to execute arbitrary shell commands, bypass security/CAPTCHAs, read passwords/OTPs, or send messages without confirmation.',
    'Never fabricate URLs or pretend you are offline.',
    `Current virtual Android screen context (redacted for privacy): ${screenContext}`,
  ].join('\n');
}

function extractUrlCitations(interaction: { steps?: Array<Record<string, unknown>> }): Array<{ title?: string; url: string }> {
  const out: Array<{ title?: string; url: string }> = [];
  const seen = new Set<string>();
  for (const step of interaction.steps ?? []) {
    if (step.type === 'model_output' && Array.isArray(step.content)) {
      for (const block of step.content as Array<Record<string, unknown>>) {
        if (block.type === 'text' && Array.isArray(block.annotations)) {
          for (const ann of block.annotations as Array<Record<string, unknown>>) {
            if (ann.type === 'url_citation' && typeof ann.url === 'string' && !seen.has(ann.url)) {
              seen.add(ann.url);
              out.push({
                url: ann.url,
                title: typeof ann.title === 'string' ? ann.title : undefined,
              });
            }
          }
        }
      }
    }
  }
  return out;
}

function friendlyGeminiError(error: unknown): { status: number; message: string } {
  const raw = error instanceof Error ? error.message : String(error);
  if (/API_KEY_INVALID|400|INVALID_ARGUMENT/i.test(raw)) {
    return { status: 400, message: 'Gemini API key appears invalid or request was rejected. Check Settings > Secrets.' };
  }
  if (/PERMISSION_DENIED|403/i.test(raw)) {
    return { status: 403, message: 'Gemini API access denied (403). Verify the configured API key permissions.' };
  }
  if (/RESOURCE_EXHAUSTED|429/i.test(raw)) {
    return { status: 429, message: 'Gemini API quota exceeded (429). Wait briefly or verify quota in Settings > Secrets.' };
  }
  return { status: 502, message: `Gemini request failed: ${raw.slice(0, 180)}` };
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: '1mb' }));

  app.get('/api/health', (_req, res) => {
    res.json({
      ok: true,
      service: 'rv-assistant-server',
      geminiConfigured: Boolean(process.env.GEMINI_API_KEY?.trim()),
    });
  });

  app.post('/api/assistant/test', async (req, res) => {
    const ai = getGeminiClient();
    if (!ai) {
      res.status(503).json({
        ok: false,
        model: resolveModel(req.body?.model),
        message: 'GEMINI_API_KEY is not configured in server environment. Add it in Settings > Secrets.',
      });
      return;
    }

    const model = resolveModel(req.body?.model);
    const start = Date.now();
    try {
      const interaction = await ai.interactions.create({
        model,
        input: 'Reply with exactly: RV Assistant connected.',
        generation_config: { thinking_level: 'low' },
        store: false,
      });
      res.json({
        ok: true,
        model,
        latencyMs: Date.now() - start,
        message: interaction.output_text?.trim() || 'Connected successfully.',
      });
    } catch (error) {
      const mapped = friendlyGeminiError(error);
      res.status(mapped.status).json({
        ok: false,
        model,
        latencyMs: Date.now() - start,
        message: mapped.message,
      });
    }
  });

  app.post('/api/assistant/turn', async (req, res) => {
    const ai = getGeminiClient();
    if (!ai) {
      res.status(503).json({
        error: 'GEMINI_API_KEY is not configured on the server. Configure it in Settings > Secrets to use live Gemini responses.',
      });
      return;
    }

    const message = typeof req.body?.message === 'string' ? req.body.message.trim() : '';
    if (!message || message.length > 1500) {
      res.status(400).json({ error: 'Please enter a command between 1 and 1500 characters.' });
      return;
    }

    const model = resolveModel(req.body?.model);
    const language = typeof req.body?.language === 'string' ? req.body.language : 'hinglish';
    const screenContext =
      typeof req.body?.screenContext === 'string' ? req.body.screenContext.slice(0, 1200) : 'Home screen';
    const history = Array.isArray(req.body?.history) ? req.body.history.slice(-8) : [];

    const conversationTranscript = history
      .filter((item: unknown) => item && typeof item === 'object')
      .map((item: { role?: string; text?: string }) => {
        const speaker = item.role === 'assistant' ? 'Assistant' : 'User';
        return `${speaker}: ${String(item.text ?? '').slice(0, 400)}`;
      })
      .join('\n');

    const promptInput = conversationTranscript
      ? `Recent conversation:\n${conversationTranscript}\n\nLatest user command: ${message}`
      : message;

    try {
      const interaction = await ai.interactions.create({
        model,
        input: promptInput,
        system_instruction: buildSystemInstruction(language, screenContext),
        tools: RV_TOOLS,
        generation_config: { thinking_level: 'low' },
        store: false,
      });

      const rawCalls = (interaction.steps ?? []).filter(
        (step): step is Extract<typeof step, { type: 'function_call' }> => step.type === 'function_call',
      );

      const toolCalls = rawCalls.map((call, idx) => ({
        id: call.id || `call_${Date.now()}_${idx}`,
        name: call.name,
        args: (call.arguments && typeof call.arguments === 'object' ? call.arguments : {}) as Record<string, unknown>,
      }));

      res.json({
        model,
        reply: interaction.output_text?.trim() || '',
        toolCalls,
      });
    } catch (error) {
      const mapped = friendlyGeminiError(error);
      res.status(mapped.status).json({ error: mapped.message });
    }
  });

  app.post('/api/assistant/search', async (req, res) => {
    const ai = getGeminiClient();
    if (!ai) {
      res.status(503).json({ error: 'GEMINI_API_KEY is not configured on the server.' });
      return;
    }

    const query = typeof req.body?.query === 'string' ? req.body.query.trim() : '';
    const url = typeof req.body?.url === 'string' ? req.body.url.trim() : '';
    const language = typeof req.body?.language === 'string' ? req.body.language : 'hinglish';
    const model = resolveModel(req.body?.model);

    if (!query && !url) {
      res.status(400).json({ error: 'Provide either a search query or a public https:// URL.' });
      return;
    }

    const langHint =
      language === 'hi-IN'
        ? 'Summarize in concise Hindi (Devanagari).'
        : language === 'hinglish'
          ? 'Summarize in concise Hinglish (Roman script).'
          : 'Summarize in concise English.';

    try {
      const interaction = url
        ? await ai.interactions.create({
            model,
            input: `Summarize the key information from ${url}. ${langHint}`,
            tools: [{ type: 'url_context' }],
            store: false,
          })
        : await ai.interactions.create({
            model,
            input: `Search for: "${query}". Give a crisp 2–4 sentence spoken summary with concrete facts. ${langHint}`,
            tools: [{ type: 'google_search' }],
            store: false,
          });

      const sources = extractUrlCitations(interaction as unknown as { steps?: Array<Record<string, unknown>> });
      res.json({
        summary: interaction.output_text?.trim() || 'No summary returned.',
        sources,
      });
    } catch (error) {
      const mapped = friendlyGeminiError(error);
      res.status(mapped.status).json({ error: mapped.message });
    }
  });

  if (!isProduction) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: {
        middlewareMode: true,
        hmr: false,
        watch: null,
      },
      appType: 'spa',
    });

    // Vite 8 injects /@vite/client even when hmr is false inside middlewareMode;
    // serve a minimal style-injection shim so the browser never opens a dead HMR WebSocket.
    app.get('/@vite/client', (_req, res) => {
      res.type('application/javascript').send(`
const sheetsMap = new Map();
export function updateStyle(id, content) {
  let style = sheetsMap.get(id);
  if (!style) {
    style = document.createElement('style');
    style.setAttribute('type', 'text/css');
    style.setAttribute('data-vite-dev-id', id);
    document.head.appendChild(style);
    sheetsMap.set(id, style);
  }
  style.textContent = content;
}
export function removeStyle(id) {
  const style = sheetsMap.get(id);
  if (style) {
    document.head.removeChild(style);
    sheetsMap.delete(id);
  }
}
export function createHotContext() {
  return {
    data: {},
    accept() {},
    acceptExports() {},
    dispose() {},
    prune() {},
    invalidate() {},
    on() {},
    off() {},
    send() {},
  };
}
export function injectQuery(url, queryToInject) {
  if (!url) return url;
  return url + (url.includes('?') ? '&' : '?') + queryToInject;
}
export class ErrorOverlay extends HTMLElement {}
`);
    });

    app.use(vite.middlewares);
  } else {
    const distPath = path.resolve(__dirname, 'dist');
    if (fs.existsSync(distPath)) {
      app.use(express.static(distPath));
      app.get('*', (_req, res) => {
        res.sendFile(path.join(distPath, 'index.html'));
      });
    }
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`RV Assistant server running on http://localhost:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start RV Assistant server:', err);
  process.exit(1);
});
