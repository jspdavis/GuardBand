// LOCAL TEST ONLY: writes the firmware's own share bodies (printed by
// firmware/tests/share_wire_test --bodies) through the real rules in the
// Database Emulator, as the band would, and checks what the page, which
// reads with no sign-in, can and cannot see. docs/web-share.md §12.
//
// From the repo root (JAVA_HOME unset: the emulator wants the Java on PATH):
//   g++ -std=c++17 -I firmware/guardband_band -o share_wire_test firmware/tests/share_wire_test.cpp
//   ./share_wire_test --bodies > bodies.json
//   cd tools/web-share
//   firebase emulators:exec --only database --project demo-guardband "node firmware-bodies.mjs ../../bodies.json"
//
// demo- project ids never reach a real Firebase project; the tokens are
// unsigned, which only the emulator accepts.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const BASE = 'http://127.0.0.1:9000';
const NS = 'demo-guardband-default-rtdb';
const BAND = 'bandFW00001';
const OWNER = 'wearerFW';
const TOKEN = 'FirmwareTestToken_0000';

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
  const auth = who === 'owner' ? '' : who ? `&auth=${who}` : '';
  const headers = who === 'owner' ? { Authorization: 'Bearer owner' } : {};
  const res = await fetch(`${BASE}/${path}.json?ns=${NS}${auth}`, {
    method, headers, body: body === undefined ? undefined : (typeof body === 'string' ? body : JSON.stringify(body)),
  });
  return { status: res.status, text: await res.text() };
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

let passed = 0;
let failed = 0;
const ok = (cond, what, detail = '') => {
  if (cond) passed++;
  else {
    failed++;
    console.log(`FAIL: ${what}${detail ? ` (${detail})` : ''}`);
  }
};

const bodies = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const rulesPath = fileURLToPath(new URL('../../RTDBS-RULES.md', import.meta.url));
await call('PUT', '.settings/rules', strip(JSON.parse(readFileSync(rulesPath, 'utf8'))), 'owner');
await call('PUT', `devices/${BAND}`, {
  ownerUid: OWNER,
  shareToken: TOKEN,
  contacts: { updatedAt: Date.now(), wearerName: 'Ana', list: { 0: { name: 'Ben', phone: '+639171234567' } } },
}, 'owner');

const POSITION = ['lat', 'lng', 'accuracyMeters', 'locatedAt', 'trail'];

console.log('# the firmware\'s bodies, as the band, through the rules');
for (const { label, method, body } of bodies) {
  const res = await call(method, `shares/${TOKEN}`, body, BAND_AUTH);
  ok(res.status === 200, `${label}: ${method} accepted`, `HTTP ${res.status} ${res.text.slice(0, 80)}`);
  const page = await call('GET', `shares/${TOKEN}`, undefined, null);
  ok(page.status === 200, `${label}: the page (no sign-in) reads the share`, `HTTP ${page.status}`);
  const node = JSON.parse(page.text);
  if (node.status === 'ENDED') {
    ok(POSITION.every((k) => !(k in node)), `${label}: an ended share holds no position`, Object.keys(node).join(','));
  } else {
    ok(node.status === 'ACTIVE' && node.schemaVersion === '1.0', `${label}: an active share`);
    ok(typeof node.updatedAt === 'number' && Math.abs(Date.now() - node.updatedAt) < 60000,
      `${label}: updatedAt is the server's now`);
  }
}

const final = JSON.parse((await call('GET', `shares/${TOKEN}`, undefined, null)).text);
ok(final.status === 'ENDED', 'the last body leaves the share ended');

console.log('# what the page can NOT read (no sign-in)');
for (const path of [
  'shares', `devices/${BAND}`, `devices/${BAND}/shareToken`, `devices/${BAND}/contacts`,
  `devices/${BAND}/contacts/wearerName`, `devices/${BAND}/latest`, `devices/${BAND}/history`,
  `devices/${BAND}/ownerUid`, 'devices', 'users', 'circles',
]) {
  const res = await call('GET', path, undefined, null);
  ok(res.status === 401, `unsigned GET ${path.replace(TOKEN, '<token>')} refused`, `HTTP ${res.status}`);
}
const wrong = await call('GET', 'shares/WrongTokenWrongToken_0', undefined, null);
ok(wrong.status === 401 || wrong.text === 'null', 'a wrong token shows nothing', `HTTP ${wrong.status} ${wrong.text}`);

console.log('# what the band itself reads before a panic');
const token = await call('GET', `devices/${BAND}/shareToken`, undefined, BAND_AUTH);
ok(token.status === 200 && JSON.parse(token.text) === TOKEN, 'the band reads its own share token');
const name = await call('GET', `devices/${BAND}/contacts/wearerName`, undefined, BAND_AUTH);
ok(name.status === 200 && JSON.parse(name.text) === 'Ana', 'the band reads the wearer\'s first name');
const other = await call('GET', `devices/${BAND}/shareToken`, undefined, jwt('bandOTHER01', 'anonymous'));
ok(other.status === 401, 'another band cannot read this band\'s token');

console.log(`${passed} passed, ${failed} failed`);
process.exit(failed === 0 ? 0 : 1);
