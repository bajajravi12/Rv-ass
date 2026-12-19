import http from 'node:http';
import { GoogleGenAI } from '@google/genai';

const apiKey = process.env.GEMINI_API_KEY?.trim();
if (!apiKey) {
  console.error('Missing GEMINI_API_KEY. Run: export GEMINI_API_KEY="YOUR_KEY" && node server.mjs');
  process.exit(1);
}

const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '127.0.0.1';
const ai = new GoogleGenAI({ apiKey });

function resolveModel(requested) {
  return requested === 'gemini-3.5-flash-lite' ? 'gemini-3.5-flash-lite' : 'gemini-helium';
}

const RV_TOOLS = [
  {
    type: 'function',
    name: 'open_app',
    description: 'Open an approved Android application on the user device.',
    parameters: {
      type: 'object',
      properties: {
        app: {
          type: 'string',
          enum: [
            'home', 'chrome', 'whatsapp', 'youtube', 'telegram', 'instagram',
            'gmail', 'spotify', 'playstore', 'files', 'phone', 'settings',
            'gallery', 'camera', 'maps', 'calculator', 'clock',
          ],
        },
      },
      required: ['app'],
    },
  },
  {
    type: 'function',
    name: 'web_search',
    description: 'Search Google for up-to-date information.',
    parameters: { type: 'object', properties: { query: { type: 'string' } }, required: ['query'] },
  },
  {
    type: 'function',
    name: 'youtube_search',
    description: 'Search YouTube for a video or tutorial.',
    parameters: { type: 'object', properties: { query: { type: 'string' } }, required: ['query'] },
  },
  {
    type: 'function',
    name: 'open_url',
    description: 'Open a public https:// URL in the browser.',
    parameters: { type: 'object', properties: { url: { type: 'string' } }, required: ['url'] },
  },
  {
    type: 'function',
    name: 'read_screen',
    description: 'Read visible non-sensitive text on the active Android screen.',
    parameters: { type: 'object', properties: { reason: { type: 'string' } } },
  },
  {
    type: 'function',
    name: 'click_element',
    description: 'Tap a visible non-sensitive button by label.',
    parameters: { type: 'object', properties: { label: { type: 'string' } }, required: ['label'] },
  },
  {
    type: 'function',
    name: 'enter_text',
    description: 'Type text into a visible non-sensitive input field.',
    parameters: {
      type: 'object',
      properties: { field_label: { type: 'string' }, text: { type: 'string' } },
      required: ['text'],
    },
  },
  {
    type: 'function',
    name: 'scroll_screen',
    description: 'Scroll up, down, go back, or return home.',
    parameters: {
      type: 'object',
      properties: { direction: { type: 'string', enum: ['up', 'down', 'back', 'home'] } },
      required: ['direction'],
    },
  },
  {
    type: 'function',
    name: 'get_foreground_app',
    description: 'Detect which Android app is currently open in the foreground.',
    parameters: { type: 'object', properties: {} },
  },
  {
    type: 'function',
    name: 'summarize_page',
    description: 'Summarize the visible screen or an explicit https:// URL.',
    parameters: { type: 'object', properties: { url: { type: 'string' } } },
  },
  {
    type: 'function',
    name: 'prepare_message',
    description: 'Prepare a WhatsApp draft requiring explicit user confirmation.',
    parameters: {
      type: 'object',
      properties: { recipient: { type: 'string' }, message: { type: 'string' } },
      required: ['recipient', 'message'],
    },
  },
];

function buildSystemInstruction(language, screenContext) {
  const langGuide =
    language === 'hi-IN'
      ? 'Respond naturally in concise Hindi (Devanagari script).'
      : language === 'en-US' || language === 'en-IN'
        ? 'Respond naturally in concise English.'
        : 'Respond naturally in friendly Hinglish (Roman Hindi + English), matching the user language.';
  return [
    'You are RV Assistant, a native Android voice assistant powered by Google Gemini.',
    langGuide,
    'Keep spoken replies crisp (1-3 short sentences). Invoke the matching structured tool whenever the user asks for an Android action.',
    'Never claim to read passwords/OTPs, run shell commands, or send messages without user confirmation.',
    `Current Android screen context: ${screenContext}`,
  ].join('\n');
}

function sendJson(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(data));
}

async function readJsonBody(req) {
  let raw = '';
  for await (const chunk of req) {
    raw += chunk;
    if (raw.length > 1_000_000) throw new Error('Body too large');
  }
  return raw ? JSON.parse(raw) : {};
}

const server = http.createServer(async (req, res) => {
  try {
    if (req.method === 'GET' && req.url === '/api/health') {
      return sendJson(res, 200, { ok: true, service: 'rv-termux-proxy', geminiConfigured: true });
    }

    if (req.method === 'POST' && req.url === '/api/assistant/test') {
      const body = await readJsonBody(req);
      const model = resolveModel(body.model);
      const start = Date.now();
      const interaction = await ai.interactions.create({
        model,
        input: 'Reply with exactly: RV Assistant connected.',
        generation_config: { thinking_level: 'low' },
        store: false,
      });
      return sendJson(res, 200, {
        ok: true,
        model,
        latencyMs: Date.now() - start,
        message: interaction.output_text?.trim() || 'Connected.',
      });
    }

    if (req.method === 'POST' && req.url === '/api/assistant/turn') {
      const body = await readJsonBody(req);
      const message = String(body.message || '').trim();
      if (!message) return sendJson(res, 400, { error: 'Empty command.' });
      const model = resolveModel(body.model);
      const language = String(body.language || 'hinglish');
      const screenContext = String(body.screenContext || 'Unknown screen').slice(0, 1200);
      const history = Array.isArray(body.history) ? body.history.slice(-8) : [];
      const transcript = history
        .map((m) => `${m?.role === 'assistant' ? 'Assistant' : 'User'}: ${String(m?.text || '').slice(0, 400)}`)
        .join('\n');
      const input = transcript ? `Recent conversation:\n${transcript}\n\nLatest user command: ${message}` : message;

      const interaction = await ai.interactions.create({
        model,
        input,
        system_instruction: buildSystemInstruction(language, screenContext),
        tools: RV_TOOLS,
        generation_config: { thinking_level: 'low' },
        store: false,
      });

      const toolCalls = (interaction.steps || [])
        .filter((s) => s.type === 'function_call')
        .map((call, idx) => ({
          id: call.id || `call_${Date.now()}_${idx}`,
          name: call.name,
          args: call.arguments && typeof call.arguments === 'object' ? call.arguments : {},
        }));

      return sendJson(res, 200, {
        model,
        reply: interaction.output_text?.trim() || '',
        toolCalls,
      });
    }

    if (req.method === 'POST' && req.url === '/api/assistant/search') {
      const body = await readJsonBody(req);
      const model = resolveModel(body.model);
      const query = String(body.query || '').trim();
      const url = String(body.url || '').trim();
      const lang = String(body.language || 'hinglish');
      if (!query && !url) return sendJson(res, 400, { error: 'Provide query or https URL.' });

      const langHint = lang === 'hi-IN' ? 'Summarize in Hindi.' : lang === 'hinglish' ? 'Summarize in Hinglish.' : 'Summarize in English.';
      const interaction = url
        ? await ai.interactions.create({
            model,
            input: `Summarize key facts from ${url}. ${langHint}`,
            tools: [{ type: 'url_context' }],
            store: false,
          })
        : await ai.interactions.create({
            model,
            input: `Search for: "${query}". Give a concise 2-4 sentence summary. ${langHint}`,
            tools: [{ type: 'google_search' }],
            store: false,
          });

      const sources = [];
      for (const step of interaction.steps || []) {
        if (step.type === 'model_output' && Array.isArray(step.content)) {
          for (const block of step.content) {
            if (block.type === 'text' && Array.isArray(block.annotations)) {
              for (const ann of block.annotations) {
                if (ann.type === 'url_citation' && typeof ann.url === 'string') {
                  sources.push({ url: ann.url, title: ann.title || ann.url });
                }
              }
            }
          }
        }
      }
      return sendJson(res, 200, { summary: interaction.output_text?.trim() || '', sources });
    }

    return sendJson(res, 404, { error: 'Not found' });
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    return sendJson(res, 502, { ok: false, error: msg.slice(0, 240), message: msg.slice(0, 240) });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`RV Assistant Termux proxy listening on http://${HOST}:${PORT}`);
});
