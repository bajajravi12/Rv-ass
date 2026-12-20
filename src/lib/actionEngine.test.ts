import test from 'node:test';
import assert from 'node:assert/strict';
import {
  VoiceBarsEngine,
  buildSafeGoogleSearchUrl,
  buildSafeYouTubeSearchUrl,
  isSensitiveField,
  matchWakeWord,
  resolveAndroidApp,
  sanitizeScreenNodes,
  validateExternalUrl,
  validateToolAction,
} from './actionEngine';

const ALL_PERMS = {
  screenShare: true,
  accessibility: true,
  confirmSensitiveActions: true,
};

test('resolveAndroidApp matches English, Hindi, and package names', () => {
  assert.equal(resolveAndroidApp('Chrome'), 'chrome');
  assert.equal(resolveAndroidApp('क्रोम'), 'chrome');
  assert.equal(resolveAndroidApp('com.whatsapp'), 'whatsapp');
  assert.equal(resolveAndroidApp('यूट्यूब'), 'youtube');
  assert.equal(resolveAndroidApp('Telegram'), 'telegram');
  assert.equal(resolveAndroidApp('टेलीग्राम'), 'telegram');
  assert.equal(resolveAndroidApp('Instagram'), 'instagram');
  assert.equal(resolveAndroidApp('Gmail'), 'gmail');
  assert.equal(resolveAndroidApp('सेटिंग्स'), 'settings');
  assert.equal(resolveAndroidApp('unknown_shell_app'), null);

  const openTelegram = validateToolAction('open_app', { app: 'telegram' }, ALL_PERMS);
  assert.equal(openTelegram.valid, true);
  assert.equal(openTelegram.normalizedArgs?.app, 'telegram');

  const unsupported = validateToolAction('open_app', { app: 'mysteryapp' }, ALL_PERMS);
  assert.equal(unsupported.valid, false);
  assert.match(unsupported.reason ?? '', /Telegram/);
});

test('validateExternalUrl enforces https and blocks local/private hosts', () => {
  assert.equal(validateExternalUrl('https://rsmssb.rajasthan.gov.in/').ok, true);
  assert.equal(validateExternalUrl('http://example.com').ok, false);
  assert.equal(validateExternalUrl('javascript:alert(1)').ok, false);
  assert.equal(validateExternalUrl('file:///etc/passwd').ok, false);
  assert.equal(validateExternalUrl('https://localhost:3000').ok, false);
  assert.equal(validateExternalUrl('https://192.168.1.10/admin').ok, false);
});

test('validateToolAction rejects unallowlisted shell/arbitrary actions', () => {
  const res = validateToolAction('run_shell_command', { cmd: 'rm -rf /' }, ALL_PERMS);
  assert.equal(res.valid, false);
  assert.match(res.reason ?? '', /allowlist/i);
});

test('validateToolAction enforces screenShare and accessibility consent', () => {
  const deniedScreen = validateToolAction('read_screen', {}, {
    ...ALL_PERMS,
    screenShare: false,
  });
  assert.equal(deniedScreen.valid, false);
  assert.equal(deniedScreen.requiresPermission, 'screen_share');

  const deniedTap = validateToolAction('click_element', { label: 'Search' }, {
    ...ALL_PERMS,
    accessibility: false,
  });
  assert.equal(deniedTap.valid, false);
  assert.equal(deniedTap.requiresPermission, 'accessibility');
});

test('validateToolAction blocks tapping sensitive fields and masks OTP/password nodes', () => {
  assert.equal(isSensitiveField('Enter OTP'), true);
  assert.equal(isSensitiveField('Bank Password'), true);
  assert.equal(isSensitiveField('Search videos'), false);

  const blockedTap = validateToolAction('click_element', { label: 'Password field' }, ALL_PERMS);
  assert.equal(blockedTap.valid, false);

  const masked = sanitizeScreenNodes([
    { id: '1', label: 'OTP Code', role: 'input', value: '482910' },
    { id: '2', label: 'Search Bar', role: 'input', value: 'Rajasthan JEN syllabus' },
  ]);
  assert.equal(masked[0].sensitive, true);
  assert.match(masked[0].value ?? '', /REDACTED/);
  assert.equal(masked[1].value, 'Rajasthan JEN syllabus');
});

test('validateToolAction forces confirmation on prepare_message', () => {
  const res = validateToolAction(
    'prepare_message',
    { recipient: 'Ravi', message: 'Meeting 5 baje hai' },
    ALL_PERMS,
  );
  assert.equal(res.valid, true);
  assert.equal(res.requiresConfirmation, true);
  assert.match(res.confirmationPrompt ?? '', /Ravi/);
});

test('validateToolAction supports enter_text safely and get_foreground_app', () => {
  const blocked = validateToolAction(
    'enter_text',
    { field_label: 'OTP input', text: '123456' },
    ALL_PERMS,
  );
  assert.equal(blocked.valid, false);

  const okType = validateToolAction(
    'enter_text',
    { field_label: 'Search box', text: 'Rajasthan JEN' },
    ALL_PERMS,
  );
  assert.equal(okType.valid, true);

  const fg = validateToolAction('get_foreground_app', {}, ALL_PERMS);
  assert.equal(fg.valid, true);
});

test('matchWakeWord detects strict Vini wake word in English and Devanagari', () => {
  const en = matchWakeWord('Vini open Chrome please', 'vini', 0.7);
  assert.equal(en.matched, true);
  assert.equal(en.remainder, 'open chrome please');

  const spelling = matchWakeWord('Vinny play music', 'vini', 0.7);
  assert.equal(spelling.matched, true);
  assert.equal(spelling.remainder, 'play music');

  const hi = matchWakeWord('विनी यूट्यूब खोलो', 'vini', 0.7);
  assert.equal(hi.matched, true);
  assert.equal(hi.remainder, 'यूट्यूब खोलो');

  assert.equal(matchWakeWord('Rv open Chrome', 'vini', 0.7).matched, false);
  assert.equal(matchWakeWord('Only Rv open Chrome', 'vini', 0.7).matched, false);
  assert.equal(matchWakeWord('Hello RV open Chrome', 'vini', 0.7).matched, false);
  assert.equal(matchWakeWord('service is running fine', 'vini', 0.7).matched, false);

  const miss = matchWakeWord('What is the weather today', 'vini', 0.5);
  assert.equal(miss.matched, false);

  const customHit = matchWakeWord('Jarvis open YouTube', 'Jarvis', 0.7);
  assert.equal(customHit.matched, true);
  assert.equal(customHit.remainder, 'open youtube');
  assert.equal(matchWakeWord('Vini open YouTube', 'Jarvis', 0.7).matched, false);
});

test('buildSafe search URLs encode parameters cleanly', () => {
  assert.equal(
    buildSafeGoogleSearchUrl('Rajasthan JEN syllabus'),
    'https://www.google.com/search?q=Rajasthan%20JEN%20syllabus',
  );
  assert.equal(
    buildSafeYouTubeSearchUrl('SSC JE civil lecture'),
    'https://www.youtube.com/results?search_query=SSC%20JE%20civil%20lecture',
  );
});

test('VoiceBarsEngine critically damped spring rises and settles cleanly', () => {
  const bars = new VoiceBarsEngine(5);
  assert.equal(bars.setLevels([1, 0.5, 0.25, 0, 0.8], 0), true);
  bars.advance(52);
  assert.ok(bars.heights[0] > 0.2 && bars.heights[0] < 1);
  bars.advance(500);
  assert.ok(Math.abs(bars.heights[0] - 1) < 0.02);
  bars.setLevels([0, 0, 0, 0, 0], 510);
  bars.advance(1000);
  assert.equal(bars.heights[0], 0);
});
