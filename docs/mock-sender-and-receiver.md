# The mock signal and the receiver

**How to make the band's data appear in the app when there is no band.**

The firmware does not exist. A debug build therefore carries a **Mock Sender**
that pretends to be the wrist band and writes alerts, alongside the real app
that reads them. This document covers both ends and the path between them.

As of 2026-11-28: the sender is one band button and a battery slider (§4),
reached from Settings (§1). Since 2026-12-09 it also reads the band's copy
of its contacts and shows the texts a panic would send (§10, which is the
firmware's spec for that part). For the design reasoning behind any of
it, see [`../CLAUDE.md`](../CLAUDE.md) ("Mock sender", "Track and map", "Alert
data"); this file is the operating manual.

---

## 1. One app, one icon, two screens

The sender is not a second install. It is a screen of the same app, in the
**debug source set** (`app/src/debug/`, including its own
`AndroidManifest.xml` entry), so a release build contains neither its code nor
any way to reach it. OkHttp is `debugImplementation` for the same reason.

| Screen | Opens | What it is | In a release build? |
|---|---|---|---|
| **GuardBand** (the launcher icon) | `ui.splash.SplashActivity` | The real app. The receiver. | Yes |
| **Mock Sender** (Settings' last row, or the pair step's Open Mock Sender) | `ui.mocksender.MockSenderActivity` | Stand-in for the ESP32 firmware. Writes alerts. | **No** |

**The way in is Track → gear → Settings → Mock Sender**, the last row, under
About, or, during onboarding, **Open Mock Sender** under "Use this phone's
mock band" on the Pair your band step (2026-12-06, debug builds only, through
the same `MockSenderLink`). A back arrow at the top left returns to whichever
opened it.

**It had its own launcher icon until 2026-11-27, and that icon mattered
(2026-11-27).** The harness signs in as its own band over REST and never
touches the app's `FirebaseAuth` session, so the icon let a phone play the
band with **no account at all**. With the icon gone, **the sender now needs a
signed-in account past the verification and consent gates**, like any other
screen behind Settings, which is worth knowing before a demo: budget a
verified address and a recorded consent for the phone that plays the band
(§2). `adb shell am start` is no escape hatch either, because the activity is
now `exported="false"`. Putting the `MAIN`/`LAUNCHER` filter back in
`app/src/debug/AndroidManifest.xml` and setting `exported="true"` restores the
old no-account route in one edit, if a demo needs it.

The row cannot name `MockSenderActivity` — `app/src/main` compiles without
`app/src/debug`, so a release build would not build. It sends an **implicit
intent** on `com.example.guardband.action.MOCK_SENDER`, declared in the debug
manifest and restricted to this package. `utils/MockSenderLink` is the one
place the action is spelled out and the one thing that decides whether to
offer the row (`BuildConfig.DEBUG`); in a release build the row and its
divider are `GONE`.

**It signs in as its own band (2026-11-02).** On opening, the sender signs
up once as a Firebase **anonymous** user (the band identity,
[device-pairing.md](device-pairing.md) §2) and shows that user's uid as
"Band id". Every write carries the sign-in (`?auth=`), and the status line
says `signed in` or `not signed in`. It still writes to `guardband-001`,
which the receiver reads, so with anonymous sign-in off in the Console the
writes simply go out unsigned. The **own id** switch writes to
`devices/<band id>` instead, which the receiver reads once that id is claimed
(Device → Pair a band → **My band**, since 2026-11-11), and **New band id**
starts over as a new band. **Copy band id** puts the bare id on the
clipboard, to paste into My band on the same phone. This band identity is
**separate from the account you signed in with** to reach the screen: the
harness never touches that session.

**After a Console cleanup (2026-12-06).** The band identity is kept on the
phone, so deleting test users or wiping the database can leave it dead. The
pair step's **Use this phone's mock band** recovers on its own, once per tap
and without a message: an identity Firebase no longer knows (`USER_NOT_FOUND`,
a revoked refresh token) is replaced by a new one, and an id another account
already owns is swapped for a new one (never taken over). Only if that fails
too does a brief Snackbar say "Couldn't set up the mock band. Check your
connection and try again."; the reason is in `adb logcat -s MockBand` and in
this screen's band id line. **Reset mock band**, on the same step, makes a
new identity by hand (like **New band id** here) and puts its id in the field
to pair. The sender itself does not heal: opened on a dead identity it still
says `… this band id no longer works: tap New band id`. Details:
[circles.md](circles.md) §5.

---

## 2. Before you start

| | |
|---|---|
| **A debug build** | `./gradlew installDebug`. A release build has no sender. |
| **An account on the sender phone too** | Since 2026-11-27 the sender sits behind Settings, so the phone that plays the band has to be signed in, with a **verified email** and a recorded consent. It had its own launcher icon and needed none of this until then (§1). |
| **`app/google-services.json`** | Required to build at all. Points at `guardband-aae65`. |
| **Your own debug SHA-1** | Only needed for **Google** sign-in on the receiver. Email + password works without it. Register it in the Firebase Console, then re-download `google-services.json`. |
| **Network on both phones** | Everything goes through the database; there is no local or Bluetooth path. |
| **One device id, usually** | The sender writes `devices/guardband-001` (`DeviceConstants.DEFAULT_DEVICE_ID`) and every account reads it when it has claimed no band, so by default **every account sees the same band**. Since 2026-11-24 an account can claim a band by its id (Device → Pair a band → **My band**), which is what makes the sender's **own id** switch visible on the receiver. |

**On the Security Rules.** The sender's writes depend on open writes under
`devices/{deviceId}`, and both its sequence-id seed read and the receiver's
reads on `".read": true`.
The live rules (Option A+ with band identity, published 2026-11-04,
[`database-rules.md`](database-rules.md) §9) allow all of it, and make history
**append-only**: a history id can be written once, never again. They also let
any band id but `guardband-001` be written only by that band
(`auth.uid == $deviceId`), which is why the **own id** switch needs the
anonymous sign-in to have worked. If a send comes back `401`, see §8.

---

## 3. The signal path

```
┌─────────────────────────┐
│ Mock Sender (Settings)  │   (debug only; the phone is signed in)
└───────────┬─────────────┘
            │  HTTPS PUT ×2, in this order
            │    1. /devices/guardband-001/history/<sequenceId>.json
            │    2. /devices/guardband-001/latest.json
            ▼
┌───────────────────────────────────────────┐
│   Firebase Realtime Database              │
│   guardband-aae65 · asia-southeast1       │
│                                           │
│   devices/guardband-001/                  │
│     ├── latest              ← overwritten every send
│     └── history/{sequenceId} ← append-only
└───────────┬───────────────────┬───────────┘
            │                   │
   live listener on       live listener on
   latest                 history (newest 100)
            │                   │
            ▼                   ▼
      ┌───────────┐       ┌──────────────────────────────┐
      │ Track map │       │ Track's recent-alerts panel  │  GuardBand
      └───────────┘       │ + Alert history (See all)    │  (receiver)
                          └──────────────────────────────┘
```

**History is written before `latest`, deliberately.** The alert screens (the
panel and Alert history) derive everything from history, so a send that only
got as far as history is still visible there and merely leaves the
Track-facing `latest` stale. The reverse would show the alert on neither *and*
leave a permanent hole in the history.

**No Cloud Function is involved.** The project is on the Spark plan, which
cannot host one. `SCHEMA.md`'s "Receiver validation requirements" section still
describes an `ingestAlert` Function that was never deployed; the Security Rules
do that validation now. The payload shape in `SCHEMA.md` is still authoritative
and unchanged.

---

## 4. The sender screen

**It behaves like the band (2026-10-27):** one button, decoded with the
firmware's own timings, and a battery slider. It replaced six separate
buttons (Simulate Panic, Check-in, Double-press Check-in, Low Battery,
Tracking Update, Start walk).

### The band button

| On the button | Sends | Then |
|---|---|---|
| **Hold 1.5 s**, no panic running | one `PANIC`, the moment the hold reaches 1.5 s, while still held (a phone vibration says it went) | **tracking**: a `TRACKING_UPDATE` every **5 s** for **30 minutes** (FR-09) |
| **Two taps** (second within 2 s), no panic running | one `CHECKIN` (FR-10) | nothing |
| **Two taps during a panic** (being sent, or tracking) | one `CHECKIN` | the panic is **cancelled**: tracking stops, the live page ends, and the primary guardians' alarm stops |
| **Hold during a panic** | nothing | the status line says a panic is already running |
| **Single tap** | nothing | the status line says "Single press: no action" |

- **The firmware's rules since 2026-12-17.** The 5 s cancel hold is gone,
  on the band and here. During a panic a double tap is the cancel, not a
  check-in of its own: its `CHECKIN` is the only one sent.
- **That check-in is the cancel signal.** SCHEMA.md v1.0 has no cancel
  type, so the app treats any `CHECKIN` after a panic as the wearer's
  cancel and stops the alarm ([notifications.md](notifications.md) §9).
  A double tap can be forced by someone standing over the wearer; so could
  any cancel. The guardian still sees "I'm OK" right after the incident.
- **A cancel while the panic is still being sent** stops tracking from
  starting when it lands.
- **Tracking starts after the panic has landed**, so its first position is
  always after the panic in the history. It stops after 30 minutes, on a
  cancel, on a failed send, or when the Mock Sender leaves the screen.
- **TalkBack:** the button offers the same three things as accessibility
  actions ("Send a panic" and "Check in" with no panic running, "Cancel the
  panic" during one), since a hold or a double tap cannot be timed through it.
- The timings live in one place, `BandButtonDecoder` (`PANIC_HOLD_MS` 1.5 s,
  `DOUBLE_PRESS_MS` 2 s), with tests in
  `app/src/testDebug/`. If the firmware's change, change them there.

### The battery slider

The battery level every message reports, 0–100%, never charging (the band is
on a wrist). It starts at Phone A's own level.

- **Dropping it to 20% or below sends a `LOW_BATTERY` by itself** (FR-11), on
  release of the slider, not while dragging through. Once only: it sends
  again only after the slider has gone back above 20%. The label reads
  "Battery: 15% (low battery alert sent)".
- Starting at or below 20% sends nothing: only a drop does.

### Position

| | Panic, check-in, low battery | Tracking after a panic |
|---|---|---|
| GPS fix | Phone A's real fix | Phone A's real fix, read afresh every step |
| No fix, or permission denied | a random point within ±0.01° of Cebu City | a ~165 m synthetic circle (24 steps) around Cebu City |

Every send writes the full `SCHEMA.md` v1.0 payload: `schemaVersion` (the
*string* `"1.0"`), `deviceId`, `type`, `timestamp` (ISO 8601 UTC with
milliseconds), `location{lat,lng,accuracyMeters}`, `battery{percent,isCharging}`
and `sequenceId`. **One send at a time** (`AlertSender`'s lock): a check-in
pressed while a tracking step is in flight waits for it, rather than taking
the same sequence id and overwriting it.

### Reading the screen

The **tracking line** (under the button):

| You see | Meaning |
|---|---|
| `Not tracking` | No panic running. |
| `Tracking after panic: 12 sent, 28 min left` | Running. "(every 5 s; the band sends every 60 s)" underneath. |
| `Tracking ended: 30 minutes after the panic` | It ran its course. |
| `Tracking stopped: panic cancelled` | Two taps during the panic. |
| `Tracking stopped: the Mock Sender left the screen` | You switched away or the screen locked. See below. |
| `Tracking stopped after 4: …` | A step failed, so tracking stopped. |

The **status line**:

| You see | Meaning |
|---|---|
| `Sending PANIC...` | In flight. |
| `✓ Sent PANIC as #7 (real GPS · 🔋64%)` | Written at Phone A's real fix. |
| `✓ Sent PANIC as #7 (simulated · 🔋64%)` | Written at the Cebu City fallback. |
| `Press again within 2 s to check in…` | One press so far. |
| `✗ Failed: HTTP 401 on PUT /devices/…` | See §8. |

The **GPS badge** below the status line shows the current fix state independently of sends:

| Badge text | Meaning |
|---|---|
| `GPS fix: 10.3157, 123.8854 (±8 m)` | Real fix in hand; sends will use it. |
| `Acquiring GPS fix…` | Permission granted, waiting for first fix. Sends fall back to Cebu City in the meantime. |
| `No GPS fix — using simulated Cebu City location` | Permission granted but no fix yet and the provider never fired (e.g. indoors for a long time). |
| `Location permission denied — using simulated Cebu City location` | Permission was denied; all sends use Cebu City. |

### Sequence ids

`sequenceId` is both the history key and the field inside the payload. On the
first send of each app session the harness reads the existing history keys
(`?shallow=true`) and continues from the highest one, so **relaunching it
appends instead of overwriting what it wrote last time.** If you clear the
database from the Console, ids restart from 1.

### Two things tracking does on purpose

- **It stops when the Mock Sender leaves the screen**, including when the
  phone locks. A loop still writing while nobody is looking would make a dead
  band look alive, the exact thing the receiver's staleness check exists to
  detect. For a walking test, keep the screen on (raise the screen timeout).
- **One failed step stops it.** Once a write is being refused every later one
  will be too, and a line rewriting the same error every 5 seconds hides which
  step first broke.

**5 s is not realistic.** FR-09's real interval is 60 s. The harness is fast so
a demo shows a path in seconds and stays inside the receiver's 180 s
staleness window.

---

## 5. The receiver screens

Splash → Login (or straight to Home if a session is stored) → `HomeActivity`
and its three tabs: Track, Contacts, Device (Profile until 2026-10-27; the
Device tab shows the band's status, battery and last alert from the same
history read, [device-tab.md](device-tab.md)). **Track reads the band twice**:
its map reads `latest`, and its recent-alerts panel reads `history`. The full
history is **Alert history**, opened with the panel's **See all**. (Until
2026-10-19 that was a fourth tab, the Alert tab.)

### Track tab: the map reads `latest`

The newest ping, whatever kind it was.

The band status panel (Reporting / Not reporting, Last seen, Battery) was
removed from the screen on 2026-10-14; the Check-in pill is now the tab's one
status line. Battery is still on each alert row.

| Element | Shows |
|---|---|
| Map + the band's marker | Last known position, drawn as a **face marker** (the signed-in account's Google photo, or its initials). MapTiler tiles via osmdroid; "Map unavailable" if the build has no `MAPTILER_API_KEY`. |
| **Alert pins** | Small pins under the face for the newest ten panics, check-ins and low-battery alerts, one per spot, a panic always keeping its spot. A **panic pin opens its Incident view**; the others show a label ("Check-in, 5 min ago"). Since 2026-10-27. |
| **Wearer switcher** (top) | "My Band" or a connected wearer, with a status word. Since 2026-11-10; [`device-pairing.md`](device-pairing.md) §9. Your own band is what the sender writes. |
| Empty overlay | *"Your band hasn't reported yet."* / *"No location fix yet"* / a read error. |
| **Re-centre** (round target) | **Tap:** animates back to the band's last known position, zooms back in to street level if you had zoomed far out, and resumes following. Disabled with no fix. (Since 2026-10-27; it opened Google Maps on a tap until then.) |
| **Check-in pill** | Read-only status of the latest check-in: *"Last check-in: 5 minutes ago"*, or *"No recent check-ins"*. Read from **history**, not `latest` (see below). Not tappable; the app never sends a check-in. |
| **Layers** | Five base maps, not a stub since 2026-10-27: Auto (dark in dark mode), Street, Satellite, Outdoor, Topo. The choice is remembered per phone. |
| **Recent alerts sheet** | A draggable bottom sheet over the map: collapsed it shows only its header, dragged up the newest **three**, from `history`, tracking updates hidden, in the same rows as Alert history. **See all** opens Alert history. |

### Alert history: reads `history`

The incident log, opened from **See all** on Track's panel (Back returns to
Track). Reads the newest 100 raw entries and hides tracking updates; since
2026-11-05 it shows **all** of what is left, grouped by day (Today,
Yesterday, then each date), with no 50-row cap. The panel and this screen
share one ViewModel and one listener, so they always agree.

| Element | Shows |
|---|---|
| **Current status** card | The newest **non-tracking** alert: type, time, **place name** (from Android's Geocoder; coordinates until a name arrives, and for good if none exists) and battery. |
| **Status chip** on a panic | Active / Acknowledged / Resolved, changeable here and in the Incident view. Since 2026-11-10; stored on `devices/{id}/status`, which is world-writable and an open item ([`alert-data.md`](alert-data.md) §13). |
| **Clear history** | Since 2026-11-05, and **the rules refuse it** - append-only history. Expect it to fail ([`alert-data.md`](alert-data.md) §13). |
| **History** list | The rest, newest first, colour-coded by type. |
| Empty state | Says *which* kind of empty: nothing sent, only tracking updates, or nothing readable. |
| **Try again** | Re-subscribes after a failed read. The panel has its own. |

### Incident view and the inbox: two more readers

Both arrived after this document was first written, and both react to what
the sender writes.

- **Incident view** (pushed screen, since 2026-10-27). A panic row, a panic
  pin or the face's bubble opens the panic on a map with the
  `TRACKING_UPDATE`s that followed it drawn as a path, plus its time, place,
  latest battery and update count. **It is the only reader of tracking
  updates** — they stay hidden from every list and every pin — so it is the
  one screen where walkthrough C's path is visible as a path.
  It runs **its own** query (the panic onwards, up to 400 entries), because
  the alert screens' 100-entry window loses a panic within minutes of a
  walking band. [`incident-view.md`](incident-view.md).
- **The inbox** (the bell, since 2026-10-21). The band's non-tracking alerts
  by day with place names, on its own history subscription. Since 2026-11-05
  it reads the **whole** history with no window, which is an open cost item
  ([`alert-data.md`](alert-data.md) §13).

### The one thing to understand about the map and the alerts

**They deliberately read different nodes.** Every payload overwrites `latest`,
tracking updates included. If the alert screens read `latest`, then one
tracking ping after a panic would make the status card say "Location update"
while the panic sat one row below it. So the alerts are derived from history
and ignore `latest` entirely — and the map reads `latest`, because "the newest
ping whatever it was" is exactly what a map wants.

### What each type does

| Type sent | Track map | Recent-alerts panel and Alert history |
|---|---|---|
| `PANIC` | marker moves | new top row; becomes **Current status** |
| `CHECKIN` | marker moves, and the **Check-in pill** updates | new top row |
| `LOW_BATTERY` | marker moves | new top row |
| `TRACKING_UPDATE` | marker moves | **hidden**, and never becomes Current status |
| an unrecognised type | marker moves if it has a location | shown as **"Unknown alert"** |

A tracking update being invisible in the alert lists is correct, not a bug. An
*unknown* type is still shown, so a type a future firmware adds will appear
rather than vanish.

---

## 6. Walkthroughs

Phone A = Mock Sender. Phone B = GuardBand, signed in, Track tab open.
"Panel" is Track's recent-alerts panel; "History" is Alert history, opened
with the panel's **See all**.

### A · Empty database

Clear `devices/guardband-001` in the Console first.

- **Track:** Cebu City at zoom 13, *"Your band hasn't reported yet."*, the
  round re-centre button disabled, no pins.
- **Panel:** *"No alerts from your band yet."* **History** says the same.

### B · First panic

Phone A → **hold the band button 1.5 s**. Expect `✓ Sent PANIC as #1`, and
tracking starts (the tracking line counts up). For a panic on its own, cancel
it at once: tap twice, which also sends a check-in.

- **Track:** marker appears and the camera moves to it at street zoom.
- **Panel:** a red **Panic** row appears at the top, without reopening anything.
- **History:** Current status is **Panic** with its coordinates and battery,
  and the same row heads the list.
- Cancel and send three more panics: the panel shows the newest three,
  History shows them all (with the cancels' check-ins between them).

### C · Tracking after a panic — the marker moves

Phone A → **hold 1.5 s** for a panic; tracking follows by itself.

- **Track:** the marker follows Phone A every 5 s (a circle round Cebu City
  without a GPS fix).
- **Panel and History:** nothing changes. Current status stays **Panic** —
  tracking updates are hidden. This is the single best demonstration of §5's
  split, and you can watch both halves on one screen.

### D · Going stale — the ticker

Cancel the panic (tap twice). Leave Track open and **wait 3 minutes**.

**Nothing on screen shows this any more**: the badge and *Last seen* went with
the status panel on 2026-10-14. The 30 s timer still runs in the ViewModel and
`TrackViewModelTest` still covers the flip, and the Check-in pill keeps ageing on
the same timer, so a check-in's "N minutes ago" counting up is the visible sign
the timer is alive.

### E · Follow, and not fighting the user

1. Send a panic so tracking runs; confirm the camera follows the marker.
2. **Drag the map away.** Keep tracking: the camera must now stay where you put
   it, while the marker keeps moving.
3. **Tap** the round target button: the map animates back to the band and follows again.
4. **Tap** (not drag) the map: following must survive — a tap is not a pan.

### F · Re-centre

With a fix, drag the map far away and zoom out a long way, then tap the round
**target** button: the map animates back to the band at street level. Zoom in
closer than street level first, and the tap keeps your zoom. With no fix the
button is disabled.

### G · Reporting, but no fix

**The harness cannot produce this** — it always sends a location. Do it by hand:
delete `latest/location` in the Console.

- **Track:** the marker **stays where it was** and the overlay reads *"No
  location fix yet"*. The band is talking but
  cannot see the sky, and throwing away the last known position in that moment
  would discard the most useful thing on screen.

### H · A check-in (FR-10)

The band's double-press, standing in. The Check-in pill is the one part of
the Track tab that reads **history** rather than `latest`, so it survives the
tracking pings that follow.

1. Fresh state: the pill reads *"No recent check-ins"* (or *"Loading
   check-ins…"* for a moment). If an older check-in is already in the newest
   100 history rows, it shows that one instead.
2. Phone A: **double-press** the band button. Within a second or two the pill on Phone B
   reads *"Last check-in: just now"*, and the panel gains a green
   *Check-in* row at the top (History too).
3. Wait a minute or two without sending: the pill ages to *"Last check-in: 1
   minute ago"*, *"2 minutes ago"*, ... on the 30 s ticker, with no new data.
4. Phone A: **hold 1.5 s** for a panic. Its tracking updates overwrite
   `latest` every 5 s; the marker moves, but the pill keeps the check-in's
   time. (Reading `latest`
   would have lost it on the first ping.)
5. Tap the pill: nothing happens, by design. With TalkBack on it is read as
   text, not as a button.
6. The panel's top row, and History's Current status, are the panic; the
   pill still shows the check-in. Tap twice to cancel: a new check-in, and
   the pill shows it.

---

## 7. One phone is enough

Two phones are nicer for a demo, but because the sender is a screen of the same install
you can run the whole thing on a single device: send from the Mock Sender, press
Home, open GuardBand, watch it arrive. **Tracking stops as soon as the Mock
Sender leaves the screen**, so a panic's path needs two phones. The database is the only channel, so the
sender does not even have to be running for the receiver to show what it wrote.

Equally, the **Firebase Console works as a third sender**. Editing
`devices/guardband-001` by hand is still the only way to produce malformed
payloads, missing fields and unknown types — see §9.

---

## 8. Troubleshooting

| Symptom | Cause |
|---|---|
| `✗ Failed: HTTP 401 on PUT /devices/…/history/…` | Under the append-only rules (Option A+, [`database-rules.md`](database-rules.md) §4), that history id already exists: an earlier send landed but its reply was lost, or a second sender is running. Relaunch the sender; it re-reads the keys and moves past them. |
| `✗ Failed: HTTP 401 reading the history keys` | The rules require sign-in to read `devices/` (Option B or C) and the band is not signed in (see "Band id: Not signed in" above the status). |
| `Not signed in: … OPERATION_NOT_ALLOWED (turn on Anonymous sign-in …)` | Anonymous sign-in is off in the Firebase Console (Authentication → Sign-in method → Anonymous). Sends to `guardband-001` still go out, unsigned; the own-id switch cannot send. |
| `✗ Failed: HTTP 401 on PUT /devices/<band id>/…` with the own-id switch on | The rules in the Console are older than the band-identity ones and refuse writes to a new band id, or the sign-in was refused. Turn the switch off for the demo. |
| `… this band id no longer works: tap New band id` | The anonymous user behind the band id was deleted or disabled. **New band id** makes a new one. On the pair step, Use this phone's mock band replaces a deleted one by itself (§1), and **Reset mock band** does it by hand. |
| Pair step: "Couldn't set up the mock band. Check your connection and try again." fades away | The mock band could not sign in even after its one silent recovery: offline, Anonymous sign-in off, or a disabled identity. **Open Mock Sender** on the same step, or `adb logcat -s MockBand`, shows the code. |
| `✗ Failed: HTTP 400 …` | A `.validate` rejected the payload — check the enum name, `percent` 0–100, and all six required children. |
| `✗ Failed:` a network error | No connectivity, or the database URL from `google-services.json` is wrong. |
| **GPS badge stuck on "Acquiring…"** | Indoors or no satellite view. Sends fall back to Cebu City automatically — there is nothing to fix. |
| **No location permission dialog on first launch** | Already denied once. Go to App Settings → Permissions → Location and grant it manually. |
| **Sends show `(simulated)` even though permission is granted** | No fix has arrived yet — the badge will show "Acquiring…". Go outdoors, or wait for the network provider's fix. |
| **A panic's path stops partway** | The Mock Sender left the screen (the phone locked, or you switched app): tracking stops then. Keep the screen on. |
| **A double-press sent nothing** | The second press came more than 2 s after the first ("Single press: no action"), or the first was held past 1.5 s, which makes it a hold. |
| **"Map unavailable", grey map** | The build has no MapTiler key. Add `MAPTILER_API_KEY` to `local.properties` and rebuild — [`osmdroid.md`](osmdroid.md) §4.4. |
| **Grey map, tiles refused** | The MapTiler key, or its user-agent restriction not matching `OsmdroidConfig.USER_AGENT`, or the Free plan's monthly limit — [`osmdroid.md`](osmdroid.md) §6. |
| **Map is blank/grey, everything else works** | `OsmdroidConfig` did not run before the `MapView` was built. It must be applied in `onCreate`, ahead of inflation. |
| Marker never appears, panel does | Reporting without a fix (§G), or the payload has no `location`. |
| Expecting a **Reporting** badge on Track | There is none: it went with the status panel on 2026-10-14 (§D). The Device tab shows "Reporting" / "Last seen 5 min ago" instead. |
| Camera won't follow the band | Expected after you pan. Tap the round target button. |
| Recent alerts panel / Alert history ignore your tracking updates | Correct (§5). Send a `PANIC` to see them react. |
| Receiver shows nothing at all | Wrong Firebase project, no network, or you are looking at a different `deviceId`. There is only one: `guardband-001`. |
| Sequence ids restarted at 1 | The history node was cleared. |
| No Mock Sender row in Settings | You installed a release build. The row is `GONE` unless `BuildConfig.DEBUG` (§1). |
| Looking for a Mock Sender launcher icon | It was removed on 2026-11-27; Settings' row and the pair step's Open Mock Sender are the ways in (§1). |
| Settings is unreachable: the app keeps asking you to verify or consent | The sender is behind those gates now that the icon is gone (§1). Finish them, or put the launcher filter back (§1). |

---

## 9. What you cannot demo yet

| | |
|---|---|
| **Real hardware** | No firmware. Everything above is the stand-in. |
| **SMS to contacts (FR-05)** | The band sends it, not the app. The Mock Sender **simulates** it since 2026-12-09: it reads the band's copy of the contacts and shows the texts a panic would send, but sends nothing (no `SEND_SMS`). §10. |
| **A real check-in (FR-10)** | A band double-press. The Mock Sender's double-press sends the same `CHECKIN` payload, which is what the receiver would see (walkthrough H). |
| **A low-battery alert** | Drag the battery slider to 20% or below. |
| **Pairing, fully** | A band can be **claimed** by its id since 2026-11-24 (Device → Pair a band → **My band**; the sender's **own id** switch then shows up on the receiver), but that is stage 1 with **no proof** - anyone can claim any id while `devices/` reads stay open. Stage 2, a one-time code from the band, is not built ([`device-pairing.md`](device-pairing.md) §8). |
| **Malformed payloads, unknown types, missing fields** | Console only. The harness always writes a valid payload. |
| **A public demo** | The live rules leave the wearer's coordinates **world-readable**, and `devices/` **world-writable**. Close that first ([`database-rules.md`](database-rules.md) §9). The map runs on MapTiler's Free plan, which is non-commercial and pauses at its monthly limit. |

---

## 10. The band's contacts and the panic SMS (firmware spec)

> Added 2026-12-09 with the Safety tab. **This section is the spec the
> firmware follows** for reading its contacts and texting them; the Mock
> Sender implements it in `app/src/debug/.../ui/mocksender/`
> (`BandContactsWire`, `BandContactsCache`, `PanicSmsText`,
> `PanicSmsSimulation`) and its tests are the worked examples.

### 10.1 What the band reads

The app keeps a band-readable copy of the wearer's contacts at
`devices/{bandId}/contacts`, written in the same update as the private list
(`users/{uid}/emergency_contacts`, which the band can never read). The band
reads it signed in as itself, like every other call:

```
GET {databaseURL}/devices/{bandId}/contacts.json?auth={idToken}
```

The rules let the band and its owner read it, nobody else
([`database-rules.md`](database-rules.md) §12.1). The body is one of:

| Body | Meaning |
|---|---|
| `null` | **No copy.** The band is not paired, the owner's account was deleted, or the band was re-paired to another account (which nulls the old band's copy). |
| `{"updatedAt": 1765260000000, "wearerName": "Ana"}` | A copy with **nobody in it**: the owner removed every contact. `wearerName` may be missing. |
| `{"updatedAt": …, "wearerName": "Ana", "list": [ {"name": "Ben", "phone": "+639171234562"}, … ]}` | Up to **three** people, in the order the band texts them (the first three valid contacts in the order they were added). |

**`list` arrives as a JSON array**, even though the app writes an object
with keys `"0"`, `"1"`, `"2"`: the REST API turns sequential integer keys
into an array. Read both forms, and skip `null` holes.

**Check every entry again**, even though the rules check it on write: the
copy comes from a database. Skip, never use, and never crash on:

- an entry at position 3 or later (at most three);
- a `phone` that is not exactly `+639` followed by nine digits;
- a `name` that is missing, empty, or longer than 100 characters;
- a `phone` already taken by an earlier entry;
- a `wearerName` that is not text, empty, or longer than 40 characters
  (use the fallback name, below).

A note about a skipped entry names its position and the reason only, never
the name or the number (the Mock Sender logs it under `MockBandSms`).

### 10.2 When the band reads it, and the cache

The band keeps the **last copy it read** (the Mock Sender in
SharedPreferences `mock_sender_band_contacts`, the firmware in flash), with
the copy's `updatedAt` and the local time it read it, **per band id**: a new
band identity starts with no copy.

- **Read it** at start-up, then regularly while it is on (the Mock Sender:
  on opening, every 60 s while on screen, and on **Sync contacts**). The
  firmware may also stream the node (`Accept: text/event-stream`) instead of
  polling; it is a choice of the firmware's.
- **A failed read changes nothing.** Offline, refused or unreadable, the
  last copy stays in use.
- **`null` clears the copy.** The band then has nobody to text.
- **A panic never waits for the network.** It texts from the cache at once,
  whether or not the alert write reaches the database. Offline is exactly
  when it matters.

The Mock Sender shows the cache's state in one line:

| State | Line |
|---|---|
| No copy (never read, or the database had none) | `Never synced: no contacts on the band. A panic texts nobody.` |
| A copy with nobody in it | `Synced 5 min ago: no contacts (the owner removed everyone). A panic texts nobody.` |
| A copy with people | `Synced 5 min ago: 2 contacts on the band.` |

"Never synced" and "the owner removed everyone" are different on purpose: the
first is a band that has nothing to go on, the second an owner's choice. A
failed read adds `Last check failed (…): using the copy above.`

**The share token is read with the copy** (feature/web-share, 2026-12-12):
`GET {databaseURL}/devices/{bandId}/shareToken.json?auth={idToken}`, a
22-character string or `null`, kept the same way (the Mock Sender in
SharedPreferences `mock_sender_share`). It is what the band needs for the
live link in the text and its writes to the live page:
[web-share.md](web-share.md) §2.

### 10.3 The message

One text, the same for every recipient (approved 2026-12-09):

```
GuardBand alert: <name> pressed their panic button. Location: https://maps.google.com/?q=<lat>,<lng>
```

Without a GPS fix, no broken link:

```
GuardBand alert: <name> pressed their panic button. Location unavailable (no GPS fix).
```

- **`<name>`** is the copy's `wearerName` (a first name, at most 40
  characters). Without one: `the wearer of this GuardBand`.
- **`<lat>,<lng>`** have exactly **5 decimals** (about 1 m), a dot as the
  decimal separator whatever the locale, and a minus sign when negative:
  `10.31570,123.88540`.
- A fix outside -90..90 / -180..180, or not a number, counts as no fix.

Examples (from `PanicSmsTextTest`):

```
GuardBand alert: Ana pressed their panic button. Location: https://maps.google.com/?q=10.31570,123.88540
GuardBand alert: the wearer of this GuardBand pressed their panic button. Location unavailable (no GPS fix).
```

**With the band's share token** (feature/web-share, 2026-12-12, option B)
the text carries the live page's link first and keeps the Maps link, so it
still gives a location when the band has SMS but no data:

```
GuardBand alert: <name> pressed their panic button. Live location: https://guardband-aae65.web.app/live#<token> Map: https://maps.google.com/?q=<lat>,<lng>
GuardBand alert: <name> pressed their panic button. Live location: https://guardband-aae65.web.app/live#<token> Location unavailable (no GPS fix).
```

A band with no token sends the text above. [web-share.md](web-share.md) §7.

### 10.4 Size, and concatenated parts

- With the live link (above) the message takes **two parts**: 174 GSM-7
  characters with "Ana", 211 with a 40-character name. The rest of this
  list is about the text without it.
- With a GSM-7 name, the message is at most **143 characters** (a
  40-character name and a link with two minus signs), inside one 160-character
  SMS. The example with "Ana" is 104.
- **A name with any character outside the GSM 03.38 alphabet** (an emoji,
  most non-Latin scripts) switches the whole message to **UCS-2**, and the
  limit drops to **70** characters. The approved text is then two or three
  parts.
- **The firmware must send such a text as a concatenated SMS** (the
  multipart user-data header: 153 GSM-7 characters or 67 UCS-2 characters
  per part), never truncate it and never send the parts as separate
  messages. `PanicSmsText.measure` gives the encoding and the part count;
  an extension character (`€ [ ] { } ^ ~ | \`) takes two GSM-7 positions.

### 10.5 What the Mock Sender shows, and logs

On a panic it shows, under **Texts on a panic (simulated)**, the cache line
and then one block per recipient: name, number, part count and the full
text. **No SMS is sent**: the app has no `SEND_SMS` permission, by decision.

Logcat (tag `MockBandSms`) gets one line per recipient with the number
masked and the personal parts replaced:

```
would send to +63917•••4567, 1 part, GSM-7, 104 units: GuardBand alert: <wearer> pressed their panic button. Location: <location link>
```

With a tracking link the line shows `<tracking link>` in its place. No
name, no full number, no coordinate and no token ever reaches Logcat:
`PanicSmsSimulationTest` checks it. The firmware's own logs follow the same
rule.

The recipients come only from the band's copy, never from the account's
private contacts: that is all a band can read.

### 10.6 The live incident page (temporary, until the firmware does it)

Added 2026-12-12 with `feature/web-share`. The Mock Sender writes the live
page's mirror, `shares/{token}`, as the firmware will
([web-share.md](web-share.md) §5 and §6; the bodies are `ShareWire`'s):

- a **panic** starts it (PUT), after the alert's `history` and `latest`
  writes;
- each **tracking update** moves it (PATCH);
- the **cancel** (two taps during the panic) ends it (PATCH, every position field removed) before
  the CHECKIN, and so does the end of tracking's 30 minutes;
- **leaving the screen ends nothing**: tracking stops, and the page goes
  amber, then faded, as it would for a band that lost power.

Under **Sync contacts** the screen shows one line about the page's last
write ("Tracking link: incident started (#41)", "write failed (HTTP 401)",
"none on this band yet") and, once the band has a token, the link with
**Copy tracking link** (the clip is marked sensitive). A mirror write that
fails is reported there and never fails the alert send. Nothing about the
`devices/` writes changed.

The token arrives with **Sync contacts**: open the app as the wearer first
(the Home gate writes it for a paired band), then Sync.

