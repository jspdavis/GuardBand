// LOCAL TEST ONLY: plays a band against the Database Emulator, through the
// real rules, so the live page (hosting/public/live) can be watched locally.
// Never points at the real project: the URL is 127.0.0.1 and the tokens are
// unsigned, which only the emulator accepts. docs/web-share.md §8.
//
// Start the emulators first (see firebase.json here), then:
//   node feed.mjs live [steps]   a panic, then one tracking update every 2 s
//   node feed.mjs end            the band ends the incident (no position left)
//   node feed.mjs age <minutes>  pretends the last report was that long ago
//                                (3+ amber, 30+ faded, 120+ refused)
//   node feed.mjs delete         the band deletes its share
// Each prints the page's local link.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const BASE = 'http://127.0.0.1:9000';
const NS = 'guardband-aae65-default-rtdb'; // as live/config.js reads locally
const BAND = 'bandWEB0001';
const OWNER = 'wearerWEB';
const TOKEN = 'LocalTestToken_0000000';
const LINK = `http://127.0.0.1:5000/live#${TOKEN}`;
const TS = { '.sv': 'timestamp' };
const STEP_MS = 2000;
const SLOTS = 60;

const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const jwt = (uid, provider) => {
  const now = Math.floor(Date.now() / 1000);
  return `${b64({ alg: 'none', typ: 'JWT' })}.${b64({
    iss: 'https://securetoken.google.com/demo-guardband', aud: 'demo-guardband',
    sub: uid, user_id: uid, iat: now, exp: now + 3600, auth_time: now,
    firebase: { sign_in_provider: provider, identities: {} },
  })}.`;
};
const BAND_AUTH = jwt(BAND, 'anonymous');

async function call(method, path, body, who) {
  const auth = who === 'owner' ? '' : `&auth=${who}`;
  const headers = who === 'owner' ? { Authorization: 'Bearer owner' } : {};
  const res = await fetch(`${BASE}/${path}.json?ns=${NS}${auth}`, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${path.startsWith('shares/') ? 'shares/<token>' : path}: HTTP ${res.status} ${text.slice(0, 120)}`);
  return text;
}

const strip = (v) => {
  if (Array.isArray(v)) return v.map(strip);
  if (v && typeof v === 'object') {
    const o = {};
    for (const [k, val] of Object.entries(v)) if (!k.startsWith('//')) o[k] = strip(val);
    return o;
  }
  return v;
};

/** The real rules, stripped as the Console needs them, and the band's records. */
async function setUp() {
  const rulesPath = fileURLToPath(new URL('../../RTDBS-RULES.md', import.meta.url));
  await call('PUT', '.settings/rules', strip(JSON.parse(readFileSync(rulesPath, 'utf8'))), 'owner');
  await call('PUT', `devices/${BAND}/ownerUid`, OWNER, 'owner');
  await call('PUT', `devices/${BAND}/shareToken`, TOKEN, 'owner');
}

/** A ~165 m loop around Cebu City, as the Mock Sender's synthetic walk. */
function pointAt(step) {
  const angle = (2 * Math.PI * (step % 24)) / 24;
  const lat = 10.3157 + 0.0015 * Math.sin(angle);
  const lng = 123.8854 + (0.0015 * Math.cos(angle)) / Math.cos((10.3157 * Math.PI) / 180);
  return [Number(lat.toFixed(6)), Number(lng.toFixed(6))];
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function live(steps) {
  await setUp();
  let seq = 100;
  let [lat, lng] = pointAt(0);
  await call('PUT', `shares/${TOKEN}`, {
    schemaVersion: '1.0', status: 'ACTIVE', name: 'Ana', startedAt: TS, updatedAt: TS,
    lat, lng, accuracyMeters: 8, locatedAt: TS, battery: 82, sequenceId: seq,
    trail: { [seq % SLOTS]: { lat, lng, t: TS } },
  }, BAND_AUTH);
  console.log(`panic started; open ${LINK}`);
  for (let i = 1; i <= steps; i++) {
    await sleep(STEP_MS);
    seq++;
    [lat, lng] = pointAt(i);
    await call('PATCH', `shares/${TOKEN}`, {
      updatedAt: TS, lat, lng, accuracyMeters: 6 + (i % 5), locatedAt: TS,
      battery: Math.max(20, 82 - Math.floor(i / 4)), sequenceId: seq,
      [`trail/${seq % SLOTS}`]: { lat, lng, t: TS },
    }, BAND_AUTH);
    process.stdout.write(`\rupdate ${i}/${steps}`);
  }
  console.log(`\ndone; the share stays ACTIVE (node feed.mjs end, or age <minutes>). ${LINK}`);
}

async function end() {
  await call('PATCH', `shares/${TOKEN}`, {
    status: 'ENDED', endedAt: TS, updatedAt: TS,
    lat: null, lng: null, accuracyMeters: null, locatedAt: null, trail: null,
  }, BAND_AUTH);
  console.log(`ended. ${LINK}`);
}

async function age(minutes) {
  const at = Date.now() - minutes * 60_000;
  // The emulator's owner skips the rules: a band could never write an old time.
  await call('PATCH', `shares/${TOKEN}`, { updatedAt: at, locatedAt: at }, 'owner');
  console.log(`last report set to ${minutes} min ago. ${LINK}`);
}

async function remove() {
  await call('DELETE', `shares/${TOKEN}`, undefined, BAND_AUTH);
  console.log(`deleted. ${LINK}`);
}

const [mode = 'live', arg] = process.argv.slice(2);
try {
  if (mode === 'live') await live(Number(arg) || 30);
  else if (mode === 'end') await end();
  else if (mode === 'age') await age(Number(arg) || 10);
  else if (mode === 'delete') await remove();
  else throw new Error(`unknown mode ${mode}`);
} catch (e) {
  console.error(e.message);
  process.exit(1);
}
