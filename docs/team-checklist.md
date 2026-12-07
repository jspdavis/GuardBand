# GuardBand team checklist

What is left to build, fix, check and decide on the Android app. Heavy
features come first; each item says who it is waiting on and where its
details live in the repo. Finished items are at the bottom. The full record
is [`handoff.md`](handoff.md) §4.

As of 7 Dec 2026 · `feature/circles-roles` merged into `mvvm-main` and
pushed, its rules live · `main` behind `origin/mvvm-main` · 1205 unit
tests passing, `lintDebug` clean of errors. (The items below were last
reviewed on 5 Dec; [`handoff.md`](handoff.md) is current.)

**Types:** 🟥 heavy feature · 🟩 feature · 🔧 fix · 📱 phone check · 🗳️ decision / setup

**Pushing:** push to `mvvm-main` only. `main` is then fast-forwarded to the
same commit (`git push origin mvvm-main:main`), so the two never drift.

---

## Circles: fix before relying on them

Came in on 3 Dec (`74bf7dc`). Details: [`handoff.md`](handoff.md) §3, "Next
steps", and [`database-rules.md`](database-rules.md) §11.

- [x] 🔧 **Three rule holes closed in the files** · *5 Dec, emulator-tested*
  Reading a band by listing its id, self-made Circle invites, and adding
  someone to a Circle without them.
- [ ] 🗳️ **Publish those rules** · *Jul*
  First check claims made before 3 Dec and any memberships made through the
  holes.
- [ ] 🔧 **Proof of a band claim** · *app team + firmware*
  Today the first account to claim an id owns it.
- [ ] 🔧 **A removed member can rejoin with the old code** · *jspdavis*
  Regenerate the code when removing someone.
- [ ] 🗳️ **Privacy Notice and `CONSENT_VERSION` for Circles** · *James*
  Circles, what members see of each other, invite codes, the stored Google
  photo link, and what Delete account leaves. Then deploy Hosting.
- [ ] 🔧 **Delete account leaves Circle data behind** · *jspdavis*
  Memberships, `user_circles`, `user_peers`, invite codes, `device_owners` and
  the watcher rows all survive.
- [ ] 🗳️ **Record whether the Circle rules are published** · *Jul*
  In [`database-rules.md`](database-rules.md).
- [ ] 🔧 **Two shared Circles, then leaving one** · *jspdavis*
  `user_peers` holds one Circle per pair, so the two may lose access to each
  other.
- [ ] 🔧 **Document Circles** · *jspdavis*
  Data model, rules and screens, and whether they replace the 10 Nov watchers
  or sit beside them.

---

## Heavy features

Both need the band hardware and touch the database rules, the firmware and
the app together. Pairing comes first: SMS depends on it.

- [ ] 🟥 **Device pairing** · *app team + firmware*
  An account wears the band it claimed, else the shared demo band
  `guardband-001`, which is open to anyone. Pairing links bands to accounts,
  many-to-many: anyone can wear a band and watch friends' bands.
  - [x] Step 1 (2 Nov): the app reads the account's bands from one place
    (`BandRepository`); everyone still wears `guardband-001`.
  - [x] Band identity (2 Nov): the prototype firmware and the mock sender
    sign in as Firebase anonymous users and write with `?auth=`; the firmware
    checks certificates; `RTDBS-RULES.md` closes writes on every band id but
    `guardband-001`. Still to do by hand: turn on **Anonymous** sign-in in
    the Console (James), add
    `FIREBASE_API_KEY` to each `secrets.h` (firmware), flash and check it on
    the board.
  - [ ] Claim a band with a code from the Serial Monitor.
  - [x] Claim your own band by its id (merged 24 Nov): Device → Pair a band →
    My band. No proof of ownership yet.
  - [~] Watchers (10 Nov, jspdavis): **built in a different shape from the
    plan.** A wearer shares a 6-character code; a friend enters it and is
    linked to the wearer's *account*. Circles (3 Dec) added group watching.
    **On `feature/circles-roles` (2026-12-06) Circles and roles replace the
    watchers, and the watcher code and the Connect dialog are deleted
    ([circles.md](circles.md)); the items below apply to `mvvm-main` only.**
    - [x] 🔧 Rules: a watcher needs a live code and no longer reads emergency
      contacts (5 Dec, in the files, emulator-tested).
    - [ ] 🗳️ **Publish those rules**, with every phone on a build from 5 Dec or
      later; check existing `wearer_watchers` rows. Jul.
    - [ ] 🗳️ **Privacy Notice: it still describes that gap.** Update once the
      rules are live. James.
    - [ ] 🔧 **No screen to remove a watcher or stop watching.**
  - [ ] Close reads and retire `guardband-001`.

  Where: [`device-pairing.md`](device-pairing.md) §9, [`database-rules.md`](database-rules.md) §2 and §10

- [ ] 🟥 **SMS alerts to emergency contacts** · *firmware + app team*
  **Direction (2 Nov 2026):** the band writes the panic to Firebase and the
  wearer's phone sends the text, replacing the plan where the band's Air780E
  sends it. No Bluetooth. The accepted trade-off: a dead modem, or a phone
  that is off or missing, means no text.
  **No SMS in any build until pairing ships.** `SmsPanicSender` is parked with
  no caller, and `SEND_SMS` is out of the manifest. When pairing lands:
  - Each phone watches only its own band, and only that band can write to it.
    With the shared, open band, any panic from anyone would text real contacts.
  - Add a claim on each panic, so one account on two phones sends one text.
  - Only the wearer's phone sends; a guardian's never does.
  - Add a guard so a Mock Sender panic cannot text real contacts.
  - `SEND_SMS` needs the owner's (James's) approval, then a runtime prompt.
  - Decide the link (the Google Maps link FR-05 asks for needs no new page) and
    who gets texted. Agree the wording (a location link is sensitive), including
    a panic with no GPS fix.
  - Handle a failed send, and don't let the band's lights or the app imply that
    someone was texted when only Firebase got the alert.
  - Change the Privacy Notice (it says the band sends these, not the app),
    `CONSENT_VERSION` and the README's "no smartphone needed" claim in the same
    commit that turns sending on.
  - The Privacy Notice says the numbers are collected for this, and that the
    Emergency star only sorts and labels the list. If the star ever decides
    who gets texted, the notice changes (and its version) in the same commit.

  Where: CLAUDE.md "Contacts and profile data", [`privacy-and-consent.md`](privacy-and-consent.md)

---

## Features to build

- [ ] 🟩 **Band sends check-ins and alerts** · *firmware*
  The app already reads the payload in `SCHEMA.md`. The band has to write
  exactly that: a double-press within 2 seconds is a `CHECKIN` (FR-10), and
  every alert goes to `history/{sequenceId}` first, then `latest`.
  Where: `SCHEMA.md`, [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md)

---

## Fixes and cleanups

- [ ] 🔧 **Clear history cannot work on the live rules** · *Jehan, then Jul*
  The Alert history trash button deletes `devices/{id}/history`, but the
  rules make history append-only, so Firebase refuses it ("permission
  denied" toast). Allowing it would let anyone wipe the shared band's
  history. Decide: drop the button, or make it a per-account "hide before"
  stored under `users/{uid}`.
  Where: [`alert-data.md`](alert-data.md) §13

- [ ] 🔧 **Incident status is world-writable** · *app team, then Jul*
  Acknowledge / Resolve writes `devices/{id}/status/{seq}`, which anyone can
  write (it is the old LED test node). Anyone could mark a panic resolved.
  It also breaks the "the app never writes to `devices/`" rule.
  Where: [`incident-view.md`](incident-view.md) §6

- [ ] 🔧 **The inbox downloads the whole history** · *app team*
  Since 5 Nov the bell reads every entry ever written, tracking updates
  included (the mock sender writes one every 5 s while tracking), and keeps
  that listener open. Put a window back, or page it.
  Where: [`alert-data.md`](alert-data.md) §13

- [ ] 🔧 **Check the old `Guardband-MVVM` copy** · *Jehan*
  The stray entry was removed from the repo on 2 Nov (`1132d70`). Anything
  done inside that inner copy on Jehan's machine never reached GitHub, so
  check nothing is stranded there.
  Where: [`guardband-mvvm-folder.md`](guardband-mvvm-folder.md) (the
  10-minute check, by hand)

- [ ] 📱 **Confirm the database listener stops** · *app team*
  Never checked by hand: database traffic stops after Log Out. Backgrounding
  the app does not stop it, by design.
  Where: [`alert-data.md`](alert-data.md) §9

- [ ] 🔧 **Placeholder icons** · *Jul, then app team*
  The contact pencil (`ic_edit`) is a stand-in.

---

## Phone checks

Not recorded as done on a phone. Each doc has the exact steps. Use the debug
mock sender (Settings → Mock Sender) to produce alerts.

- [ ] 📱 **Circles (3 Dec)**
  Two accounts, rules published: create, join, wrong and expired code, rename,
  regenerate, remove a member, leave as admin and as the last member, member
  markers, re-centre framing everyone, dark mode.

- [ ] 📱 **Band claim and connected accounts (rest of the list)**
  Sign-in, pairing and claiming were confirmed on 24 Nov.
  Where: [`device-pairing.md`](device-pairing.md) §9

- [ ] 📱 **Map loading and updates, with a moving band**
  The face moving smoothly, pins not blinking, an open label staying put, the
  incident path keeping its shape.
  Where: [`osmdroid.md`](osmdroid.md) §8

- [ ] 📱 **This week's changes (22–27 Oct)**
  - Contacts: search, the filter chips, the Emergency star (sorts to the top),
    long-press a row to delete.
  - The bell's inbox: real alerts by day, place names, Retry when offline.
  - Track: the target button re-centres on the band and zooms back in from
    far out; it is greyed out before the first fix. The layers button
    switches Auto, Street, Satellite, Outdoor and Topo, Auto follows dark
    mode, and the map reopens on the last one picked after the app is closed.
  - Track's check-in card: the symbol and its colour for loading, none, a
    check-in, and offline; TalkBack reads "Last check-in" and the time as one.
  - Contacts: tap a card to edit it (no pencil any more); the add and edit
    dialogs, in Contacts and in sign-up, Cancel and Save.
  - Account information: a Google account sees "Managed by Google"; Change
    password was removed with Google-only sign-in (5 Dec).
  - Sign out of a Google account, sign in with another that has no photo:
    initials, never the old photo.

- [ ] 📱 **Dark mode**
  Settings → Display → Dark. Walk every screen, sign-up and login included,
  for white patches and unreadable text. The map turns dark; the credits stay
  readable and the MapTiler logo turns white (and is white on Satellite in
  light mode too). Close the app with Dark on a light phone: it
  reopens dark.
  Where: [`handoff.md`](handoff.md) §4

- [ ] 📱 **Alert notifications (47 cases)**
  The permission prompt only from the switch, delivery in the background and
  while locked, the panic notification silent, nothing sensitive on the lock
  screen, swipe-away and reboot on the Realme.
  Where: [`notifications-test-cases.md`](notifications-test-cases.md)

- [ ] 📱 **Alert rows and place names**
  Coordinates turn into a place name; the badges, panic card, pin and battery
  icons; "Just now" becoming "1 min ago"; day headings in Alert history; no
  red outline leaking while scrolling.
  Where: [`alert-data.md`](alert-data.md) §12

- [ ] 📱 **Map, marker and Track buttons**
  The credit links and logo open their pages; pan, zoom and follow; the face
  marker (initials for an email account, nothing breaks offline); the alert
  symbols and the 36 dp buttons.
  Where: [`osmdroid.md`](osmdroid.md) §5.4 and §8

- [ ] 📱 **Settings, About, Display, Alert notifications**
  Every row opens its screen and Back returns to Settings; About's Privacy
  Notice opens the hosted page; the watch notification opens the Alert
  notifications screen.
  Where: [`home-host-and-bottom-nav.md`](home-host-and-bottom-nav.md)

- [ ] 📱 **Full pass since 13 Oct**
  The older backlog of checks: tab layouts, sign-up, email verification, the
  consent gate, Delete account resuming, the mock sender's GPS on a second
  phone.
  Where: [`mvvm-main-cleanup-checklist.md`](mvvm-main-cleanup-checklist.md) section A, [`privacy-and-consent.md`](privacy-and-consent.md) §6

---

## Decisions and setup

- [x] 🗳️ **Publish the band-identity rules** · *Jul, 4 Nov*
  A+ with band identity is live; `RTDBS-RULES.md`, stripped, matches the
  Console.
  Where: [`database-rules.md`](database-rules.md) §4–§7

- [ ] 🗳️ **MapTiler key for each developer** · *Jul*
  A dedicated key restricted to the app's user agent, shared privately, in
  each `local.properties` as `MAPTILER_API_KEY`. Never committed. Also ask
  MapTiler whether the credit may collapse to the ⓘ before a public demo.
  Where: [`osmdroid.md`](osmdroid.md) §4.4 and §4.6

- [ ] 🗳️ **Register your debug fingerprints** · *each developer*
  SHA-1 in the Firebase Console (or Google sign-in fails on your build —
  the button reads "Google sign-in isn't set up for this build of the app",
  and a debug build logs why under tag `GoogleIdTokenProvider`);
  SHA-256 in `hosting/public/.well-known/assetlinks.json`, then redeploy
  Hosting (or reset and verification links open the browser). **Four
  SHA-256s are live since 25 Oct** (James's and three teammates'); those three
  run `adb shell pm verify-app-links --re-verify com.example.guardband` on
  their phones. Anyone else still adds theirs.

- [x] 🟩 **Track switcher: name only** · *5 Dec, `fix/ui-fixes`*
  No dot, status words or member count.
  Where: [`device-pairing.md`](device-pairing.md) §10

- [ ] 🗳️ **Deploy Hosting** · *James*
  Notice 1.4 is in the repo; no deploy is recorded. From `hosting/`:
  `firebase deploy --only hosting`.

- [ ] 🗳️ **How the sender phone signs in for the December demo** · *James*
  The Mock Sender now sits behind login, email verification and consent.
  Where: [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §1

- [ ] 🗳️ **Design pass on the placeholders** · *Jul*
  - The dark palette (`values-night/colors.xml`). (The white MapTiler logo on
    dark maps is done, 27 Oct.)
  - The low-battery icon: the warning triangle, or the new nearly-empty battery.
  - Everything marked `DESIGN: Jul` (alert rows, About, Display).
  - Confirm two older theme changes: 28 dp button corners and 24 dp sign-up
    top padding (with Jehan).

---

## Later, only if needed

- [ ] 🗳️ **Rename the `com.example` app id**
  Only for a Play Store release: Play rejects the prefix, and the id cannot
  change after a first release. Means re-registering the Firebase app and
  every fingerprint.

- [ ] 🗳️ **A map plan for a real release**
  MapTiler's free plan is for non-commercial use and pauses at its monthly
  limit. Fine for the course; a public release would need a paid plan.

- [ ] 🟩 **Re-consent flow and a Terms page**
  Only if the notice's wording changes what people agreed to, or the course
  asks for Terms. Both mean a `CONSENT_VERSION` bump.

---

## Done since 20 Oct

- [x] 🟩 **Circles: group watching** · *3 Dec, jspdavis*
  Create or join by code, member markers on Track, a management screen. Open
  items at the top.
- [x] 🟩 **Mock Sender inside the app** · *28 Nov*
  Settings → Mock Sender on debug builds; its launcher icon is gone.
- [x] 🔧 **Faster map** · *24 Nov, merged 27 Nov*
  Where: [`map-performance.md`](map-performance.md)
- [x] 🟩 **Claim your own band; demo band back by default** · *merged 24 Nov*
  With Privacy Notice 1.4 in the repo and clearer Google sign-in errors.

- [x] 🟩 **Connected accounts: invite codes and a wearer switcher** · *10 Nov, jspdavis*
  Device → Pair a band opens Connect: "Share my code" makes a 6-character
  code valid for an hour; "Watch someone" redeems one. Track's top bar has a
  switcher ("My Band" or a connected wearer, with Safe / Panic Alert /
  Offline). Open items under Device pairing.
- [x] 🟩 **Incident status: Acknowledge / Resolve** · *10 Nov, jspdavis*
  Tap a panic's status chip (Active, Acknowledged, Resolved) in Alert history
  or the Incident view to change it. Chips show on panics only. Writes time
  out after 10 s and toast on failure. No uid is stored. **Open:** where it is
  stored (see Fixes).
- [x] 🟩 **Day headings and the full history** · *5 Nov, Jehan*
  Alert history and the inbox group by Today, Yesterday, then each date
  ("Sat, Oct 18"; "Oct 18, 2025" in another year) instead of one "Older".
  Alert history no longer stops at 50 alerts (its read is still the newest
  100 entries); the inbox reads the whole history (see Fixes).
- [x] 🟩 **Clear alert history button** · *5 Nov, Jehan*
  A trash button in Alert history's top bar, with a confirmation. **Refused
  by the live rules** (see Fixes).

- [x] 🟩 **Notifications inbox with real data** · *21 Oct, jspdavis*
  The bell shows the band's alerts (tracking updates left out) by day, with
  place names. The sample "Welcome" card is gone.
- [x] 🟩 **Change password** · *22 Oct, Roxette; moved 27 Oct*
  `ChangePasswordActivity`, opened from **Account information** since 27 Oct:
  a password account sees the row, a Google one a "Managed by Google" note.
- [x] 🟩 **Contacts redesign** · *23 Oct, jspdavis; 27 Oct, Jehan*
  Search, relationship filter chips, the Emergency star, no upper limit,
  long-press to delete.
- [x] 🗳️ **Publish the hosted pages** · *24 Oct; notice 1.3 on 27 Oct*
  Published as final without the adviser review, at the team's decision, no
  DRAFT banners. 1.3 (27 Oct) removed the Google Maps row.
  `CONSENT_VERSION` moves with it.
  Where: [`privacy-and-consent.md`](privacy-and-consent.md) §2
- [x] 🟩 **Layers button on Track** · *26–27 Oct, jspdavis*
  Auto, Street, Satellite, Outdoor and Topo. Tiles checked on our key and plan.
- [x] 🟩 **Check-in card, alert cards, contact dialog** · *27 Oct, Jehan*
  The check-in pill is a card with a status symbol; alert rows and the
  recent-alerts sheet restyled; tap a contact to edit; one dialog layout with
  its own Cancel and Save.
- [x] 🟩 **Remember the map layer** · *27 Oct*
  `MapLayerPrefs` saves the picked layer, so the map reopens on it.
  (`MapTilerTileSource` provides Outdoor and Topo, offered in the picker.)
- [x] 🟩 **Re-centre button** · *27 Oct*
  The round target button re-centres on the band and zooms back in. The
  Google Maps hand-off is gone.
- [x] 🔧 **Mock sender lint errors** · *27 Oct*
  `./gradlew lint` passes with no errors.
- [x] 🔧 **Clear the Google photo cache on sign-out** · *27 Oct*
  `LoginNavigation` empties Coil's caches on every way out.
- [x] 🗳️ **Approve the release manifest** · *27 Oct, James (owner)*
  Seven permissions, including the three for alert notifications. Anything
  new needs James's approval again.
  Where: [`notifications.md`](notifications.md) §5
- [x] 🔧 **Remove `.vs/` from the repo** · *27 Oct*
  Visual Studio's workspace files are gone and `.vs/` is in `.gitignore`.
- [x] 🔧 **Changelog catch-up** · *27 Oct*
  Entries for 22, 23, 24, 25 and 27 Oct; 26 Oct gained the map-type layout.
