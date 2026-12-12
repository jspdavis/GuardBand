// The live incident page's I/O and drawing (feature/web-share). The rules of
// what to show are state.js's; the database URL is config.js's.
//
// Reading: one EventSource on shares/{token}.json (RTDB REST streaming, no
// SDK). A refused read (no such token, or older than 2 h) is HTTP 401: the
// page says there is no live location and checks again every 15 s, because
// the band's first write can land after its text. A broken stream retries on
// its own; after three errors in a row the page polls every 5 s instead and
// tries the stream again every minute. Waking the phone refreshes at once.
//
// Never logs: the token is a credential and the data is a person's location.

import { shareUrl } from './config.js';
import { tokenFrom, applyPut, applyPatch, viewOf, ago, duration } from './state.js';

const POLL_MS = 5_000;
const DENIED_RETRY_MS = 15_000;
const STREAM_RETRY_MS = 60_000;
const TICK_MS = 5_000;
const STREAM_ERRORS_BEFORE_POLLING = 3;
const FIX_ZOOM = 16;

const $ = (id) => document.getElementById(id);
const token = tokenFrom(location.hash);

let share = null; // the node as last read
let denied = false; // the last read was refused
let loaded = false; // a first answer arrived
let source = null; // the EventSource
let streamErrors = 0;
let pollTimer = null;
let retryTimer = null;

// ── Map ─────────────────────────────────────────────────────────────────
let map = null;
let pin = null;
let accuracy = null;
let trail = null;
let follow = true;
let centered = false;

function ensureMap() {
  if (map) return;
  map = L.map('map', { zoomControl: true, attributionControl: true });
  map.attributionControl.setPrefix(false);
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    // OSM's tile policy wants a Referer; the page itself sends none. The
    // origin alone, never the path, and never the fragment (no Referer has one).
    referrerPolicy: 'strict-origin',
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
  }).addTo(map);
  map.on('dragstart', () => {
    follow = false;
    $('center').hidden = false;
  });
}

function drawMap(view) {
  ensureMap();
  const faded = view.kind === 'faded';
  const tone = faded ? 'faded' : 'live';
  const here = [view.lat, view.lng];

  // The section may have been hidden until now: Leaflet must measure it
  // again. The view comes first: a layer added to a map with no view yet is
  // not drawn, and bringToFront() on it fails.
  map.invalidateSize();
  if (!centered) {
    map.setView(here, FIX_ZOOM);
    centered = true;
  } else if (follow) {
    map.panTo(here, { animate: true });
  }

  if (!pin) {
    pin = L.circleMarker(here, { radius: 11, weight: 3, fillOpacity: 1, className: `pin-${tone}` }).addTo(map);
  }
  pin.setLatLng(here);
  setClass(pin, `pin-${tone}`);

  const radius = view.accuracyMeters;
  if (radius && radius > 0 && radius < 5000) {
    if (!accuracy) accuracy = L.circle(here, { radius, weight: 1, fillOpacity: 0.12, className: `accuracy-${tone}` }).addTo(map);
    accuracy.setLatLng(here);
    accuracy.setRadius(radius);
    setClass(accuracy, `accuracy-${tone}`);
  } else if (accuracy) {
    accuracy.remove();
    accuracy = null;
  }

  const points = view.trail.length ? view.trail : [here];
  if (!trail) trail = L.polyline(points, { weight: 4, opacity: 0.75, className: `trail-${tone}` }).addTo(map);
  trail.setLatLngs(points);
  setClass(trail, `trail-${tone}`);
  pin.bringToFront();
}

function setClass(layer, name) {
  const el = layer.getElement && layer.getElement();
  if (el) el.setAttribute('class', `leaflet-interactive ${name}`);
}

// ── Rendering ───────────────────────────────────────────────────────────
const timeFormat = new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' });
const dateTimeFormat = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });

function clock(ms) {
  const d = new Date(ms);
  return d.toDateString() === new Date().toDateString() ? timeFormat.format(d) : dateTimeFormat.format(d);
}

function show(id, on) {
  $(id).hidden = !on;
}

function render() {
  const now = Date.now();
  const view = loaded ? viewOf(denied ? null : share, now) : { kind: 'loading' };
  document.body.className = `state-${view.kind}`;

  $('name').textContent = view.name || (view.kind === 'none' || view.kind === 'loading' ? 'Live location' : 'A GuardBand wearer');

  const badge = {
    loading: 'Checking…',
    none: 'No live location right now',
    ended: 'Incident ended',
    waiting: 'PANIC ACTIVE',
    live: 'PANIC ACTIVE',
    delayed: 'PANIC ACTIVE',
    faded: 'Last known location',
  }[view.kind];
  $('badge').textContent = badge;

  let note = null;
  if (view.kind === 'delayed') note = `No update for ${duration(now - view.updatedAt)}. The band may have lost signal.`;
  if (view.kind === 'faded') note = `This is where the band last reported, ${ago(view.locatedAt, now)}. It may have moved since.`;
  if (view.kind === 'waiting') note = 'Waiting for the band’s location.';
  $('note').textContent = note || '';
  show('note', !!note);

  const positioned = view.kind === 'live' || view.kind === 'delayed' || view.kind === 'faded';
  show('mapSection', positioned);
  if (positioned) drawMap(view);
  show('center', positioned && !follow);

  const detailed = positioned || view.kind === 'waiting' || view.kind === 'ended';
  show('details', detailed);
  if (detailed) {
    $('updated').textContent = `${ago(view.updatedAt, now)} · ${clock(view.updatedAt)}`;
    show('rowUpdated', view.kind !== 'ended');
    const stalePosition = positioned && view.updatedAt - view.locatedAt >= 60_000;
    show('rowLocated', stalePosition);
    if (stalePosition) $('located').textContent = `${ago(view.locatedAt, now)} · ${clock(view.locatedAt)}`;
    show('rowStarted', view.startedAt !== null);
    if (view.startedAt !== null) $('started').textContent = clock(view.startedAt);
    show('rowEnded', view.kind === 'ended');
    if (view.kind === 'ended') $('ended').textContent = clock(view.endedAt);
    show('rowBattery', view.battery !== null);
    if (view.battery !== null) $('battery').textContent = `${view.battery}%`;
    show('rowAccuracy', positioned && view.accuracyMeters !== null);
    if (positioned && view.accuracyMeters !== null) $('accuracy').textContent = `± ${Math.round(view.accuracyMeters)} m`;
  }

  const emptyText = {
    none: token
      ? 'There is no active incident on this link. If you got an alert by text, use the map link in that message and call them.'
      : 'This link is not complete. Open the whole link from the text message.',
    ended: 'The wearer’s band ended this incident. Its location is no longer shared.',
  }[view.kind];
  show('empty', !!emptyText);
  if (emptyText) $('emptyText').textContent = emptyText;

}

function setConnectionLost(lost) {
  show('connection', lost);
}

// ── Reading ─────────────────────────────────────────────────────────────
function received(next) {
  share = next;
  denied = false;
  loaded = true;
  setConnectionLost(false);
  render();
}

function refused() {
  share = null;
  denied = true;
  loaded = true;
  setConnectionLost(false);
  render();
}

function clearTimers() {
  clearTimeout(retryTimer);
  clearInterval(pollTimer);
  retryTimer = null;
  pollTimer = null;
}

function closeStream() {
  if (source) source.close();
  source = null;
}

function openStream() {
  closeStream();
  clearTimers();
  if (typeof EventSource !== 'function') return startPolling();
  const es = new EventSource(shareUrl(token));
  source = es;
  const onData = (apply) => (event) => {
    let msg;
    try {
      msg = JSON.parse(event.data);
    } catch (e) {
      return;
    }
    streamErrors = 0;
    received(apply(share, msg && msg.path, msg && msg.data));
  };
  es.addEventListener('put', onData(applyPut));
  es.addEventListener('patch', onData(applyPatch));
  es.addEventListener('keep-alive', () => {
    streamErrors = 0;
    setConnectionLost(false);
  });
  // The rules stopped allowing the read (the share expired, or was deleted).
  es.addEventListener('cancel', () => {
    closeStream();
    probe();
  });
  es.onerror = () => {
    if (source !== es) return;
    streamErrors++;
    if (es.readyState === EventSource.CLOSED) {
      // A refused or failed first response: find out which.
      closeStream();
      probe();
      return;
    }
    // Still retrying on its own.
    setConnectionLost(true);
    if (streamErrors >= STREAM_ERRORS_BEFORE_POLLING) startPolling();
  };
}

/** One plain read: tells a refusal (401) from a network failure, and fills in the data. */
async function probe() {
  let body;
  try {
    const res = await fetch(shareUrl(token), { cache: 'no-store', credentials: 'omit' });
    if (res.status === 401 || res.status === 403) {
      refused();
      schedule(openStream, DENIED_RETRY_MS);
      return;
    }
    if (!res.ok) throw new Error(String(res.status));
    body = await res.json();
  } catch (e) {
    setConnectionLost(true);
    if (!loaded) render();
    // While polling, the poll's own interval retries.
    if (!pollTimer) schedule(probe, POLL_MS);
    return;
  }
  // Outside the try: a drawing problem is not a network failure.
  received(body);
  if (!source && !pollTimer) schedule(openStream, 0);
}

function schedule(fn, ms) {
  clearTimeout(retryTimer);
  retryTimer = setTimeout(fn, ms);
}

function startPolling() {
  closeStream();
  clearTimers();
  probe();
  pollTimer = setInterval(probe, POLL_MS);
  retryTimer = setTimeout(openStream, STREAM_RETRY_MS);
}

function refreshNow() {
  streamErrors = 0;
  closeStream();
  clearTimers();
  probe();
}

// ── Start ───────────────────────────────────────────────────────────────
$('refresh').addEventListener('click', refreshNow);
$('center').addEventListener('click', () => {
  follow = true;
  if (map && pin) map.setView(pin.getLatLng(), Math.max(map.getZoom(), FIX_ZOOM));
  render();
});
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && token) refreshNow();
});
window.addEventListener('hashchange', () => location.reload());
setInterval(render, TICK_MS);

if (token) {
  probe();
} else {
  loaded = true;
  denied = true;
  render();
}
