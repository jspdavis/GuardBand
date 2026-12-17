# Live incident page (web share)

`feature/web-share`, 2026-12-12. A wearer's emergency contacts get a text
from the band during a panic. They have no app and no account. This page
lets them open a link in the text and watch where the wearer is, live, for
as long as the incident lasts: no install, no login.

**This document is the firmware's contract.** The Wi-Fi prototype firmware
(`firmware/guardband_band/`, `feature/band-live-tracking`, 2026-12-16) now
makes these writes; §15 is how it does them. The Mock Sender still makes
them too, for demos without the band. Its
`ShareWire` (payloads) and `PanicSmsText` (the text) are the reference
implementations, under `app/src/debug/.../ui/mocksender/`. If this document
and those two disagree, report it; don't pick one silently.

**Status (2026-12-12): live.** The rules ([database-rules.md](database-rules.md)
§18) are published and Hosting is deployed (`/live`, its headers, notice
1.9), both by James, confirmed that day; the `/live` headers checked with
`curl -sI`.

---

## 1. How it fits together

```
 app (wearer's account)            band (anonymous user, uid = band id)        anyone with the link
 ────────────────────────          ─────────────────────────────────           ─────────────────────
 writes devices/{band}/shareToken  reads devices/{band}/shareToken
   (pairing, Home gate, Safety       with its contacts, keeps it in flash
    card; once per band)           on a panic: PUT  shares/{token}            GET / stream
 shows the link on Safety →        each tracking update: PATCH                 shares/{token}.json
   Contacts                        cancel / end of tracking: PATCH (ENDED)    (public while fresh)
```

- The page reads **only** `shares/{token}`, a small mirror of the current
  incident. It never reads `devices/`, which stays closed to the public.
- The wearer's phone is not involved during an incident. The band writes
  the mirror itself, so the page works with the phone off, lost or taken.
- Nothing runs on a server (Spark plan: no Cloud Functions). The Security
  Rules do all the checking, and the page does the rest.

## 2. The share token

| | |
|---|---|
| **Format** | 16 random bytes from `SecureRandom` (128 bits), base64url without padding: **22 characters**, `[A-Za-z0-9_-]`. `data/repository/ShareToken.kt`. |
| **Stored at** | `devices/{band}/shareToken` |
| **Readable by** | the band (`auth.uid == band id`) and its owner. Not guardians, not other bands, not unsigned. |
| **Written by** | the band's owner only, **once** (write-once). Deleted only under the deletion marker, by Delete account. |
| **Made by the app** | after a successful pairing (`claimBand`, best effort, 3 s), at the open Home gate (`HomeViewModel`, `ensureShareToken`, for bands paired before this feature), and by the Safety tab's card. Whichever runs first writes it; the others read it. |
| **Removed by** | Delete account's band step (`wipeOwnBandReports`), best effort, before the wipe. With the token gone the band can no longer write its share. |
| **Rotation** | Not possible yet: it would need the band re-provisioned. A new band id gets a new token. Future work. |

**The band reads it with its contacts** (`devices/{band}/contacts`, see
[mock-sender-and-receiver.md](mock-sender-and-receiver.md) §10.2), on the
same schedule, with its own ID token:

```
GET https://guardband-aae65-default-rtdb.asia-southeast1.firebasedatabase.app/devices/{band}/shareToken.json?auth={idToken}
→ "AbCdEfGhIjKlMnOpQrSt_-"      (a JSON string)
→ null                           (no token yet: write no share, send the text without the live link)
```

Keep it in flash, like the contacts. If a read returns `null` after a
successful read earlier, the token is gone (the account was deleted, or
the band re-paired): forget it and stop writing the share. (A 401 on this
read is an expired ID token, not a gone token: the rules always let the
band read its own `shareToken`, so a deleted one reads `null`. Refresh the
sign-in and keep the one in flash. The firmware does this; §15.)

**The token is a credential.** Never print it to Serial, never put it in a
log line, and never send it anywhere except the share path and the SMS.

## 3. The link

```
https://guardband-aae65.web.app/live#<token>
```

59 characters. The token is in the **fragment** (after `#`):

- A browser never sends the fragment to a server, so it is not in Hosting's
  logs.
- It is never part of a `Referer` header, so the map tile server can't see
  it either.

In the app the link is built in one place, `HostedPages.liveLink(token)`,
from `hostingHost` and `livePath` in `app/build.gradle.kts`.

## 4. The share node: `/shares/{token}`

| Field | Type | Rule | Meaning |
|---|---|---|---|
| `schemaVersion` | string | must be `"1.0"` | |
| `status` | string | `"ACTIVE"` or `"ENDED"` | |
| `name` | string | 1–40 characters, optional | The wearer's first name: the contacts copy's `wearerName`, as in the text. Absent: the page says "A GuardBand wearer". |
| `startedAt` | number (ms) | `<= now` | When the panic started. Server time. |
| `updatedAt` | number (ms) | **must equal the server's `now`** | Set on every write. This is what makes expiry enforceable. |
| `endedAt` | number (ms) | `<= now`, optional | ENDED only. |
| `lat`, `lng` | number | in range, ACTIVE only | The latest fix. |
| `accuracyMeters` | number | 0–100000, optional, ACTIVE only | |
| `locatedAt` | number (ms) | `<= now`, ACTIVE only | When `lat`/`lng` were taken. A report without a fix leaves it alone, so the page can say "position from 3 min ago". |
| `battery` | number | 0–100 | Percent. |
| `sequenceId` | number | `>= 0` | The band's latest alert `sequenceId`, as in `devices/`. |
| `trail/{0..59}` | `{lat, lng, t}` | slot 0–59, `t <= now`, ACTIVE only | The recent path, a ring of 60 slots keyed **`sequenceId % 60`**. |

- **All times are server time**: write `{".sv":"timestamp"}`, never the
  band's own clock. The rules refuse any other `updatedAt`.
- **No other field is accepted**, and none may identify the band: no
  `deviceId`, no phone number, no email, no Circle.
- **An ENDED share may hold no position.** The rules refuse an ENDED node
  that still has `lat`, `lng`, `accuracyMeters`, `locatedAt` or `trail`, on
  a full write and on a partial one alike (proved in the emulator, §18 of
  the rules doc).
- **The trail ring** holds the last 60 positions: the last hour at FR-09's
  60 s, but **only about the last 5 minutes at the 5 s demo pace** that the
  Mock Sender and the prototype firmware both use (60 slots × 5 s). Older
  points are overwritten, so the page's line never shows more than that
  stretch of the walk. The band keeps no trail of its own, and a retried
  update lands on the same slot.

## 5. The writes

All three go to the same URL, with the band's own ID token, exactly like its
`devices/` writes:

```
https://guardband-aae65-default-rtdb.asia-southeast1.firebasedatabase.app/shares/{token}.json?auth={idToken}
```

### 5.1 Panic start: `PUT`

The whole node. It replaces whatever an earlier incident left, trail
included. About 310 bytes.

```json
{"schemaVersion":"1.0","status":"ACTIVE","name":"Ana",
 "startedAt":{".sv":"timestamp"},"updatedAt":{".sv":"timestamp"},
 "lat":10.315700,"lng":123.885400,"accuracyMeters":8.5,"locatedAt":{".sv":"timestamp"},
 "battery":74,"sequenceId":41,
 "trail":{"41":{"lat":10.315700,"lng":123.885400,"t":{".sv":"timestamp"}}}}
```

**Without a fix**, leave out `lat`, `lng`, `accuracyMeters`, `locatedAt` and
`trail`. The page says "Waiting for the band's location" until an update
brings one. Without a name, leave out `name`.

### 5.2 Each tracking update: `PATCH`

A multi-path update: only the fields that move. About 220 bytes.

```json
{"updatedAt":{".sv":"timestamp"},
 "lat":10.316120,"lng":123.885910,"accuracyMeters":6.0,"locatedAt":{".sv":"timestamp"},
 "trail/42":{"lat":10.316120,"lng":123.885910,"t":{".sv":"timestamp"}},
 "battery":74,"sequenceId":42}
```

The key `trail/42` is `"trail/" + (sequenceId % 60)`. **Without a fix**,
send only `updatedAt`, `battery` and `sequenceId`: the last position stays,
and the page shows how old it is.

### 5.3 End: `PATCH`

`null` deletes a field. About 155 bytes.

```json
{"status":"ENDED","endedAt":{".sv":"timestamp"},"updatedAt":{".sv":"timestamp"},
 "lat":null,"lng":null,"accuracyMeters":null,"locatedAt":null,"trail":null}
```

After this the node holds no location at all. The page says the incident
ended and shows no map.

Coordinates: six decimals, a dot as the separator whatever the locale.

## 6. When the band writes, and what to do when it fails

| Event | Write | Notes |
|---|---|---|
| Panic (hold 1.5 s) | §5.1 PUT | **After** the alert's `history` and `latest` writes and after the texts are on their way. The share must never delay the alert or the SMS. |
| Each FR-09 tracking update (every 60 s, 30 min) | §5.2 PATCH | After that update's `devices/` writes. One PATCH per update, an unchanged position included: `updatedAt` is what keeps the page out of its 3-minute amber. The prototype firmware and the Mock Sender track every 5 s for demos; the firmware's `SHARE_WRITE_INTERVAL_MS` (5 s) is the least time between two update PATCHes, and 60 s is FR-09's real pace. |
| Cancel (two taps during a panic; a 5 s hold before 2026-12-17) | §5.3 PATCH | Before the CHECKIN the cancel sends. |
| Tracking's 30 minutes run out | §5.3 PATCH | |
| Band switched off, battery dead, no signal | nothing | The page goes amber after 3 min without an update, fades the pin at 30 min, and the server refuses the read 2 h after the last write. |

**A check-in, a low-battery alert or any other type never touches the
share.** Only a panic starts it, and only tracking moves it.

**Failures** (the share is best effort; the alert and the text come first):

- **The start PUT failed:** the PATCHes after it will be refused too (a
  PATCH alone has no `startedAt` or `schemaVersion`, so the merged node
  fails the rules). Send the **next** update as a start PUT instead, and
  keep doing so until one lands. `startedAt` is then the first one that
  landed, which is acceptable.
- **An update PATCH failed:** drop it. The next update supersedes it. Don't
  queue updates.
- **The end PATCH failed:** retry it, at 5 s, 15 s, then 60 s, for up to
  5 minutes. Until it lands the page keeps showing PANIC ACTIVE, which is
  the wrong way round. If it never lands, expiry still hides the location
  2 h later.
- **401:** the ID token expired. Refresh it, as for the `devices/` writes,
  and retry once.
- **401 again, or after a refresh the token read returns `null`:** the
  token is gone (§2). Forget it and stop writing the share.
- A timeout gives no answer: treat it as a failure. Every write is
  idempotent (the same body twice leaves the same node), so a write that did
  land and is sent again does no harm.

**Size:** the largest body is the start, about 310 bytes with a 3-letter
name and 400 with a 40-character one. Well within any modem buffer.

## 7. The text message

Decided 2026-12-12 (option B): the live link first, the Maps link kept,
because a band with SMS but no data at that moment can still send a
location that works.

```
GuardBand alert: Ana pressed their panic button. Live location: https://guardband-aae65.web.app/live#AbCdEfGhIjKlMnOpQrSt_- Map: https://maps.google.com/?q=10.31570,123.88540
```

Without a fix:

```
GuardBand alert: Ana pressed their panic button. Live location: https://guardband-aae65.web.app/live#AbCdEfGhIjKlMnOpQrSt_- Location unavailable (no GPS fix).
```

- **With no token** (§2), send the text without the live link, exactly as
  [mock-sender-and-receiver.md](mock-sender-and-receiver.md) §10.3 has it.
- The name and the Maps link follow §10.3: the copy's first name, or
  `the wearer of this GuardBand`; five decimals.
- **Size:** 174 GSM-7 characters with "Ana" (211 with a 40-character name),
  so **two concatenated parts**, which phones show as one message. A name
  outside the GSM alphabet makes it UCS-2: three or four parts. Send it
  concatenated, never truncated: §10.4.
- The live link is sent **once**, with the panic text. The page may not have
  its first data yet when a contact taps it; it checks again every 15 s.

## 8. The app: Safety → Contacts → Live tracking link

A card under the add buttons, for an account that **wears a band**:

- the line "People with this link can see your live location during a
  panic. Your band texts it to your emergency contacts.";
- the link;
- **Share** (the system share sheet, `ACTION_SEND`) and **Copy** (the clip
  is marked sensitive, so Android 13 and later leave it out of the copy
  preview).

`TrackingLinkViewModel` reads the token each time the tab is shown, so a
new band (Device → Switch to a new band) shows its own link. A failed first
read shows one line and Retry; a failed refresh keeps the link already on
screen. An account with no band (a guardian, or not paired yet) sees no
card: guardians follow the incident in the app, and forwarding a permanent
link is the wearer's call. No permission, no dependency.

## 9. The page

`hosting/public/live/`: `index.html`, `live.css`, `live.js`, `state.js` (the
pure logic, tested with `node --test`), `config.js` (the one database URL)
and `vendor/leaflet-1.9.4/` (vendored from the npm tarball, sha512 checked
against the registry, BSD-2, published 2023-05-18). No build step and no
framework.

| What the server says | The page shows |
|---|---|
| Refused (no such token, expired, deleted) | Green "No live location right now", and "If you got an alert by text, use the map link in that message and call them." It checks again every 15 s. |
| No token in the link, or a malformed one | The same screen, with "This link is not complete." Nothing is requested. |
| ACTIVE, updated under 3 min ago | Red **PANIC ACTIVE**, the pin, the trail, the accuracy circle, last update, position time, start time, battery. |
| ACTIVE, no update for 3 to 30 min | The same, with an amber "No update for 7 min. The band may have lost signal." |
| ACTIVE, position 30 min to 2 h old | **Last known location**, the pin faded, "It may have moved since." (The app's 30-minute stale window.) |
| ACTIVE with no position yet | PANIC ACTIVE, "Waiting for the band's location.", no map. |
| ENDED | "Incident ended", "Its location is no longer shared.", no map. |

- **Reading:** an `EventSource` on `shares/{token}.json` (REST streaming:
  `put`, `patch`, `keep-alive`, `cancel`). After 3 errors in a row it polls
  every 5 s with "Connection lost, retrying…", and tries the stream again
  every 60 s. Coming back to the tab refreshes at once.
- **Expiry is the server's**: the rules refuse a read once `updatedAt` is
  over 2 h old, so a forgotten share cannot be read even with the link. The
  page applies the same 2 h itself.
- **Map:** OpenStreetMap tiles, "© OpenStreetMap contributors" always shown.
  It follows the pin until the user drags; **Center on band** brings it back.
- **Headers** (`hosting/firebase.json`, `/live` only): `Cache-Control:
  no-store`, `Referrer-Policy: no-referrer`, `X-Robots-Tag: noindex,
  nofollow`, `X-Content-Type-Options: nosniff`, a `Permissions-Policy`
  turning off geolocation, camera and microphone, and the CSP:
  `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'
  data: https://tile.openstreetmap.org; connect-src
  https://*.firebasedatabase.app; base-uri 'none'; form-action 'none';
  frame-ancestors 'none'`. The page repeats the CSP, the referrer policy and
  `noindex` in meta tags. Checked live on 2026-12-12 with `curl -sI`.
- **Referer:** the document sends none. The tiles alone use
  `referrerPolicy: 'strict-origin'`, because OSM's tile policy requires a
  Referer and may block requests without one; OSM sees only
  `https://guardband-aae65.web.app/`. The token is in the fragment, which no
  Referer ever carries.
- Light only, large type, brand green `#4E8B38` and panic red `#D93025`.

## 10. Security notes

- **What a link holder sees:** the wearer's first name, live position and
  its accuracy, the recent path, battery and times, during an incident and
  for up to 2 h after the last update. Never a device id, phone number,
  email, account, Circle or token on screen. Notice 1.9 says so; everyone
  agrees again (`MINIMUM_VERSION` 1.9).
- **What the rules allow:**
  - read one share by its exact token, unsigned, while fresh;
  - **never** list `shares` (no rule at that level): tokens cannot be
    enumerated, and 128 bits cannot be guessed;
  - write a share only as the anonymous band whose `shareToken` it is, in
    the shape of §4.
- **Who can't:** the wearer's account cannot write or delete the share,
  guardians cannot read the token, and another band cannot touch either.
- **The token is permanent.** Anyone a contact forwards the text to can
  watch every later incident until the band gets a new identity. Rotation
  is future work.
- **No logs anywhere carry the token**: not the app, the Mock Sender's
  Logcat (its simulated texts show `<tracking link>`), the page or the
  firmware. The Mock Sender shows the link on its screen, with Copy, for
  testing.

## 11. What it cannot do (accepted 2026-12-12)

1. **A guardian's Resolved is not shown.** Only the band writes the share,
   and a guardian doesn't hold the token. The page keeps showing PANIC
   ACTIVE until the band cancels or its 30 minutes run out. Future work: the
   firmware reads `incidentStatus` and ends the share itself.
2. **The owner can't delete the share.** The rules can't map a token back to
   its band without a reverse index. Delete account removes the token, which
   stops the band writing; the node left behind turns unreadable within 2 h
   and never holds more than one incident.
3. **Spark limits:** 100 simultaneous database connections for the whole
   project (apps and open pages together); 10 GB of downloads a month (a
   streaming viewer uses very little, a polling one about 4 MB an hour);
   360 MB a day of Hosting transfer (about 60 KB per page view; tiles come
   from OSM, not Firebase).
4. **OpenStreetMap's tile servers** are for light use and may block without
   notice. A public release needs a tile provider with a plan.

## 12. Testing locally

Nothing here touches the real project.

```
cd tools/web-share
firebase emulators:start --only hosting,database --project demo-guardband
# second terminal, same folder:
node feed.mjs live 60       # a panic, then an update every 2 s; prints the local link
node feed.mjs end           # the band ends it
node feed.mjs age 10        # pretend the last update was 10 min ago (3+ amber, 30+ faded, 120+ refused)
node feed.mjs delete        # the band deletes its share
```

`feed.mjs` loads the stripped `RTDBS-RULES.md` into the emulator, so every
write goes through the real rules. Open `http://127.0.0.1:5000/live#LocalTestToken_0000000`.
The Hosting emulator does not apply `firebase.json`'s headers; the meta
tags still apply the CSP and referrer policy, and the real headers are
checked with `curl -sI` after a deploy.

```
node --test tools/web-share/state.test.mjs      # the page's logic (27 cases)
```

The rules' cases are in `tools/rules-tests` (§18 of the rules doc).

**The firmware's bodies** (§15) have two checks of their own, from the repo
root, no board needed (g++ from MSYS2 on Windows):

```
g++ -std=c++17 -Wall -Wextra -I firmware/guardband_band -o share_wire_test firmware/tests/share_wire_test.cpp
./share_wire_test                    # bodies byte for byte against ShareWireTest, names, tokens, the session (64 checks)
./share_wire_test --bodies > bodies.json
cd tools/web-share                   # JAVA_HOME unset: the emulator wants the Java on PATH
firebase emulators:exec --only database --project demo-guardband "node firmware-bodies.mjs ../../bodies.json"
```

`firmware-bodies.mjs` writes those exact bodies as the band through the real
rules (start, updates with and without a fix, slot 59, end, a fixless and
nameless start, a 40-character accented name, quotes in a name), checks the
page reads each with no sign-in and that an ended share holds no position,
and checks that an unsigned reader is refused `shares` itself and everything
under `devices/`, `users` and `circles` (57 checks, all passing on
2026-12-16). Delete `share_wire_test` and `bodies.json` afterwards; neither
is tracked.

## 13. Deploying

1. **Rules:** paste the whole of `RTDBS-RULES-CONSOLE.json` into Firebase
   Console → Realtime Database → Rules, then Publish. Keep a copy of what
   was there first.
2. **Hosting:** `cd hosting`, then `firebase deploy --only hosting --project
   guardband-aae65`.
3. **Check:** `curl -sI https://guardband-aae65.web.app/live` (on Windows
   PowerShell, `curl.exe`) shows the headers of §9;
   `/.well-known/assetlinks.json` still returns JSON.

Rolling back: paste the previous rules; Hosting's release history has Roll
back.

## 14. Device checklist

**App**

1. A wearer with a band: Safety → Contacts shows **Live tracking link** with
   the link, Share and Copy.
2. Share opens the share sheet with "My GuardBand live tracking link…" and
   the link.
3. Copy puts the link on the clipboard; Android 12 and below show "Link
   copied", Android 13 and later their own confirmation without the link.
4. A guardian (no band of its own): no card.
5. Device → Switch to a new band, back to Safety → Contacts: the new band's
   link.
6. Offline on first open: "Couldn't load your tracking link." and Retry;
   Retry once back online shows the link.
7. An existing account opening the new build: the consent screen (1.9)
   once, then the card.

**Mock Sender and page**

8. Settings → Mock Sender → Sync contacts: the tracking link appears with
   Copy tracking link.
9. Open the link before a panic: "No live location right now".
10. Hold the band button 1.5 s: within seconds, PANIC ACTIVE with the
    wearer's first name, the pin and the battery; each 5 s update moves the
    pin and grows the trail; the map follows.
11. Drag the map: it stops following; Center on band brings it back.
12. Lock the phone viewing the page for a minute, unlock: it catches up at
    once.
13. Airplane mode on the viewer: "Connection lost, retrying…" within
    seconds; off: it recovers.
14. Leave the Mock Sender during tracking (no end is sent): amber after
    3 min; "Last known location", faded, after 30 min.
15. Tap twice to cancel: "Incident ended", no map.
16. The simulated texts on the Mock Sender contain the live link and the
    Maps link; its Logcat line shows `<tracking link>`, never the token.
17. A link with the token cut short: "This link is not complete."

## 15. The band firmware (as built, 2026-12-16)

`feature/band-live-tracking`. The Wi-Fi prototype (`firmware/guardband_band/`,
the circuit of [device-pairing.md](device-pairing.md) §11) makes the writes
of §5 and §6. The bodies and the timing rules are
`firmware/guardband_band/share_wire.h`, plain C++ with no Arduino header, so
`firmware/tests/share_wire_test.cpp` checks them on a laptop (§12). No rules
change, no app change, no new library.

**Inputs.** The band reads `devices/{band}/shareToken` and
`devices/{band}/contacts/wearerName` with its own ID token:

- once, while idle, as soon as it learns an account has paired it;
- the token again on **every panic**, after the panic's `devices/` writes
  land and before the start (and the name too, if it has none).

Both are kept in flash (NVS namespace `gb_share`), so a panic whose reads
fail still has them. A `null` token forgets the one in flash; a failed read
keeps it. `RESETID` forgets both (a new band has neither). The name is cut
to its first word and 40 UTF-16 units, as the app's
`BandContactsCopy.wearerFirstName` already did. **Neither is ever printed**:
Serial says only "held" or "none".

**The session** (`share::Session`):

| State | What it means | Next write |
|---|---|---|
| `off` | No incident on the page | A landed panic: §5.1 PUT |
| `starting` | A panic landed; its start has not | The next tracking update is sent as a §5.1 PUT, until one lands |
| `live` | The page shows the panic | Each tracking update: §5.2 PATCH, at most one per `SHARE_WRITE_INTERVAL_MS`; a failed one is dropped |
| `ending` | The panic is over; its end has not landed | §5.3 PATCH now, then after 5 s, 15 s, then every 60 s, for 5 minutes in all; then given up |

- **Start:** after the panic's `history` row lands (the alert always goes
  first). With no fix the start has no position and the page says "Waiting
  for the band's location". With no share link the panic still goes; Serial
  says there is no live page, and the OLED says `NO LINK`.
- **Updates:** one PATCH per landed tracking update, unchanged positions
  included, after that update's `devices/` writes. `SHARE_WRITE_INTERVAL_MS`
  (5 s, the demo pace; FR-09's real pace is 60 s) is measured between the
  updates' own capture times, so at 5 s every update goes; the start and the
  end are never held back. A tracking update that did not land writes
  nothing to the page.
- **End:** the cancel (two taps within 2 s during a panic, since
  2026-12-17, like the Mock Sender) queues the end **ahead of** its check-in,
  and tracking's 30-minute end queues it too. A cancel before the panic has
  even landed still sends the start and then the end, in the queue's order,
  so the page never stays on ACTIVE. A new panic replaces an end still being
  retried (the start PUT overwrites the node).
- **401:** the band refreshes its ID token and tries once more; a second 401
  forgets the token (it is read again at the next panic).
- **Wi-Fi lost:** the writes happen on the sender task, never in `loop()`,
  so the button, the LED and the OLED keep working. Tracking updates that
  cannot land write nothing; the page turns amber after 3 min. When Wi-Fi
  returns, the next update lands and the page is live again (a start that
  never landed is sent then). An end waits for Wi-Fi within its 5 minutes.
- **Position:** the alert's own, in the usual order: the laptop's `GPS,`
  line, then the simulated point near Cebu City
  (`SIMULATE_WITHOUT_FIX`). **The page cannot tell a simulated point from
  a real one**, so turn `SIMULATE_WITHOUT_FIX` off before the band is used
  anywhere a contact might act on the page.
- **Not kept across a reboot:** a band restarted mid-panic forgets the
  session; the page goes amber, fades at 30 min and expires at 2 h.

**On the band:**

- **OLED**, at the right of the `4G: not used` line: `LIVE` (lit) while
  the page is live and the last write landed, `LIVE !` after a dropped
  update, `LIVE..` while the start has not landed, `ENDING` while the end
  is retried, `NO LINK` during a panic with no share link, nothing outside
  an incident.
- **Serial:** `LIVE` prints the session, whether a link and a name are held,
  the pace, the last write (kind, HTTP code, age), the counts, the next end
  try and whether Wi-Fi is down. `STATUS` has a one-line summary. A share
  write prints as `PATCH shares/<token> -> 200`, never the path itself.

**Size (2026-12-16):** 1,144,315 bytes of flash (87%, +10 KB) and 53,400
bytes of RAM (16%, +1.6 KB) with arduino-cli and esp32 core 3.3.12.

### 15.1 Device checklist (Phase C)

On the paired band (device-pairing.md §11), with the wearer's app having
shown the Live tracking link once (Safety → Contacts), Serial Monitor open
at 115200.

**Before a panic**

1. `LIVE`: "Share link: held", "Wearer name: held", state `off`. "none"
   means the app has not made the link yet: open Safety → Contacts on the
   wearer's phone, then reboot the band (or wait for the next panic).
2. Open the wearer's link on another phone (no app, not signed in): "No live
   location right now".

**Panic start writes a session**

3. Hold the button 1.5 s. Serial: the PANIC's two PUTs, then
   `PUT shares/<token> -> 200` and "Live page: started". No line shows the
   token.
4. The OLED shows `LIVE..` briefly, then a lit `LIVE`.
5. On the link: PANIC ACTIVE with the wearer's first name and the battery,
   and the pin (outdoors with a fix, or at the laptop's `GPS,` point).
   Without any position: "Waiting for the band's location".
6. `LIVE`: state `live`, last write `start, landed (HTTP 200)`.

**Position updates arrive at the page**

7. Every 5 s Serial shows `PATCH shares/<token> -> 200` after each
   TRACKING_UPDATE; the pin moves (send new `GPS,` lines, or let `laptop-gps.ps1` send them)
   and the trail grows, about the last 5 minutes of it.
8. Standing still, the page still says it was updated just now (the band
   writes every update).
9. `NOFIX` with `SIMULATE_WITHOUT_FIX` false: updates
   carry no position, the pin stays and its age grows.

**Wi-Fi drop and recovery**

10. Switch the hotspot off for 4 minutes during tracking. The button, the
    LED and the OLED keep responding; tracking updates fail on Serial.
11. On the link: amber "No update for 3 min…" after 3 minutes.
12. Hotspot back: within one update, `PATCH shares/<token> -> 200`, the
    page live again, the OLED `LIVE` lit.
13. Panic with the hotspot off: when it lands later, the start is sent then;
    if the start fails, `LIVE..` stays until an update's start lands.

**Panic cancel ends the session**

14. Tap twice within 2 s during tracking. Serial: `Panic cancelled by
    double tap: ...`, `PATCH shares/<token> -> 200` and "Live page: ended" **before** the CHECKIN's PUTs.
15. The OLED's live indicator goes; `LIVE` says state `off`.
16. On the link: "Incident ended", no map, no pin.
17. Cancel with the hotspot off: the OLED says `ENDING`; Serial retries at
    5 s, 15 s, then every 60 s. Hotspot back within 5 minutes: the end
    lands and the page says "Incident ended".

**The page after the session ends**

18. Reload the link after the end: still "Incident ended", no location.
19. A new panic on the same band: the same link shows the new incident (the
    start replaced the old node, trail included).
20. Let tracking run its 30 minutes: "Tracking finished (30 min): ending the
    live page", and the page says "Incident ended".
21. Two hours after the last write the link reads "No live location right
    now" (the server refuses the read).
