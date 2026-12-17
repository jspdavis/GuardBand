# GuardBand team checklist

What is left to build, fix, check and decide on the Android app. Heavy
features come first; each item says who it is waiting on and where its
details live in the repo. Finished items are at the bottom. The full record
is [`handoff.md`](handoff.md) §4.

As of 10 Dec 2026 · `feature/single-circle` pushed to `origin` for team
testing, not merged, its rules live (§13 to §15) · UI work from Jul's Stitch
mockups on `feature/ui-design` · `mvvm-main` at the Circles merge
(`4ab17ae`) · `main` behind `origin/mvvm-main` · 1417 unit tests passing,
`lintDebug` clean of errors, rules emulator 426 of 426.

**Types:** 🟥 heavy feature · 🟩 feature · 🔧 fix · 📱 phone check · 🗳️ decision / setup

**Pushing:** push to `mvvm-main` only. `main` is then fast-forwarded to the
same commit (`git push origin mvvm-main:main`), so the two never drift.

---

## The team workflow: what is not in the app yet

The workflow shared with the team on 10 Dec describes the app as it will
be. These parts of it are not built on `feature/single-circle`. Everything
else in it is (role choice, a guardian becoming a wearer from Device → Pair
a band, own phone number and emergency contacts at registration, one Circle
per band, Track's members and Manage opening Safety, up to three primary
guardians with the alarm and Acknowledge, Add from your Circle, the Device
tab's account details and phone number, the Mock Sender in Settings).

- [x] 🟩 **Safety as three tabs (Circles, Contacts, Watching)** · *Jul, then app team on `feature/ui-design`*
  Done on `feature/ui-design` (2026-12-11, not merged): three pills under
  the Safety title, one section at a time (`SafetySection`). The Device
  tab's contacts row opens Contacts; Track's Manage opens Circles or
  Watching.
- [x] 🟩 **Notification filters: All, Panic, Check-in, Low battery** · *app team on `feature/ui-design`*
  Done on `feature/ui-design` (2026-12-11, not merged): chips over the
  bell's list (`InboxFilter`). App-only: no data or rules change. Since
  2026-12-15 (`feat/stitch-ui`) the bell opens a menu, Inbox then Alerts,
  and the chips are the Alerts page's. The Inbox page has no messages yet:
  a source for them is still to be decided.
- [x] 🟩 **The band on the Device tab as a 3D model** · *Jehan (model and viewer)*
  Done on `feat/stitch-ui` (2026-12-14, not merged): a real-time `.glb`
  viewer (`ModelBandView`, Filament) behind `BandViewer`; the dependency
  check is done. Onboarding keeps the flat picture. Open: APK size, the
  model loading on the main thread, TalkBack actions.
  Where: [`band-viewer.md`](band-viewer.md) §9
- [x] 🗳️ **Pair a band by scanning a QR code** · *16 Dec, `feature/band-pairing-qr`*
  The band's OLED shows `GB:<band id>`; the pair step's Scan reads it with
  ZXing, on the phone (`CAMERA`, the eighth permission; Google's code
  scanner was turned down for its usage analytics).
  Where: [`device-pairing.md`](device-pairing.md) §11
- [ ] 🗳️ **Supporting guardians alerted when no primary responds** · *James*
  This is C2, escalation (after 120 s with no Acknowledge): designed, not
  built. Today a supporting guardian only ever gets a normal notification.
  Where: [`handoff.md`](handoff.md), "Open on `feature/single-circle`"
- [ ] 🗳️ **A hosted website for contacts who don't use the app** · *James*
  Not designed. The only hosted pages are the Privacy Notice, Delete
  account and the `/join` link. The panic SMS carries a Google Maps link
  and nothing else. A page that shows a contact anything live needs a way
  to authorise them without an account, a rules change, and a Privacy
  Notice change.
- [ ] 🗳️ **A display nickname for the band** · *James*
  Left out on purpose: it is new stored data, so it needs a Privacy Notice
  change and a `CONSENT_VERSION` bump first.
- [ ] 🗳️ **An inbox of messages from the developers** · *James, then Jul (rules)*
  Not built. Needs a place in the database for the messages, a rules
  change, and the bell's screen split into alerts and messages.

**Tell testers:** the alarm rings only on a guardian phone with **Settings →
Alert notifications** on, and after a restart only once the app has been
opened again ([`notifications.md`](notifications.md) §10).

---

## Single Circle: open

Details: [`handoff.md`](handoff.md) header, [`circles.md`](circles.md) §17,
[`notifications.md`](notifications.md) §9 and §10.

- [ ] 🗳️ **C2, escalation** · *James*
  See the workflow section above.
- [x] 🟥 **A cancel signal from the band** · *James + firmware*
  Done 2026-12-17 without a schema change: the band's cancel is two taps
  during a panic, which send one `CHECKIN`, and any `CHECKIN` after a panic
  now stops the guardians' alarm (`PanicAlertDecider.cancelledOnBand`,
  [notifications.md](notifications.md) §9 and §10). A payload of its own
  stays possible if a plain check-in during a panic is wanted back.
- [ ] 🗳️ **Deploy Hosting with notice 1.6** · *Jul*
  The live site is 1.5; the app already asks every account to agree to
  1.6. From `hosting/`: `firebase deploy --only hosting`.
- [ ] 🗳️ **Record whether the old Circle nodes were deleted** · *James*
  [`database-rules.md`](database-rules.md) §13.3 step 2.
- [ ] 🔧 **Carried limits** · *app team*
  A guardian cannot see that a quiet band is alive or its battery; the
  signal stub reads the 100-entry window; the owner can lower
  `memberCount` alone; the Device tab's band card keeps its last values
  while Track shows a guarded band.
- [ ] 🔧 **Proof of a band claim** · *app team + firmware*
  Today the first account to claim an id owns it, and `ownerUid` is never
  released.

---

## Heavy features

Both need the band hardware and touch the firmware and the app together.

- [ ] 🟥 **Device pairing: the rest** · *app team + firmware*
  Claiming by id, band identity (anonymous auth), Circles and the retired
  demo band `guardband-001` are done (see "Done"). Still open:
  - [ ] Claim a band with a code from the Serial Monitor (or a QR code,
    above).
  - [ ] The Wi-Fi prototype firmware still writes `guardband-001`; it can't
    be paired until it writes under its own id.

  Where: [`device-pairing.md`](device-pairing.md) §9, [`database-rules.md`](database-rules.md)

- [ ] 🟥 **SMS alerts to emergency contacts** · *firmware*
  **The band sends the text**, over the Air780E, from its cached copy of the
  contacts (`devices/{band}/contacts`), offline too. The phone never sends
  an SMS and `SEND_SMS` stays out of the manifest. The app side is done:
  the copy, its rules (published) and the Mock Sender's simulation.
  - [ ] Read the copy and text it exactly as
    [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §10 says:
    the cache, the approved message, the no-fix text, concatenated parts.
  - [ ] Don't let the band's lights imply someone was texted when the send
    failed.

  Where: CLAUDE.md "Contacts and profile data", [`privacy-and-consent.md`](privacy-and-consent.md)

---

## Features to build

- [ ] 🟩 **Band sends check-ins and alerts** · *firmware*
  The Wi-Fi prototype does this already. The real band has to write
  exactly `SCHEMA.md`'s payload: a double-press within 2 seconds is a
  `CHECKIN` (FR-10), and every alert goes to `history/{sequenceId}` first,
  then `latest`. Still to do: the NEO-6M, the Air780E and a real battery
  reading.
  Where: `SCHEMA.md`, [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md)

---

## Fixes and cleanups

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
  The contact pencil (`ic_edit`) is hidden since tap to edit; delete it if
  it stays unused.

---

## Phone checks

Use the debug mock sender (Settings → Mock Sender) to produce alerts. Each
doc has the exact steps.

- [ ] 📱 **`feature/single-circle` with the team**
  Every tester installs this branch (older builds lose Circle creation and
  some pairing now that its rules are live). Two or more accounts: pair,
  invite, join, set primaries, panic, the alarm, Acknowledge from the app
  and from the locked notification, Resolve, leave and remove.
  James ran checks 13 to 20 on 10 Dec and found nothing broken.
  Where: [`circles.md`](circles.md) §17, [`notifications.md`](notifications.md) §9

- [ ] 📱 **Map loading and updates, with a moving band**
  The face moving smoothly, pins not blinking, an open label staying put, the
  incident path keeping its shape.
  Where: [`osmdroid.md`](osmdroid.md) §8

- [ ] 📱 **Dark mode**
  Settings → Display → Dark. Walk every screen, login and onboarding
  included, for white patches and unreadable text. The map turns dark; the
  credits stay readable and the MapTiler logo turns white (and is white on
  Satellite in light mode too). Close the app with Dark on a light phone: it
  reopens dark.
  Where: [`handoff.md`](handoff.md) §4

- [ ] 📱 **Alert notifications (47 cases)**
  The permission prompt only from the switch, delivery in the background and
  while locked, nothing sensitive on the lock screen, swipe-away and reboot
  on the Realme.
  Where: [`notifications-test-cases.md`](notifications-test-cases.md)

- [ ] 📱 **Alert rows and place names**
  Coordinates turn into a place name; the badges, panic card, pin and battery
  icons; "Just now" becoming "1 min ago"; day headings in Alert history; no
  red outline leaking while scrolling.
  Where: [`alert-data.md`](alert-data.md) §12

- [ ] 📱 **Map, marker and Track buttons**
  The credit links and logo open their pages; pan, zoom and follow; the face
  marker; the re-centre button; the five map layers and that the map
  reopens on the last one picked.
  Where: [`osmdroid.md`](osmdroid.md) §5.4 and §8

- [ ] 📱 **Settings, About, Display, Alert notifications**
  Every row opens its screen and Back returns to Settings; About's Privacy
  Notice opens the hosted page; the watch notification opens the Alert
  notifications screen.
  Where: [`home-host-and-bottom-nav.md`](home-host-and-bottom-nav.md)

- [ ] 📱 **Full pass since 13 Oct**
  The older backlog of checks: tab layouts, the consent gate, Delete account
  resuming, the mock sender's GPS on a second phone.
  Where: [`mvvm-main-cleanup-checklist.md`](mvvm-main-cleanup-checklist.md) section A, [`privacy-and-consent.md`](privacy-and-consent.md) §6

---

## Decisions and setup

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
  Hosting (or `/join` invite links and reset links open the browser). **Four SHA-256s are live
  since 25 Oct** (James's and three teammates'). Anyone else still adds
  theirs.

- [ ] 🗳️ **How the sender phone signs in for the December demo** · *James*
  The Mock Sender sits behind login and the consent gate.
  Where: [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) §1

- [ ] 🗳️ **Design pass on the placeholders** · *Jul*
  Now on `feature/ui-design`, from the Stitch mockups.
  - The dark palette (`values-night/colors.xml`).
  - The low-battery icon: the warning triangle, or the nearly-empty battery.
  - Everything marked `DESIGN: Jul`.

- [ ] 🗳️ **The Privacy Notice still says "Profile tab"** · *James*
  It is the Device tab now. A wording fix; decide whether it needs a
  version bump.

---

## Later, only if needed

- [ ] 🗳️ **Rename the `com.example` app id**
  Only for a Play Store release: Play rejects the prefix, and the id cannot
  change after a first release. Means re-registering the Firebase app and
  every fingerprint.

- [ ] 🗳️ **A map plan for a real release**
  MapTiler's free plan is for non-commercial use and pauses at its monthly
  limit. Fine for the course; a public release would need a paid plan.

- [ ] 🟩 **A Terms page**
  Only if the course asks for one. Means a `CONSENT_VERSION` bump.

---

## Done since 20 Oct

- [x] 🟩 **Single Circle and the panic alarm** · *10 Dec, `feature/single-circle`*
  One Circle per band, made at pairing and managed on the Safety tab; up to
  three primary guardians; optional phone numbers; the alarm, Acknowledge
  ("<name> is on it") and Resolve. Rules published and confirmed 10 Dec.
  Device-tested by James; pushed for the team, not merged.
- [x] 🟩 **Safety tab: three contacts the band texts** · *9–10 Dec, `feature/safety-tab`*
  Pick from contacts or type a number; the band's copy of the contacts
  (rules published). Search, the relationship chips and the Emergency star
  were removed.
- [x] 🟩 **Circles and roles** · *merged into `mvvm-main` 7 Dec*
  Replaced the 3 Dec Circles and the 10 Nov watchers (Connect is gone). Its
  rules were published 7 Dec and close the three 3 Dec holes. Delete account
  leaves every Circle; an owner's removal revokes the code; the demo band
  `guardband-001` is retired. Clear history was removed (6 Dec) and panic
  statuses moved to `incidentStatus/{band}/{seq}`, written with `by`.
  Where: [`circles.md`](circles.md), [`database-rules.md`](database-rules.md) §12
- [x] 🟩 **Google-only sign-in** · *5 Dec*
  Email sign-up, Forgot Password and Change Password were removed.
- [x] 🟩 **Circles: group watching** · *3 Dec, jspdavis*
  Since replaced by Circles and roles.
- [x] 🟩 **Mock Sender inside the app** · *28 Nov*
  Settings → Mock Sender on debug builds; its launcher icon is gone.
- [x] 🔧 **Faster map** · *24 Nov, merged 27 Nov*
  Where: [`map-performance.md`](map-performance.md)
- [x] 🟩 **Claim your own band** · *merged 24 Nov*
  With clearer Google sign-in errors.
- [x] 🗳️ **Publish the band-identity rules** · *Jul, 4 Nov*
  Where: [`database-rules.md`](database-rules.md) §4–§7
- [x] 🟩 **Day headings and the full history** · *5 Nov, Jehan*
  Alert history and the inbox group by Today, Yesterday, then each date.
- [x] 🟩 **Notifications inbox with real data** · *21 Oct, jspdavis*
  The bell shows the band's alerts (tracking updates left out) by day, with
  place names.
- [x] 🗳️ **Publish the hosted pages** · *24 Oct; 1.5 live since*
  Published as final without the adviser review, at the team's decision.
  `CONSENT_VERSION` moves with it.
  Where: [`privacy-and-consent.md`](privacy-and-consent.md) §2
- [x] 🟩 **Layers button on Track** · *26–27 Oct, jspdavis*
  Auto, Street, Satellite, Outdoor and Topo, remembered per phone.
- [x] 🟩 **Check-in card, alert cards, contact dialog** · *27 Oct, Jehan*
  The check-in card (now the signal stub), restyled alert rows and sheet,
  tap a contact to edit.
- [x] 🟩 **Re-centre button** · *27 Oct*
  The round target button re-centres on the band and zooms back in.
- [x] 🔧 **Mock sender lint errors** · *27 Oct*
- [x] 🔧 **Clear the Google photo cache on sign-out** · *27 Oct*
- [x] 🗳️ **Approve the release manifest** · *27 Oct, James (owner)*
  Seven permissions, including the three for alert notifications. Anything
  new needs James's approval again.
  Where: [`notifications.md`](notifications.md) §5
- [x] 🔧 **Remove `.vs/` from the repo** · *27 Oct*
- [x] 🔧 **Changelog catch-up** · *27 Oct*
