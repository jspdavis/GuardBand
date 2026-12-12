// Emulator cases for the Circles + roles ruleset (feature/circles-roles), with the
// Safety tab's devices/{band}/contacts (feature/safety-tab) and one Circle per band
// (feature/single-circle: a Circle's id is its band's id, so "C1" below is
// circles/bandW0001, W's Circle, and "C3" is circles/bandW0002, W2's).
// Batch B (phone numbers, circlePhones, primary guardians) is a section on its own
// Circle (circles/bandP0001), so it changes nothing above it; Batch C1 (incidentAcks)
// is next, on circles/bandA0001, with incidentStatus's optional 'by' at its end. Then the
// typed history reads (bandIX0001) and display names (circles/bandD0001, 2026-12-12).
// How to run: docs/database-rules.md §12. From tools/rules-tests/, with JAVA_HOME unset
// (the emulator needs the Java on PATH, not Studio's JBR):
//   node strip.mjs ../../RTDBS-RULES.md rules.json
//   firebase emulators:exec --only database --project demo-guardband "node test.mjs rules.json"
// demo- project ids never reach a real Firebase project. The tokens are unsigned, which only the emulator accepts.
import { readFileSync } from 'node:fs';

const NS = 'demo-guardband-default-rtdb';
const BASE = 'http://127.0.0.1:9000';
const rules = readFileSync(process.argv[2], 'utf8');

const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const token = (uid, provider = 'google.com') => {
  const now = Math.floor(Date.now() / 1000);
  return `${b64({ alg: 'none', typ: 'JWT' })}.${b64({
    iss: 'https://securetoken.google.com/demo-guardband', aud: 'demo-guardband',
    sub: uid, user_id: uid, iat: now, exp: now + 3600, auth_time: now,
    firebase: { sign_in_provider: provider, identities: {} },
  })}.`;
};
const U = {
  W: token('wearerW'), W2: token('wearerW2'), G: token('guardG'), G2: token('guardG2'),
  G3: token('guardG3'), S: token('strangerS'),
  B: token('bandW0001', 'anonymous'), B2: token('bandW0002', 'anonymous'),
  BX: token('bandXXXX1', 'anonymous'), BN: token('bandWnew1', 'anonymous'),
};
const TS = { '.sv': 'timestamp' };

async function call(method, path, body, who, query = '') {
  const auth = who === 'owner' ? '' : who ? `&auth=${who}` : '';
  const headers = who === 'owner' ? { Authorization: 'Bearer owner' } : {};
  const res = await fetch(`${BASE}/${path}.json?ns=${NS}${auth}${query}`, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, text };
}

let pass = 0, fail = 0;
async function expect(name, want, method, path, body, who, query) {
  const r = await call(method, path, body, who, query);
  const got = r.status === 200 ? 'allow' : r.status === 401 ? 'deny' : `status ${r.status}`;
  if (got === want) { pass++; console.log(`ok    ${want.padEnd(5)} ${name}`); }
  else { fail++; console.log(`FAIL  want ${want} got ${got}: ${name} ${r.text.slice(0, 160)}`); }
}
const allow = (n, ...a) => expect(n, 'allow', ...a);
const deny = (n, ...a) => expect(n, 'deny', ...a);
const check = (name, ok, detail = '') => {
  if (ok) { pass++; console.log(`ok          ${name}`); }
  else { fail++; console.log(`FAIL  ${name} ${detail}`); }
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// A live listener, as the app's ValueEventListener is: the REST streaming API
// (text/event-stream). Everything the server sends is kept in `text`.
function listen(path, who) {
  const ctl = new AbortController();
  const live = { text: '', close: () => ctl.abort() };
  fetch(`${BASE}/${path}.json?ns=${NS}&auth=${who}`, {
    headers: { Accept: 'text/event-stream' }, signal: ctl.signal,
  }).then(async (res) => {
    const decoder = new TextDecoder();
    for await (const chunk of res.body) live.text += decoder.decode(chunk, { stream: true });
  }).catch(() => {});
  return live;
}
const ownerSet = (path, v) => call('PUT', path, v, 'owner');
const now = () => Date.now();

const alert = (seq, dev = 'bandW0001') => ({
  schemaVersion: '1.0', deviceId: dev, type: 'PANIC', timestamp: '2026-12-06T00:00:00Z',
  location: { lat: 10.3, lng: 123.9, accuracyMeters: 5 }, battery: { percent: 80, isCharging: false },
  sequenceId: seq,
});
const circle = (owner, band, extra = {}) => ({
  ownerUid: owner, bandId: band, createdAt: TS, memberCount: 1,
  members: { [owner]: { role: 'wearer', joinedAt: TS, name: 'Wendy' } }, ...extra,
});
const invite = (circleId, band, by, extra = {}) => ({
  circleId, bandId: band, createdBy: by, createdAt: TS, expiresAt: now() + 86400000, ...extra,
});
// The band's copy of the contacts, as BandContactsCopy.toWire writes it: n entries keyed 0..n-1.
const copy = (n, extra = {}) => ({
  updatedAt: TS, wearerName: 'Ana',
  ...(n ? { list: Object.fromEntries([...Array(n)].map((_, i) => [String(i), { name: `C${i}`, phone: `+63917000000${i}` }])) } : {}),
  ...extra,
});
const entry = (i, e) => ({ updatedAt: TS, list: { [String(i)]: e } });
const join = (c, uid, code, count, band = 'bandW0001', extra = {}) => ({
  [`circles/${c}/members/${uid}`]: { role: 'guardian', joinedAt: TS, inviteCode: code, name: 'Gus' },
  [`circles/${c}/memberCount`]: count,
  [`userCircles/${uid}/${c}`]: true,
  [`deviceViewers/${band}/${uid}/${c}`]: true,
  ...extra,
});

// ── setup ────────────────────────────────────────────────────────────────
let r = await call('PUT', '.settings/rules', JSON.parse(rules), 'owner');
if (r.status !== 200) { console.log('rules load failed', r.status, r.text); process.exit(1); }
await ownerSet('', null);

console.log('\n# devices: the band writes its own data');
await allow('band writes own latest', 'PUT', 'devices/bandW0001/latest', alert(1), U.B);
await allow('band appends own history', 'PUT', 'devices/bandW0001/history/1', alert(1), U.B);
await deny('band overwrites own history row', 'PUT', 'devices/bandW0001/history/1', alert(1), U.B);
await deny('band deletes own history row', 'DELETE', 'devices/bandW0001/history/1', undefined, U.B);
await deny('another band writes this band', 'PUT', 'devices/bandW0001/latest', alert(2), U.BX);
await deny('app account writes a band', 'PUT', 'devices/bandW0001/history/2', alert(2), U.W);
await deny('google account writes devices/<own uid>', 'PUT', 'devices/wearerW/latest', alert(1, 'wearerW'), U.W);
await deny('unsigned writes a band', 'PUT', 'devices/bandW0001/history/3', alert(3), null);
await deny('bad type refused', 'PUT', 'devices/bandW0001/history/4', { ...alert(4), type: 'NOPE' }, U.B);
await allow('band reads own history (shallow)', 'GET', 'devices/bandW0001/history', undefined, U.B, '&shallow=true');

console.log('\n# devices: the payload (SCHEMA.md v1.0, as the Mock Sender and the firmware send it)');
const bad = (n, seq, change) => deny(n, 'PUT', `devices/bandW0001/history/${seq}`, change(alert(seq)), U.B);
const without = (o, k) => { const c = { ...o }; delete c[k]; return c; };
await allow('timestamp with milliseconds (both senders)', 'PUT', 'devices/bandW0001/history/10', { ...alert(10), timestamp: '2026-12-06T08:15:30.123Z' }, U.B);
await allow('no location (firmware with no fix)', 'PUT', 'devices/bandW0001/history/11', without(alert(11), 'location'), U.B);
await allow('latest with milliseconds and no location', 'PUT', 'devices/bandW0001/latest', without({ ...alert(11), timestamp: '2026-12-06T08:15:30.123Z' }, 'location'), U.B);
await deny('latest naming another band', 'PUT', 'devices/bandW0001/latest', alert(12, 'bandW0002'), U.B);
await bad('history naming another band', 12, (a) => ({ ...a, deviceId: 'bandW0002' }));
await bad('deviceId missing', 13, (a) => without(a, 'deviceId'));
await bad('timestamp without Z', 14, (a) => ({ ...a, timestamp: '2026-12-06T08:15:30' }));
await bad('timestamp with an offset', 15, (a) => ({ ...a, timestamp: '2026-12-06T16:15:30+08:00' }));
await bad('timestamp date only', 16, (a) => ({ ...a, timestamp: '2026-12-06' }));
await bad('timestamp as a number', 17, (a) => ({ ...a, timestamp: 1765000000000 }));
await bad('timestamp month 13', 18, (a) => ({ ...a, timestamp: '2026-13-06T08:15:30Z' }));
await bad('timestamp missing', 19, (a) => without(a, 'timestamp'));
await bad('location without lng', 20, (a) => ({ ...a, location: { lat: 10.3, accuracyMeters: 5 } }));
await bad('location lat 91', 21, (a) => ({ ...a, location: { lat: 91, lng: 123.9, accuracyMeters: 5 } }));
await bad('location lng 181', 22, (a) => ({ ...a, location: { lat: 10.3, lng: 181, accuracyMeters: 5 } }));
await bad('location lng as a string', 23, (a) => ({ ...a, location: { lat: 10.3, lng: '123.9', accuracyMeters: 5 } }));
await bad('location accuracy below 0', 24, (a) => ({ ...a, location: { lat: 10.3, lng: 123.9, accuracyMeters: -1 } }));
await bad('location with an extra field', 25, (a) => ({ ...a, location: { ...a.location, altitude: 12 } }));
await bad('an extra top-level field', 26, (a) => ({ ...a, note: 'hi' }));
await bad('battery with an extra field', 27, (a) => ({ ...a, battery: { ...a.battery, volts: 3.7 } }));
await bad('battery without isCharging', 28, (a) => ({ ...a, battery: { percent: 80 } }));
await bad('schemaVersion as a number', 29, (a) => ({ ...a, schemaVersion: 1 }));
await deny('latest with an extra field', 'PUT', 'devices/bandW0001/latest', { ...alert(30), note: 'hi' }, U.B);
await deny('latest with a bad timestamp', 'PUT', 'devices/bandW0001/latest', { ...alert(30), timestamp: 'yesterday' }, U.B);
await deny('band deletes its own latest', 'DELETE', 'devices/bandW0001/latest', undefined, U.B);
await deny('band deletes its own history', 'DELETE', 'devices/bandW0001/history', undefined, U.B);

console.log('\n# guardband-001 retired');
await deny('unsigned writes guardband-001', 'PUT', 'devices/guardband-001/latest', alert(1, 'guardband-001'), null);
await deny('signed-in band writes guardband-001', 'PUT', 'devices/guardband-001/history/1', alert(1, 'guardband-001'), U.B);
await deny('unsigned reads guardband-001', 'GET', 'devices/guardband-001/latest', undefined, null);
await deny('signed-in reads guardband-001', 'GET', 'devices/guardband-001/history', undefined, U.W);
await deny('claim guardband-001', 'PUT', 'devices/guardband-001/ownerUid', 'wearerW', U.W);

console.log('\n# claiming a band');
await allow('read ownerUid of an unclaimed band', 'GET', 'devices/bandW0001/ownerUid', undefined, U.W);
await deny('band claims itself', 'PUT', 'devices/bandW0001/ownerUid', 'bandW0001', U.B);
await deny('another anonymous user claims', 'PUT', 'devices/bandW0001/ownerUid', 'bandXXXX1', U.BX);
await deny('claim for someone else', 'PUT', 'devices/bandW0001/ownerUid', 'wearerW2', U.W);
await deny('users/band for a band you do not own', 'PATCH', '', { 'users/wearerW/band': 'bandW0001' }, U.W);
await deny('contacts copy on an unclaimed band, without the claim', 'PUT', 'devices/bandW0001/contacts', copy(1), U.W);
await allow('claim: ownerUid + band + role + the contacts copy in one write', 'PATCH', '', {
  'devices/bandW0001/ownerUid': 'wearerW', 'users/wearerW/band': 'bandW0001', 'users/wearerW/role': 'wearer',
  'devices/bandW0001/contacts': copy(2),
}, U.W);
await deny('second claim by another account', 'PUT', 'devices/bandW0001/ownerUid', 'wearerW2', U.W2);
await deny('re-write ownerUid by the owner', 'PUT', 'devices/bandW0001/ownerUid', 'wearerW', U.W);
await deny('owner clears ownerUid', 'DELETE', 'devices/bandW0001/ownerUid', undefined, U.W);
await deny('another account reads a claimed ownerUid', 'GET', 'devices/bandW0001/ownerUid', undefined, U.W2);
await allow('owner reads ownerUid', 'GET', 'devices/bandW0001/ownerUid', undefined, U.W);
await allow('owner reads latest', 'GET', 'devices/bandW0001/latest', undefined, U.W);
await allow('owner reads history list', 'GET', 'devices/bandW0001/history', undefined, U.W, '&orderBy="$key"&limitToLast=100');
await deny('stranger reads latest', 'GET', 'devices/bandW0001/latest', undefined, U.S);
await deny('stranger reads history', 'GET', 'devices/bandW0001/history', undefined, U.S);
await deny('bad role value', 'PUT', 'users/wearerW/role', 'admin', U.W);
await deny('claim with a Circle for the band under another id', 'PATCH', '', {
  'devices/bandW0002/ownerUid': 'wearerW2', 'users/wearerW2/band': 'bandW0002', 'users/wearerW2/role': 'wearer',
  'devices/bandW0002/contacts': copy(0),
  'circles/cW2': circle('wearerW2', 'bandW0002'), 'userCircles/wearerW2/cW2': true,
}, U.W2);
// claimBand since single-circle: the claim and the band's Circle in one write.
await allow('W2 claims its own band, with an empty contacts copy and its Circle (one write)', 'PATCH', '', {
  'devices/bandW0002/ownerUid': 'wearerW2', 'users/wearerW2/band': 'bandW0002', 'users/wearerW2/role': 'wearer',
  'devices/bandW0002/contacts': copy(0),
  'circles/bandW0002': circle('wearerW2', 'bandW0002'), 'userCircles/wearerW2/bandW0002': true,
}, U.W2);
// The Home gate's create racing that claim: it read "absent" before the claim
// landed, then writes. Refused, and the claim's Circle is untouched.
await deny('the Home gate\'s create, racing the claim that already made the Circle', 'PATCH', '', {
  'circles/bandW0002': circle('wearerW2', 'bandW0002'), 'userCircles/wearerW2/bandW0002': true }, U.W2);
r = await call('GET', 'circles/bandW0002', undefined, 'owner');
check('the claim\'s Circle is unchanged after the racing create', JSON.parse(r.text)?.memberCount === 1
  && JSON.parse(r.text)?.ownerUid === 'wearerW2' && Object.keys(JSON.parse(r.text)?.members ?? {}).join() === 'wearerW2', r.text.slice(0, 160));

console.log('\n# command (LED)');
await allow('owner writes command', 'PUT', 'devices/bandW0001/command/led', true, U.W);
await deny('stranger writes command', 'PUT', 'devices/bandW0001/command/led', false, U.S);
await allow('band reads its command', 'GET', 'devices/bandW0001/command', undefined, U.B);
await deny('app writes the old status node', 'PUT', 'devices/bandW0001/status/1', { status: 'RESOLVED', updatedAt: TS }, U.W);

console.log('\n# contacts: the band\'s copy (Safety tab, 2026-12-09)');
const C = 'devices/bandW0001/contacts';
// Reads: the band and its owner, nobody else.
await allow('the claim stored the copy (owner reads it)', 'GET', C, undefined, U.W);
await allow('band reads its contacts', 'GET', C, undefined, U.B);
await deny('another band reads them', 'GET', C, undefined, U.B2);
await deny('an unpaired anonymous account reads them', 'GET', C, undefined, U.BX);
await deny('another wearer reads them', 'GET', C, undefined, U.W2);
await deny('stranger reads them', 'GET', C, undefined, U.S);
await deny('unsigned reads them', 'GET', C, undefined, null);
await deny('band reads the whole devices/ node of its id', 'GET', 'devices/bandW0001', undefined, U.B);
// Writes: the owner only, whole node, the v1 shape.
await allow('owner writes three contacts', 'PUT', C, copy(3), U.W);
await allow('owner writes an empty list (present, no list)', 'PUT', C, copy(0), U.W);
await allow('owner writes a copy with no wearerName', 'PUT', C, without(copy(1), 'wearerName'), U.W);
await deny('non-owner (another wearer) writes', 'PUT', C, copy(1), U.W2);
await deny('stranger writes', 'PUT', C, copy(1), U.S);
await deny('the band writes its own contacts', 'PUT', C, copy(1), U.B);
await deny('the band changes one entry', 'PUT', `${C}/list/0/phone`, '+639179999999', U.B);
await deny('another anonymous account writes', 'PUT', C, copy(1), U.BX);
await deny('unsigned writes', 'PUT', C, copy(1), null);
await deny('a fourth entry (key 3)', 'PUT', C, copy(4), U.W);
await deny('a fourth entry added on its own', 'PUT', `${C}/list/3`, { name: 'D', phone: '+639170000003' }, U.W);
await deny('a key that is not 0 to 2', 'PUT', C, entry('01', { name: 'A', phone: '+639170000001' }), U.W);
await deny('a push-id key', 'PUT', C, entry('-Nabc', { name: 'A', phone: '+639170000001' }), U.W);
await deny('a phone as typed (09...)', 'PUT', C, entry(0, { name: 'A', phone: '09171234567' }), U.W);
await deny('a phone without the +', 'PUT', C, entry(0, { name: 'A', phone: '639171234567' }), U.W);
await deny('a phone from abroad', 'PUT', C, entry(0, { name: 'A', phone: '+14155550123' }), U.W);
await deny('a PH landline', 'PUT', C, entry(0, { name: 'A', phone: '+6321234567' }), U.W);
await deny('a phone one digit short', 'PUT', C, entry(0, { name: 'A', phone: '+63917123456' }), U.W);
await deny('a phone as a number', 'PUT', C, entry(0, { name: 'A', phone: 639171234567 }), U.W);
await deny('an entry without a phone', 'PUT', C, entry(0, { name: 'A' }), U.W);
await deny('an empty name', 'PUT', C, entry(0, { name: '', phone: '+639170000001' }), U.W);
await deny('a 101-character name', 'PUT', C, entry(0, { name: 'x'.repeat(101), phone: '+639170000001' }), U.W);
await allow('a 100-character name', 'PUT', C, entry(0, { name: 'x'.repeat(100), phone: '+639170000001' }), U.W);
await deny('an entry with a relationship', 'PUT', C, entry(0, { name: 'A', phone: '+639170000001', relationship: 'Mother' }), U.W);
await deny('a 41-character wearerName', 'PUT', C, copy(1, { wearerName: 'x'.repeat(41) }), U.W);
await deny('an empty wearerName', 'PUT', C, copy(1, { wearerName: '' }), U.W);
await deny('wearerName as a number', 'PUT', C, copy(1, { wearerName: 7 }), U.W);
await deny('an extra top-level field', 'PUT', C, copy(1, { note: 'hi' }), U.W);
await deny('list as a string', 'PUT', C, copy(0, { list: 'abc' }), U.W);
await deny('list as a number', 'PUT', C, copy(0, { list: 7 }), U.W);
await deny('list as true', 'PUT', C, copy(0, { list: true }), U.W);
await allow('list as an object', 'PUT', C, copy(1), U.W);
await allow('no list at all', 'PUT', C, copy(0), U.W);
await deny('no updatedAt', 'PUT', C, without(copy(1), 'updatedAt'), U.W);
await deny('a client-supplied updatedAt', 'PUT', C, copy(1, { updatedAt: now() }), U.W);
// The parent's id rule still applies, and nothing above devices/$deviceId refuses the new child.
await deny('contacts under an id the device rule refuses', 'PUT', 'devices/ab/contacts', copy(1), U.W);
// The app's write: both copies in one update, all or nothing.
await allow('owner writes both copies in one update (the app\'s shape)', 'PATCH', '', {
  'users/wearerW/emergency_contacts': { '-Na': { name: 'C0', phone: '+639170000000' }, '-Nb': { name: 'C1', phone: '+639170000001' } },
  [C]: copy(2),
}, U.W);
await deny('both copies, with a bad band copy', 'PATCH', '', {
  'users/wearerW/emergency_contacts': { '-Nz': { name: 'Z', phone: '+639170000009' } },
  [C]: copy(4),
}, U.W);
r = await call('GET', 'users/wearerW/emergency_contacts', undefined, 'owner');
check('the refused update stored nothing in the private copy', Object.keys(JSON.parse(r.text) || {}).join() === '-Na,-Nb', r.text.slice(0, 120));
r = await call('GET', C, undefined, 'owner');
check('...nor in the band copy', Object.keys(JSON.parse(r.text).list || {}).join() === '0,1', r.text.slice(0, 120));
await allow('owner deletes the copy at any time (no marker)', 'DELETE', C, undefined, U.W);
await allow('owner writes it again', 'PUT', C, copy(2), U.W);
// Anonymous accounts, the band included, stay outside users/.
await deny('band reads its owner\'s profile', 'GET', 'users/wearerW', undefined, U.B);
await deny('band reads its owner\'s private contacts', 'GET', 'users/wearerW/emergency_contacts', undefined, U.B);
await deny('band writes its owner\'s private contacts', 'PUT', 'users/wearerW/emergency_contacts/k9', { name: 'X', phone: '+639170000009' }, U.B);

console.log('\n# creating a Circle (one per band, its id the band\'s, 2026-12-10)');
// W claimed bandW0001 above without a Circle: the account of a wearer from
// before single-circle, whose Circle the Home gate makes on the next open.
await allow('W reads its own band\'s Circle while it is absent (the gate\'s check)', 'GET', 'circles/bandW0001', undefined, U.W);
await deny('another wearer reads W\'s absent Circle', 'GET', 'circles/bandW0001', undefined, U.W2);
await deny('stranger reads W\'s absent Circle', 'GET', 'circles/bandW0001', undefined, U.S);
await deny('guardian (no band) creates a Circle for W\'s band', 'PATCH', '', {
  'circles/bandW0001': circle('guardG', 'bandW0001'), 'userCircles/guardG/bandW0001': true }, U.G);
await deny('guardian creates a Circle for a made-up band', 'PATCH', '', {
  'circles/bandNone1': circle('guardG', 'bandNone1'), 'userCircles/guardG/bandNone1': true }, U.G);
await deny('W creates a Circle for W2\'s band', 'PATCH', '', {
  'circles/bandW0002': circle('wearerW', 'bandW0002') }, U.W);
await deny('W creates a Circle that already includes G', 'PATCH', '', {
  'circles/bandW0001': circle('wearerW', 'bandW0001', { memberCount: 2, members: {
    wearerW: { role: 'wearer', joinedAt: TS }, guardG: { role: 'guardian', joinedAt: TS } } }) }, U.W);
await deny('W creates a Circle owned by W2', 'PATCH', '', { 'circles/bandW0001': circle('wearerW2', 'bandW0001') }, U.W);
await deny('W creates a Circle for its band under a push id', 'PATCH', '', {
  'circles/cX': circle('wearerW', 'bandW0001'), 'userCircles/wearerW/cX': true }, U.W);
await deny('W creates its Circle naming another band', 'PATCH', '', {
  'circles/bandW0001': circle('wearerW', 'bandW0002') }, U.W);
await deny('W creates its Circle with a name (no names since 2026-12-10)', 'PATCH', '', {
  'circles/bandW0001': circle('wearerW', 'bandW0001', { name: 'My Circle' }) }, U.W);
await deny('the band itself creates its Circle', 'PATCH', '', {
  'circles/bandW0001': circle('bandW0001', 'bandW0001') }, U.B);
await allow('W creates C1 for its own band (the Home gate)', 'PATCH', '', {
  'circles/bandW0001': circle('wearerW', 'bandW0001'), 'userCircles/wearerW/bandW0001': true }, U.W);
await deny('W creates a second Circle for the same band (the gate again)', 'PATCH', '', {
  'circles/bandW0001': circle('wearerW', 'bandW0001'), 'userCircles/wearerW/bandW0001': true }, U.W);
await deny('W overwrites C1 with a fresh one', 'PUT', 'circles/bandW0001', circle('wearerW', 'bandW0001'), U.W);
await deny('stranger reads C1', 'GET', 'circles/bandW0001', undefined, U.S);
await allow('stranger reads C1 memberCount only', 'GET', 'circles/bandW0001/memberCount', undefined, U.S);
await allow('owner reads C1', 'GET', 'circles/bandW0001', undefined, U.W);
await deny('stranger adds C1 to its own list', 'PUT', 'userCircles/strangerS/bandW0001', true, U.S);

console.log('\n# invites');
const exp = now() + 86400000;
await deny('guardian creates an invite for C1', 'PUT', 'invites/GGGGGGGG', invite('bandW0001', 'bandW0001', 'guardG'), U.G);
await deny('6-character code', 'PUT', 'invites/AAAAAA', invite('bandW0001', 'bandW0001', 'wearerW'), U.W);
await deny('code with a 1 in it', 'PUT', 'invites/AAAAAAA1', invite('bandW0001', 'bandW0001', 'wearerW'), U.W);
await deny('invite naming the wrong band', 'PUT', 'invites/AAAAAAAA', invite('bandW0001', 'bandW0002', 'wearerW'), U.W);
await deny('invite whose circleId is not its bandId', 'PUT', 'invites/AAAAAAAA', invite('cX', 'bandW0001', 'wearerW'), U.W);
await deny('invite that claims 48 h', 'PUT', 'invites/AAAAAAAA', invite('bandW0001', 'bandW0001', 'wearerW', { expiresAt: now() + 2 * 86400000 }), U.W);
await deny('invite with a client createdAt', 'PUT', 'invites/AAAAAAAA', invite('bandW0001', 'bandW0001', 'wearerW', { createdAt: now() }), U.W);
await allow('owner creates an invite + activeInvite', 'PATCH', '', {
  'invites/AAAAAAAA': invite('bandW0001', 'bandW0001', 'wearerW'),
  'circles/bandW0001/activeInvite': 'AAAAAAAA', 'circles/bandW0001/activeInviteExpiresAt': exp }, U.W);
await deny('overwrite an existing invite', 'PUT', 'invites/AAAAAAAA', invite('bandW0001', 'bandW0001', 'wearerW'), U.W);
await allow('any signed-in account reads one code', 'GET', 'invites/AAAAAAAA', undefined, U.G);
await deny('nobody lists invites', 'GET', 'invites', undefined, U.W);
await deny('unsigned reads a code', 'GET', 'invites/AAAAAAAA', undefined, null);
await deny('guardian sets activeInvite', 'PUT', 'circles/bandW0001/activeInvite', 'BBBBBBBB', U.G);

console.log('\n# joining');
await deny('join without moving memberCount', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 1), U.G);
await deny('join as a wearer', 'PATCH', '', {
  ...join('bandW0001', 'guardG', 'AAAAAAAA', 2), 'circles/bandW0001/members/guardG': { role: 'wearer', joinedAt: TS, inviteCode: 'AAAAAAAA' } }, U.G);
await deny('join with a made-up code', 'PATCH', '', join('bandW0001', 'guardG', 'ZZZZZZZZ', 2), U.G);
await deny('join without a code', 'PATCH', '', {
  ...join('bandW0001', 'guardG', 'AAAAAAAA', 2), 'circles/bandW0001/members/guardG': { role: 'guardian', joinedAt: TS } }, U.G);
await deny('add someone else', 'PATCH', '', join('bandW0001', 'guardG3', 'AAAAAAAA', 2), U.G);
await deny('viewer entry for a band that is not the Circle\'s', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 2, 'bandW0002'), U.G);
await allow('G joins C1 (member + count + list + viewer)', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 2), U.G);
await deny('G joins again', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 3), U.G);
await allow('G reads C1', 'GET', 'circles/bandW0001', undefined, U.G);
await allow('G reads the band\'s latest', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await allow('G reads the band\'s history list', 'GET', 'devices/bandW0001/history', undefined, U.G, '&orderBy="$key"&limitToLast=100');
await deny('G reads W2\'s band', 'GET', 'devices/bandW0002/latest', undefined, U.G);
await deny('G reads W\'s profile name', 'GET', 'users/wearerW/name', undefined, U.G);
await deny('G reads W\'s emergency contacts', 'GET', 'users/wearerW/emergency_contacts', undefined, U.G);
await allow('G refreshes its own name and photo', 'PATCH', 'circles/bandW0001/members/guardG', { name: 'Gus B', photoUrl: 'https://x.example/p.jpg' }, U.G);
await deny('G photo that is not https', 'PATCH', 'circles/bandW0001/members/guardG', { photoUrl: 'http://x.example/p.jpg' }, U.G);
await deny('G promotes itself to wearer', 'PATCH', 'circles/bandW0001/members/guardG', { role: 'wearer' }, U.G);
await deny('G names C1', 'PUT', 'circles/bandW0001/name', 'Mine now', U.G);
await deny('G changes C1\'s band', 'PUT', 'circles/bandW0001/bandId', 'bandW0002', U.G);
await deny('G gives a stranger a viewer entry', 'PUT', 'deviceViewers/bandW0001/strangerS/bandW0001', true, U.G);
await deny('stranger gives itself a viewer entry', 'PUT', 'deviceViewers/bandW0001/strangerS/bandW0001', true, U.S);
await deny('G removes W (the owner)', 'DELETE', 'circles/bandW0001/members/wearerW', undefined, U.G);
await deny('G deletes C1', 'DELETE', 'circles/bandW0001', undefined, U.G);
await deny('W names C1 (no names since 2026-12-10)', 'PUT', 'circles/bandW0001/name', 'Family', U.W);
await deny('W changes C1\'s band', 'PUT', 'circles/bandW0001/bandId', 'bandW0002', U.W);
await deny('W adds an unknown field to C1', 'PUT', 'circles/bandW0001/note', 'x', U.W);

console.log('\n# only the owner makes, regenerates or revokes a code (G is a member now)');
await deny('member G creates an invite for C1', 'PUT', 'invites/GGGGGGG2', invite('bandW0001', 'bandW0001', 'guardG'), U.G);
await deny('member G creates an invite naming the owner as its creator', 'PUT', 'invites/GGGGGGG3', invite('bandW0001', 'bandW0001', 'wearerW'), U.G);
await deny('member G regenerates (revoke, new code, activeInvite)', 'PATCH', '', {
  'invites/AAAAAAAA': null, 'invites/GGGGGGG4': invite('bandW0001', 'bandW0001', 'guardG'),
  'circles/bandW0001/activeInvite': 'GGGGGGG4', 'circles/bandW0001/activeInviteExpiresAt': exp }, U.G);
await deny('member G regenerates in the app\'s shape, naming the owner', 'PATCH', '', {
  'invites/AAAAAAAA': null, 'invites/GGGGGGG5': invite('bandW0001', 'bandW0001', 'wearerW'),
  'circles/bandW0001/activeInvite': 'GGGGGGG5', 'circles/bandW0001/activeInviteExpiresAt': exp }, U.G);
await deny('member G revokes the live code', 'DELETE', 'invites/AAAAAAAA', undefined, U.G);
await deny('member G revokes in the app\'s shape', 'PATCH', '', {
  'invites/AAAAAAAA': null, 'circles/bandW0001/activeInvite': null, 'circles/bandW0001/activeInviteExpiresAt': null }, U.G);
await deny('member G writes activeInvite', 'PUT', 'circles/bandW0001/activeInvite', 'GGGGGGG6', U.G);
await deny('member G clears activeInvite', 'DELETE', 'circles/bandW0001/activeInvite', undefined, U.G);
await deny('member G writes activeInviteExpiresAt', 'PUT', 'circles/bandW0001/activeInviteExpiresAt', exp + 1000, U.G);
// What the rules cannot stop: a member reads the Circle node, code included.
await allow('member G reads the active code (members read the Circle)', 'GET', 'circles/bandW0001/activeInvite', undefined, U.G);
let code = await call('GET', 'invites/AAAAAAAA', undefined, 'owner');
check('the owner\'s code is still live after every refused write', JSON.parse(code.text)?.circleId === 'bandW0001', code.text.slice(0, 120));
code = await call('GET', 'circles/bandW0001/activeInvite', undefined, 'owner');
check('activeInvite still names the owner\'s code', JSON.parse(code.text) === 'AAAAAAAA', code.text.slice(0, 120));

console.log('\n# a member cannot join again or move memberCount up (G and the owner W)');
await deny('member G rewrites its record as a join, memberCount + 1', 'PATCH', '', {
  'circles/bandW0001/members/guardG': { role: 'guardian', joinedAt: TS, inviteCode: 'AAAAAAAA', name: 'Gus' },
  'circles/bandW0001/memberCount': 3 }, U.G);
await deny('member G moves memberCount up alone', 'PUT', 'circles/bandW0001/memberCount', 3, U.G);
await deny('owner W joins its own Circle as a guardian', 'PATCH', '', join('bandW0001', 'wearerW', 'AAAAAAAA', 3), U.W);
await deny('owner W rewrites its record (as the wearer) with memberCount + 1', 'PATCH', '', {
  'circles/bandW0001/members/wearerW': { role: 'wearer', joinedAt: TS, name: 'Wendy' }, 'circles/bandW0001/memberCount': 3 }, U.W);
await deny('owner W moves memberCount up alone', 'PUT', 'circles/bandW0001/memberCount', 3, U.W);
// A member refreshing its own record (name, photo) is allowed, and moves nothing.
await allow('member G rewrites its own record with the count untouched (a refresh)', 'PUT', 'circles/bandW0001/members/guardG',
  { role: 'guardian', joinedAt: TS, inviteCode: 'AAAAAAAA', name: 'Gus' }, U.G);
code = await call('GET', 'circles/bandW0001/memberCount', undefined, 'owner');
check('memberCount is still 2 (W and G)', JSON.parse(code.text) === 2, code.text.slice(0, 60));

await deny('stale memberCount (race lost)', 'PATCH', '', join('bandW0001', 'guardG2', 'AAAAAAAA', 2), U.G2);
await allow('G2 joins C1', 'PATCH', '', join('bandW0001', 'guardG2', 'AAAAAAAA', 3), U.G2);

console.log('\n# incident status');
await allow('viewer sets a panic status', 'PUT', 'incidentStatus/bandW0001/1', { status: 'ACKNOWLEDGED', updatedAt: TS }, U.G);
await allow('owner sets a panic status', 'PUT', 'incidentStatus/bandW0001/1', { status: 'RESOLVED', updatedAt: TS }, U.W);
await allow('viewer reads statuses', 'GET', 'incidentStatus/bandW0001', undefined, U.G);
await deny('stranger sets a status', 'PUT', 'incidentStatus/bandW0001/1', { status: 'RESOLVED', updatedAt: TS }, U.S);
await deny('stranger reads statuses', 'GET', 'incidentStatus/bandW0001', undefined, U.S);
await deny('unknown status value', 'PUT', 'incidentStatus/bandW0001/1', { status: 'DONE', updatedAt: TS }, U.G);

console.log('\n# leaving');
await deny('G leaves but keeps its viewer entry', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'circles/bandW0001/memberCount': 2, 'userCircles/guardG/bandW0001': null }, U.G);
await deny('G leaves without moving memberCount', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'userCircles/guardG/bandW0001': null, 'deviceViewers/bandW0001/guardG/bandW0001': null }, U.G);
await allow('G leaves (member, count, list, viewer)', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'circles/bandW0001/memberCount': 2,
  'userCircles/guardG/bandW0001': null, 'deviceViewers/bandW0001/guardG/bandW0001': null }, U.G);
await deny('G reads the band after leaving', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await deny('G reads C1 after leaving', 'GET', 'circles/bandW0001', undefined, U.G);
await deny('owner leaves its own Circle', 'PATCH', '', {
  'circles/bandW0001/members/wearerW': null, 'circles/bandW0001/memberCount': 1, 'userCircles/wearerW/bandW0001': null }, U.W);

console.log('\n# expiry: both times must be live (2026-12-07)');
// A join needs a numeric createdAt under 24 h old by the server's clock AND a
// numeric expiresAt still ahead of it. ownerSet bypasses the rules, standing in
// for an edit in the Console, so a bad or missing field can be stored.
const DAY = 86400000;
const setInvite = (code, times) => ownerSet(`invites/${code}`, {
  circleId: 'bandW0001', bandId: 'bandW0001', createdBy: 'wearerW', ...times });
const leaveG3 = () => allow('G3 leaves again', 'PATCH', '', {
  'circles/bandW0001/members/guardG3': null, 'circles/bandW0001/memberCount': 2,
  'userCircles/guardG3/bandW0001': null, 'deviceViewers/bandW0001/guardG3/bandW0001': null }, U.G3);
const expiryCases = [
  // [code, name, times, want]
  ['BOTHLIVE', 'both fresh', () => ({ createdAt: now() - 60000, expiresAt: now() + DAY }), 'allow'],
  ['OLDOLDOL', 'createdAt older than 24 h, expiresAt in the future', () => ({ createdAt: now() - DAY - 1000, expiresAt: now() + DAY }), 'deny'],
  ['PASTPAST', 'createdAt fresh, expiresAt in the past', () => ({ createdAt: now() - 60000, expiresAt: now() - 60000 }), 'deny'],
  ['BOTHOLDD', 'both old', () => ({ createdAt: now() - 2 * DAY, expiresAt: now() - DAY }), 'deny'],
  ['NOEXPIRE', 'expiresAt missing', () => ({ createdAt: now() - 60000 }), 'deny'],
  ['STREXPIR', 'expiresAt a numeric string, not a number', () => ({ createdAt: now() - 60000, expiresAt: String(now() + DAY) }), 'deny'],
  ['BOOLEXPI', 'expiresAt true, not a number', () => ({ createdAt: now() - 60000, expiresAt: true }), 'deny'],
  ['NOCREATE', 'createdAt missing, expiresAt in the future', () => ({ expiresAt: now() + DAY }), 'deny'],
  ['STRCREAT', 'createdAt a numeric string', () => ({ createdAt: String(now() - 60000), expiresAt: now() + DAY }), 'deny'],
  // Boundaries. The test and the emulator share this machine's clock, and the
  // server's now at the join is never earlier than the test's now() before it,
  // so "exactly at the limit" is at or past it by the time the join lands.
  ['EDGECRTA', 'createdAt exactly 24 h old (createdAt + 24 h is not after now)', () => ({ createdAt: now() - DAY, expiresAt: now() + DAY }), 'deny'],
  ['EDGECRTB', 'createdAt 10 s short of 24 h old', () => ({ createdAt: now() - DAY + 10000, expiresAt: now() + DAY }), 'allow'],
  ['EDGEEXPA', 'expiresAt exactly now (not in the future)', () => ({ createdAt: now() - 60000, expiresAt: now() }), 'deny'],
  ['EDGEEXPB', 'expiresAt 10 s ahead', () => ({ createdAt: now() - 60000, expiresAt: now() + 10000 }), 'allow'],
  ['EDGEBOTH', 'both exactly at their limits', () => ({ createdAt: now() - DAY, expiresAt: now() }), 'deny'],
];
for (const [code, name, times, want] of expiryCases) {
  await setInvite(code, times());
  await expect(`join: ${name}`, want, 'PATCH', '', join('bandW0001', 'guardG3', code, 3), U.G3);
  if (want === 'allow') await leaveG3();
  await ownerSet(`invites/${code}`, null);
}
// The creation constraints are unchanged: the code's format (above), and the
// phone's expiresAt at most the server's now + 25 h.
await allow('owner creates an invite with expiresAt just under 25 h ahead', 'PUT', 'invites/CAPCAPCA', invite('bandW0001', 'bandW0001', 'wearerW', { expiresAt: now() + 90000000 - 5000 }), U.W);
await deny('owner creates an invite with expiresAt just over 25 h ahead', 'PUT', 'invites/CAPCAPCB', invite('bandW0001', 'bandW0001', 'wearerW', { expiresAt: now() + 90000000 + 60000 }), U.W);
await ownerSet('invites/CAPCAPCA', null);

console.log('\n# the cap');
await ownerSet('circles/bandW0001/memberCount', 10);
await deny('join an 11th member', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 11), U.G);
await ownerSet('circles/bandW0001/memberCount', 2);

console.log('\n# owner removes a member and revokes the code');
await allow('G rejoins with the live code', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 3), U.G);
await allow('G reads the band\'s statuses as a member', 'GET', 'incidentStatus/bandW0001', undefined, U.G);
// G's phone holds listeners open across the removal, as the app does.
const liveLatest = listen('devices/bandW0001/latest', U.G);
const liveCircle = listen('circles/bandW0001', U.G);
await sleep(500);
await deny('owner removes G but leaves the viewer entry', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'circles/bandW0001/memberCount': 2, 'userCircles/guardG/bandW0001': null }, U.W);
await deny('owner removes G without moving memberCount', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'userCircles/guardG/bandW0001': null,
  'deviceViewers/bandW0001/guardG/bandW0001': null }, U.W);
await allow('owner removes G, its entries, and revokes the code', 'PATCH', '', {
  'circles/bandW0001/members/guardG': null, 'circles/bandW0001/memberCount': 2, 'userCircles/guardG/bandW0001': null,
  'deviceViewers/bandW0001/guardG/bandW0001': null, 'invites/AAAAAAAA': null, 'circles/bandW0001/activeInvite': null,
  'circles/bandW0001/activeInviteExpiresAt': null }, U.W);
await deny('removed G rejoins with the revoked code', 'PATCH', '', join('bandW0001', 'guardG', 'AAAAAAAA', 3), U.G);
await deny('G reads the band after removal', 'GET', 'devices/bandW0001/history', undefined, U.G);
await deny('removed G reads latest', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await deny('removed G reads the history list', 'GET', 'devices/bandW0001/history', undefined, U.G, '&orderBy="$key"&limitToLast=100');
await deny('removed G reads incidentStatus', 'GET', 'incidentStatus/bandW0001', undefined, U.G);
await deny('removed G reads one status', 'GET', 'incidentStatus/bandW0001/1', undefined, U.G);
await deny('removed G reads the Circle', 'GET', 'circles/bandW0001', undefined, U.G);
await deny('removed G reads the Circle\'s members', 'GET', 'circles/bandW0001/members', undefined, U.G);
await deny('removed G reads the Circle\'s band id', 'GET', 'circles/bandW0001/bandId', undefined, U.G);
// The listeners G already had open: the server cancels them, and the band's
// next report never reaches G.
await allow('the band reports after the removal', 'PUT', 'devices/bandW0001/latest', alert(41), U.B);
await sleep(700);
check('removed G\'s open latest listener is cancelled', /event: (cancel|auth_revoked)/.test(liveLatest.text), liveLatest.text.slice(-200));
check('removed G\'s open listener never receives the next report', !liveLatest.text.includes('"sequenceId":41'), liveLatest.text.slice(-200));
check('removed G\'s open Circle listener is cancelled', /event: (cancel|auth_revoked)/.test(liveCircle.text), liveCircle.text.slice(-200));
liveLatest.close(); liveCircle.close();
// The owner makes a new code: nothing about it reaches G.
await allow('owner makes a new code after the removal', 'PATCH', '', {
  'invites/RRRRRRRR': invite('bandW0001', 'bandW0001', 'wearerW'),
  'circles/bandW0001/activeInvite': 'RRRRRRRR', 'circles/bandW0001/activeInviteExpiresAt': exp }, U.W);
await deny('removed G reads latest after the new code', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await deny('removed G reads history after the new code', 'GET', 'devices/bandW0001/history', undefined, U.G);
await deny('removed G reads incidentStatus after the new code', 'GET', 'incidentStatus/bandW0001', undefined, U.G);
await deny('removed G reads the Circle after the new code', 'GET', 'circles/bandW0001', undefined, U.G);
await ownerSet('invites/RRRRRRRR', null);
await ownerSet('circles/bandW0001/activeInvite', null);
await ownerSet('circles/bandW0001/activeInviteExpiresAt', null);

console.log('\n# one Circle per band: no second Circle for the same wearer and band');
await deny('W creates C2 for the same band under another id', 'PATCH', '', {
  'circles/c2': circle('wearerW', 'bandW0001'), 'userCircles/wearerW/c2': true }, U.W);
await allow('W invites to C1 again', 'PATCH', '', { 'invites/DDDDDDDD': invite('bandW0001', 'bandW0001', 'wearerW'), 'circles/bandW0001/activeInvite': 'DDDDDDDD' }, U.W);
await allow('G joins C1', 'PATCH', '', join('bandW0001', 'guardG', 'DDDDDDDD', 3), U.G);
await allow('G reads the band through C1', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await deny('G, a guardian of the band, reads its contacts', 'GET', C, undefined, U.G);
await deny('G, a guardian of the band, writes its contacts', 'PUT', C, copy(1), U.G);

console.log('\n# a wearer pairs a new band: the old band\'s Circle is deleted, the new band gets one');
await deny('W claims a new band and moves C1 onto it (the old model)', 'PATCH', '', {
  'devices/bandWnew1/ownerUid': 'wearerW', 'users/wearerW/band': 'bandWnew1',
  'devices/bandWnew1/contacts': copy(2), 'devices/bandW0001/contacts': null,
  'circles/bandW0001/bandId': 'bandWnew1',
  'deviceViewers/bandWnew1/guardG/bandW0001': true, 'deviceViewers/bandW0001/guardG/bandW0001': null }, U.W);
await deny('W claims a new band and creates its Circle but keeps the old one\'s guardians', 'PATCH', '', {
  'devices/bandWnew1/ownerUid': 'wearerW', 'users/wearerW/band': 'bandWnew1',
  'circles/bandWnew1': circle('wearerW', 'bandWnew1', { memberCount: 2, members: {
    wearerW: { role: 'wearer', joinedAt: TS }, guardG: { role: 'guardian', joinedAt: TS } } }) }, U.W);
// claimBand's re-pair, as the app writes it: the claim, the band link, the
// contacts copy moved, the old Circle deleted (circleDeletion: the Circle,
// every member's list entry, the viewer grants, the live invite) and the new
// band's Circle created, in one write.
await allow('W re-pairs: claim, copy moved, old Circle deleted, new Circle created (one write)', 'PATCH', '', {
  'devices/bandWnew1/ownerUid': 'wearerW', 'users/wearerW/band': 'bandWnew1', 'users/wearerW/role': 'wearer',
  'devices/bandWnew1/contacts': copy(2), 'devices/bandW0001/contacts': null,
  'circles/bandW0001': null, 'userCircles/wearerW/bandW0001': null,
  'userCircles/guardG/bandW0001': null, 'userCircles/guardG2/bandW0001': null,
  'deviceViewers/bandW0001/guardG/bandW0001': null, 'deviceViewers/bandW0001/guardG2/bandW0001': null,
  'invites/DDDDDDDD': null,
  'circles/bandWnew1': circle('wearerW', 'bandWnew1'), 'userCircles/wearerW/bandWnew1': true }, U.W);
r = await call('GET', 'circles/bandW0001', undefined, 'owner');
check('the old band\'s Circle is gone after the re-pair', r.text === 'null', r.text.slice(0, 120));
r = await call('GET', 'deviceViewers/bandW0001', undefined, 'owner');
check('the old band has no viewers left', r.text === 'null', r.text.slice(0, 120));
await deny('G reads the old band after the re-pair', 'GET', 'devices/bandW0001/latest', undefined, U.G);
await deny('G reads the new band (not invited again yet)', 'GET', 'devices/bandWnew1/latest', undefined, U.G);
await deny('G reads the new band\'s Circle', 'GET', 'circles/bandWnew1', undefined, U.G);
await allow('G\'s own list no longer has the old Circle', 'GET', 'userCircles/guardG', undefined, U.G);
await allow('W reads the new band\'s Circle', 'GET', 'circles/bandWnew1', undefined, U.W);
r = await call('GET', 'devices/bandW0001/contacts', undefined, 'owner');
check('the old band\'s contacts copy is gone after the move', r.text === 'null', r.text.slice(0, 120));
await allow('the new band reads the copy it was given', 'GET', 'devices/bandWnew1/contacts', undefined, U.BN);
await deny('the old band reads the new band\'s copy', 'GET', 'devices/bandWnew1/contacts', undefined, U.B);
await deny('G reads the new band\'s contacts', 'GET', 'devices/bandWnew1/contacts', undefined, U.G);
await allow('the owner removes an old band\'s copy on its own (a re-pair\'s Retry)', 'DELETE', 'devices/bandW0001/contacts', undefined, U.W);
await deny('another account removes a band\'s copy', 'DELETE', 'devices/bandWnew1/contacts', undefined, U.W2);
await deny('owner points the new Circle at another band', 'PUT', 'circles/bandWnew1/bandId', 'bandW0002', U.W);
await deny('invite naming the old band', 'PUT', 'invites/EEEEEEEE', invite('bandWnew1', 'bandW0001', 'wearerW'), U.W);
await allow('owner lists the new band\'s viewers', 'GET', 'deviceViewers/bandWnew1', undefined, U.W);
await deny('guardian lists a band\'s viewers', 'GET', 'deviceViewers/bandWnew1', undefined, U.G);

console.log('\n# the owner deletes a Circle (also Delete account)');
await deny('W2 deletes W\'s Circle', 'DELETE', 'circles/bandWnew1', undefined, U.W2);
await deny('G deletes W\'s Circle', 'DELETE', 'circles/bandWnew1', undefined, U.G);
await allow('W deletes its Circle with its own list entry', 'PATCH', '', {
  'circles/bandWnew1': null, 'userCircles/wearerW/bandWnew1': null }, U.W);
r = await call('GET', 'circles/bandWnew1', undefined, 'owner');
check('W\'s Circle is gone', r.text === 'null', r.text.slice(0, 120));
await allow('W reads its band\'s absent Circle again', 'GET', 'circles/bandWnew1', undefined, U.W);

console.log('\n# users/ is owner-only');
await allow('owner writes contacts', 'PUT', 'users/wearerW/emergency_contacts/k1', { name: 'Ma', phone: '+639171234567', relationship: '' }, U.W);
await deny('stranger reads a profile', 'GET', 'users/wearerW', undefined, U.S);
await allow('owner writes the deletion marker', 'PUT', 'users/wearerW', { deletion_pending: true }, U.W);

console.log('\n# anonymous accounts outside devices/ (a band, or anyone once Anonymous sign-in is on)');
// W2 owns bandW0002 and its Circle C3 (both from its claim, above); C3 gets a live code.
await allow('W2 invites to C3', 'PATCH', '', {
  'invites/FFFFFFFF': invite('bandW0002', 'bandW0002', 'wearerW2'), 'circles/bandW0002/activeInvite': 'FFFFFFFF' }, U.W2);
await deny('anonymous writes its own users/ name', 'PUT', 'users/bandXXXX1/name', 'Band', U.BX);
await deny('anonymous writes its own users/ record', 'PUT', 'users/bandXXXX1', { name: 'Band', email: 'b@x.example' }, U.BX);
await deny('anonymous writes an emergency contact', 'PUT', 'users/bandXXXX1/emergency_contacts/k1', { name: 'Ma', phone: '+639171234567', relationship: '' }, U.BX);
await deny('anonymous writes a deletion marker', 'PUT', 'users/bandXXXX1', { deletion_pending: true }, U.BX);
await deny('anonymous joins C3 with the live code', 'PATCH', '', join('bandW0002', 'bandXXXX1', 'FFFFFFFF', 2, 'bandW0002'), U.BX);
await deny('anonymous adds C3 to its own list', 'PUT', 'userCircles/bandXXXX1/bandW0002', true, U.BX);
await deny('anonymous gives itself a viewer entry', 'PUT', 'deviceViewers/bandW0002/bandXXXX1/bandW0002', true, U.BX);
await deny('the band sets a panic status on itself', 'PUT', 'incidentStatus/bandW0002/1', { status: 'RESOLVED', updatedAt: TS }, U.B2);
await deny('anonymous refreshes a member record', 'PATCH', 'circles/bandW0002/members/bandXXXX1', { name: 'X' }, U.BX);
await allow('a Google account still writes its own users/ name', 'PUT', 'users/guardG3/name', 'Gia', U.G3);
await allow('G3 (Google) joins C3 with the same code', 'PATCH', '', join('bandW0002', 'guardG3', 'FFFFFFFF', 2, 'bandW0002'), U.G3);
await allow('G2 (Google) joins C3', 'PATCH', '', join('bandW0002', 'guardG2', 'FFFFFFFF', 3, 'bandW0002'), U.G2);

console.log('\n# Delete account: the band\'s reports (approved 2026-12-06) and the writes it already made');
await allow('bandW0002 writes latest', 'PUT', 'devices/bandW0002/latest', alert(2, 'bandW0002'), U.B2);
await allow('bandW0002 writes history 1', 'PUT', 'devices/bandW0002/history/1', alert(1, 'bandW0002'), U.B2);
await allow('bandW0002 writes history 2', 'PUT', 'devices/bandW0002/history/2', alert(2, 'bandW0002'), U.B2);
await allow('G3 sets a panic status on bandW0002', 'PUT', 'incidentStatus/bandW0002/1', { status: 'ACKNOWLEDGED', updatedAt: TS }, U.G3);
await deny('owner without the marker deletes latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.W2);
await deny('owner without the marker deletes history', 'DELETE', 'devices/bandW0002/history', undefined, U.W2);
await deny('owner without the marker deletes one history row', 'DELETE', 'devices/bandW0002/history/1', undefined, U.W2);
await deny('the band deletes its latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.B2);
await deny('the band deletes its history', 'DELETE', 'devices/bandW0002/history', undefined, U.B2);
await deny('a guardian deletes the band\'s latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.G3);
await deny('a guardian deletes the band\'s history', 'DELETE', 'devices/bandW0002/history', undefined, U.G3);
await deny('a guardian deletes the band\'s contacts', 'DELETE', 'devices/bandW0002/contacts', undefined, U.G3);
// A guardian's Delete account: leave (as leaveCircle writes it), then the marker.
await allow('guardian G3 leaves C3 (Delete account)', 'PATCH', '', {
  'circles/bandW0002/members/guardG3': null, 'circles/bandW0002/memberCount': 2,
  'userCircles/guardG3/bandW0002': null, 'deviceViewers/bandW0002/guardG3/bandW0002': null }, U.G3);
await allow('guardian G3 writes its marker', 'PUT', 'users/guardG3', { deletion_pending: true }, U.G3);
await deny('a guardian with a marker deletes the band\'s latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.G3);
await deny('a guardian with a marker deletes the band\'s history', 'DELETE', 'devices/bandW0002/history', undefined, U.G3);
await allow('stranger writes its own marker', 'PUT', 'users/strangerS', { deletion_pending: true }, U.S);
await deny('a non-owner with a marker deletes latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.S);
await deny('a non-owner with a marker deletes history', 'DELETE', 'devices/bandW0002/history', undefined, U.S);
await deny('a non-owner with a marker wipes in the app\'s shape', 'PATCH', '', {
  'devices/bandW0002/latest': null, 'devices/bandW0002/history': null }, U.S);
// The wearer's Delete account, step by step as the app writes it.
await ownerSet('deviceViewers/bandW0002/guardG/cOld', true);
await allow('W2 deletes C3 (circleDeletion: Circle, lists, viewers, invite)', 'PATCH', '', {
  'circles/bandW0002': null, 'userCircles/wearerW2/bandW0002': null, 'userCircles/guardG2/bandW0002': null,
  'deviceViewers/bandW0002/guardG2/bandW0002': null, 'invites/FFFFFFFF': null }, U.W2);
await allow('W2 removes its band\'s statuses and leftover grants (removeOwnBandRecords)', 'PATCH', '', {
  'incidentStatus/bandW0002/1': null, 'deviceViewers/bandW0002/guardG/cOld': null }, U.W2);
await deny('a guardian removes the band\'s statuses', 'PATCH', '', { 'incidentStatus/bandW0002/1': null }, U.G2);
await allow('W2 writes the marker, keeping the band link', 'PUT', 'users/wearerW2', { deletion_pending: true, band: 'bandW0002' }, U.W2);
await deny('owner with the marker overwrites latest', 'PUT', 'devices/bandW0002/latest', alert(3, 'bandW0002'), U.W2);
await deny('owner with the marker adds a history row', 'PUT', 'devices/bandW0002/history/3', alert(3, 'bandW0002'), U.W2);
await deny('owner with the marker clears ownerUid', 'DELETE', 'devices/bandW0002/ownerUid', undefined, U.W2);
await allow('owner with the marker deletes latest', 'DELETE', 'devices/bandW0002/latest', undefined, U.W2);
await allow('owner with the marker deletes history', 'DELETE', 'devices/bandW0002/history', undefined, U.W2);
await allow('bandW0002 keeps reporting afterwards', 'PUT', 'devices/bandW0002/history/3', alert(3, 'bandW0002'), U.B2);
await allow('bandW0002 writes latest again', 'PUT', 'devices/bandW0002/latest', alert(3, 'bandW0002'), U.B2);
await allow('W2 wipes in the app\'s shape (latest, history, contacts, band link)', 'PATCH', '', {
  'devices/bandW0002/latest': null, 'devices/bandW0002/history': null,
  'devices/bandW0002/contacts': null, 'users/wearerW2/band': null }, U.W2);
await allow('the wipe again is harmless (Retry)', 'PATCH', '', {
  'devices/bandW0002/latest': null, 'devices/bandW0002/history': null,
  'devices/bandW0002/contacts': null, 'users/wearerW2/band': null }, U.W2);
let left = await call('GET', 'devices/bandW0002', undefined, 'owner');
if (JSON.stringify(JSON.parse(left.text)) === JSON.stringify({ ownerUid: 'wearerW2' })) { pass++; console.log('ok    only ownerUid is left under the band'); }
else { fail++; console.log(`FAIL  band after the wipe: ${left.text.slice(0, 160)}`); }
left = await call('GET', 'users/wearerW2', undefined, 'owner');
if (JSON.stringify(JSON.parse(left.text)) === JSON.stringify({ deletion_pending: true })) { pass++; console.log('ok    only the marker is left under the account'); }
else { fail++; console.log(`FAIL  account after the wipe: ${left.text.slice(0, 160)}`); }

// ── Batch B (2026-12-10): phone numbers, circlePhones, primary guardians ──
// A fresh Circle so nothing above is disturbed: wearerP owns bandP0001, and
// G, G2 and G3 are its guardians (seeded by the emulator owner). G4 joins below.
console.log('\n# phone numbers: users/$uid/phone (Batch B)');
await ownerSet('devices/bandP0001/ownerUid', 'wearerP');
await ownerSet('circles/bandP0001', {
  ownerUid: 'wearerP', bandId: 'bandP0001', createdAt: 1, memberCount: 4,
  members: {
    wearerP: { role: 'wearer', joinedAt: 1, name: 'Pia Cruz' },
    guardG: { role: 'guardian', joinedAt: 1, inviteCode: 'PPPPPPPP', name: 'Gus' },
    guardG2: { role: 'guardian', joinedAt: 1, inviteCode: 'PPPPPPPP', name: 'Gina' },
    guardG3: { role: 'guardian', joinedAt: 1, inviteCode: 'PPPPPPPP', name: 'Gia' },
  },
});
for (const g of ['guardG', 'guardG2', 'guardG3']) {
  await ownerSet(`userCircles/${g}/bandP0001`, true);
  await ownerSet(`deviceViewers/bandP0001/${g}/bandP0001`, true);
}
await allow('own phone in the stored form', 'PUT', 'users/guardG/phone', '+639171234567', U.G);
await deny('own phone as typed (09...)', 'PUT', 'users/guardG/phone', '09171234567', U.G);
await deny('own phone outside the PH mobile form', 'PUT', 'users/guardG/phone', '+14155550123', U.G);
await deny('own phone as a number', 'PUT', 'users/guardG/phone', 639171234567, U.G);
await deny('someone else\'s phone', 'PUT', 'users/guardG2/phone', '+639171234567', U.G);
await deny('anonymous writes a phone', 'PUT', 'users/bandXXXX1/phone', '+639171234567', U.BX);
await allow('own phone removed', 'DELETE', 'users/guardG2/phone', undefined, U.G2);

console.log('\n# circlePhones: a guardian\'s number, for the wearer only (Batch B)');
await allow('G shares its number with the Circle', 'PUT', 'circlePhones/bandP0001/guardG', '+639171234567', U.G);
await allow('G changes its number everywhere in one write', 'PATCH', '', {
  'users/guardG/phone': '+639181234567', 'circlePhones/bandP0001/guardG': '+639181234567' }, U.G);
await allow('G2 shares its number', 'PUT', 'circlePhones/bandP0001/guardG2', '+639191234567', U.G2);
await deny('G shares a number in the typed form', 'PUT', 'circlePhones/bandP0001/guardG', '09171234567', U.G);
await deny('G writes G2\'s copy', 'PUT', 'circlePhones/bandP0001/guardG2', '+639171234567', U.G);
await deny('a non-member writes its copy', 'PUT', 'circlePhones/bandP0001/strangerS', '+639171234567', U.S);
await deny('the wearer writes its own copy', 'PUT', 'circlePhones/bandP0001/wearerP', '+639171234567', token('wearerP'));
await deny('the owner writes a guardian\'s copy', 'PUT', 'circlePhones/bandP0001/guardG3', '+639171234567', token('wearerP'));
await allow('the owner reads the Circle\'s numbers', 'GET', 'circlePhones/bandP0001', undefined, token('wearerP'));
await deny('a guardian reads the Circle\'s numbers', 'GET', 'circlePhones/bandP0001', undefined, U.G);
await allow('a guardian reads its own copy', 'GET', 'circlePhones/bandP0001/guardG', undefined, U.G);
await deny('a guardian reads another guardian\'s copy', 'GET', 'circlePhones/bandP0001/guardG2', undefined, U.G);
await deny('a stranger reads a copy', 'GET', 'circlePhones/bandP0001/guardG', undefined, U.S);
await allow('G removes its number everywhere in one write', 'PATCH', '', {
  'users/guardG/phone': null, 'circlePhones/bandP0001/guardG': null }, U.G);
await allow('G shares it again', 'PUT', 'circlePhones/bandP0001/guardG', '+639181234567', U.G);
// A join carrying the number: the copy rides in the same write as the membership.
await allow('W(P) makes a code', 'PATCH', '', {
  'invites/PJPJPJPJ': invite('bandP0001', 'bandP0001', 'wearerP'), 'circles/bandP0001/activeInvite': 'PJPJPJPJ' }, token('wearerP'));
await deny('a copy before joining, alone', 'PUT', 'circlePhones/bandP0001/guardG4', '+639201234567', token('guardG4'));
await allow('G4 joins with its number in the same write', 'PATCH', '', join('bandP0001', 'guardG4', 'PJPJPJPJ', 5, 'bandP0001', {
  'circlePhones/bandP0001/guardG4': '+639201234567' }), token('guardG4'));

console.log('\n# primary guardians: slots 0, 1, 2 (Batch B)');
const P = token('wearerP');
await allow('owner makes G primary (slot 0)', 'PUT', 'circles/bandP0001/primaryGuardians/0', 'guardG', P);
await allow('a guardian reads the slots with the Circle', 'GET', 'circles/bandP0001/primaryGuardians', undefined, U.G2);
await deny('a guardian makes another primary', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'guardG3', U.G2);
await deny('a guardian makes itself primary', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'guardG2', U.G2);
await deny('the same guardian in two slots', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'guardG', P);
await deny('a fourth slot', 'PUT', 'circles/bandP0001/primaryGuardians/3', 'guardG2', P);
await deny('the wearer as a primary guardian', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'wearerP', P);
await deny('a non-member as a primary guardian', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'strangerS', P);
await deny('a slot that is not a uid string', 'PUT', 'circles/bandP0001/primaryGuardians/1', true, P);
await allow('owner fills slots 1 and 2 in one write', 'PATCH', 'circles/bandP0001/primaryGuardians', { 1: 'guardG2', 2: 'guardG3' }, P);
await deny('owner moves G3 into slot 0 while it holds slot 2', 'PUT', 'circles/bandP0001/primaryGuardians/0', 'guardG3', P);
await allow('owner swaps G and G3 in one write', 'PATCH', 'circles/bandP0001/primaryGuardians', { 0: 'guardG3', 2: 'guardG' }, P);
await deny('a guardian drops another\'s slot', 'DELETE', 'circles/bandP0001/primaryGuardians/0', undefined, U.G2);
await allow('a guardian drops its own slot', 'DELETE', 'circles/bandP0001/primaryGuardians/1', undefined, U.G2);
await deny('a guardian takes the empty slot back', 'PUT', 'circles/bandP0001/primaryGuardians/1', 'guardG2', U.G2);
await deny('a stranger clears a slot', 'DELETE', 'circles/bandP0001/primaryGuardians/0', undefined, U.S);

console.log('\n# leaving and removal clear the slot and the number (Batch B)');
// Slots now: 0 = G3, 2 = G. Copies: G, G2, G4.
const leave = (uid, count, extra = {}) => ({
  [`circles/bandP0001/members/${uid}`]: null, 'circles/bandP0001/memberCount': count,
  [`userCircles/${uid}/bandP0001`]: null, [`deviceViewers/bandP0001/${uid}/bandP0001`]: null, ...extra,
});
await deny('owner removes G, leaving its slot', 'PATCH', '', leave('guardG', 4, {
  'circlePhones/bandP0001/guardG': null }), P);
await deny('owner removes G, leaving its number', 'PATCH', '', leave('guardG', 4, {
  'circles/bandP0001/primaryGuardians/2': null }), P);
await allow('owner removes G with its slot and number', 'PATCH', '', leave('guardG', 4, {
  'circles/bandP0001/primaryGuardians/2': null, 'circlePhones/bandP0001/guardG': null }), P);
await deny('G4 leaves, keeping its number', 'PATCH', '', leave('guardG4', 3), token('guardG4'));
await allow('G4 leaves with its number', 'PATCH', '', leave('guardG4', 3, { 'circlePhones/bandP0001/guardG4': null }), token('guardG4'));
await deny('G3 (primary) leaves, keeping its slot', 'PATCH', '', leave('guardG3', 2), U.G3);
await allow('G3 leaves with its slot (no number shared)', 'PATCH', '', leave('guardG3', 2, {
  'circles/bandP0001/primaryGuardians/0': null }), U.G3);
await deny('a removed guardian reads the numbers', 'GET', 'circlePhones/bandP0001', undefined, U.G);
r = await call('GET', 'circlePhones/bandP0001', undefined, 'owner');
check('only G2\'s number is left', JSON.stringify(JSON.parse(r.text)) === JSON.stringify({ guardG2: '+639191234567' }), r.text.slice(0, 160));

console.log('\n# deleting the Circle deletes its numbers (Batch B)');
await deny('a guardian deletes the numbers node', 'DELETE', 'circlePhones/bandP0001', undefined, U.G2);
await allow('owner deletes the Circle with its numbers (CircleWritePlan.deletion)', 'PATCH', '', {
  'circles/bandP0001': null, 'userCircles/wearerP/bandP0001': null, 'userCircles/guardG2/bandP0001': null,
  'deviceViewers/bandP0001/guardG2/bandP0001': null, 'invites/PJPJPJPJ': null, 'circlePhones/bandP0001': null }, P);
r = await call('GET', 'circlePhones/bandP0001', undefined, 'owner');
check('no number is left after the Circle', r.text === 'null', r.text.slice(0, 120));

// ── Batch C1 (2026-12-10): incidentAcks/{band}/{seq}/{uid} ──
// wearerA owns bandA0001; G, G2 and G3 guard it. history/1 is a PANIC,
// history/2 a CHECKIN (seeded by the emulator owner, as the band would write them).
console.log('\n# acknowledgements: incidentAcks (Batch C1)');
const A = token('wearerA');
const BA = token('bandA0001', 'anonymous');
await ownerSet('devices/bandA0001', {
  ownerUid: 'wearerA',
  history: { 1: alert(1, 'bandA0001'), 2: { ...alert(2, 'bandA0001'), type: 'CHECKIN' } },
});
await ownerSet('circles/bandA0001', {
  ownerUid: 'wearerA', bandId: 'bandA0001', createdAt: 1, memberCount: 4,
  members: {
    wearerA: { role: 'wearer', joinedAt: 1, name: 'Ada Reyes' },
    guardG: { role: 'guardian', joinedAt: 1, inviteCode: 'AAAAAAAA', name: 'Gus' },
    guardG2: { role: 'guardian', joinedAt: 1, inviteCode: 'AAAAAAAA', name: 'Gina' },
    guardG3: { role: 'guardian', joinedAt: 1, inviteCode: 'AAAAAAAA', name: 'Gia' },
  },
  primaryGuardians: { 0: 'guardG' },
});
for (const g of ['guardG', 'guardG2', 'guardG3']) {
  await ownerSet(`userCircles/${g}/bandA0001`, true);
  await ownerSet(`deviceViewers/bandA0001/${g}/bandA0001`, true);
}
await allow('a primary guardian acknowledges a panic', 'PUT', 'incidentAcks/bandA0001/1/guardG', { at: TS }, U.G);
await allow('a supporting guardian acknowledges the same panic', 'PUT', 'incidentAcks/bandA0001/1/guardG2', { at: TS }, U.G2);
await allow('a guardian acknowledges again (the time moves)', 'PUT', 'incidentAcks/bandA0001/1/guardG', { at: TS }, U.G);
await deny('a guardian acknowledges for another guardian', 'PUT', 'incidentAcks/bandA0001/1/guardG3', { at: TS }, U.G);
await deny('acknowledging a check-in', 'PUT', 'incidentAcks/bandA0001/2/guardG', { at: TS }, U.G);
await deny('acknowledging a panic the history does not hold', 'PUT', 'incidentAcks/bandA0001/9/guardG', { at: TS }, U.G);
await deny('a sequence key that is not a number', 'PUT', 'incidentAcks/bandA0001/x1/guardG', { at: TS }, U.G);
await deny('the wearer acknowledges its own panic', 'PUT', 'incidentAcks/bandA0001/1/wearerA', { at: TS }, A);
await deny('a stranger acknowledges', 'PUT', 'incidentAcks/bandA0001/1/strangerS', { at: TS }, U.S);
await deny('the band acknowledges', 'PUT', 'incidentAcks/bandA0001/1/bandA0001', { at: TS }, BA);
await deny('a guardian of another band acknowledges here', 'PUT', 'incidentAcks/bandA0001/1/guardG4', { at: TS }, token('guardG4'));
// ({} would be a delete in RTDB, which the guardian may do to its own entry.)
await deny('an acknowledgement with no time (a bare value)', 'PUT', 'incidentAcks/bandA0001/1/guardG3', true, U.G3);
await deny('an acknowledgement in the future', 'PUT', 'incidentAcks/bandA0001/1/guardG3', { at: now() + 3600000 }, U.G3);
await deny('an acknowledgement time that is not a number', 'PUT', 'incidentAcks/bandA0001/1/guardG3', { at: 'now' }, U.G3);
await deny('an acknowledgement with another field', 'PUT', 'incidentAcks/bandA0001/1/guardG3', { at: TS, name: 'Gia' }, U.G3);
await allow('a guardian reads the band\'s acknowledgements', 'GET', 'incidentAcks/bandA0001', undefined, U.G3);
await allow('the wearer reads them', 'GET', 'incidentAcks/bandA0001', undefined, A);
await deny('a stranger reads them', 'GET', 'incidentAcks/bandA0001', undefined, U.S);
await deny('the band reads them', 'GET', 'incidentAcks/bandA0001', undefined, BA);
await deny('a guardian deletes another\'s acknowledgement', 'DELETE', 'incidentAcks/bandA0001/1/guardG', undefined, U.G2);
await deny('a guardian deletes the panic\'s acknowledgements whole', 'DELETE', 'incidentAcks/bandA0001/1', undefined, U.G);
await allow('a guardian takes its own acknowledgement back', 'DELETE', 'incidentAcks/bandA0001/1/guardG2', undefined, U.G2);
await allow('G2 acknowledges once more', 'PUT', 'incidentAcks/bandA0001/1/guardG2', { at: TS }, U.G2);

console.log('\n# leaving, removal and the wipe clear acknowledgements (Batch C1)');
await allow('G2 leaves with its acknowledgement in the same write', 'PATCH', '', {
  'circles/bandA0001/members/guardG2': null, 'circles/bandA0001/memberCount': 3,
  'userCircles/guardG2/bandA0001': null, 'deviceViewers/bandA0001/guardG2/bandA0001': null,
  'incidentAcks/bandA0001/1/guardG2': null }, U.G2);
await deny('G2, gone, acknowledges', 'PUT', 'incidentAcks/bandA0001/1/guardG2', { at: TS }, U.G2);
await deny('G2, gone, reads the acknowledgements', 'GET', 'incidentAcks/bandA0001', undefined, U.G2);
await allow('G3 acknowledges', 'PUT', 'incidentAcks/bandA0001/1/guardG3', { at: TS }, U.G3);
await allow('the owner removes G3 with its acknowledgement', 'PATCH', '', {
  'circles/bandA0001/members/guardG3': null, 'circles/bandA0001/memberCount': 2,
  'userCircles/guardG3/bandA0001': null, 'deviceViewers/bandA0001/guardG3/bandA0001': null,
  'incidentAcks/bandA0001/1/guardG3': null }, A);
await allow('the wearer sets a status for the panic', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS }, A);
await deny('a guardian wipes the band\'s acknowledgements whole', 'DELETE', 'incidentAcks/bandA0001', undefined, U.G);
await allow('the owner wipes statuses and acknowledgements entry by entry', 'PATCH', '', {
  'incidentStatus/bandA0001/1': null, 'incidentAcks/bandA0001/1/guardG': null }, A);
r = await call('GET', 'incidentAcks/bandA0001', undefined, 'owner');
check('no acknowledgement is left after the wipe', r.text === 'null', r.text.slice(0, 120));

console.log('\n# incidentStatus records its writer: by (Batch C1)');
await allow('the wearer sets Resolved with by = itself', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS, by: 'wearerA' }, A);
await allow('a guardian sets Acknowledged with by = itself', 'PUT', 'incidentStatus/bandA0001/1', { status: 'ACKNOWLEDGED', updatedAt: TS, by: 'guardG' }, U.G);
await deny('a guardian writes Resolved in the wearer\'s name', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS, by: 'wearerA' }, U.G);
await deny('a status with by that is not a string', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS, by: true }, A);
await allow('a status with no by still saves (an older build)', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS }, U.G);
await deny('a stranger writes a status in its own name', 'PUT', 'incidentStatus/bandA0001/1', { status: 'RESOLVED', updatedAt: TS, by: 'strangerS' }, U.S);

console.log('\n# history: the alert screens\' typed reads (.indexOn "type", 2026-12-11)');
// bandIX0001, owned by W, guarded by G: panics at 9, 10 and 100, a check-in at
// 152 and a low-battery alert at 261, every other key 1..300 a tracking update.
// The REST API refuses orderBy on a child with no .indexOn (400), so these
// reads passing is also the proof that the index is in the ruleset.
{
  const typed = { 9: 'PANIC', 10: 'PANIC', 100: 'PANIC', 152: 'CHECKIN', 261: 'LOW_BATTERY' };
  const history = {};
  for (let seq = 1; seq <= 300; seq++) {
    history[seq] = { ...alert(seq, 'bandIX0001'), type: typed[seq] ?? 'TRACKING_UPDATE' };
  }
  await ownerSet('devices/bandIX0001', { ownerUid: 'wearerW', history });
  await ownerSet('deviceViewers/bandIX0001/guardG/bandIX0001', true);

  const q = (params) => '&' + Object.entries(params)
    .map(([k, v]) => `${k}=${encodeURIComponent(JSON.stringify(v))}`).join('&');
  const keysOf = (res) => Object.keys(JSON.parse(res.text) ?? {}).map(Number).sort((a, b) => a - b);
  const byType = (type, limit = 100) => q({ orderBy: 'type', equalTo: type, limitToLast: limit });

  await allow('the owner reads the panics by type', 'GET', 'devices/bandIX0001/history', undefined, U.W, byType('PANIC'));
  await allow('a guardian reads the panics by type', 'GET', 'devices/bandIX0001/history', undefined, U.G, byType('PANIC'));
  await deny('a stranger reads the panics by type', 'GET', 'devices/bandIX0001/history', undefined, U.S, byType('PANIC'));

  const merged = [];
  for (const type of ['PANIC', 'CHECKIN', 'LOW_BATTERY']) {
    merged.push(...keysOf(await call('GET', 'devices/bandIX0001/history', undefined, U.G, byType(type))));
  }
  check('the three typed reads hold every alert and no tracking update',
    JSON.stringify(merged.sort((a, b) => a - b)) === JSON.stringify([9, 10, 100, 152, 261]), JSON.stringify(merged));

  const raw = keysOf(await call('GET', 'devices/bandIX0001/history', undefined, U.G, q({ orderBy: '$key', limitToLast: 100 })));
  check('the old raw window of 100 has lost the panics (the bug)', !raw.includes(9) && !raw.includes(100), JSON.stringify(raw.slice(0, 5)));

  // Equal types are ordered by key, numerically: the newest two panics are
  // 10 and 100 (string order would give 100 and 9).
  const newest2 = keysOf(await call('GET', 'devices/bandIX0001/history', undefined, U.G, byType('PANIC', 2)));
  check('limitToLast on a typed read keeps the newest by number', JSON.stringify(newest2) === '[10,100]', JSON.stringify(newest2));

  // The located lookup's backward page: orderByKey().endAt(before - 1).limitToLast(25), no index needed.
  const page = keysOf(await call('GET', 'devices/bandIX0001/history', undefined, U.G,
    q({ orderBy: '$key', endAt: '99', limitToLast: 25 })));
  check('a backward page ends below its start and holds 25',
    page.length === 25 && page[0] === 75 && page[24] === 99, JSON.stringify([page[0], page.at(-1), page.length]));
  await deny('a stranger reads a backward page', 'GET', 'devices/bandIX0001/history', undefined, U.S,
    q({ orderBy: '$key', endAt: '99', limitToLast: 25 }));
}

// ── Display names (2026-12-12): users/$uid/displayName and each member record's copy ──
// A fresh Circle so nothing above is disturbed: wearerD owns bandD0001 and G is
// its guardian (seeded by the emulator owner).
console.log('\n# display names: users/$uid/displayName (2026-12-12)');
{
  const D = token('wearerD');
  await ownerSet('devices/bandD0001/ownerUid', 'wearerD');
  await ownerSet('circles/bandD0001', {
    ownerUid: 'wearerD', bandId: 'bandD0001', createdAt: 1, memberCount: 2,
    members: {
      wearerD: { role: 'wearer', joinedAt: 1, name: 'Dina Cruz' },
      guardG: { role: 'guardian', joinedAt: 1, inviteCode: 'DDDDDDDD', name: 'Gus Reyes' },
    },
  });
  await ownerSet('userCircles/wearerD/bandD0001', true);
  await ownerSet('userCircles/guardG/bandD0001', true);
  await ownerSet('deviceViewers/bandD0001/guardG/bandD0001', true);

  await allow('own display name', 'PUT', 'users/guardG/displayName', 'Big Gus', U.G);
  await allow('twenty characters', 'PUT', 'users/guardG/displayName', 'a'.repeat(20), U.G);
  await deny('twenty-one characters', 'PUT', 'users/guardG/displayName', 'a'.repeat(21), U.G);
  await allow('accents and an emoji, twenty as the app counts them', 'PUT', 'users/guardG/displayName', 'Niño ' + '⭐'.repeat(15), U.G);
  await allow('ten emoji the app counts as twenty', 'PUT', 'users/guardG/displayName', '😀'.repeat(10), U.G);
  await deny('an empty display name', 'PUT', 'users/guardG/displayName', '', U.G);
  await deny('a space at the start', 'PUT', 'users/guardG/displayName', ' Gus', U.G);
  await deny('a space at the end', 'PUT', 'users/guardG/displayName', 'Gus ', U.G);
  await deny('two lines', 'PUT', 'users/guardG/displayName', 'Big\nGus', U.G);
  await deny('a number', 'PUT', 'users/guardG/displayName', 42, U.G);
  await deny('someone else\'s display name', 'PUT', 'users/guardG2/displayName', 'Gina', U.G);
  await deny('anonymous writes a display name', 'PUT', 'users/bandXXXX1/displayName', 'Band', U.BX);
  await allow('own display name removed', 'DELETE', 'users/guardG/displayName', undefined, U.G);

  console.log('\n# display names: the copy in each member record (2026-12-12)');
  await allow('G writes its own copy', 'PUT', 'circles/bandD0001/members/guardG/displayName', 'Big Gus', U.G);
  await allow('G changes it everywhere in one write (the app\'s save)', 'PATCH', '', {
    'users/guardG/displayName': 'Gus G', 'circles/bandD0001/members/guardG/displayName': 'Gus G' }, U.G);
  await allow('the wearer writes its own copy with its private value', 'PATCH', '', {
    'users/wearerD/displayName': 'Mama D', 'circles/bandD0001/members/wearerD/displayName': 'Mama D' }, D);
  await allow('the Home gate\'s refresh: photo and display name together', 'PATCH', '', {
    'circles/bandD0001/members/guardG/photoUrl': 'https://p/g.jpg',
    'circles/bandD0001/members/guardG/displayName': 'Gus G' }, U.G);
  await deny('G writes the wearer\'s copy', 'PUT', 'circles/bandD0001/members/wearerD/displayName', 'Not Mama', U.G);
  await deny('the wearer writes G\'s copy', 'PUT', 'circles/bandD0001/members/guardG/displayName', 'Gussy', D);
  await deny('a stranger writes a copy into the Circle', 'PUT', 'circles/bandD0001/members/strangerS/displayName', 'S', U.S);
  await deny('a copy too long', 'PUT', 'circles/bandD0001/members/guardG/displayName', 'a'.repeat(21), U.G);
  await deny('a copy with a space at the end', 'PUT', 'circles/bandD0001/members/guardG/displayName', 'Gus ', U.G);
  let r = await call('GET', 'circles/bandD0001/members', undefined, D);
  check('the wearer reads G\'s display name in the Circle', JSON.parse(r.text)?.guardG?.displayName === 'Gus G', r.text.slice(0, 160));
  r = await call('GET', 'circles/bandD0001/members', undefined, U.G);
  check('G reads the wearer\'s display name in the Circle', JSON.parse(r.text)?.wearerD?.displayName === 'Mama D', r.text.slice(0, 160));
  await deny('G cannot read the wearer\'s private profile', 'GET', 'users/wearerD/displayName', undefined, U.G);
  await allow('going back to the first name removes every copy', 'PATCH', '', {
    'users/guardG/displayName': null, 'circles/bandD0001/members/guardG/displayName': null }, U.G);
  r = await call('GET', 'circles/bandD0001/members/guardG', undefined, 'owner');
  check('the member record is intact without its display name',
    JSON.parse(r.text)?.role === 'guardian' && JSON.parse(r.text)?.displayName === undefined, r.text.slice(0, 160));
}

// ── The live incident page (feature/web-share, 2026-12-12) ──────────────────
// wearerS owns bandS0001; guardG may read it (deviceViewers). T is its token,
// T2 another band's. docs/database-rules.md §18, docs/web-share.md.
console.log('\n# web share: devices/{band}/shareToken');
{
  const SW = token('wearerS');
  const BS = token('bandS0001', 'anonymous');
  const BS2 = token('bandS0002', 'anonymous');
  const T = 'AbCdEfGhIjKlMnOpQrSt_-';
  const T2 = 'ZyXwVuTsRqPoNmLkJiHg-_';
  await ownerSet('devices/bandS0001/ownerUid', 'wearerS');
  await ownerSet('deviceViewers/bandS0001/guardG/bandS0001', true);
  await ownerSet('devices/bandS0002/ownerUid', 'wearerW2');
  await ownerSet('devices/bandS0002/shareToken', T2);

  await deny('a token of the wrong length', 'PUT', 'devices/bandS0001/shareToken', 'short', SW);
  await deny('a token with a character outside base64url', 'PUT', 'devices/bandS0001/shareToken', 'AbCdEfGhIjKlMnOpQrSt+/', SW);
  await deny('the band writes its own token', 'PUT', 'devices/bandS0001/shareToken', T, BS);
  await deny('a stranger writes the token', 'PUT', 'devices/bandS0001/shareToken', T, U.S);
  await allow('the owner writes the token', 'PUT', 'devices/bandS0001/shareToken', T, SW);
  await deny('the owner overwrites it (write-once)', 'PUT', 'devices/bandS0001/shareToken', T2, SW);
  await deny('the owner deletes it without the deletion marker', 'DELETE', 'devices/bandS0001/shareToken', undefined, SW);
  await allow('the band reads its token', 'GET', 'devices/bandS0001/shareToken', undefined, BS);
  await allow('the owner reads the token', 'GET', 'devices/bandS0001/shareToken', undefined, SW);
  await deny('a guardian of the band cannot read the token', 'GET', 'devices/bandS0001/shareToken', undefined, U.G);
  await deny('another band cannot read the token', 'GET', 'devices/bandS0001/shareToken', undefined, BS2);
  await deny('unsigned cannot read the token', 'GET', 'devices/bandS0001/shareToken', undefined, null);
  await allow('the pairing write: ownerUid and token in one commit', 'PATCH', '', {
    'devices/bandS0003/ownerUid': 'wearerS', 'devices/bandS0003/shareToken': 'Pairing0Token000000000' }, SW);

  console.log('\n# web share: shares/{token}');
  const start = {
    schemaVersion: '1.0', status: 'ACTIVE', name: 'Ana', startedAt: TS, updatedAt: TS,
    lat: 10.3157, lng: 123.8854, accuracyMeters: 8, locatedAt: TS, battery: 80, sequenceId: 61,
    trail: { 1: { lat: 10.3157, lng: 123.8854, t: TS } },
  };
  await deny('unsigned writes a share', 'PUT', `shares/${T}`, start, null);
  await deny('the owner (an app account) writes the share', 'PUT', `shares/${T}`, start, SW);
  await deny('another band writes this band\'s share', 'PUT', `shares/${T}`, start, BS2);
  await deny('the band writes a share under another token', 'PUT', `shares/${T2}`, start, BS);
  await deny('a stale updatedAt', 'PUT', `shares/${T}`, { ...start, updatedAt: now() - 60000 }, BS);
  await deny('a startedAt in the future', 'PUT', `shares/${T}`, { ...start, startedAt: now() + 3600000 }, BS);
  await deny('an unknown status', 'PUT', `shares/${T}`, { ...start, status: 'PANIC' }, BS);
  await deny('a field outside the contract (deviceId)', 'PUT', `shares/${T}`, { ...start, deviceId: 'bandS0001' }, BS);
  await deny('a name of 41 characters', 'PUT', `shares/${T}`, { ...start, name: 'a'.repeat(41) }, BS);
  await deny('a latitude out of range', 'PUT', `shares/${T}`, { ...start, lat: 91 }, BS);
  await deny('a battery over 100', 'PUT', `shares/${T}`, { ...start, battery: 101 }, BS);
  await deny('trail slot 60', 'PUT', `shares/${T}`, { ...start, trail: { 60: { lat: 1, lng: 1, t: TS } } }, BS);
  await deny('a trail point with an extra field', 'PUT', `shares/${T}`, { ...start, trail: { 1: { lat: 1, lng: 1, t: TS, x: 1 } } }, BS);
  await deny('missing startedAt', 'PUT', `shares/${T}`, { ...start, startedAt: undefined }, BS);
  await deny('an ENDED share with a position', 'PUT', `shares/${T}`, { ...start, status: 'ENDED', endedAt: TS }, BS);
  await deny('a share key that is not a token', 'PUT', 'shares/short', start, BS);
  await allow('the band starts its share (PUT, server times)', 'PUT', `shares/${T}`, start, BS);

  let r = await call('GET', `shares/${T}`, undefined, null);
  const read1 = JSON.parse(r.text);
  check('anyone holding the token reads it, unsigned', r.status === 200 && read1?.lat === 10.3157, r.text.slice(0, 160));
  check('server times were stored', typeof read1?.updatedAt === 'number' && Math.abs(read1.updatedAt - now()) < 60000);
  await deny('nobody can list the tokens (unsigned)', 'GET', 'shares', undefined, null, '&shallow=true');
  await deny('nobody can list the tokens (the band)', 'GET', 'shares', undefined, BS, '&shallow=true');
  await deny('an unknown token reads as a refusal', 'GET', `shares/${T2}`, undefined, null);

  // A reader on the stream, as the page's EventSource is.
  const ctl = new AbortController();
  const live = { text: '' };
  fetch(`${BASE}/shares/${T}.json?ns=${NS}`, { headers: { Accept: 'text/event-stream' }, signal: ctl.signal })
    .then(async (res) => { const d = new TextDecoder(); for await (const c of res.body) live.text += d.decode(c, { stream: true }); })
    .catch(() => {});
  await sleep(400);

  // PROOF 1: .sv inside a multi-path PATCH (the tracking update).
  await sleep(5);
  await allow('a tracking update: multi-path PATCH with server times', 'PATCH', `shares/${T}`, {
    updatedAt: TS, lat: 10.3160, lng: 123.8860, accuracyMeters: 6, locatedAt: TS, battery: 79, sequenceId: 62,
    'trail/2': { lat: 10.3160, lng: 123.8860, t: TS } }, BS);
  r = await call('GET', `shares/${T}`, undefined, null);
  const read2 = JSON.parse(r.text);
  check('PROOF 1: .sv resolved inside the multi-path PATCH',
    typeof read2?.updatedAt === 'number' && read2.updatedAt >= read1.updatedAt && typeof read2?.trail?.['2']?.t === 'number',
    r.text.slice(0, 200));
  check('the PATCH kept the rest (startedAt, name, trail slot 1)',
    read2?.startedAt === read1.startedAt && read2?.name === 'Ana' && read2?.trail?.['1'] !== undefined);
  await deny('a PATCH with a stale updatedAt', 'PATCH', `shares/${T}`, { updatedAt: 5, battery: 70 }, BS);
  await deny('a PATCH into trail slot 99', 'PATCH', `shares/${T}`, { updatedAt: TS, 'trail/99': { lat: 1, lng: 1, t: TS } }, BS);
  await allow('a report with no fix: battery and sequence only', 'PATCH', `shares/${T}`, { updatedAt: TS, battery: 78, sequenceId: 63 }, BS);

  await sleep(300);
  check('the stream delivered the PATCH to an unsigned reader', live.text.includes('event: patch') && live.text.includes('10.316'), live.text.slice(0, 200));
  ctl.abort();

  // PROOF 2: the $token-level .validate runs on a partial PATCH.
  await deny('PROOF 2a: ENDED by PATCH while the position stays', 'PATCH', `shares/${T}`,
    { status: 'ENDED', endedAt: TS, updatedAt: TS }, BS);
  await allow('the end: ENDED with every position field removed', 'PATCH', `shares/${T}`, {
    status: 'ENDED', endedAt: TS, updatedAt: TS, lat: null, lng: null, accuracyMeters: null, locatedAt: null, trail: null }, BS);
  r = await call('GET', `shares/${T}`, undefined, null);
  const ended = JSON.parse(r.text);
  check('an ended share holds no position', ended?.status === 'ENDED' && ended.lat === undefined && ended.trail === undefined && ended.name === 'Ana', r.text.slice(0, 200));
  await deny('PROOF 2b: a position PATCHed into an ENDED share', 'PATCH', `shares/${T}`, { updatedAt: TS, lat: 10.3, lng: 123.9 }, BS);
  await deny('PROOF 2c: a trail point PATCHed into an ENDED share', 'PATCH', `shares/${T}`, { updatedAt: TS, 'trail/3': { lat: 1, lng: 1, t: TS } }, BS);
  await allow('the next panic overwrites the ended share (PUT)', 'PUT', `shares/${T}`, start, BS);

  // Expiry: 2 hours after the last write, by the server's clock.
  await ownerSet(`shares/${T}/updatedAt`, now() - 7200000 - 60000);
  await deny('a share last written over 2 hours ago is refused', 'GET', `shares/${T}`, undefined, null);
  await ownerSet(`shares/${T}/updatedAt`, now() - 7200000 + 60000);
  await allow('a share last written just under 2 hours ago is read', 'GET', `shares/${T}`, undefined, null);

  await allow('the band deletes its own share', 'DELETE', `shares/${T}`, undefined, BS);
  await deny('a share that does not exist reads as a refusal', 'GET', `shares/${T}`, undefined, null);

  // Delete account: the token goes under the marker, and with it the band's right to write.
  await ownerSet('users/wearerS/deletion_pending', true);
  await allow('the owner removes the token under the deletion marker', 'DELETE', 'devices/bandS0001/shareToken', undefined, SW);
  await deny('the band can no longer write its share', 'PUT', `shares/${T}`, start, BS);
  await deny('the token from the pairing write is write-once too', 'PUT', 'devices/bandS0003/shareToken', T, SW);
}

console.log(`\n${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
