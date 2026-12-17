# Handoff

**As of 2026-12-10 · work is on `feature/single-circle`, pushed to
`origin` on 2026-12-10 for the team to test, not merged · UI work from
Jul's Stitch mockups goes on `feature/ui-design`, cut from its tip ·
`feature/safety-tab` (its base) is not pushed as a branch, but its commits
are on `origin` as part of `feature/single-circle` · `mvvm-main` is at the
Circles merge, `4ab17ae`, pushed · plus the Wi-Fi band
prototype in `firmware/`. `main` is at `fb057d6`, behind
`origin/mvvm-main`; it is James's to move.**

**`feature/single-circle` (2026-12-10, device-tested by James, nothing
broken found):** the product is for parents and their children. One Circle
per band, made at pairing and managed on the Safety tab; up to three
**primary guardians**; optional phone numbers (a guardian's shared with the
wearer only); and the **panic alarm** for primary guardians, with
Acknowledge ("<name> is on it") from the app or the locked notification.
Batches A, B and C1 and the docs (to `132efd2`); 1417 JVM tests, lint
clean, release manifest at seven permissions, rules emulator 426 of 426.
Read [`circles.md`](circles.md) §17 and [`notifications.md`](notifications.md)
§9 and §10 (the known limits) first.

**Before a teammate tests it:**
- **The rules are live:** [`database-rules.md`](database-rules.md) §13
  to §15, published by James and confirmed on 2026-12-10 (the stripped
  file of `5e855ac`; not diffed by an agent). **Builds older than this
  branch now lose** Circle creation, renaming and pairing for a wearer
  with a Circle (§13.3), so every teammate installs this branch to test.
  Whether the old Circle nodes were deleted (§13.3 step 2) is not
  recorded.
- **Notice 1.6 is not deployed**, but `CONSENT_VERSION` and the minimum are
  `1.6`: every account agrees again once.
- Each guardian phone turns on **Settings → Alert notifications**; the alarm
  reaches only a phone whose alert watch is running.
- The checklist is [`notifications.md`](notifications.md) §9 (checks 13 to
  20) plus the setup in [`circles.md`](circles.md) §17.

**Open on `feature/single-circle`:**
- **C2, escalation** (a supporting guardian alerted after 120 s with no
  Acknowledge): designed, not built; waits for James's word.
- **The band's cancel stops the alarms** (2026-12-17, done without a
  schema change). The cancel is two taps during a panic (the firmware and
  the Mock Sender's `BandButtonDecoder`), which send one `CHECKIN`, and any
  `CHECKIN` after a panic now ends its alarm (`PanicAlertDecider.cancelledOnBand`,
  [`notifications.md`](notifications.md) §9 and §10). This reverses "a
  check-in never ends a panic". A cancel payload of its own (SCHEMA.md 1.1,
  the rules' payload check) stays possible if the team wants it.
- **Known limits of the alarm** ([`notifications.md`](notifications.md)
  §10): no push, so only a running alert watch is reached; the volume is
  the phone's alarm volume; no full-screen alarm or Do Not Disturb override
  (both need a permission); the 5-minute cap is timed in the app and may
  run late on a sleeping phone.
- **Carried from `feature/circles-roles`, still true:** a guardian cannot
  see that a quiet band is alive or its battery; the signal stub reads the
  100-entry window; the owner can lower `memberCount` alone; the Device
  tab's own-band card keeps its last values while Track shows a guarded
  band (§5, "Notes kept from earlier headers").

**`feature/safety-tab` (2026-12-09 to 10, device-tested):** the Safety tab
holds **at most three** contacts, added by **Pick from contacts** (the
system picker; the contact list is never read) or by typing; the
relationship field, search, filters, the Emergency star and the Assigned
guardian card are gone. Every contact change also writes **the band's
copy** (`devices/{band}/contacts`: up to three Philippine mobiles and the
wearer's first name), which the band texts from on a panic; a contact the
band will not text says why. Pairing writes the copy, a re-pair clears the
old band's, Delete account wipes it. The Mock Sender reads the copy as its
band and shows the panic SMS it would send (debug only; nothing is sent).
The rules for the copy are published ([`database-rules.md`](database-rules.md)
§12.1). **Notice 1.6** covers it and is **not deployed**:
`CONSENT_VERSION` and `ConsentGate.MINIMUM_VERSION` are both `1.6`, so every
account agrees again once ([`privacy-and-consent.md`](privacy-and-consent.md)
§2). The parked `SmsPanicSender` is deleted: the band texts, the phone never
does.

Run `git status -sb` and `git log origin/mvvm-main -1` before trusting any
hash here.

This file is the entry point for anyone picking the project up cold,
including a chat that is deciding **what to build next**. §1 says what the
product is and what it can already do; §2 lists the constraints any new idea
has to live within; §3 sets out the candidate directions; §4 onwards is the
backlog, the reading list and the traps. What is already built is documented
in detail in the files under §6, not here.

---

## 1. The product in one page

**GuardBand** is a wrist-worn personal safety band plus an Android companion
app. It is an academic project (requirements FR-01..FR-11 in `README.md`).

- **The band** (ESP32 + Air780E 4G LTE modem + NEO-6M GPS) is meant to detect
  a panic press, take a GPS fix, text the wearer's emergency contacts by SMS
  itself, and write each alert straight to Firebase Realtime Database over
  REST. **The real firmware does not exist yet.** A **Wi-Fi prototype**
  does (2026-10-28, [`../README.md`](../README.md#band-firmware-prototype)): an
  ESP32 with one LED, one button and an OLED (the circuit of
  2026-12-17) that writes the same payloads over Wi-Fi, with the Mock
  Sender's gestures and timings (both cancel with two taps during a panic
  since 2026-12-17), is paired by scanning the QR code on its
  OLED, and during a panic feeds the live incident page (`shares/{token}`,
  [`web-share.md`](web-share.md) §15, `feature/band-live-tracking`). The
  laptop's Windows location, over Serial, is its only real position; the
  circuit has no GPS or modem, so no SMS yet. A debug-only "Mock Sender" screen on a second phone also plays the
  band, using that phone's real GPS.
- **The app** is for the people watching: a guardian sees the band's
  position on a map, its alerts as they arrive, the wearer's check-ins, and
  manages the emergency contacts the band will text.
- **Backend:** Firebase only, project `guardband-aae65`, on the free **Spark
  plan**: Auth (Google sign-in only in the app since 5 Dec), Realtime Database, Hosting (two
  static pages and the App Link file). **No Cloud Functions, no server, no
  FCM.**
- **Team:** James (owner; approves release permissions), Jul (Figma/design,
  MapTiler key, the database-rules decision), jspdavis, Jehan Ishi and
  Roxette (app features and UI), a firmware teammate. An AI coding agent
  does much of the app work under [`../CLAUDE.md`](../CLAUDE.md).

### What the app does today

| Area | What exists |
|---|---|
| **Accounts** | Google sign-in only (since 5 Dec). **On this branch** a first sign-in meets the consent screen, then **onboarding**: a role ("I wear a GuardBand" or "I look out for someone"), then for a wearer pairing a band, an **optional** Circle and its invite (Skip for now; a Circle is never required or made automatically, since 7 Dec), then an **optional emergency contacts step** (Skip for now or Continue, no minimum, not a gate), for a guardian joining one ([`circles.md`](circles.md) §3). Emergency contacts are no longer required at sign-up, and the old sign-up Contacts, Consent and Welcome screens are gone. Delete account (re-auth, then a resumable delete that also removes the account's Circles and its band's reports), Log Out. Email sign-up, Forgot Password and Change password were removed on 5 Dec; what is left serves password accounts made before then: reset and verification email links still open in the app (App Link), and the gate that locks unverified password accounts out stays ([`auth.md`](auth.md)). |
| **Consent and privacy** | A recorded consent (`accepted`, timestamp, version) for every account; a gate that sends any account without one, **or with one older than 1.6**, to the consent screen ([`circles.md`](circles.md) §13). Hosted Privacy Notice and delete-account page, published as final: **1.6 in the repo** on `feature/safety-tab` (the band's copy of the contacts, the picker), **1.5 on the live site** (Circles, roles, the stored photo link, the band's reports deleted with the account) until Jul deploys Hosting. No analytics. |
| **Track tab** (default) | **One band at a time, its latest signal first** ([`circles.md`](circles.md) §10). A pill at the top picks the band: "My band" (the band the account wears), then each Circle it guards, plus Join a Circle, New Circle (wearers only) and Manage (one per Circle owned, on My band). The status card is gone (7 Dec): the **signal stub** over the map (the old "Last check-in" pill) shows the band's latest check-in or alert in its colour with how long ago, or "Join Circle" with no band; a tap puts the band's face on the map at that alert's place and opens its bubble, with View incident for a panic. Then the emergency-contact prompt for a wearer with none, and a draggable sheet with the Circle's members, the newest three alerts and "See all". **The map is always shown (since 7 Dec), a MapTiler map (five layers, dark map in dark mode, choice remembered), and since 11 Dec (`feature/track-always-pin`, notice 1.7) so is the band's face** (the wearer's Google photo or initials) at its last known position, however old: red while a panic is unacknowledged, amber with a check badge and "Acknowledged · Last seen" once a guardian acknowledges it (until it is resolved, or 24 hours after the panic), grey, dashed and faded with "Last seen" once 30 minutes old, nothing (and "No location yet" on the stub) for a band that never sent coordinates. The pins for the newest ten panics, check-ins and low-battery alerts still show only during a panic or a tracking session (under 30 minutes old). A re-centre button. Since 24 Nov the map keeps its camera across a tab switch and a theme change and holds a tile cache sized to the phone ([`map-performance.md`](map-performance.md)). |
| **Alerts** | Alert history (pushed screen, for the band Track shows): latest alert card plus the list by day, colour-coded by type (panic, check-in, low battery, unknown), with place names instead of coordinates (Android Geocoder), battery level and "5 min ago" times. Tracking updates are hidden from lists. A panic row opens the **Incident view**: the panic on a map with the tracking updates after it drawn as a path, plus its time, place, latest battery and update count; check-in and low-battery rows show their place as text only. Every panic has a **status chip** (Active / Acknowledged / Resolved), stored on `incidentStatus/{band}/{seq}` and changeable by the band's owner and its guardians. **Clear history was removed** on this branch. |
| **Notifications** | The bell opens an inbox of the shown band's alerts by day. Opt-in **alert notifications** (Settings): a foreground service keeps one listener per band Track offers (the own band and every guarded Circle's) and posts each new alert as a system notification. A guarded band's alert names its Circle in the private text only; panic silent for the wearer's discretion; nothing identifying on the lock screen. A tap opens Alert history **on the band that alerted** ([`circles.md`](circles.md) §11); a guarded band's panic opens Track on that band, and while the app is open a guarded band's new panic takes the guardian there by itself (panic auto-navigation, [`notifications.md`](notifications.md) §14, `feature/panic-autonav`, 2026-12-12). |
| **Circles** (rebuilt on this branch) | A Circle belongs to one wearer and that wearer's band. The wearer pairs a band (first account to claim an id owns it) and creates the Circle; others join as guardians with an **8-character invite code** (`XXXX-XXXX`, 24 hours) or a `/join` link. Guardians see the band on Track, its alerts and its notifications; members see each other's name and Google photo. Circle management: rename, share or regenerate the code, remove a member; the owner deletes the Circle, a guardian leaves. A wearer may own several Circles for one band (New Circle on Track); two people who look out for each other need a Circle each. A removed member loses the band, its alerts and its map at once. Design, rollout and the two-phone test: [`circles.md`](circles.md); rules: [`database-rules.md`](database-rules.md) §12. They replace the 3 Dec Circles and the 10 Nov watchers. |
| **Safety tab** (Contacts until 5 Dec) | Emergency contacts, **at most three** ("n of 3"): Pick from contacts (the system picker, no permission) or Type a number, one editor showing the stored `+639` form; edit (tap a card), delete (trash or hold). A contact the band will not text (not a Philippine mobile, a repeat, past the third) says why. Every change also writes the band's copy, `devices/{band}/contacts`, in the same update. "Not on a band yet" when the account wears none. No minimum: offered (skippable) at the end of a wearer's onboarding, with the same buttons; a wearer with none sees a dismissible prompt on Track. Search, relationship, the Emergency star and the guardian card were removed on 9 Dec. |
| **Device tab** (was Profile) | A compact header (photo or initials, name, email); the account's **own** band: "Reporting" or "Last seen 5 min ago", battery (orange at 20%), last alert with time and place name, last known position as a place name ("On the move" while tracking); the connected account (sign-in method, email verification, "Emergency contacts: N, M starred" opening Safety); "Pair a band", which opens onboarding's pair step. No band means Unpaired: there is no shared demo band any more. **Known limitation:** while Track shows a guarded band, the band card keeps its last values until Track is back on "My band". At the top, a **band viewer**: the band on a turntable to drag round, **showing a still placeholder** until the frames exist (§3, item 14). [`device-tab.md`](device-tab.md), [`band-viewer.md`](band-viewer.md). |
| **Settings** | Account information (details, verification status, Delete account), Alert notifications, Display (Light/Dark/System), About (version, Privacy Notice), Changelog, Log Out. |
| **Mock sender** (debug builds only) | Plays the band with its one button: hold 1.5 s = panic (then tracking every 5 s for 30 min), double-press = check-in, two taps during a panic = cancel (sends a check-in, which stops the primary guardians' alarm; a 5 s hold until 2026-12-17). A battery slider sets the level reported and sends a low-battery alert at 20%. It signs in as its **own anonymous band** and writes only to that id; an account pairs it with onboarding's "Use this phone's mock band". It is one screen of the app, at **Settings → Mock Sender**, so the phone that plays the band needs a signed-in, consented account ([`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §1 and §2). |

### Requirements coverage

| FR | Requirement | State |
|---|---|---|
| FR-01 | Auth (email/password, Google) | Google sign-in **done**. Email/password sign-in was **removed** on 5 Dec ([`auth.md`](auth.md)). |
| FR-02 | Real-time location and incident status | Location **done**, on the map during a panic or tracking session (the map is empty otherwise). Incident status: the **Incident view** shows a panic, its path since, how many tracking updates and how recent the last one is, and a status chip (Active / Acknowledged / Resolved) on `incidentStatus/{band}/{seq}`, writable by the band's owner and its Circle's guardians (on this branch's rules). |
| FR-03 | Panic detected within 1 s | **Firmware.** Not started. |
| FR-04 | GPS fix within 5–10 s | **Firmware.** Not started. |
| FR-05 | Automated SMS with a Google Maps link | **App side done** on `feature/safety-tab`: the band's copy of the contacts (`devices/{band}/contacts`) and the message spec ([`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §10); the Mock Sender shows the text it would send. **The band sends it**, over its own modem: the firmware has to. The phone never sends an SMS and `SEND_SMS` is not declared (§3, item 3). |
| FR-06 | Contact management | **Done.** |
| FR-07 | Real-time sync to Firebase | Payload contract (`SCHEMA.md` v1.0) and rules are done; the mock sender writes it; the firmware has to. |
| FR-08 | Incident history log | **Done** (Alert history, inbox). |
| FR-09 | Tracking every 60 s for 30 min after an alert | The app moves the marker on each `TRACKING_UPDATE`, and the **Incident view** draws the updates after a panic (30 min, by `sequenceId`) as a path. They stay hidden from every list. The firmware has to send them. |
| FR-10 | Discreet double-press check-in, no SMS | **Done** in the app (signal stub, history). Firmware has to send it. |
| FR-11 | Low-battery alert at 20% | **Done** in the app (alert type, orange battery icon, notification). Firmware has to send it. |

**In short:** the app side of nearly every requirement is built. What is
missing is the band, proof that an account owns the band it claims, and rules
that are safe once `devices/` holds more than the demo band (§3).

---

## 2. Constraints any new idea has to live within

These are hard rules, from CLAUDE.md and from decisions already taken.

- **No server code.** Spark plan: no Cloud Functions, no Admin SDK, no FCM
  sending. Anything that needs a trusted server (typed reset codes, push to
  phones, custom tokens) is out unless the plan changes, which costs money.
- **One shared demo band, plus claimed bands.** An account wears the band it
  claimed (by id, no proof yet), else `devices/guardband-001`
  (`DeviceConstants.DEFAULT_DEVICE_ID`). `guardband-001` stays open to anyone;
  since 3 Dec the rules in the repo limit reads of other ids to the band
  itself, an account listing it, or that owner's watchers and Circle members
  (see the header for the hole in this).
- **The app never writes to `devices/`.** Only the band (or the mock sender)
  does. **Broken twice in November**, both open: Clear history (refused by
  the rules) and the status chip (`devices/{id}/status`, world-writable).
  Adding a write is a design decision with rules work, not a precedent.
- **One rules file.** `RTDBS-RULES.md`, stripped, is the ruleset. A second
  copy (`RTDBS-RULES-CONSOLE.json`) exists; the two matched, comments aside,
  on 2026-12-05. Delete or generate it, so they cannot drift again.
- **No phone-location permission in the release app, ever.** The band's GPS
  is the location. (Only the debug mock sender asks.)
- **Release permissions are fixed at eight**: seven approved by James on
  2026-10-27, and `CAMERA` for scanning the band's QR code (2026-12-16,
  device-pairing.md §11). Any new one (`SEND_SMS`, boot receiver, wake lock, full-screen
  intents, battery-optimisation exemption) needs his approval first.
- **The Privacy Notice states only what the code does.** Collecting a new kind
  of data, sending data to a new third party, or adding analytics means
  changing the hosted notice and bumping `CONSENT_VERSION` in the same commit.
- **Contacts are only for the band to text.** Storing non-emergency contacts
  needs a stated purpose and a notice change first.
- **Nothing logs PII**: no uid, email, token, phone number, contact name,
  coordinate or place name.
- **Architecture is fixed:** MVVM, one host Activity with Fragment tabs, no
  Navigation Component, `findViewById`, Firebase only inside repositories.
  compileSdk 34; some libraries are pinned because newer ones need 35.
- **Design belongs to Jul** (Figma). The agent builds layout skeletons and
  plumbing and marks visual choices `DESIGN: Jul`.
- **Maps:** MapTiler's Free plan, non-commercial, pauses at its monthly cap.
  No bulk downloading or offline regions.

---

## 3. What could come next

### Next steps (2026-12-05)

In this order. Each step names who decides. 11 Nov's step A (demo band back,
claim your own band) merged on 24 Nov.

**A. Circle rules: publish, then finish (Jul and jspdavis).** Fixed in the
files on 5 Dec, **not published** ([`database-rules.md`](database-rules.md)
§11, with the emulator cases): reading a band by listing its id, joining a
Circle with a self-made invite, and adding someone to a Circle without them.
Still open:

- **Proof of a claim** (pairing stage 2): `device_owners` is first come, first
  served. *Direction:* a one-time code from the band, checked by a rule.
- **Removed members** can rejoin with the code they saw until it expires.
  *Direction:* `removeMember` also regenerates the code (app change).
- **Watchers:** also fixed in the files (§11). Publishing needs every phone on
  a build from 5 Dec or later, or redeeming a code fails. The Privacy Notice
  still describes the gap in two places; update it when the rules are live
  (James, step B).

**B. Privacy Notice and `CONSENT_VERSION` (James).** Not covered: Circles; what
members see of each other (name, photo, band id, alerts and locations); invite
codes; the Google photo link now stored at `users/{uid}/photoUrl`; what Delete
account leaves. Notice and version change in the same commit, then deploy
Hosting. Until then the app does something the notice does not say (§2).

**C. Delete account must clean up Circles (jspdavis).** `markDeletionPending`
replaces `users/{uid}` only. Left behind: `circles/{id}/members/{uid}` (and an
owner who cannot hand over), `user_circles/{uid}`, `user_peers` in both
directions, that account's `circle_invites`, `device_owners` rows,
`wearer_watchers` and `watcher_wearers`. It has to run before the Auth user is
deleted, like step 2 of the deletion (CLAUDE.md "Account deletion"), and be
safe to retry. Related, also from reading the code: `user_peers` holds one
Circle id per pair, so two people sharing two Circles may lose access to each
other when they leave the one it names.

**D. Record what is live (Jul).** Copy the live rules out of the Console and
note the publish date, or "not published", in
[`database-rules.md`](database-rules.md). Circles and claimed-band reads depend
on these rules.

**E. Still owed from November.**
- *Clear history:* the rules refuse it; remove the button.
- *Incident status:* `devices/{id}/status` is world-writable and temporary.
- *The inbox:* back to `DEFAULT_HISTORY_WINDOW`.
  ([`alert-data.md`](alert-data.md) §13.)
- *Watchers:* there are still no screens to remove a watcher or stop watching.

**F. Document Circles and decide how it fits.** CLAUDE.md "Circles" now says how
they work (5 Dec). Still wanted: a doc for the data model, rules and screens; whether Circles replaces the 10 Nov watchers or sits beside them
(two invite systems today); and whether viewing a Circle should change which
band the alert screens show, as it does now (CLAUDE.md "Circles").

**G. Team process (everyone).** The 3 Dec commit went straight to `mvvm-main`
with no Changelog entry (added 5 Dec), no doc and no publish record. Before
pushing: tests pass, a Changelog entry for the day, the affected doc updated,
any rules change recorded in [`database-rules.md`](database-rules.md), no
`.idea/` files, and `main` fast-forwarded after.

### Candidate directions

Ordered roughly by how much they unlock. None of this is decided; each item
says what it depends on and what it would touch.

### Unlocks the most

1. **Device pairing. Started 2026-11-02; the plan is
   [`device-pairing.md`](device-pairing.md).** Link bands to accounts instead
   of the hard-coded id, many-to-many: anyone can wear a band and watch
   friends' at once, and Track gets a My band / friend / All selector. The
   goal is closing the world writes on `devices/`, then reads; it is also
   what SMS (FR-05) waits on.
   - Decided: each band is a Firebase **anonymous** user whose uid is its
     device id; the wearer claims it with a one-time code printed on the
     **Serial Monitor**; the wearer invites watchers.
   - **Step 1 is built:** `BandRepository` (the account's bands; every
     account still wears `guardband-001`), `BandSelection`, and a
     `WatchedBandAlertRepository` that follows them, with `AlertError.NoBand`.
     No visible change.
   - **Step 2 is built:** the prototype firmware and the mock sender sign in
     as anonymous users and write with `?auth=` (still to `guardband-001` by
     default); the firmware checks certificates (`gts_roots.h`);
     `RTDBS-RULES.md` closes writes on every band id but `guardband-001`
     (emulator-tested, published 2026-11-04). Waits on Anonymous sign-in in
     the Console. Next: claiming a band over Serial (step 3).
   - **Watchers and a switcher were built on 10 Nov (jspdavis), ahead of the
     claim and per account rather than per band:** invite codes, a Track
     switcher, `FirebaseBandRepository`. See "Next steps" E above and
     [`device-pairing.md`](device-pairing.md) §9.
   - **Circles were built on 3 Dec (jspdavis):** group watching, with its own
     invite codes and `device_owners`. See "Next steps" A to F.
2. **Roles: wearer and guardian.** Today the signed-in user is implicitly the
   wearer (their face is on the marker) and also the watcher. A guardian
   watching someone else's band needs sharing or invites on top of pairing.
   `TrackViewModel.markerFace()` is already the one place that decides whose
   face is shown. **Roles stay fluid (decided 2026-11-02):** one person can
   watch someone and wear a band at the same time, so there is no stored
   GUARDIAN/DEPENDENT and no per-role dashboard. A roles build (`e97e15b`)
   was rolled back: everyone has the three tabs, sign-up has no role picker,
   and its Assigned Guardian card is now the top of the Contacts tab (the
   first starred contact, with Call). Who watches whom should come from
   pairing and sharing, not from a label on the account. Since 10 Nov it
   comes from invite codes between accounts (item 1).
3. **Panic SMS (FR-05). The band sends it (2026-12-09).** The 2 Nov
   direction (the wearer's phone sends the text) was dropped with the Safety
   tab: the owner's app keeps a copy of up to three contacts on the band
   (`devices/{band}/contacts`), and the band texts them from its cached copy
   over its own modem, offline too. The phone never sends an SMS, and
   `SEND_SMS` stays out of the manifest; the parked `SmsPanicSender` was
   deleted on 2026-12-10. The message and how the band reads its copy are the
   firmware spec in [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md)
   §10.

### App-only, buildable now

4. **Incident status: acknowledge or resolve. Built 2026-11-10
   (jspdavis), on temporary storage.** A guardian marks a panic Acknowledged
   or Resolved, so other guardians (and the history) know. Chips on `PANIC`
   alerts only; stored at `devices/{id}/status/{sequenceId}` with
   `updateStatus` (10 s timeout; failures toast). No uid is stored
   (`updatedBy` removed), so no `CONSENT_VERSION` bump was needed. **Still
   open:** the node is world-writable and in the band's tree; Resolved does
   not end an incident; the payload's own `status` field is a second source
   nobody writes. §4 "Parked code"; [`alert-data.md`](alert-data.md) §13.

5. **A demo mode / demo script.** The project is presented without hardware.
   A scripted mock-sender run (panic → tracking → check-in → low
   battery) would make demos reliable.
   - **Folding the harness into the app proper was assessed on 2026-11-27.**
     Three readings, very different costs. **One app, one icon, still
     debug-only: done** (`af7567e`, 28 Nov) - a Settings row with a back arrow, and the launcher
     icon deleted (James's call; [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md)
     §1). **The cost of deleting it is a demo-day one:** the icon let a phone
     play the band with no account, and the sender now sits behind login, the
     verification gate and the consent gate, with `exported="false"` so
     `adb shell am start` cannot reach it either. Restoring the old route is
     one edit to the debug manifest (§1), and worth considering before the
     December demo if setting up a verified account per sender phone proves
     tedious. **In release builds: ~1 day of code behind four human
     gates**, so not
     app-only after all. Its GPS would put `ACCESS_FINE_LOCATION` in the
     release manifest, which breaks §2's "never", needs James past the seven
     approved permissions, and contradicts a highlighted card in the live
     notice ("The phone's own location is never used. The app asks for no
     location permission at all") - so notice, `CONSENT_VERSION` and a
     Hosting deploy, on top of the 1.3/1.4 drift in the header. *Ship it
     with the synthetic Cebu loop and none of that paragraph applies.* It
     would also make the app write to `devices/` (§2, and §3 step C's open
     items), and let a real user fire a panic that reaches watchers and,
     once the firmware texts, real contacts. **Rewriting it into MVVM: +2-3 days, and
     argued against** - CLAUDE.md tolerates the 704-line non-MVVM Activity
     and its `FirebaseProvider` import *because* the harness is throwaway,
     and it is meant to die when the firmware lands.

### Quality and hardening

6. **The phone-check backlog** (§4): most screens since 2026-10-13 have unit
   tests but no recorded device pass, including alert notifications (47
   cases), dark mode and the consent gate.
7. **UI and instrumented tests.** `ExampleInstrumentedTest` is still the
    template; nothing tests a screen, the `MapView` or the Firebase calls.
8. **Offline behaviour.** RTDB disk persistence is off, so a cold start
    offline shows nothing until the network returns.
9. **Localisation and accessibility.** All copy is English; ViewModel
    messages are Kotlin `MSG_*` constants, not resources, which makes
    translation harder. No accessibility pass has been done; the new check-in
    card may be read twice by TalkBack.

### Bigger ideas that need a decision first

10. **Safe zones / geofences**: alert when the band leaves an area. Needs the
    band's positions processed somewhere: on the phone through the
    foreground service (no server), and a notice change.
11. **Push notifications without the foreground service**: needs FCM
    sending, so Blaze or a server.
12. **A Play Store release**: rename `com.example.guardband` (cannot change
    after a first release; means re-registering the Firebase app and every
    fingerprint), a release keystore, and a paid MapTiler plan.
13. **Journeys ("walk me home").** The wearer starts a journey on the band
    before a trip they want watched; the guardian sees "On a journey since
    9:40 PM" and the route so far, quietly (no SMS, no alarm); the wearer ends
    it with "arrived", and tracking stops. Optionally an **overdue** warning
    when no "arrived" comes in time or the band goes silent: the part that
    makes it worth having, and the hardest without a server (the alert
    watch's foreground service could do it on the guardian's phone). Needs:
    new message types (journey start and end) agreed in `SCHEMA.md` with the
    firmware, a rules change (the rules accept only the four types today), a
    gesture the band's one button does not use yet, app screens (much like
    the Incident view), and a **Privacy Notice change and `CONSENT_VERSION`
    bump**, since the band would share location outside emergencies.
    Discussed 2026-10-27 and backlogged; nothing built.

### Waiting on design

14. **Band model and turntable frames** (waiting on Jul: design and
    modelling; the viewer is built, the model is not). The Device tab's band
    viewer plays a placeholder. Jul models the band in Blender from the
    concept image (charcoal gray composite strap, neon green perforated
    liner, brushed steel double-ring clasp, three round buttons with green
    LEDs, OLED strip) and renders 36 to 72 transparent WebP frames into the
    viewer's frame folder; no code change is needed. Decide first what the
    three round elements on the concept are: the concept labels them an
    HR/SpO2 sensor array, but the requirements and SCHEMA.md contain no
    heart-rate or blood-oxygen data, and showing one would imply collecting
    health data (Privacy Notice change and a CONSENT_VERSION bump).
    **Since 2026-12-14 (`feat/stitch-ui`, not merged) the Device tab shows
    Jehan's real-time .glb model** (`ModelBandView`, Filament) behind the
    same BandViewer interface, the dependency and manifest checks done; the
    turntable is its fallback, and the sensor question above applies to the
    model too ([`band-viewer.md`](band-viewer.md) §9).
    - The folder is `app/src/main/assets/band_turntable/`, files
      `band_turn_000.webp` onwards; the spec (direction of turn, size,
      transparency) is [`band-viewer.md`](band-viewer.md) §2.

### Decided, not built

15. **Replaced on 2026-12-05 (`fix/ui-fixes`): the pill shows only a name,
    with no dot, words or member count.** The old plan, for history:
    **The switcher pill loses its words (decided 2026-11-27).** Track's
    wearer switcher drops **Safe / Panic Alert / Offline**, and the dot alone
    carries the status - green reporting, grey not reporting, red panic - so
    the pill reads `● My Band ▾` and the divider goes with the text it
    separated. Two reasons: length (the pill is `wrap_content` between the
    gear and the bell, and the wearer's name is already capped at 130 dp and
    ellipsized), and honesty ("Safe" asserts something a timestamp cannot
    support, and an idle band reads "Offline" most of the day because FR-09
    tracking is post-alert only). It supersedes the earlier proposal to
    reword the three to "Reporting" / "Last seen 2 h ago".
    - **No data and no rules change.** `TrackUiState.currentWearerStatus` and
      its three rules stay exactly as they are.
    - The three strings stay too, re-pointed at the dot's
      `contentDescription`, which it has none of today; and a panic also
      tints the card's stroke, because red and green are the colour-blind
      pair and an 8 dp circle's hue cannot be the only signal.
    - **The cost:** Track no longer states a duration. The Device tab
      ("Last seen 5 min ago") and the signal stub still do.
    - Scope when it is built, and the still-open "Panic Alert outlives a
      Resolved panic": [`device-pairing.md`](device-pairing.md) §10.

---

## 4. Backlog

### Waiting on a person

| | Who | Notes |
|---|---|---|
| **Rules: record what is live, then close the watcher gap** | Jul | A+ with band identity was published 2026-11-04 ([`database-rules.md`](database-rules.md) §9). On 10 Nov `5f0b254` added watcher rules to `RTDBS-RULES.md` and a second copy, `RTDBS-RULES-CONSOLE.json`, which differed then; no publish was recorded. On 3 Dec `74bf7dc` added the Circle rules to both files; no publish recorded. §3 "Next steps" A, D and E; [`database-rules.md`](database-rules.md) §10. `devices/{id}/status` is now used by the status chips; `command` still by nothing (ask the firmware teammate before deleting it). |
| **Privacy Notice for Circles, and deploy** | James | 1.4 covers watchers and band claims, not Circles or the stored photo link, and no deploy of it is recorded. §3 "Next steps" B. |
| **MapTiler key** | Jul | A dedicated key restricted by **Allowed user-agent header** to `GuardBand/1.0 (+https://github.com/jspdavis/GuardBand)` (`OsmdroidConfig.USER_AGENT`), shared privately, in each `local.properties` as `MAPTILER_API_KEY`. Without it Track says "Map unavailable" - and a key that is present but *invalid* shows a grey map with no such message, which is what happened before 2026-11-27. The key was in place and tiles were drawing on 2026-11-27. [`osmdroid.md`](osmdroid.md) §4.4. |
| **The Privacy Notice still says "Profile tab"** | James | Its Google profile picture row says the picture shows "on the Profile tab and on the map". It is now the Device tab. Nothing about the data changed, so it is a wording fix for a human to make (and decide whether it needs a version bump); the agent was told not to edit the hosted notice. |
| **Ask MapTiler about the collapsing credit** | Jul | Before any public demo. The ⓘ collapse follows OSMF's guidelines, not a MapTiler statement. [`osmdroid.md`](osmdroid.md) §4.6. |
| **Design pass on the placeholders** | Jul | The dark palette (`values-night/colors.xml`), the low-battery icon (triangle or battery), everything marked `DESIGN: Jul` (94 places: 4 for the alert pins and their label, 6 for the Incident view and the face's bubble), and two older theme changes to confirm with Jehan: 28 dp outlined-button corners, 24 dp sign-up top padding. |
| **Check the old `Guardband-MVVM` copy** | Jehan | The stray gitlink (to `9448b3c`, which exists only on her machine) was removed from the repo on 2 Nov (`1132d70`). Still to do: check nothing is stranded in that inner copy on her machine ([`guardband-mvvm-folder.md`](guardband-mvvm-folder.md)). |
| **Each teammate's fingerprints** | each developer | Debug **SHA-1** in the Firebase Console (else Google sign-in fails on their build, now reported as "not set up for this build" rather than a missing account); debug **SHA-256** in `hosting/public/.well-known/assetlinks.json` and Hosting redeployed (else reset and verification links open the browser). Four SHA-256s are live (James's and three teammates'). Release keystore's before any signed build. |
| **Band model and turntable frames** | Jul (design and modelling) | The Device tab's band viewer plays a placeholder. Jul models the band in Blender from the concept image (charcoal gray composite strap, neon green perforated liner, brushed steel double-ring clasp, three round buttons with green LEDs, OLED strip) and renders 36 to 72 transparent WebP frames into the viewer's frame folder; no code change is needed. Decide first what the three round elements on the concept are: the concept labels them an HR/SpO2 sensor array, but the requirements and SCHEMA.md contain no heart-rate or blood-oxygen data, and showing one would imply collecting health data (Privacy Notice change and a CONSENT_VERSION bump). Folder and frame spec: [`band-viewer.md`](band-viewer.md) §2 and §3. Frames not started. **A real-time .glb model exists since 2026-12-14** (Jehan, `feat/stitch-ui`, not merged; [`band-viewer.md`](band-viewer.md) §9), so the frames are now only the fallback. |
| **Band firmware** | firmware teammate | Write exactly `SCHEMA.md`'s payload: `history/{sequenceId}` first, then `latest`; a double-press within 2 s is a `CHECKIN` (FR-10); a **1.5 s hold is a `PANIC`**, fired while still held; during a panic a **5 s hold cancels** it (stops tracking, sends a `CHECKIN`), and a check-in alone does not; tracking every 60 s for 30 min after an alert (FR-09); low battery at 20% (FR-11). The Mock Sender copies these gestures (`BandButtonDecoder`): change both together. **Started (2026-10-28):** the Wi-Fi prototype in [`../firmware/`](../README.md#band-firmware-prototype) does all of this (tracking at the Mock Sender's 5 s demo pace), except that since 2026-12-17 it cancels a panic with two taps within 2 s instead of the 5 s hold (a double tap during a panic is the cancel, not a check-in), with the laptop standing in for the GPS and battery. Since 2 Nov it signs in as its own band (anonymous auth, `?auth=`) and checks certificates. On 2026-12-16 it moved to the new circuit (one LED, the NEO-6M wired in, an OLED showing the pairing QR code; `feature/band-pairing-qr`, [`device-pairing.md`](device-pairing.md) §11) and began feeding the live incident page during a panic (`feature/band-live-tracking`, [`web-share.md`](web-share.md) §15). Still to do: the Air780E (4G and SMS, FR-05: read `devices/{band}/contacts` and text it as [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §10 specifies; it needs its own 3.8-4.2 V supply) and a real battery reading. |

### Phone checks

Built and unit-tested, never recorded on a phone. The developer tests on
their own phone each session, so this is a reference list, not a queue.
[`team-checklist.md`](team-checklist.md) "Phone checks" has the current
list; the step-by-step checklists live in each doc:

- **Done on a phone, 2026-11-28:** the Mock Sender's new route - Settings'
  row appears on a debug build, opens the harness, and its back arrow
  returns to Settings. Still unrecorded: that a **release** build shows no
  row (needs a release install), and a full send from the new route.
- Circles (3 Dec): create, join, expired and wrong code, rename, regenerate,
  remove a member, leave as admin and as last member, member markers and re-centre
  framing everyone, two shared Circles then leaving one, dark mode. Needs two accounts and
  the rules published.
- 5 and 10 Nov changes: day headings by date; the
  status chips (all three places they show, and a second phone seeing the
  change); Connect (share, redeem, expired, your own code, wrong code); the
  switcher ("You", a friend, the "Now watching" switch on first load).
  [`incident-view.md`](incident-view.md) §6, [`device-pairing.md`](device-pairing.md) §9.
- 22–27 Oct changes: Contacts (search, chips, star, tap to edit, hold to
  delete, the new dialog), the inbox, the re-centre button, the five map
  layers and their persistence, the check-in card, Change password in Account
  information, no stale Google photo after switching accounts.
- Dark mode, every screen.
- Alert notifications: [`notifications-test-cases.md`](notifications-test-cases.md) (47 cases).
- Alert rows and place names: [`alert-data.md`](alert-data.md) §12.
- Map, face marker, credits and logo links: [`osmdroid.md`](osmdroid.md) §5.4 and §8.
- Map loading, state and incremental updates (24 Nov, merged 27 Nov):
  [`osmdroid.md`](osmdroid.md) §8, "Loading, state and incremental updates";
  the reasoning is in [`map-performance.md`](map-performance.md).
  **Partly walked on 2026-11-27** with the MapTiler key in place; the items
  that need a band on the move (the Mock Sender walk and the incident path's
  shape) are still outstanding, as is
  `adb shell du -sh /data/data/com.example.guardband/cache/osmdroid` to see
  the new cache budget hold.
- Alert pins on Track (27 Oct): [`osmdroid.md`](osmdroid.md) §8, "Alert pins".
- Incident view, its four ways in and the panic-pin rule (27 Oct): [`incident-view.md`](incident-view.md) §5.
- Band viewer (28 Oct): the placeholder now; drag, fling, auto-turn, scrolling, TalkBack and "remove animations" once frames exist: [`band-viewer.md`](band-viewer.md) §8.
- Device tab (27 Oct): status chip, battery, last alert and position, contacts count and tap-through, Settings' row, both account kinds, dark mode, no band data: [`device-tab.md`](device-tab.md) §8.
- Settings, About, Display, Alert notifications screens.
- The older pass since 13 Oct: [`mvvm-main-cleanup-checklist.md`](mvvm-main-cleanup-checklist.md)
  section A, the consent gate ([`privacy-and-consent.md`](privacy-and-consent.md) §6
  steps 9–16), a pending deletion resuming (set
  `users/{uid}/deletion_pending: true` on a throwaway account in the Console),
  the mock sender's GPS on a second phone (allow and refuse).
- Never done: confirm RTDB traffic stops after Log Out. Backgrounding alone
  does not stop the alerts listener, by design ([`alert-data.md`](alert-data.md) §9).

### Engineering, roughly in order

| | Notes |
|---|---|
| **Close `devices/`** | `guardband-001` is still open; other ids depend on §3 "Next steps" A. Needs pairing (§3, item 1; [`device-pairing.md`](device-pairing.md) steps 2 and 6). Close it before any public demo. |
| **Rename `applicationId` off `com.example.*`** | Only if publishing (§3, item 12). |
| **Device tab avatar is slow to come back** | Reported 2026-10-28. The square-corner bug is fixed (the avatar is a plain `ImageView` clipped to a circle outline in `ui/avatar/AvatarImage`, no longer a `ShapeableImageView`), and the avatar is now shaped properly. But after the Fragment or Activity is destroyed and rebuilt (checked by switching display modes) the Google photo takes a while to reappear, showing the initials meanwhile. **Not investigated.** Leads, unverified: `AvatarImage.show` puts the icon back first and Coil only checks its memory cache once the view has been measured, and the cache key includes the size and the circle-crop transformation; a key that misses means a disk read and a decode. Check whether the photo comes from Coil's memory cache on a recreate before changing anything. The contact rows' avatars (`item_contact.xml`) are still `ShapeableImageView`s and could show square corners after a theme switch the same way. |
| **No re-consent flow** | Accounts keep the version they agreed to. Building one means deciding what happens to an account that declines. `ConsentGate.needsConsent` is where a version rule would go. |
| **Server-side enforcement of verification** | Only if ever wanted. A rule requiring `auth.token.email_verified` on `users/$uid` would fail every sign-up, because the profile is written before the email can be opened. |
| **Sweep finished deletions' markers** | Optional. Each completed Delete account leaves `users/{uid}: { deletion_pending: true }` under a uid no account owns. A human can delete them from the Console. |
| **A Terms page** | Only if the course needs one: a hosted `/terms`, `HostedPages.terms`, and a `CONSENT_VERSION` bump. |
| **Idea only: let guardians invite** | Backlog idea (James, 2026-12-07), **not to be built yet**. Today only a Circle's owner creates, regenerates, revokes or shares a code (the rules refuse anyone else; Manage Circle shows the invite card to the owner only; database-rules.md §12). A per-Circle "allow members to invite" setting would need a rule change (the `invites` write and `activeInvite` check `ownerUid`), a stored flag on the Circle, a decision on who may revoke, and the owner's consent to strangers of strangers joining. |

### Parked code

In the tree with no caller, kept on purpose so it can be reused. Both came in
with `e97e15b` and were parked on 2026-11-02. Nothing here runs; revive it
only through the decision it waits on, and fix what is listed first.

**Alert status** (Active, Acknowledged, Resolved; §3 item 4). **No longer
parked: wired up on 2026-11-10 (`5f0b254`).** Of the list that stood here:
- **Fixed:** no uid stored (`updatedBy` removed); chips on panics only;
  failures shown, with a 10 s timeout on the write; `observeStatuses` wired
  into `AlertViewModel`, `IncidentViewModel` and `NotificationsViewModel`,
  with tests.
- **Still open:** stored on `devices/{id}/status`, the old LED node, which is
  world-writable (anyone can resolve a panic) and in the band's tree, which
  the main app is not meant to write; two sources (the parser still reads a
  `status` from the history payload, which nothing writes); `SCHEMA.md` and
  `RTDBS-RULES.md` do not describe the `status/{seq}` shape (the rules only
  validate the old `led`, `online`, `lastUpdate`); who may change it should
  come from pairing; Resolved does not end an incident.
  [`alert-data.md`](alert-data.md) §13.
- `FakeAlertRepository`'s status helpers are now used by the tests.


### Small cleanups

- `ic_edit` (the contact pencil) is now hidden in `item_contact.xml` since tap
  to edit; delete the button and its binding if it stays unused.
- The mock sender's launcher icon was removed on 28 Nov; `mock_sender_label`
  is now only the activity's recents label and its on-screen title.
- Refresh this file after each merge: the header's hashes and test count,
  §1's tables and §4.
- §1 to §4 still describe the product as of `feature/circles-roles` in
  places (several named Circles, Manage Circle, the create step). The
  header, [`circles.md`](circles.md) §17 and CLAUDE.md's "Single Circle"
  are current; bring §1 to §4 in line when this branch merges.

---

## 5. Done, by date

The full, user-facing record is `Changelog.entries`
(`app/src/main/java/com/example/guardband/ui/changelog/Changelog.kt`), shown
in the app under Settings → Changelog. Headlines:

- **2026-12-10 (`feature/single-circle`, to `132efd2`, pushed for team
  testing, not merged):** one Circle per band (Batch A); phone numbers,
  primary guardians and the Safety tab as the Circle's home (Batch B); the
  panic alarm, Acknowledge and the status writer (Batch C1); a debug Test
  alarm; docs. Device-tested by James the same day. No Changelog entry
  until it merges into `mvvm-main`.
- **2026-12-09 .. 10 (`feature/safety-tab`, to `5494f46`):** the Safety
  tab's three contacts, the picker, the band's copy and notice 1.6 (see the
  header).
- **2026-12-06 .. 07 (`feature/circles-roles`, merged into `mvvm-main`
  2026-12-07):** Circles and roles; the notes that stood in this file's
  header then are kept below, under "Notes kept from earlier headers".

- **2026-12-05 (`5a4d8a4`, Changelog `0a2871d`, not pushed):** the switcher pill
  shows only the Circle or person viewed, lines up with the gear and bell and
  opens a drop-down instead of a bottom sheet; the "fit all" map button is gone;
  "My Band" reads "You"; the Contacts tab and heading are renamed **Safety**,
  with a shield icon. Class, layout and tag names still say "contacts".
- **2026-12-03 (jspdavis, `74bf7dc`):** Circle Monitoring (see §1) and a
  profile monitoring fix: the Google photo link is stored at
  `users/{uid}/photoUrl` so watched wearers and members show their picture, and
  a name or photo that cannot be read no longer fails the wearer lookup.
  Claiming a band now records `device_owners/{deviceId}`, and the rules limit
  reads of non-demo bands. Pushed straight to `mvvm-main`; Changelog entry
  added on 5 Dec. Open problems: the header.
- **2026-11-28 (`af7567e`, Changelog `00f1706`):** the Mock Sender became a
  screen of the app - Track → gear → Settings → **Mock Sender**, the last
  row, with a back arrow. Its separate launcher icon was deleted, so a debug
  install puts one icon on the phone; `utils/MockSenderLink` holds the one
  implicit action the row sends, because `app/src/main` cannot name a class in
  `app/src/debug`, and the row is `GONE` unless `BuildConfig.DEBUG`. Decided
  and built on 27 Nov; the commit crossed midnight, which is why the code
  comments and CLAUDE.md say 27 Nov and the Changelog says 28. **The cost is
  in the header's open items:** the icon let a phone play the band with no
  account. Pushed straight to `mvvm-main` with no feature branch. Assessment
  of the two bigger readings of "merge the harness in" (release builds; an
  MVVM rewrite) is in §3 item 5.

- **2026-11-27 (`1a90c6b`):** the switcher-pill decision recorded in
  [`device-pairing.md`](device-pairing.md) §10 - the dot carries the status
  and the three words come off. Documented only, nothing built (§3 item 15).
  Docs-only, so no Changelog entry, as with `3289759`.
- **2026-11-24, merged to `mvvm-main` on 2026-11-27 (`7db4a98`, merge
  `0136eb6`):** a map performance pass, audited before anything was changed -
  [`map-performance.md`](map-performance.md) records the eight things that
  looked slow and were already right, so they are not "fixed" later. The
  camera survives a tab switch and a theme change; the marker, the pins and
  the adapters redraw only for a change (one new alert touches one pin); an
  RTDB emission that says nothing new is dropped; the incident path is thinned
  by Douglas-Peucker at 5 m for drawing only; osmdroid's 600 MB tile cache
  becomes 16-64 MB of the free space, with a smaller memory buffer on low-RAM
  phones and a refusal for an image that is not a plausible tile. No
  dependency, no layout and no feature changed. The branch's Changelog entry
  for the day is `c4e798a`, which was its tip; `feature/map-performance` was
  merged `--no-ff` and then deleted, local and remote.
- **2026-11-18 .. 11-24 (`4717692`, `677cdb3`, `add3370`):** the demo band is
  back by default and a band can be claimed by its id (pairing stage 1, no
  proof yet); Privacy Notice 1.4 and `CONSENT_VERSION` `"1.4"` cover the claim
  and the 10 Nov connected accounts (**the hosted page is still 1.3** - see
  the header); Google sign-in reports the real cause of a failure instead of
  blaming the device.
- **2026-11-10 (jspdavis, `5f0b254`):** connected accounts: Device → Pair a band opens Connect (share or redeem a 6-character invite code, one hour); a wearer switcher on Track (My Band or a connected wearer, Safe / Panic Alert / Offline); `FirebaseBandRepository` and `BandSelectionStore` wired; panic status chips (Active / Acknowledged / Resolved) in Alert history, the Incident view, Track's sheet and the inbox; watcher rules in `RTDBS-RULES.md` plus `RTDBS-RULES-CONSOLE.json`. Left the app on an empty band by default (§3).
- **2026-11-05 (Jehan, `653f29f`):** Alert history and the inbox grouped by date again (Today, Yesterday, each date); Alert history's 50 cap removed; the inbox reads the whole history; a Clear history button (refused by the rules).
- **2026-11-04 / 11-02:** pairing steps 1 and 2 (bands sign in as anonymous users; rules close writes on any band id but `guardband-001`, published 4 Nov); roles rolled back; panic SMS and alert status parked; new Track and Contacts icons; the stray gitlink removed.
- **2026-10-28:** a band viewer at the top of the Device tab (a turntable of rendered frames behind a `BandViewer` interface; a still placeholder until Jul's frames exist); the Device tab's avatar kept round through a theme switch, its text a size smaller; Contacts' filter chips in brand green (white in dark mode); Settings' Device information row removed.
- **2026-10-27:** the Device tab replaces Profile (band status, battery, last alert, connected account, pairing placeholder; Settings' Device information opens it), the Mock Sender plays the band (one button: hold = panic + tracking, double-press = check-in, 5 s hold = cancel; battery slider), the Incident view (a panic and its tracking path, from four places), alert pins on the Track map (panics keep their spot), map layers (five, remembered), re-centre button replaces the
  Google Maps hand-off (notice 1.3), check-in card, alert cards restyled,
  contacts tap to edit / hold to delete and one contact dialog, Change
  password moved into Account information, Coil cache cleared on sign-out,
  MapTiler logo without a chip, release manifest approved, lint clean.
- **2026-10-26:** Privacy Notice 1.2 and the delete-account page published
  as final; a hanging sign-up test fixed; the map-type picker layout.
- **2026-10-21..25:** real Notifications inbox, double-press check-in on the
  mock sender, Change password, Contacts redesign (search, chips, Emergency
  star, no upper limit), dark-mode button fixes.
- **2026-10-20:** place names on alerts, alert rows redesigned, Settings
  reorganised (About, Display, Alert notifications screens), dark mode.
- **2026-10-19:** Alert tab folded into Track (bottom sheet + Alert history),
  MapTiler tiles and logo, face marker, alert symbols, alert notifications.
- **2026-10-14:** account safety (Delete account in Account information, the
  deletion marker, email verification), verification gate, consent gate,
  check-in status.
- **2026-10-11..13:** Hosting, Security Rules and the reset App Link
  deployed; the teammate UI redesign; real GPS in the mock sender.

### Notes kept from earlier headers

Moved here from the top of this file on 2026-12-10, unchanged, when
`feature/single-circle` became the working branch. They describe
`feature/circles-roles` and the 3 Dec Circles; where they disagree with
[`circles.md`](circles.md) §17, §17 is the current model.

**Open on 2026-12-05, from Circles (3 Dec), kept for the record.** Items 1,
3, 4 and 5 were settled by `feature/circles-roles` (rules published,
notice 1.5, Delete account's Circle steps, the live rules recorded in
database-rules.md §12); item 2 is still open (circles.md §15). Details in
§3, "Next steps".
1. **Publish the rules (Jul).** The rules files close three Circle holes and
   the watcher hole (5 Dec, emulator-tested); nothing is published.
   [`database-rules.md`](database-rules.md) §11 says what to check first.
2. **A claimed band belongs to whoever claims its id first** (Jul and
   jspdavis).
3. **The Privacy Notice does not cover Circles** or the Google photo link now
   stored in the database, and `CONSENT_VERSION` is still `"1.4"`.
4. **Delete account leaves Circle data behind** (memberships, indexes, invite
   codes, `device_owners`).
5. **No record of what rules are live.**

**`feature/circles-roles` (2026-12-06, merged into `mvvm-main` 2026-12-07):** Circles
and roles replace the 3 Dec Circles and the watchers; [`circles.md`](circles.md)
has the design, the rollout and the two-phone test. Decided there:
`devices/{id}/ownerUid` **stays write-once**, so a new owner can never read
the previous wearer's history. A band whose owner deleted their account, or
that changes hands, is **re-provisioned with a new identity** (a new
anonymous uid) and paired again; it is never released. Batch 3 (committed
2026-12-06): Track is one band at a time and status first, the map
only during a panic or tracking (circles.md §10); the alert watch covers
each guarded Circle's band (§11); Delete account removes Circles, the
band's shared records and, after the marker, the band's `latest`/`history`
(§12; the owner-wipe rule and the anonymous and payload tightening are in
the rules files, emulator-tested, live since 2026-12-07: database-rules.md §12);
accounts on consent older than 1.5 agree again
(§13); Clear history is gone. A tapped alert notification opens Alert
history on the band that alerted (§11). **Known limitation:** while Track
shows a guarded band, the Device tab's own-band card keeps its last values
until Track is back on "My band", because the tab has no listener of its own and
reads what the alert screens read. Batch 4 removed the watcher code, the
unused Connect dialog and the old sign-up screens. **Fixes from the
two-phone device test (2026-12-07):** a removed guardian stops seeing the
band at once (the app had kept the last alert list; the rules were right);
invite codes read `XXXX-XXXX` everywhere and the join field adds the hyphen;
an expiry emulator case and the corrected §8 step; the owner deletes a
Circle and a wearer makes more from Track; a Circle is never made
automatically or required (the Device tab's Pair a band had made one); the
map is always shown, empty unless there is an alert to follow; the
status card is replaced by the signal stub (the band's latest check-in or
alert, tapped to show it on the map; the no-Circle prompt is off Track
until a later pass). **The last notes (2026-12-07):** only the owner sees
or manages the invite code, deleting a Circle asks twice, a check-in under
30 minutes old is on the map without a tap, and a member is never offered a
second join (no rule change: emulator cases prove the rules already refuse
it; circles.md §8, "Checks for the last notes"). **The close-out
(2026-12-07):** a guardian who leaves may rejoin with the same code while
it is live, and the owner's removal or Regenerate cuts it off (kept as
built, documented, tests added); the owner cannot leave or hand a Circle
over, and Manage Circle and the first delete dialog now say why
(circles.md §16; not built). **Hosting was deployed on 2026-12-07**: `/join`
answers, and notice 1.5 is live, ahead of the rules it describes (item 1
above). **The rows below describe this branch**, not `mvvm-main`.

**Open on `feature/circles-roles`, for the next pass (2026-12-07):**
- **A wearer with no Circle has no prompt to make one.** The status card's
  Create a Circle went with the card. The only way is the switcher: tap the
  "My band ▾" pill (1), then **New Circle** (2), which opens the create
  step; a name and Create make it (3 taps and typing from Track). Nothing on
  Track says a Circle is missing, and the pill reads as a band picker, so a
  new wearer is unlikely to look there. The data for a prompt is still
  computed (`TrackUiState.alertAudience`, `showCreateCircle`).
- **A guardian cannot see that a band is alive, or its current battery.**
  Track no longer shows last seen or battery, and the Device tab shows only
  the account's own band. What is left for a guarded band: each alert row
  (Track's sheet, Alert history) shows that alert's battery and time, the
  signal stub shows how long ago the last non-tracking alert was, and a
  **LOW_BATTERY** alert (row, stub, notification) at 20%. A quiet band
  sends nothing, so silence cannot be told from a dead band (FR-09 tracking
  is post-alert only). Tracking updates carry battery but are hidden from
  every list.
- **The stub reads the 100-entry window** (circles.md §10, "Nothing
  recent"). With the Mock Sender's 5 s tracking, a panic leaves that window
  after about 8 minutes of tracking, and the stub then shows "Nothing
  recent" while the band is still tracking. The firmware's 60 s interval
  keeps it in the window for 100 minutes, longer than the 30-minute
  session. `bandPanic` (the bubble's View incident) has the same window;
  the Incident view reads its own query.
- **The branch's rules are live** (confirmed 2026-12-07): the Console holds
  the ruleset of `7d779f7`, invite expiry included (database-rules.md §12).
  Recorded on the team's word; no agent diffed the Console. The rollout is
  finished (circles.md §7): the earlier rules were saved outside the repo
  and the old nodes deleted (2026-12-07).
- **The owner can lower `memberCount` without removing anyone** (found
  2026-12-07, not changed). `memberCount`'s third `.write` branch lets the
  owner write count − 1 on its own, so an owner could make room past the
  10-member cap in their own Circle (read from the rule text; there is no
  emulator case for it). **Low risk:** only a Circle's owner can do it, and
  only to their own Circle. Refusing it (require a member record removed
  in the same write) is a tightening for a later rules update, with
  emulator cases and a look at how the owner's removal write is shaped.
- **Possible future work: ownership transfer, a co-admin, multi-wearer
  Circles.** None is built: a Circle is built on its owner's band, so
  each needs the Circle's admin separated from the band's owner, every
  owner check in the rules changed, the viewer grants handled when a
  wearer leaves, and a full retest (circles.md §16 lists it). Today the
  owner's only way out is Delete Circle.

Also still open from before:
- **Hosting:** deployed 2026-12-07 from this branch (notice 1.5, `/join`,
  `assetlinks.json` matching the repo).
- **Decide how the sender phone gets in, before the December demo.** The Mock
  Sender's launcher icon was deleted on 28 Nov, so the phone that plays the
  band needs a signed-in, verified, consented account
  ([`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §1, §3 item 5).
- **Phone checks only partly re-run:** band claim (Google sign-in, pairing and
  claiming confirmed 24 Nov; the rest of
  [`device-pairing.md`](device-pairing.md) §9 not) and the map pass (the items
  needing a moving band, [`osmdroid.md`](osmdroid.md) §8).


---

## 6. Read these first

| For | Read |
|---|---|
| The agent's working rules, conventions, gotchas | [`../CLAUDE.md`](../CLAUDE.md) |
| What is left, by person, in short | [`team-checklist.md`](team-checklist.md) |
| **Running a demo with no hardware** | [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) |
| The map library and its configuration | [`osmdroid.md`](osmdroid.md): **read before touching the map** |
| Why the map is as fast as it is, and the eight things not to "fix" | [`map-performance.md`](map-performance.md) |
| How alerts are read from RTDB | [`alert-data.md`](alert-data.md) |
| The Incident view: grouping, its read, its ways in | [`incident-view.md`](incident-view.md) |
| The Device tab: where each value comes from, pairing's shape | [`device-tab.md`](device-tab.md) |
| **Device pairing:** the vision, band identity, claiming, watchers, the steps | [`device-pairing.md`](device-pairing.md) |
| The band viewer: frames, their folder and spec, the placeholder | [`band-viewer.md`](band-viewer.md) |
| Alert notifications | [`notifications.md`](notifications.md), [`notifications-test-cases.md`](notifications-test-cases.md) |
| Sign-up after a first Google sign-in | [`signup-flow.md`](signup-flow.md) |
| The post-login host and its tabs | [`home-host-and-bottom-nav.md`](home-host-and-bottom-nav.md) |
| Sign-in, the email-link App Link (reset, verification), the verification gate, what is left of password accounts | [`auth.md`](auth.md) |
| Account information and Delete account | [`home-host-and-bottom-nav.md`](home-host-and-bottom-nav.md) and CLAUDE.md "Account deletion" |
| The 2026-10-13 teammate UI pass | [`mvvm-main-cleanup-checklist.md`](mvvm-main-cleanup-checklist.md) |
| Privacy Notice, consent versions, hosted pages | [`privacy-and-consent.md`](privacy-and-consent.md) |
| The alert payload contract | [`../SCHEMA.md`](../SCHEMA.md): **authoritative** |
| Security Rules | [`../RTDBS-RULES.md`](../RTDBS-RULES.md) (source of truth) and [`database-rules.md`](database-rules.md) (paths, `devices/` options, Playground tests, rollout) |

**Branches.** Push to `mvvm-main` only. The convention is that `main` is then
fast-forwarded to the same commit (`git push origin mvvm-main:main`), never
merged with `--no-ff`; **in practice that step has been skipped since at least
11 Nov**, and `main` was 17 commits behind on 2026-12-05 - James moves it.
`mvp-checkpoint*` stay strict MVP: never port code between them and the MVVM
branches.

---

## 7. Needs a human, not an agent

- **Changing the Security Rules.** Edit `RTDBS-RULES.md`, strip every `"//"`
  key, paste the whole file over the Console's, run the Playground tests in
  [`database-rules.md`](database-rules.md) §5 (or the emulator recipe in §6),
  publish. Copy the live rules out first. If anyone adds
  `"$other": { ".validate": false }` at `users/$uid`, give `deletion_pending`
  a rule of its own in the same change, or Delete account fails at step 2.
- **Registering fingerprints** (§4).
- **Firebase Console settings.** Email templates' sender name and subject can
  be edited; the action URL cannot on this project, so leave it at the default.
- **The Privacy Notice.** Published as final without an adviser review, at
  the team's decision. It describes how real people's data is handled,
  including emergency contacts who never signed up, and an agent drafted it
  from the code: a reason for a human to re-read it whenever it changes.
- **Figma** is the visual source of truth and is Jul's.
- **The payload** is a contract with the band firmware: the agent can propose
  changes, a human agrees them.
- **New release permissions**: James approves first.

---

## 8. Building, deploying and verifying

**Build and test.**

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # JDK 17
./gradlew assembleDebug testDebugUnitTest
./gradlew installDebug                                           # to the USB phone
```

**The map needs a MapTiler key** in your own `local.properties`
(`MAPTILER_API_KEY=YOUR_MAPTILER_API_KEY`; ask Jul). Without it everything
builds and the Track map reads "Map unavailable".

The `java` on PATH is JDK 25, and Gradle 8.4 cannot run on it. Set
`JAVA_HOME` explicitly; it is not reliably inherited. Run **one** Gradle build
at a time: two concurrent builds write the same `app/build/tmp/kotlin-classes/`
and fail with a bare directory listing that looks like a compile error.

To build a commit without disturbing a dirty tree, use a throwaway worktree;
copy `local.properties` in (it is gitignored), and remove it with PowerShell +
`robocopy /MIR` from an empty directory, because `git worktree remove` fails
with "Filename too long" on Gradle output.

**Check what the release build asks for.** After any dependency change:

```bash
./gradlew :app:processReleaseManifest
```

Then read the merged `AndroidManifest.xml` under
`app/build/intermediates/merged_manifest/release/processReleaseMainManifest/`.
Expect exactly the eight approved permissions (`INTERNET`,
`ACCESS_NETWORK_STATE`, `READ_GSERVICES`, the app's own
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, `POST_NOTIFICATIONS`,
`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, and since 2026-12-16
`CAMERA`, for the band's QR code) and no location permission. [`notifications.md`](notifications.md) §5 says why each is there.

**Deploy Hosting.** From `hosting/`, never `firebase init`:

```bash
firebase deploy --only hosting --project guardband-aae65
```

Then confirm `/.well-known/assetlinks.json` returns `application/json` on both
`guardband-aae65.web.app` and `guardband-aae65.firebaseapp.com`.

**Check the App Link on a device.** `adb` is not on PATH; it is in the SDK's
`platform-tools`:

```bash
adb shell pm get-app-links com.example.guardband        # want: verified
adb shell am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE \
  -d "'https://guardband-aae65.firebaseapp.com/__/auth/action?mode=resetPassword&oobCode=x'"
```

The second should open `ResetPasswordActivity` directly, then report the
dummy link as invalid. The same command with `mode=verifyEmail` should open
`VerifyEmailActivity` and say the link "has already been used";
`mode=recoverEmail` should say the link "isn't supported".

**Testing email flows with one Gmail inbox.** `yourname+test1@gmail.com`,
`yourname+test2@gmail.com` and so on all arrive in the same inbox. Firebase's
default sender sometimes lands in spam.

**Test rules without touching production.** The project has no emulator suite,
but the CLI's Database Emulator works ad hoc from a scratch directory: a
`firebase.json` pointing `database.rules` at a stripped copy of
`RTDBS-RULES.md`, then `firebase emulators:exec --only database --project
demo-guardband "node test.mjs"`. Use a `demo-` project id so nothing can
reach the real project. Fake users are unsigned JWTs passed as `?auth=`;
`Authorization: Bearer owner` bypasses rules for seeding. See §9 for its traps.

**Not covered by tests:** `FirebaseAlertRepository`'s listener and whether
`awaitClose` removes it, the Firebase calls in auth, reset, verification and
the deletion marker's write, the `MapView`, and anything in the UI layer.

---

## 9. Traps that have already cost time

**Firebase**

- **The Console's password-reset action URL cannot be changed** on this
  project: `EMAIL_TEMPLATE_UPDATE_NOT_ALLOWED`, from the Console and the API
  alike. The app claims the default handler instead, with an exact
  `android:path`, because `/__/auth/handler` shares the host.
- **A child's `.read` never grants the parent.** `history/$sequenceId` alone
  let each entry be read but denied the list, which 401'd the alert screens
  and the mock sender until 2026-10-11. `history` now has its own `.read`.
  **It happened again on 2026-11-10:** `RTDBS-RULES.md` puts
  `watcher_wearers`'s `.read` on each child, while the app reads the list.
- **Green unit tests do not mean the right band.** Every test that needs bands uses
  `FakeBandRepository`, never `FirebaseBandRepository`, so the 10 Nov fallback (each account
  reading `devices/<its own uid>`) passed all 990. Logic that decides which
  band is read belongs in a pure function with its own test.
- **The Console rejects `RTDBS-RULES.md`'s `"//"` keys.** Strip them before
  pasting.
- **Firebase Hosting's default `ignore` drops `.well-known/`.** The committed
  `firebase.json` omits that glob on purpose; don't tidy it back.
- **Hosting caches a 404 for an hour** (`max-age=3600`). Hard-refresh or use a
  private tab after a deploy.
- **The emulator needs Java 21+**, the opposite of Gradle: unset `JAVA_HOME`
  so the PATH's Java 25 is used. On Windows its `java` process outlives
  `emulators:exec` and holds port 9000. Rules from `firebase.json` apply to
  the `<project>-default-rtdb` namespace, so querying `?ns=<project>` silently
  runs with open rules; load them with a `PUT /.settings/rules.json` instead.
- **With no disk persistence, an RTDB read made offline never fails; it
  waits.** That is why the Home gate has a 10 s timeout.
- **A new library can add permissions silently.** Re-run
  `:app:processReleaseManifest` after any dependency bump (§8).

**Maps**

- **OSM and MapTiler block by user agent, and the block is HTTP 200 with a
  PNG** reading "access blocked", which osmdroid caches like a good tile.
  Keep `OsmdroidConfig.USER_AGENT` fixed, never call
  `Configuration.getInstance().load(...)`, and never put
  `FLAG_USER_AGENT_NORMALIZED` back into the tile policy. [`osmdroid.md`](osmdroid.md).

**Android and the build**

- **A view removed from a layout with only its `findViewById` line deleted**
  crashes at runtime with `UninitializedPropertyAccessException`, not at
  compile time. It happened twice. Remove the field and every use of it.
- **An unescaped apostrophe in `strings.xml`** fails `mergeDebugResources`
  naming neither the string nor the line. Write `\'`.
- **A `--` inside an XML comment** fails the same task with a
  `SAXParseException`.
- **A duplicated `<string name="…">`** fails with "Found item String/x more than
  one time". Grep first.
- **`README.md` is UTF-8 since 2026-10-29.** It was UTF-16 LE before, so
  its older commits show in git only as `Bin … differ`. It now also holds
  the firmware docs and the demo day checklist.
- **A `StateFlow` drops an emission equal to the previous one.**
  `FakeAlertRepository` uses a replaying `MutableSharedFlow` for that reason.
- **Don't "simplify" `AlertParser` into `getValue(Alert::class.java)`.** It
  reintroduces the `isCharging` → `charging` mapper bug, silently.
- **Don't turn an injected ticker into an internal `while (true) { delay(…) }`.**
  Tests calling `advanceUntilIdle()` then hang instead of failing. A
  `repeat(Int.MAX_VALUE)` in a test did the same on 2026-10-26 and locked
  `app/build`.
- **A ViewModel that launches in `init` breaks a test that builds it in a
  field initializer.** The field runs before `MainDispatcherRule` swaps in
  Main. Build it `by lazy` or inside the test.

**Git**

- **`git merge -F -` does not read stdin** ("could not read file '-'"). Write
  the message to a file. `git commit -F -` does.
- **Teammates commit IDE files** (`.idea/`, once `.vs/`) and once a nested
  clone as a gitlink. Stage explicit paths, never `git add -A`.
