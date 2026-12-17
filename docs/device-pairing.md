# Device pairing

How a band gets linked to the people who wear and watch it, and how
`devices/` stops being writable by anyone. **Steps 1 and 2 are built.
Watchers and a Track switcher were built on 2026-11-10 in a different
shape from steps 4 and 5 below, without step 3 (§9).** Everything else is a
proposal. Each open point says who decides it.

| | |
|---|---|
| **State** | 2026-11-02: step 1 (app groundwork) and step 2 (band identity) built (§8). Its rules were published on 2026-11-04 (Jul); it still waits on Anonymous sign-in being turned on in the Console. **2026-11-10 (jspdavis, `5f0b254`): account-to-account watchers by invite code, a Track switcher, and `FirebaseBandRepository` in place of the fixed one (§9).** From then until 2026-11-11 an account read `devices/<its own uid>` by default, so the app showed an empty band. **2026-11-11 (`feature/band-claim`): the demo band is back by default, and "My band" claims your own band by its id (stage 1 of step 3, §9).** No Privacy Notice change yet; the branch waits on it. **2026-11-27: the switcher pill's Safe / Panic Alert / Offline wording is decided away - the dot alone carries the status (§10). Not built yet.** **2026-12-06 (`feature/circles-roles`): watchers and the Connect dialog are replaced by Circles and roles and deleted ([circles.md](circles.md)); the Code and Tests rows below describe `mvvm-main`.** |
| **Code** | App: `data/model/PairedBand.kt`, `ConnectedWearer.kt`, `data/repository/BandRepository.kt` (`FirebaseBandRepository`; `FixedBandRepository` kept, unwired), `BandSelection.kt`, `BandSelectionStore.kt`, `WatchedBandAlertRepository.kt`, `WearerConnectionRepository.kt` (+ `Firebase…`), `RepositoryProvider`, `ui/device/InviteCode*`, the switcher in `ui/track/`. Mock sender: `BandIdentity.kt`, `AlertSender.kt`. Firmware: `guardband_band.ino`, `gts_roots.h`. Rules: `RTDBS-RULES.md`'s `devices/` writes and its three watcher nodes |
| **Tests** | `BandSelectionTest`, `WatchedBandAlertRepositoryTest`, `DeviceViewModelTest` (pairing cases), `InviteCodeViewModelTest`, `BandAuthRepliesTest` (testDebug); the rules: 18 emulator cases (§6), none yet for the watcher nodes. `FirebaseBandRepository`, `FirebaseWearerConnectionRepository` and the switcher's selection logic in `TrackViewModel` have no tests |
| **Related** | [database-rules.md](database-rules.md) §4 (the `devices/` options), [team-checklist.md](team-checklist.md) (SMS), [device-tab.md](device-tab.md) §5, [`../SCHEMA.md`](../SCHEMA.md), [`../README.md`](../README.md#band-firmware-prototype) (the prototype firmware) |

---

## 1. What it is for

**The vision (James, 2026-11-02).**

- Every user can be a **wearer and a guardian at once**: they wear their own
  band, and watch friends' bands.
- **Many-to-many.** One wearer can have many watchers, and one watcher can
  watch many wearers.
- **Track gets a selector:** *My band*, one friend's band, or *All*, with
  every band the account can see on the map at once.

**The goal of pairing itself: only a band can write its own `devices/`
node.** Today anyone with the database URL (it ships in every APK) can write
fake alerts, or, under the deployed rules, erase a panic. Closing reads, so
that only a band's wearer and watchers can see it, comes after.

**Constraints** (handoff §2): the Spark plan, so no server, Cloud Function or
Admin SDK; the main app never writes the band's alerts; no new Android
permission; the Privacy Notice changes in the same commit as any new data
flow; nothing logs a uid or a coordinate.

**Roles are per band, not per account.** There is no stored "guardian" or
"wearer" on `users/{uid}` (rolled back 2026-11-02). Whether someone wears or
watches is a property of their link to one band (`BandRelation`).

---

## 2. Band identity: anonymous auth (decided)

Each band is a **Firebase anonymous user**, and **its uid is its device id**.
Nobody creates accounts by hand, and no server is involved.

1. **First boot.** The band calls the Auth REST API's sign-up with no
   credentials:
   `POST https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=<web API key>`
   with `{"returnSecureToken": true}`. The answer carries `localId` (the uid,
   which becomes the device id), an `idToken` (valid one hour) and a
   `refreshToken`.
2. **It keeps the identity.** `localId` and `refreshToken` go into the
   ESP32's NVS (the `Preferences` library), so a reboot is the same band. A
   wiped NVS is a **new** band that has to be paired again.
3. **It renews the token** before it expires:
   `POST https://securetoken.googleapis.com/v1/token?key=<web API key>` with
   `grant_type=refresh_token`.
4. **Every write carries it:** `PUT …/devices/<localId>/history/<n>.json?auth=<idToken>`.
5. **It checks the server's certificate.** Every HTTPS call is verified
   against Google's four GTS root certificates, embedded in `gts_roots.h`
   (valid until 2036), instead of `setInsecure()`. On 2026-11-02 the database
   chained to GTS Root R1 and the two Auth hosts to R4; all three verified
   against those four roots alone with `openssl s_client`.

### As built (step 2, 2026-11-02)

**Where it writes.** Both bands still write to **`guardband-001` by
default**, so the app and the demo are unchanged; there the sign-in is best
effort, because the rules leave that id open. A switch writes to
`devices/<band id>` instead, which needs the sign-in and which the app does
not read until a band can be claimed (step 3): `WRITE_TO_OWN_ID` in the
sketch, the "own id" switch in the mock sender. Changing the band id re-reads
that id's history keys, so each band numbers its own history.

**Firmware.** The web API key goes in the gitignored `secrets.h`
(`#define FIREBASE_API_KEY`); without it the band does not sign in and works
as before. The identity lives in NVS namespace `gb_identity` (`uid`,
`refresh`). The band signs in as soon as Wi-Fi and the clock are ready, so
its id is printed before the first alert; `STATUS` shows it; `RESETID`
forgets it and makes a new band. A failed sign-in is not retried for 60 s,
so alerts to the shared id never wait on it, and a 401 drops the ID token so
the next attempt signs in afresh. Tokens are never printed.

**Mock sender.** `BandIdentity` (REST, OkHttp) keeps the uid and refresh
token in SharedPreferences `mock_sender_band` and the ID token in memory. It
never touches the app's `FirebaseAuth` session. The screen shows the band
id, the switch, **Copy band id** (2026-11-11, for My band) and **New band
id**; the status line says `signed in` or not.
The key comes from the Firebase app's own options. `BandAuthReplies` (pure,
`BandAuthRepliesTest`) reads the replies.

**Human steps:** turn on the **Anonymous** provider (Console →
Authentication → Sign-in method → Anonymous). Until then both bands say so
and send unsigned to `guardband-001`. **Do not turn on automatic clean-up of
anonymous accounts** (an Identity Platform option): it would delete a band's
identity after 30 days. The web API key identifies the project and protects
nothing; it ships in every APK.

**What anonymous auth lets anyone do:** create an anonymous user and write
its **own** `devices/<their uid>`, which is a fake band nobody watches. Any
signed-in app account can do the same under its own uid. Neither can write
another band's node, and nobody sees such a band until it is claimed with the
band's code (step 3). It also gives that user a `users/<uid>` record it could
write, which any email sign-up can already do.

---

## 3. Claiming a band as its wearer (decided: the code goes over Serial)

The prototype has no screen and the real firmware does not exist, so the
pairing code is printed on the **Serial Monitor**.

1. The band makes a **one-time code** (say 6 digits, random) and writes it
   where only it can write and nobody can read:
   `device_secrets/<deviceId>/claim_code`.
2. A new Serial command, **`PAIR`** (beside the sketch's `STATUS`), prints
   the device id and the code. The mock sender shows its own on screen.
3. In the app, **Device tab → Pair a band**: the wearer types both.
4. The app writes the claim:
   `device_members/<deviceId>/<uid>: { relation: "wearer", code: "<code>" }`,
   which a rule accepts only if the code matches `device_secrets` and the band
   has no wearer yet. One write also adds `users/<uid>/bands/<deviceId>: "wearer"`.
5. The band sees itself claimed and **rotates the code**, so the one shown
   can never be used again.

**One wearer per band.** Re-pairing a band to someone else means the wearer
unpairs first (or the band is reset, which makes it a new band).

**Open (James):** code length and expiry; whether the code stays in the
membership row (rules can only compare what is written, and RTDB rules cannot
hash) or a separate claim node; how "the band sees itself claimed" works
without the band reading `device_members`.

---

## 4. Watchers: many-to-many

```
device_members/{deviceId}/{uid}  →  "wearer" | "watcher"     who may see a band
users/{uid}/bands/{deviceId}     →  "wearer" | "watcher"     what an account lists
```

The second node exists because RTDB cannot query `device_members` across
bands by uid; it is the account's own index, owner-only like the rest of
`users/{uid}`. The two must be written together (one multi-path update).

- A band has **one wearer** and **any number of watchers**.
- An account **wears at most one band** in the app today (the Device tab
  shows one) and **watches any number**.
- **The wearer invites.** A watcher sees the wearer's location, so nobody may
  watch without the wearer's say. The wearer creates an invite code in the
  app; the friend redeems it, and a rule accepts the `watcher` row only
  against a live invite.
- **The wearer can remove a watcher**, and a watcher can leave.

**Open (James):** invite expiry and single use; whether a watcher sees the
wearer's **name and photo** (new data shared with another account: notice
first; until then the face marker shows initials or a generic face); whether
an account may wear more than one band.

---

## 5. Track's selector (later step, sketched)

A chip row or menu on Track, fed by `BandRepository.observeBands()`:
**My band**, each watched band, **All**.

- One band: today's map, marker and sheet, for that band.
- **All:** one face per band, each read through
  `RepositoryProvider.alertRepositoryFor(id)`; tapping a face picks it.
- The choice replaces `BandSelection.watchedBandOf`'s fixed rule; where it is
  remembered (per phone like the map layer, or per account) is open.

**Open (James, Jul for the design):** what the alert sheet, Alert history,
the Incident view and alert notifications follow while *All* is selected;
whether notifications cover every watched band or only some.

---

## 6. Rules sketch

[database-rules.md](database-rules.md) §4 stays the decision record for
`devices/`, and the rollout is its §7.

**The writes are in `RTDBS-RULES.md` since step 2 (2026-11-02), not yet
published:** `latest` and new `history` rows may be written by anyone under
`guardband-001`, and under any other id only by `auth.uid == $deviceId`.
They passed 18 cases in the local Database Emulator (`demo-guardband`, never
the real project): the shared id open but still append-only; a band writing
its own `latest` and new rows; its own rows still not rewritable or
deletable; unsigned writes, another band's, and an app account's all refused
on a band's id; payload validation unchanged; reads open; `users/`
unchanged. The rest is a sketch:

```
devices/$deviceId
  .write   auth != null && auth.uid == $deviceId          ← closes the world writes (step 2)
           (+ $deviceId == 'guardband-001' during the transition)
  .read    the wearer or a watcher in device_members      ← step 6
device_secrets/$deviceId
  .read    false
  .write   auth.uid == $deviceId
device_members/$deviceId/$uid
  .read    auth.uid == $uid, or the band's wearer
  .write   claim: auth.uid == $uid, code matches, no wearer yet
           invite: auth.uid == $uid, a live invite
           removal: the wearer, or $uid leaving
users/$uid/bands/$deviceId
  (owner-only, as users/$uid)
```

**`guardband-001` stays open until step 6**, so the demo and the prototype
keep working while new bands are closed from the start. History stays
append-only (Option A+) for every band.

---

## 7. What changes with it

| | Change | When |
|---|---|---|
| **Privacy Notice + `CONSENT_VERSION`** | Band records become linked to an account, and friends see a wearer's location. The "one shared band identifier" card and the delete-account page's "not linked to you" paragraph both stop being true. | Step 3 |
| **Delete account** | Remove every membership and the `users/{uid}/bands` index; a band the account wore loses its wearer (its history is the band's, see the open point below). CLAUDE.md's "`devices/` is never touched" changes. | Step 3 |
| **Face marker** | `TrackViewModel.markerFace()` shows the band's wearer, not the viewer. | Step 5 |
| **SMS (FR-05)** | Only the wearer's phone sends, for its own band ([team-checklist.md](team-checklist.md)). | Step 7 |
| **Alert notifications** | The high-water mark is already keyed by device id; the watch follows the selected band today, every watched band later. | Steps 1 and 5 |

**Open (James):** what happens to a band's history when its wearer deletes
their account.

---

## 8. Steps

| # | Step | Touches |
|---|---|---|
| **1** | **Groundwork (built 2026-11-02).** `BandRepository` lists the account's bands (`FixedBandRepository`: everyone wears `guardband-001`); `BandSelection` picks the shown band; `WatchedBandAlertRepository` follows it, so one process can serve several accounts; `AlertError.NoBand`; the alert watch and the Device tab read the band from it. No visible change. | app only |
| **2** | **Band identity (built 2026-11-02; §2 "As built").** Anonymous auth in the prototype firmware and the mock sender; every write with `?auth=`; both still write to `guardband-001` unless switched to their own id; the firmware checks certificates. The rules close writes on every band id except `guardband-001` (emulator-tested; published 2026-11-04). Waits on: Anonymous sign-in in the Console. | firmware, mock sender, rules |
| 3 | **Claim over Serial.** `PAIR`, `device_secrets`, `device_members`, `users/{uid}/bands`; Pair a band works. Notice and `CONSENT_VERSION`. **Stage 1 built 2026-11-11** (§9, last part): type the band id, no code yet, `users/{uid}/bands` written. Stage 2 is the code check. | app, firmware, rules, notice |
| 4 | **Watcher invites.** Invite, redeem, remove, leave. **Partly built 2026-11-10, per account rather than per band (§9);** remove and leave have repository methods but no screen. | app, rules, notice |
| 5 | **Track's selector and All.** **Partly built 2026-11-10:** "My Band" or one connected wearer, no All (§9). | app |
| 6 | **Close reads, retire `guardband-001`.** | rules, notice |
| 7 | **SMS** (FR-05), on the conditions in [team-checklist.md](team-checklist.md). | app, notice, `SEND_SMS` approval |

### Step 1 in detail

- **`BandRepository.observeBands(): Flow<List<PairedBand>>`.** Every reader
  of a band gets it here. `FixedBandRepository` answers at once, with no
  listener, so nothing on screen changed.
- **`BandSelection`** is the one rule for which band is shown:
  `watchedBandOf` (the worn band, else the first watched, else none) for the
  alert screens and the alert watch; `ownBandOf` (the worn band only) for
  the Device tab.
- **`WatchedBandAlertRepository`** is `RepositoryProvider.alertRepository`.
  It never captures a band id: each read follows `watchedBandOf`, and a change
  of band cancels the old band's flow, which removes its listener. No band
  gives `AlertError.NoBand` (worded `MSG_NO_BAND` on Track, Alert history,
  the inbox and the Incident view). ViewModels did not change how they read.
- **`RepositoryProvider.alertRepositoryFor(id)`** reads one named band: the
  alert watch uses it so its high-water mark and its reads can never refer to
  different bands, and *All* will.
- **The Device tab** shows the account's own band: `DevicePairing.Loading`
  until the bands are known, `Unpaired` when it wears none (even if it
  watches friends'), `Paired` otherwise. A different band starts from
  nothing.
- **Still reading `DeviceConstants.DEFAULT_DEVICE_ID`:** `RepositoryProvider`
  (the fixed band), the mock sender and the firmware (they *are* the band),
  and `InMemoryStore`'s test seed.

---

## 9. As built: connected accounts (2026-11-10)

What `5f0b254` (jspdavis) added, how it reads the database, where it departs
from §3 to §5, and what is open. Read from the code on 2026-11-11.

> **Replaced on `feature/circles-roles` (2026-12-06).** Circles and roles
> ([circles.md](circles.md)) replace the watchers, and their code is gone:
> `WearerConnectionRepository`, `FirebaseWearerConnectionRepository`,
> `ConnectedWearer`, the Connect dialog (`InviteCodeDialogFragment`,
> `InviteCodeViewModel`, `dialog_invite_code.xml`) and
> `InviteCodeViewModelTest`. Pairing is onboarding's pair step. This section
> is kept as the record of what `mvvm-main` still has.

### What a user sees

- **Device tab → Pair a band** is enabled (its "Coming soon" is hidden) and
  opens **Connect** (`ui/device/InviteCodeDialogFragment`,
  `dialog_invite_code.xml`, `InviteCodeViewModel`), with two tabs:
  - **Share my code:** Generate code makes a 6-character code (A-Z and 0-9,
    no character twice), valid for an hour; tap it or Copy code to copy it.
  - **Watch someone:** type the code and Connect. Failures: not found,
    expired, your own code, network, and "permission denied", worded for a
    developer ("Have the invite_codes rules been published?").
- **Track** has a pill at the top (`track_wearer_switcher`): the shown
  wearer's name ("My Band" by default) and a status: **Safe** (green),
  **Panic Alert** (red, while `TrackUiState.bandPanic` is set) or
  **Offline** (grey, not reporting within 180 s). Tapping it opens
  **Switch Wearer**: My Band, each connected wearer by name ("Wearer" when the
  name is blank), and **+ Connect New Wearer**, which opens Connect.
- When Track first loads with connected wearers, or a new one appears while
  it is open, it **switches to that wearer by itself** and toasts "Now
  watching: <name>".

### Data

```
invite_codes/{code}                         { wearer_uid, created_at (server), expires_at, used: false }
wearer_watchers/{wearer_uid}/{watcher_uid}  the invite code (`true` before 5 Dec)
watcher_wearers/{watcher_uid}/{wearer_uid}  true
users/{uid}/bands/{deviceId}                read, never written
```

- **Redeem** reads the code, checks `expires_at` (the generating phone's clock
  plus one hour) against the redeeming phone's clock, refuses your own code,
  then writes both link rows in one multi-path update. `used` is never set,
  so a code works for anyone, any number of times, within its hour. Codes are
  never deleted.
- `removeWatcher` and `stopWatching` delete both rows. **Nothing calls them
  yet**: there is no screen to remove a watcher or stop watching.

### Which band an account reads

`FirebaseBandRepository` is now `RepositoryProvider.bandRepository`. It lists:

- **Own bands (WEARER):** the keys under `users/{uid}/bands`. When there are
  none, which is always today, **two: the account's own uid, then
  `guardband-001`.**
- **Watched bands (WATCHER):** for each wearer in `watcher_wearers/{uid}`,
  their `users/{wearer}/bands` keys plus the wearer's uid itself.

`BandSelection.watchedBandOf` takes the first WEARER band, so **every
account's default band is `devices/<its own uid>`**, and a connected
wearer's is `devices/<their uid>` (`ConnectedWearer.deviceId` falls back to
the uid). **Nothing writes to either.** The mock sender and the firmware write
to `guardband-001` or to their own *anonymous* band uid, never to an
account's uid. So by default Track, Alert history, the inbox, the Device tab
(which also prints the account's uid as the band id) and alert notifications
all show an empty band, and `guardband-001` cannot be chosen in the switcher.
The unit tests use fakes, so they cannot see this.

**The switcher's choice** is `BandSelectionStore`: SharedPreferences
`band_selection`, key `selected_band_id`, per phone, not cleared on sign-out.
`RepositoryProvider.init` creates it from `GuardBandApplication`.
`WatchedBandAlertRepository` combines it with the band list through
`BandSelection.watchedBandOf(bands, explicit)`, which uses the choice when it
is in the list. **`AlertWatchService` still uses the one-argument rule**, so
notifications follow My Band whatever Track shows.

### Where it departs from the plan

| Plan (§3 to §5) | Built |
|---|---|
| Claim a band first (step 3) | No claim. `users/{uid}/bands` is read, never written. |
| A watcher watches a **band** (`device_members/{deviceId}/{uid}`) | A watcher watches an **account** (`wearer_watchers`), then that account's bands |
| A rule accepts a watcher row only against a live invite | Built 5 Dec, not published: the row stores the code ([database-rules.md](database-rules.md) §11) |
| Watchers see the band | Since 5 Dec (not published) a watcher also reads only the name, photo link and band list |
| Invite expiry and single use: open (James) | Multi-use for an hour, on the phones' clocks |
| The wearer's name and photo: notice first | The name shows in the switcher; no notice change |
| My band, a friend, **All** | My band or one friend |

### Open before it can be demoed

1. ~~**What an account with no claimed band reads.**~~ Done 2026-11-11:
   `guardband-001` alone (below).
2. ~~**Rules:** accept a watcher row only against a live invite, and narrow
   what a watcher may read.~~ Done in the files 5 Dec.
3. **Publish them** ([database-rules.md](database-rules.md) §11). *(Jul)*
4. **Privacy Notice and `CONSENT_VERSION`:** a wearer's name and alerts are
   now shared with other accounts, and the rules expose their contacts. *(James)*
5. **Screens to remove a watcher and to stop watching**; the alert watch
   following the switcher.
6. **Smaller:** `FirebaseWearerConnectionRepository` maps unknown failures by
   matching message text (CLAUDE.md: map by code only); the two "permission
   denied" messages are developer wording on a user's screen; the two
   Firebase repositories have no tests (their rules now live in `BandList`
   and `TrackViewModel`, which do). Fixed 2026-11-11: the band list's stalling
   read and the unused `Log` import.

### 2026-11-11: the demo band is back, and you can claim your own band (stage 1)

Branch `feature/band-claim`. Fixes §9's first open point and starts step 3.

- **Which band:** `data/repository/BandList` (pure, `BandListTest`) is now the
  one rule. An account wears the bands it has claimed; one that has claimed
  none wears **`guardband-001` only**. A connected wearer adds the bands they
  have claimed, and **nothing** when they have claimed none (decided
  2026-11-11); `ConnectedWearer.deviceId` is null for them. An account uid is
  never a band id again.
- **The switcher** lists a wearer with no band as "Ben · no band yet". It never
  picks one by itself, and choosing one toasts "They haven't set up their band
  yet." and changes nothing (`TrackViewModelWearerSwitcherTest`).
- **`FirebaseBandRepository`** listens to `users/{uid}/bands` and
  `watcher_wearers/{uid}` and degrades instead of stalling: a refused or failed
  read counts as nothing there, so the list still arrives.
- **Claiming, stage 1:** Device → Pair a band → **My band** tab. Type the band
  id (the mock sender's screen; the firmware's `STATUS`) and tap **This is my
  band**. `BandIdInput` checks it (letters, digits, `-`, `_`; 4 to 64; case
  kept), then `BandRepository.claimBand` writes
  `users/{uid}/bands = { <id>: "wearer" }` in one `setValue`, **replacing** any
  band worn before (an account wears one band). 10 s timeout; failures stay on
  the dialog. Owner-only under the existing `users/$uid` rule: **no rules
  change.** Claiming `guardband-001` is the way back to the demo band.
- **Not proof of anything.** Anyone can claim any band id they can see. That
  grants nothing today, because `devices/` reads are open to everyone; stage 2
  (a one-time code from the band, checked by a rule) must land **before**
  reads close. A QR code shown by the band can later carry the id and the
  code into the same `BandIdInput`.
- **Privacy Notice and `CONSENT_VERSION`:** a band's records are now linked
  to an account. **Not to be merged into `mvvm-main` before James's notice
  change** (§7). Delete account already removes the link: its marker write
  replaces the whole `users/{uid}`.
- **Phone checks:** a new account shows `guardband-001` everywhere again, and
  the mock sender with the switch **off** reaches Track; claim the mock
  sender's band id, switch it **on**, send a check-in, and it reaches Track,
  the Device tab (with that id) and notifications; claim `guardband-001` to go
  back; a malformed id is refused; offline, the claim fails after 10 s; a
  friend with no band reads "no band yet" in the switcher.

---

## 10. What the switcher's status means

**Changed on `fix/ui-fixes` (2026-12-05):** the pill shows only the name of
the Circle or person being viewed. The status words **and the dot** are gone,
and so is a Circle's member count. This replaces the 27 Nov decision below;
`currentWearerStatus` and `circleAggregateStatus` were removed with it. The
rest of this section is history.

The pill at the top of Track (`track_wearer_switcher`, 2026-11-10) shows one
status for **the band on the map**, not for each wearer in the list. It is
`TrackUiState.currentWearerStatus`. The first rule that applies wins:

| Status | Shown when | Notes |
|---|---|---|
| **Panic Alert** (red, `alert_panic`) | `TrackUiState.bandPanic` is set: the band's newest **non-tracking** alert is a `PANIC` (`TrackViewModel.latestPanic()`) | Stays through the tracking updates after the panic. Clears only when a check-in or low-battery alert arrives after it, or when the panic drops out of the 100-entry history window. **Ignores the status chip:** a panic marked Resolved still reads Panic Alert. |
| **Offline** (grey, `text_secondary`) | `!isOnline`: the band's newest message of any type, tracking updates included, is older than `BandStatus.ONLINE_THRESHOLD_MS` (**180 s**), or the band has never reported | Recomputed on the 30 s ticker, so it changes while the band is silent. A timestamp in the future counts as recent (the band's clock can run ahead of the phone's). Same rule as the Device tab's "Reporting" (`BandReport.isReporting`). |
| **Safe** (green, `alert_checkin`) | Neither: the band sent something in the last 180 s and its newest alert is not a panic | |

The name comes from `currentWearerName`: "My Band" for the account's own band
(or the default rule), else the connected wearer's display name.

### Why the wording needs a decision (DECISION: Jul, with jspdavis)

- **"Offline" is the normal state of a band that is fine.** FR-09 tracking
  runs only for 30 minutes after an alert, so an idle band sends nothing and
  reads Offline most of the day. CLAUDE.md ("Track and map": "Reporting",
  not "Online") explains why the Device tab avoids exactly this word: it
  reads as a claim about the wearer, when a timestamp can only say whether
  the band is sending right now.
- **"Safe" claims something the data cannot back.** It means only "sent
  something in the last 3 minutes, and the newest alert is not a panic". A
  wearer can be in danger without pressing the button.
- **Panic Alert outlives a Resolved panic**, so the pill and the chip can
  disagree on the same screen.

### Decided: the dot carries the status, the words come off (2026-11-27)

The three words leave the pill. The dot stays and becomes the whole status:
**green** reporting, **grey** not reporting, **red** panic. The pill reads
`● My Band ▾` instead of `● Safe │ My Band ▾`, and the thin divider goes with
the text it was separating. This supersedes the proposal above: there is no
wording left to reword, so **Reporting** and **Last seen 2 h ago** are dropped
with it.

**Why.** The pill is `wrap_content` between the gear and the bell
(`layout_constraintStart_toEndOf="@id/ib_track_settings"`,
`End_toStartOf="@id/ib_track_notifications"`), so "Panic Alert" plus a wearer's
name is the widest thing Track's top bar is ever asked to hold — and the name
is already capped at `maxWidth="130dp"` and ellipsized to make it fit.
Dropping the word buys that room back on every screen size. It also settles
this section's problem by removing it: a colour makes no claim, so there is no
claim to be wrong. "Safe" cannot overstate what a timestamp knows if it is not
written down.

**What it costs.** Track stops saying *how long* the band has been quiet, which
was the one real argument for "Last seen 2 h ago". That is not lost from the
app: the **Device tab** states it in words (`BandReport.elapsed`, the same
value), and Track's **Check-in pill** still ages in words right below the map.
The pill was never the place a guardian read a duration; it is a picker with a
light on it.

**What it does not change.** `TrackUiState.currentWearerStatus` and the three
rules in the table above stay exactly as they are, Panic Alert outliving a
Resolved panic included. That one is still open, and still belongs on the
status listener rather than here.

**The strings stay.** `status_wearer_safe`, `status_wearer_panic` and
`status_wearer_offline` are not deleted. With the text gone, colour is the only
thing on screen, and colour alone is not a status anyone can read: they become
the dot's `contentDescription`, set in `TrackFragment.renderWearerSwitcher`
beside the tint, so TalkBack still announces "Safe, My Band" for the pill (the
card is the focusable control, so its children's labels are read together).
`view_wearer_status_dot` is a bare `View` with no description today and needs
one.

**Red and green are the colour-blind pair**, with grey as the third. Deuteranopia
leaves `alert_panic` and `alert_checkin` looking much alike, so a panic must not
rest on an 8 dp circle's hue: tint the card's `strokeColor` to `alert_panic`
too, so the whole pill changes and not just the dot. Whether it pulses instead
is `DESIGN: Jul`.

**Scope when it is built:** three strings kept and re-pointed, `tv_wearer_status`
and its divider out of `fragment_track.xml`, `renderWearerSwitcher` setting a
tint and a description instead of a tint and a text, and CLAUDE.md's
"Safe/Panic/Offline" line reworded. No data, no rules, no Privacy Notice.

---

## 11. As built: the band's QR code (2026-12-16)

`feature/band-pairing-qr`. Pairing a real band, with no rules change: the
claim is the one §9 and the Circles work built
(`FirebaseBandRepository.claimBand`, first account wins); what is new is how
the wearer gets the band id into the app, and how the band learns it is
paired. §3's one-time code was **not** built.

**The band** (`firmware/guardband_band`, the circuit of 2026-12-17: one button,
one LED, an SSD1306 OLED; README "Band firmware (prototype)"):

- **It always writes to its own id.** `WRITE_TO_OWN_ID` and the
  `guardband-001` default are gone: the live rules let only `auth.uid ==
  $deviceId` write a band's `history` and `latest`, so `guardband-001` is
  writable by nobody. Without `FIREBASE_API_KEY` the sketch does not compile.
- **While unpaired, the OLED shows a QR code of `GB:<band id>`** (Espressif's
  `qrcode` component from the esp32 core; byte mode, ECC low, version 2 at
  2 px a module for a 28-character uid) beside "NOT PAIRED" and the id's
  last six characters. `PAIR` on Serial prints the id.
- **It learns it is paired by reading `devices/<id>/ownerUid`** every 15 s
  while unpaired (`PAIR_CHECK_MS`): the rule lets anyone signed in read it
  while it is empty, and otherwise only its owner, who is never the band.
  `200 null` is unpaired; `401 Permission denied` is paired; any other 401
  is the token, and the band signs in afresh. A pairing is never undone
  (`ownerUid` is write-once), so the band stops asking; `RESETID` makes a
  new, unpaired band.

**The app** (onboarding's pair step, so Device → Pair a band too):

- **Scan the band's QR code** above the band id field.
  `ui/onboarding/BandQrScanner` is the only class that touches the scanner
  (**zxing-android-embedded 4.3.0**, zxing core 3.5.3): decoded on the phone,
  nothing sent anywhere. It returns a `BandQrScanResult` (`Scanned`,
  `Cancelled`, `NoCameraPermission`); `OnboardingViewModel.onBandScanned`
  takes it.
- **`BandIdInput.fromScan` requires the `GB:` prefix**, so a stray QR code
  holding a short word is refused ("That isn't a GuardBand code."). A typed
  or pasted id may carry the prefix too (`deviceIdOf` drops it).
- **A scan pairs at once**, through the same path as Pair with code: a worn
  band is still asked about first, and the claim's errors are worded as
  before. Cancelled is silent.
- **The `CAMERA` permission** is the eighth release permission, asked by the
  scanning screen only when Scan is tapped. `android.hardware.camera` and the
  library's other features are `required="false"`, so a phone without a
  camera installs and types the id. ZXing's `CaptureActivity` is locked to
  portrait in the app's manifest (`tools:replace`).
- **Google's code scanner was turned down** (2026-12-16): ML Kit sends Google
  "diagnostics and usage analytics" (device model, OS, app version, a
  per-installation identifier, latency, errors) with no documented opt-out,
  and the Privacy Notice says the app has no analytics.

**Not built:** proof of holding the band (the QR code is the band id, which
is not a secret); the live share mirror (`shares/{token}`,
[web-share.md](web-share.md) §5 and §6), which the firmware still does not
write.

**Device checklist:**

1. A freshly flashed band shows its QR code and NOT PAIRED; `PAIR` prints
   the id, and its last six characters match the OLED's.
2. Device → Pair a band → Scan: the camera permission is asked once; the
   OLED's code pairs the band, and within 15 s the OLED reads PAIRED.
3. Refusing the camera says so and leaves the field to type in; Back from
   the scanner says nothing.
4. Any other QR code (a URL, a Circle invite) is refused before a write.
5. A band already worn by the account, scanned again, pairs with no
   question; another band asks before replacing it.
6. After pairing, a double-press shows on Track as "Check-in · now".
