import type { AccessibilityNode, AndroidAppId, VirtualDeviceState } from '../lib/types';

export const INITIAL_DEVICE_STATE: VirtualDeviceState = {
  activeApp: 'home',
  currentUrl: '',
  searchQuery: '',
  youtubeQuery: '',
  scrollOffset: 0,
  highlightedNodeId: null,
  draftMessage: null,
  pageSummary: null,
  lastActionLabel: null,
  showNodes: false,
  searchResults: [],
  youtubeResults: [],
  sources: [],
};

export function getScreenNodes(state: VirtualDeviceState): AccessibilityNode[] {
  switch (state.activeApp) {
    case 'home':
      return [
        { id: 'home-title', label: 'RV Assistant Home', role: 'heading' },
        { id: 'home-chrome', label: 'Chrome', role: 'button', actionTarget: 'chrome', description: 'Open web browser' },
        { id: 'home-whatsapp', label: 'WhatsApp', role: 'button', actionTarget: 'whatsapp', description: 'Open messages' },
        { id: 'home-youtube', label: 'YouTube', role: 'button', actionTarget: 'youtube', description: 'Open video tutorials' },
        { id: 'home-settings', label: 'Settings', role: 'button', actionTarget: 'settings', description: 'System preferences' },
        { id: 'home-gallery', label: 'Gallery', role: 'button', actionTarget: 'gallery', description: 'Photos and media' },
        { id: 'home-maps', label: 'Maps', role: 'button', actionTarget: 'maps', description: 'Navigation' },
      ];
    case 'chrome':
      return [
        { id: 'chrome-url', label: state.currentUrl || 'Search or enter URL', role: 'input', value: state.searchQuery || state.currentUrl || 'google.com' },
        ...(state.searchResults.length > 0
          ? state.searchResults.map((r, i) => ({
              id: `chrome-res-${i}`,
              label: r.title,
              role: 'link' as const,
              externalUrl: r.url,
              description: r.snippet,
            }))
          : [
              { id: 'chrome-card-1', label: 'RSMSSB Official Portal', role: 'link' as const, externalUrl: 'https://rsmssb.rajasthan.gov.in', description: 'Latest Rajasthan JEN syllabus & exam notifications' },
              { id: 'chrome-card-2', label: 'SSC JE Official Website', role: 'link' as const, externalUrl: 'https://ssc.gov.in', description: 'Staff Selection Commission notices' },
              { id: 'chrome-otp-demo', label: 'Verify Account OTP', role: 'input' as const, sensitive: true, value: '749201', description: 'Protected credential input' },
            ]),
      ];
    case 'youtube':
      return [
        { id: 'yt-search', label: 'YouTube Search', role: 'input', value: state.youtubeQuery || 'Search tutorials' },
        ...(state.youtubeResults.length > 0
          ? state.youtubeResults.map((v, i) => ({
              id: `yt-vid-${i}`,
              label: v.title,
              role: 'list_item' as const,
              externalUrl: v.url,
              description: `${v.channel} · ${v.duration}`,
            }))
          : [
              { id: 'yt-default-1', label: 'Rajasthan JEN Civil Syllabus Breakdown', role: 'list_item' as const, externalUrl: 'https://www.youtube.com/results?search_query=Rajasthan+JEN+syllabus', description: 'Exam Prep · 18:40' },
              { id: 'yt-default-2', label: 'Android AccessibilityService Architecture', role: 'list_item' as const, externalUrl: 'https://www.youtube.com/results?search_query=Android+AccessibilityService+Kotlin', description: 'Android Dev · 24:15' },
              { id: 'yt-default-3', label: 'Gemini Function Calling Tutorial', role: 'list_item' as const, externalUrl: 'https://www.youtube.com/results?search_query=Gemini+function+calling', description: 'Developer Guide · 14:10' },
            ]),
      ];
    case 'whatsapp':
      return [
        { id: 'wa-heading', label: 'WhatsApp', role: 'heading' },
        {
          id: 'wa-chat-ravi',
          label: state.draftMessage ? `Chat: ${state.draftMessage.recipient}` : 'Ravi Sharma',
          role: 'list_item',
          description: state.draftMessage
            ? `${state.draftMessage.sent ? 'Sent' : 'Draft ready'}: ${state.draftMessage.text}`
            : 'Tap to view latest conversation',
        },
        { id: 'wa-chat-team', label: 'Study Group (JEN 2026)', role: 'list_item', description: 'Updated syllabus PDF shared' },
        { id: 'wa-pin', label: 'Two-Step Verification PIN', role: 'input', sensitive: true, value: '194820', description: 'Protected PIN field' },
      ];
    case 'settings':
      return [
        { id: 'set-heading', label: 'Android Settings', role: 'heading' },
        { id: 'set-ax', label: 'Accessibility → RV Controls', role: 'list_item', description: 'Allow restricted settings on Android 13+' },
        { id: 'set-mic', label: 'Privacy → Microphone Permission', role: 'list_item', description: 'Active only during listening sessions' },
        { id: 'set-battery', label: 'Battery → Unrestricted (Optional)', role: 'list_item', description: 'Required on OEM skins for wake word' },
        { id: 'set-pass', label: 'Google Account Password', role: 'input', sensitive: true, value: 'secret-value', description: 'Protected password field' },
      ];
    case 'gallery':
      return [
        { id: 'gal-heading', label: 'Gallery', role: 'heading' },
        { id: 'gal-1', label: 'Syllabus Notes.png', role: 'list_item', description: 'Today · Screenshots' },
        { id: 'gal-2', label: 'RV Architecture Diagram.jpg', role: 'list_item', description: 'Yesterday · Downloads' },
        { id: 'gal-3', label: 'Site Inspection Photo.jpg', role: 'list_item', description: 'Camera Roll' },
      ];
    case 'telegram':
      return [
        { id: 'tg-heading', label: 'Telegram', role: 'heading' },
        { id: 'tg-chat-1', label: 'Rajasthan JEN Updates Channel', role: 'list_item', description: 'Syllabus & exam notice PDF pinned' },
        { id: 'tg-chat-2', label: 'Saved Messages', role: 'list_item', description: 'Personal notes & bookmarks' },
        { id: 'tg-pass', label: 'Telegram 2FA Password', role: 'input', sensitive: true, value: 'hidden-secret', description: 'Protected password field' },
      ];
    default:
      return [
        { id: `${state.activeApp}-title`, label: APP_TITLES[state.activeApp] || 'App', role: 'heading' },
        { id: `${state.activeApp}-home`, label: 'Return to Home', role: 'button', actionTarget: 'home' },
      ];
  }
}

export const APP_TITLES: Record<AndroidAppId, string> = {
  home: 'Home',
  chrome: 'Chrome',
  whatsapp: 'WhatsApp',
  youtube: 'YouTube',
  telegram: 'Telegram',
  instagram: 'Instagram',
  gmail: 'Gmail',
  spotify: 'Spotify',
  playstore: 'Play Store',
  files: 'Files',
  phone: 'Phone',
  settings: 'Settings',
  gallery: 'Gallery',
  camera: 'Camera',
  maps: 'Maps',
  calculator: 'Calculator',
  clock: 'Clock',
};

export const QUICK_COMMANDS = [
  { label: 'Rajasthan JEN syllabus', prompt: 'Rajasthan JEN ka syllabus search karo', lang: 'Hinglish' },
  { label: 'Open Chrome', prompt: 'Chrome kholo', lang: 'Hinglish' },
  { label: 'YouTube tutorial', prompt: 'YouTube par SSC JE civil lecture search karo', lang: 'Hinglish' },
  { label: 'Draft WhatsApp', prompt: 'WhatsApp par Ravi ko message bhejo: meeting 5 baje hai', lang: 'Hinglish' },
  { label: 'Read screen safely', prompt: 'Read what is currently visible on the screen', lang: 'English' },
  { label: 'Hindi greeting', prompt: 'नमस्ते RV, तुम क्या कर सकते हो?', lang: 'Hindi' },
];
