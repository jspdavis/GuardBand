// The live page's pure logic (hosting/public/live/state.js). No dependency:
//   node --test tools/web-share/state.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  tokenFrom, applyPut, applyPatch, trailOf, viewOf, ago, duration,
  DELAYED_AFTER_MS, FADED_AFTER_MS, EXPIRES_AFTER_MS,
} from '../../hosting/public/live/state.js';

const NOW = 1_800_000_000_000;
const T = 'AbCdEfGhIjKlMnOpQrSt_-';
const active = (over = {}) => ({
  schemaVersion: '1.0', status: 'ACTIVE', name: 'Ana', startedAt: NOW - 600_000, updatedAt: NOW - 20_000,
  lat: 10.3157, lng: 123.8854, accuracyMeters: 8, locatedAt: NOW - 20_000, battery: 80, sequenceId: 61,
  trail: { 2: { lat: 10.3160, lng: 123.8860, t: NOW - 20_000 }, 1: { lat: 10.3157, lng: 123.8854, t: NOW - 600_000 } },
  ...over,
});

// ── The token ───────────────────────────────────────────────────────────
test('a token is read from the hash', () => {
  assert.equal(tokenFrom(`#${T}`), T);
  assert.equal(tokenFrom(T), T);
});

test('a missing or malformed token is null', () => {
  for (const h of ['', '#', '#short', `#${T}x`, '#AbCdEfGhIjKlMnOpQrSt+/', null, undefined]) {
    assert.equal(tokenFrom(h), null, String(h));
  }
});

// ── Applying stream events ──────────────────────────────────────────────
test('a put at the root replaces everything', () => {
  assert.deepEqual(applyPut({ a: 1 }, '/', { b: 2 }), { b: 2 });
  assert.equal(applyPut({ a: 1 }, '/', null), null);
});

test('a put at a path sets or deletes that child', () => {
  assert.deepEqual(applyPut({ a: 1 }, '/b', 2), { a: 1, b: 2 });
  assert.deepEqual(applyPut({ a: 1, t: { 1: { x: 1 } } }, '/t/2', { x: 2 }), { a: 1, t: { 1: { x: 1 }, 2: { x: 2 } } });
  assert.deepEqual(applyPut({ a: 1, b: 2 }, '/b', null), { a: 1 });
});

test('deleting the last child of an object drops the object, as RTDB does', () => {
  assert.deepEqual(applyPut({ a: 1, t: { 1: { x: 1 } } }, '/t/1', null), { a: 1 });
});

test('a put never changes the object it was given', () => {
  const before = { a: { b: 1 } };
  applyPut(before, '/a/b', 2);
  assert.deepEqual(before, { a: { b: 1 } });
});

test('a patch merges each child, slash paths included', () => {
  const next = applyPatch(active(), '/', { updatedAt: NOW, lat: 10.4, 'trail/3': { lat: 10.4, lng: 123.9, t: NOW } });
  assert.equal(next.updatedAt, NOW);
  assert.equal(next.lat, 10.4);
  assert.equal(next.name, 'Ana');
  assert.deepEqual(Object.keys(next.trail).sort(), ['1', '2', '3']);
});

test('a patch with nulls removes those fields (the end)', () => {
  const next = applyPatch(active(), '/', {
    status: 'ENDED', endedAt: NOW, updatedAt: NOW, lat: null, lng: null, accuracyMeters: null, locatedAt: null, trail: null,
  });
  assert.equal(next.status, 'ENDED');
  for (const k of ['lat', 'lng', 'accuracyMeters', 'locatedAt', 'trail']) assert.equal(k in next, false, k);
  assert.equal(next.name, 'Ana');
});

test('a patch at a sub-path applies under it', () => {
  const next = applyPatch(active(), '/trail', { 4: { lat: 1, lng: 2, t: NOW } });
  assert.deepEqual(next.trail['4'], { lat: 1, lng: 2, t: NOW });
});

// ── The trail ───────────────────────────────────────────────────────────
test('the trail is sorted by time, whatever the slots', () => {
  assert.deepEqual(trailOf(active()), [[10.3157, 123.8854], [10.316, 123.886]]);
});

test('malformed trail points are skipped', () => {
  const share = active({ trail: { 1: { lat: 95, lng: 1, t: 1 }, 2: { lat: 'x', lng: 1, t: 2 }, 3: { lat: 1, lng: 2, t: 3 }, 4: 'nope' } });
  assert.deepEqual(trailOf(share), [[1, 2]]);
});

// ── What the page shows ─────────────────────────────────────────────────
test('nothing read is none', () => {
  assert.equal(viewOf(null, NOW).kind, 'none');
  assert.equal(viewOf('text', NOW).kind, 'none');
  assert.equal(viewOf({ status: 'ACTIVE' }, NOW).kind, 'none');
});

test('a fresh panic with a position is live, with everything shown', () => {
  const v = viewOf(active(), NOW);
  assert.equal(v.kind, 'live');
  assert.equal(v.name, 'Ana');
  assert.equal(v.lat, 10.3157);
  assert.equal(v.battery, 80);
  assert.equal(v.accuracyMeters, 8);
  assert.equal(v.trail.length, 2);
});

test('no report for 3 minutes is delayed (amber), still at the position', () => {
  const at = NOW - DELAYED_AFTER_MS;
  const v = viewOf(active({ updatedAt: at, locatedAt: at }), NOW);
  assert.equal(v.kind, 'delayed');
  assert.equal(viewOf(active({ updatedAt: at + 1000, locatedAt: at + 1000 }), NOW).kind, 'live');
});

test('a position 30 minutes old is faded (last known location)', () => {
  const at = NOW - FADED_AFTER_MS;
  assert.equal(viewOf(active({ updatedAt: at, locatedAt: at }), NOW).kind, 'faded');
});

test('a band reporting without a fix fades by the age of its position', () => {
  const v = viewOf(active({ updatedAt: NOW - 10_000, locatedAt: NOW - FADED_AFTER_MS - 1 }), NOW);
  assert.equal(v.kind, 'faded');
});

test('2 hours with no report shows no location at all', () => {
  const at = NOW - EXPIRES_AFTER_MS;
  assert.deepEqual(viewOf(active({ updatedAt: at, locatedAt: at }), NOW), { kind: 'none' });
  assert.equal(viewOf(active({ updatedAt: at + 1000, locatedAt: at + 1000 }), NOW).kind, 'faded');
});

test('an ended incident never carries a position, even if the data had one', () => {
  const v = viewOf(active({ status: 'ENDED', endedAt: NOW - 1000 }), NOW);
  assert.equal(v.kind, 'ended');
  assert.equal(v.endedAt, NOW - 1000);
  assert.equal('lat' in v, false);
  assert.equal('trail' in v, false);
});

test('an ended incident past the expiry is none', () => {
  assert.equal(viewOf({ status: 'ENDED', updatedAt: NOW - EXPIRES_AFTER_MS, startedAt: 1 }, NOW).kind, 'none');
});

test('a panic with no position yet is waiting, with no map fields', () => {
  const v = viewOf(active({ lat: undefined, lng: undefined, locatedAt: undefined, trail: undefined }), NOW);
  assert.equal(v.kind, 'waiting');
  assert.equal('lat' in v, false);
});

test('an out-of-range position counts as none yet', () => {
  assert.equal(viewOf(active({ lat: 91 }), NOW).kind, 'waiting');
});

test('an unknown status shows nothing', () => {
  assert.equal(viewOf(active({ status: 'PANIC' }), NOW).kind, 'none');
});

test('no name falls back to null (the page says "A GuardBand wearer")', () => {
  assert.equal(viewOf(active({ name: undefined }), NOW).name, null);
  assert.equal(viewOf(active({ name: '   ' }), NOW).name, null);
});

test('the battery is kept to a whole number within 0 to 100', () => {
  assert.equal(viewOf(active({ battery: 79.6 }), NOW).battery, 80);
  assert.equal(viewOf(active({ battery: 140 }), NOW).battery, 100);
  assert.equal(viewOf(active({ battery: 'x' }), NOW).battery, null);
});

test('a report time ahead of the phone (a slow phone clock) is live', () => {
  assert.equal(viewOf(active({ updatedAt: NOW + 60_000, locatedAt: NOW + 60_000 }), NOW).kind, 'live');
});

// ── Wording ─────────────────────────────────────────────────────────────
test('ages read simply', () => {
  assert.equal(ago(NOW - 3_000, NOW), 'just now');
  assert.equal(ago(NOW + 60_000, NOW), 'just now');
  assert.equal(ago(NOW - 20_000, NOW), '20 s ago');
  assert.equal(ago(NOW - 7 * 60_000, NOW), '7 min ago');
  assert.equal(ago(NOW - 60 * 60_000, NOW), '1 h ago');
  assert.equal(ago(NOW - 65 * 60_000, NOW), '1 h 5 min ago');
});

test('durations read simply', () => {
  assert.equal(duration(30_000), '1 min');
  assert.equal(duration(7 * 60_000), '7 min');
  assert.equal(duration(90 * 60_000), '1 h 30 min');
});
