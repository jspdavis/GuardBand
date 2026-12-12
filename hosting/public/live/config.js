// The one place the live page names its database (feature/web-share).
//
// DATABASE_URL is the project's Realtime Database, the same URL as
// app/google-services.json's firebase_url. The page reads one path under it,
// shares/{token}.json, with no sign-in; the rules allow nothing else
// (RTDBS-RULES.md, shares/$token).
//
// Served from 127.0.0.1 or localhost (the Hosting emulator, tools/web-share),
// the page reads the local Database Emulator instead, so a local test never
// touches the real project. The CSP in hosting/firebase.json does not allow
// the emulator; tools/web-share/firebase.json does.
const PRODUCTION = {
  databaseUrl: 'https://guardband-aae65-default-rtdb.asia-southeast1.firebasedatabase.app',
  query: '',
};

const LOCAL = {
  databaseUrl: 'http://127.0.0.1:9000',
  query: 'ns=guardband-aae65-default-rtdb',
};

const local = ['127.0.0.1', 'localhost'].includes(globalThis.location?.hostname);

export const CONFIG = local ? LOCAL : PRODUCTION;

/** The share's REST URL for [token]. */
export function shareUrl(token) {
  const q = CONFIG.query ? `?${CONFIG.query}` : '';
  return `${CONFIG.databaseUrl}/shares/${token}.json${q}`;
}
