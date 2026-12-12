// The live incident page's logic, pure: no DOM, no network, no clock of its
// own (every function takes `now`). live.js does the I/O and drawing;
// tools/web-share/state.test.mjs tests this file with `node --test`.
//
// The data is shares/{token} (docs/web-share.md, RTDBS-RULES.md). Every time
// in it is the server's, in milliseconds; the page compares them with the
// phone's clock, so a phone whose clock is off shows ages that are off by as
// much. A time in the future reads as "just now".

/** A share token: 22 base64url characters (ShareToken.kt, the rules). */
export const TOKEN_PATTERN = /^[A-Za-z0-9_-]{22}$/;

/**
 * The stale ladder, measured from the band's last report (updatedAt) or, for
 * the pin's fade, from its last position (locatedAt):
 * - DELAYED_AFTER_MS: 3 min with no report, amber "No update for 7 min".
 *   The app's "Reporting" threshold (BandStatus.ONLINE_THRESHOLD_MS).
 * - FADED_AFTER_MS: 30 min since the last position, the pin fades and reads
 *   "Last known location". The app's Track pin (TrackViewModel.ACTIVE_WINDOW_MS).
 * - EXPIRES_AFTER_MS: 2 h with no report, the incident counts as over and no
 *   location is shown. The rules refuse the read at the same age.
 */
export const DELAYED_AFTER_MS = 3 * 60 * 1000;
export const FADED_AFTER_MS = 30 * 60 * 1000;
export const EXPIRES_AFTER_MS = 2 * 60 * 60 * 1000;

/** The token in a location hash ("#abc..."), or null when there is none or it is malformed. */
export function tokenFrom(hash) {
  const raw = typeof hash === 'string' ? hash.replace(/^#/, '') : '';
  return TOKEN_PATTERN.test(raw) ? raw : null;
}

const isObject = (v) => v !== null && typeof v === 'object' && !Array.isArray(v);
const segments = (path) => String(path || '/').split('/').filter(Boolean);

/** A copy of [root] with [value] at [path] (null deletes), as RTDB's streaming "put" means it. */
export function applyPut(root, path, value) {
  const keys = segments(path);
  if (keys.length === 0) return value === null || value === undefined ? null : clone(value);
  const out = isObject(root) ? clone(root) : {};
  let node = out;
  for (let i = 0; i < keys.length - 1; i++) {
    if (!isObject(node[keys[i]])) node[keys[i]] = {};
    node = node[keys[i]];
  }
  const last = keys[keys.length - 1];
  if (value === null || value === undefined) delete node[last];
  else node[last] = clone(value);
  return prune(out);
}

/** A copy of [root] with each child of [data] put under [path], as a streaming "patch" means it. */
export function applyPatch(root, path, data) {
  let out = root;
  if (!isObject(data)) return out;
  const base = segments(path);
  for (const [key, value] of Object.entries(data)) {
    out = applyPut(out, [...base, ...segments(key)].join('/'), value);
  }
  return out;
}

function clone(v) {
  return v === undefined ? undefined : JSON.parse(JSON.stringify(v));
}

/** Drops objects left empty by a delete, as RTDB does; an empty root is null. */
function prune(v) {
  if (!isObject(v)) return v;
  for (const k of Object.keys(v)) {
    v[k] = prune(v[k]);
    if (v[k] === null || (isObject(v[k]) && Object.keys(v[k]).length === 0)) delete v[k];
  }
  return Object.keys(v).length === 0 ? null : v;
}

const num = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : null);
const lat = (v) => (num(v) !== null && v >= -90 && v <= 90 ? v : null);
const lng = (v) => (num(v) !== null && v >= -180 && v <= 180 ? v : null);

/** The trail's points, oldest first, as [lat, lng]; malformed points are skipped. */
export function trailOf(share) {
  const trail = isObject(share) && isObject(share.trail) ? share.trail : {};
  return Object.values(trail)
    .filter((p) => isObject(p) && lat(p.lat) !== null && lng(p.lng) !== null)
    .sort((a, b) => (num(a.t) ?? 0) - (num(b.t) ?? 0))
    .map((p) => [p.lat, p.lng]);
}

/**
 * What the page shows for [share] (the node as read, or null) at [now].
 *
 * kind:
 * - 'none': nothing to show (no data, malformed data, or older than the expiry).
 * - 'ended': the band ended the incident. Never a position.
 * - 'waiting': a panic, no position yet.
 * - 'live': a panic with a position, reported within DELAYED_AFTER_MS.
 * - 'delayed': the same, but no report for DELAYED_AFTER_MS or more.
 * - 'faded': the last position is FADED_AFTER_MS old or more ("Last known location").
 *
 * Position fields are returned only for 'live', 'delayed' and 'faded'.
 */
export function viewOf(share, now) {
  if (!isObject(share)) return { kind: 'none' };
  const updatedAt = num(share.updatedAt);
  if (updatedAt === null) return { kind: 'none' };
  if (now - updatedAt >= EXPIRES_AFTER_MS) return { kind: 'none' };

  const name = typeof share.name === 'string' && share.name.trim() ? share.name.trim() : null;
  const common = {
    name,
    startedAt: num(share.startedAt),
    updatedAt,
    battery: num(share.battery) !== null ? Math.max(0, Math.min(100, Math.round(share.battery))) : null,
  };

  if (share.status === 'ENDED') return { kind: 'ended', ...common, endedAt: num(share.endedAt) ?? updatedAt };
  if (share.status !== 'ACTIVE') return { kind: 'none' };

  const la = lat(share.lat);
  const ln = lng(share.lng);
  if (la === null || ln === null) return { kind: 'waiting', ...common };

  const locatedAt = num(share.locatedAt) ?? updatedAt;
  const position = {
    lat: la,
    lng: ln,
    accuracyMeters: num(share.accuracyMeters),
    locatedAt,
    trail: trailOf(share),
  };
  let kind = 'live';
  if (now - locatedAt >= FADED_AFTER_MS) kind = 'faded';
  else if (now - updatedAt >= DELAYED_AFTER_MS) kind = 'delayed';
  return { kind, ...common, ...position };
}

/** "just now", "20 s ago", "7 min ago", "1 h 5 min ago". A time ahead of [now] is "just now". */
export function ago(then, now) {
  const s = Math.floor(Math.max(0, now - then) / 1000);
  if (s < 10) return 'just now';
  if (s < 60) return `${s} s ago`;
  const m = Math.floor(s / 60);
  if (m < 60) return `${m} min ago`;
  const h = Math.floor(m / 60);
  const rest = m % 60;
  return rest ? `${h} h ${rest} min ago` : `${h} h ago`;
}

/** "for 7 min", for the delayed line. */
export function duration(ms) {
  const m = Math.max(1, Math.floor(Math.max(0, ms) / 60000));
  if (m < 60) return `${m} min`;
  const h = Math.floor(m / 60);
  const rest = m % 60;
  return rest ? `${h} h ${rest} min` : `${h} h`;
}
