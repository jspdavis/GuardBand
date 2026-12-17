# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

> Picking this up cold? Read [docs/handoff.md](docs/handoff.md) first — current state, open items and the traps that have already cost time.

GuardBand is an Android (Kotlin) companion app for an IoT wrist-worn safety band (ESP32 + Air780E 4G LTE + NEO-6M GPS). The band itself sends SMS to emergency contacts and writes alerts directly to Firebase Realtime Database over REST; the app reads that data so guardians can watch in real time. The real firmware does not exist yet. A **Wi-Fi prototype** does: `firmware/guardband_band/` (ESP32, one button, one LED and an OLED that shows the pairing QR code; since 2026-12-17 no GPS or modem on the bench, so the laptop's Windows location over Serial is its only real position, else simulated; two taps cancel a panic; during a panic it also feeds the live incident page, `shares/{token}`; it always writes as its own band, never `guardband-001`; see "Band firmware (prototype)" in `README.md`, which also holds the demo day checklist), and a phone can still act as the band (see "Mock sender" below). This is an academic project; the requirements are FR-01..FR-11 in README.md.

## Build & test

Single-module Gradle project (`:app`). AGP 8.3.2, Kotlin 1.9.24, compileSdk/targetSdk 34, minSdk 24, Java/JVM target 1.8. Versions live in `gradle/libs.versions.toml`; only CardView is declared inline in `app/build.gradle.kts`.

```bash
./gradlew assembleDebug                      # build debug APK
./gradlew installDebug                       # install on a connected device/emulator
./gradlew testDebugUnitTest                  # JVM unit tests
./gradlew testDebugUnitTest --tests "com.example.guardband.ExampleUnitTest"   # single test class
./gradlew connectedDebugAndroidTest          # instrumented tests (needs a device)
./gradlew lint
```

On Windows, use `gradlew.bat` (or `./gradlew` from Git Bash), with `JAVA_HOME` pointing at Android Studio's bundled JBR. There are 1825 JVM unit tests on `mvvm-main` (1813 passing on 2026-12-12 with `feature/alarm-sound` merged; the Add from your Circle dialog added 12, its package's suite passing; 1866, all passing, with `feature/web-share` merged on 2026-12-12; the same 1866 all passing on `feat/stitch-ui` with the 3D band on 2026-12-14; 1870, all passing, there with the Notifications menu on 2026-12-15, and on `mvvm-main` once it merged that day; 1903, all passing, with the band's gestures and the edge swipe on 2026-12-16, on both; 1913, all passing, on `feature/band-pairing-qr` the same day, and on `feature/band-live-tracking`, which adds none), under `app/src/test` (and the debug-only Mock Sender's and mock band's in `app/src/testDebug`); the test doubles are in `app/src/test/.../testing/`. Instrumented tests are still only the template. `./gradlew lintDebug` last passed with no errors (warnings only) on 2026-12-16 (`feature/band-live-tracking`). The firmware compiles with the IDE's bundled `arduino-cli` (`compile --fqbn esp32:esp32:esp32 --libraries <sketchbook>/libraries`; 87% of flash on 2026-12-16 with the live page). Its live-page logic, `firmware/guardband_band/share_wire.h`, has a host test, `firmware/tests/share_wire_test.cpp` (g++ from MSYS2, 64 checks), and `tools/web-share/firmware-bodies.mjs` writes its bodies through the real rules in the emulator (57 checks); docs/web-share.md §12. The rules' emulator suite (`tools/rules-tests`, `firebase emulators:exec`) passes 434 of 434 (with the `type` index, database-rules.md §16), and 461 of 461 with the display name rules (§17), and 516 of 516 with the web share rules (§18). The live page's logic has its own `node --test tools/web-share/state.test.mjs` (27 cases). On Windows the CLI leaves the database emulator's `java` running after `emulators:exec`, holding port 9000: stop that process (its command line names `firebase-database-emulator`) before the next run.

`app/google-services.json` is required for the `com.google.gms.google-services` plugin. It points at the Firebase project `guardband-aae65` (RTDB only, `asia-southeast1`, Spark plan, so there are no Cloud Functions).

## Branches matter

Each branch holds a deliberately different architecture. Check which one you are on before you change anything.

**On GitHub, `mvvm-main` is called `dev`** (renamed on the remote on 2026-12-12). The local branch keeps the name `mvvm-main` and tracks `origin/dev`, so push it with `git push origin mvvm-main:dev` (or a plain `git push`). Wherever this file says `mvvm-main`, the remote branch is `origin/dev`; `origin/mvvm-main` no longer exists. A clone made before the rename fixes its tracking with `git fetch --prune`, then `git branch -u origin/dev mvvm-main`.

| Branch | Purpose |
|---|---|
| `main` | Kept on the **same commit** as `mvvm-main` (`origin/dev`): after it is pushed, `main` is fast-forwarded to it (`git push origin mvvm-main:main`), never merged with `--no-ff`. Teammates push to `dev` only (since 2026-10-27; it was `mvvm-main` on the remote until 2026-12-12). Left at `ce68939` while `dev` moved on to `bbc6d97`, then **fast-forwarded with the web share merge on 2026-12-12**, and again with the `feat/stitch-ui` merge on 2026-12-16; move it only when asked. |
| `mvvm-main` | The real product build (MVVM). **`dev` on GitHub** since 2026-12-12; the local name is unchanged. |
| `mvp-checkpoint` (+ `-local-backup`, `-phone`) | Instructor-assigned checkpoint that must stay **strict MVP** (Login, Register, Forgot Password, Change Password, Dashboard). Kept separate so it doesn't mix with product work. |
| `mvvm-jedd`, `ishi` | Individual teammates' working branches |
| `feature/firebase-auth` | Cut from `mvvm-main`. Firebase Auth + the `users/{uid}` profile. |
| `feature/safety-tab` | Cut from `mvvm-main` after the Circles merge (2026-12-09). The Safety tab: three contacts, the picker, the band's copy (`devices/{band}/contacts`) and notice 1.6. Not merged, not pushed; it must stay mergeable on its own as the fallback for `feature/single-circle`. |
| `feature/single-circle` | Cut from the tip of `feature/safety-tab` (2026-12-10). One Circle per band, primary guardians, the user's phone number, the panic alarm. Batches A, B and C1 and the docs (to `132efd2`); device-tested by James and **pushed to `origin` on 2026-12-10** for team testing, not merged. Its rules (database-rules.md §13 to §15) **are published**, confirmed 2026-12-10, so builds older than this branch lose Circle creation and some pairing. C2 (escalation) and a real band cancel signal wait for a decision. See "Single Circle" below. **Merged into `mvvm-main` on 2026-12-11** with `feature/ui-design`, and pushed that day. |
| `feature/ui-design` | Cut from the tip of `feature/single-circle` (2026-12-10). UI design fixes and screens built from Jul's Stitch mockups. Layout and styling work; data, rules and permissions are not its job. Committed as `19f91df` and **merged into `mvvm-main` on 2026-12-11**, bringing `feature/single-circle` with it; pushed that day. |
| `feature/track-always-pin` | Cut from `mvvm-main` at `8eb41d8` (2026-12-11). Alerts read by type, so tracking no longer pushes a panic out (the `type` index, database-rules.md §16, published); the band's face always on Track at its last known position (red, amber once acknowledged, stale, live; notice 1.7, `CONSENT_VERSION` 1.7, `MINIMUM_VERSION` still 1.6); the low-battery signal stub. Device-tested by James and **merged into `mvvm-main` and pushed on 2026-12-11**. Phase 3 (wearer phone check-ins) has its decisions recorded and is not started. |
| `feature/alert-offer` | Cut from `mvvm-main` at `86fc2f8` (2026-12-11). Alert notifications offered: after a join and a wearer's pairing in setup, once on a promotion to primary guardian (Batch A), and a reminder card on Track for a primary guardian whose alerts are off (Batch B); docs/notifications.md §11 to §13. The wearer-side "alerts off" indicator (Batch C) is deferred (§10). No permission, dependency or rules change. Device-tested by James (checks 25 to 36) and **merged into `mvvm-main` on 2026-12-11**. |
| `feature/track-sheet-views` | Cut from `mvvm-main` at `35dd196` (2026-12-11). Track's sheet per view: the own band keeps the members and recent alerts and gains the invite plus (Safety → Circles); a guarded band shows the wearer's profile card (status in the Device tab's words, never "Online"; the address by `BandPosition.of`, no new geocoding). [docs/circles.md](docs/circles.md) §18. **Merged into `mvvm-main` and pushed on 2026-12-12.** |
| `feature/display-name` | Cut from `mvvm-main` at `5169593` (2026-12-12). A display name: a nickname of up to 20 characters, set on the Device tab in place of the emergency contacts count, shown to the account's Circles instead of its name (the first name until one is chosen; the full name only to its own account; the band's text keeps the first name). `users/{uid}/displayName` plus a copy in every member record, one write. Notice 1.8, `CONSENT_VERSION` 1.8, `MINIMUM_VERSION` still 1.6. Its rules (database-rules.md §17) **are published** (confirmed 2026-12-12); notice 1.8 was deployed with 1.9 on 2026-12-12. [docs/circles.md](docs/circles.md) §19, [docs/device-tab.md](docs/device-tab.md) §5a. **Merged into `mvvm-main` on 2026-12-12**, not pushed. |
| `feat/stitch-ui` | Cut from `mvvm-main` at `ef59596` (2026-12-12) as `fix/ui-fixes`, renamed when it was pushed. The Stitch mockups for sign-up, Track and the Safety tab (Members and Invite, hold for the member and contact dialogs, Watching cards with the wearer's photo, a Reporting dot and a band strip read only while Watching shows). **Merged into `mvvm-main` and pushed on 2026-12-12**; the branch itself is pushed too, at `4ef9556`. The Safety illustrations and the dialogs' own surface came after, on `mvvm-main` directly (`711b9fa`). **Stitch work continues here** (2026-12-12): fast-forwarded to `mvvm-main` at `14b6ff7` for the Device tab mockups, the shared band picture (`art_band`), Track's 5% larger sheet text and the switcher's dim over the bottom bar; committed as `6010049`, **merged into `mvvm-main` and pushed on 2026-12-12**. Fast-forwarded again to `ce68939` the same day for the Safety tab's Add from your Circle dialog (multi-pick, `CirclePick`; [docs/circles.md](docs/circles.md) §17.4), committed as `feb16f7` and **merged into `mvvm-main` on 2026-12-12** (`ed4c57b`) and pushed to `dev`; the branch itself is pushed at `feb16f7`. **2026-12-14:** Jehan pushed the Device tab's 3D band on top of `ad88a65` (`095db49`, `d196afa`: `ModelBandView`, Filament, `assets/guardband.glb`); fixed the same day (a stray comma that broke the build, the teardown crash, scrolling from the band, drawing on demand) and onboarding's role step put back to `art_band`. [docs/band-viewer.md](docs/band-viewer.md) §9. **2026-12-15:** Ishi's Stitch screens for Settings, About, Account information, Alert notifications, Display, Changelog and Notifications (`e499252`, `bc94813`), merged into the branch (`5369ddf`); the Notifications menu (Inbox, then Alerts), scrolling for large text and 16 sp rows (`5e8beb2`). **Merged into `mvvm-main` (`e08e396`) and pushed to `dev` on 2026-12-15**, with the branch itself; `main` not moved. **2026-12-16:** Ishi's empty and error states (`e11ef85`, `16949da`); the band's tap, double-tap and coast, the edge swipe between tabs, the switcher's motion and dark dim, and the 3D band (still) on onboarding's role step (`a719d6e`). **Merged into `mvvm-main` (`09e2a84`), pushed to `dev` with the branch, and `main` fast-forwarded on 2026-12-16.** |
| `feature/panic-autonav` | Cut from `mvvm-main` at `8562a63` (2026-12-12). Panic auto-navigation: a guarded band's new panic takes the guardian to Track on that band while the app is open (once per panic, never the own band, never an answered panic), and a guarded band's panic notification, the alarm included, opens Track on it ([docs/notifications.md](docs/notifications.md) §14). No permission, dependency or rules change. **Merged into `mvvm-main` on 2026-12-12** (`959a498`), not pushed. |
| `feature/alarm-sound` | Cut from `mvvm-main` at `08fe360` (2026-12-12). A choice of panic alarm sound on Settings → Alert notifications, for everyone: the phone's alarm sound (the default) or five generated tones (`tools/alarm-sounds/generate.py`, CC0), saved per phone; a 4 s preview on the alarm stream that a real alarm stops ([docs/notifications.md](docs/notifications.md) §15). No permission, dependency, channel or rules change. **Merged into `mvvm-main` on 2026-12-12** (`c1985bd`), not pushed. |
| `feature/circles-roles` | Cut from `mvvm-main` (2026-12-05). Circles and roles in four batches ([docs/circles.md](docs/circles.md)); **merged into `mvvm-main` and pushed on 2026-12-07**. Its rules **are published** (confirmed 2026-12-07), so builds older than this branch lose Circles, watching and pairing. |
| `feature/band-pairing-qr` | Cut from `mvvm-main` at `9b83ae7` (2026-12-16). The firmware for the new circuit (one LED on GPIO25, the button on GPIO14, a NEO-6M on UART1 32/33, an SSD1306 OLED on 21/22, the Air780E left unpowered with its pins 26/27 as inputs): always its own band id, a QR code of `GB:<band id>` on the OLED while unpaired, pairing learnt from `devices/<id>/ownerUid` (null, or Permission denied once owned). The app's pair step scans it (`BandQrScanner`, **zxing-android-embedded 4.3.0**, on the phone; **`CAMERA`, the eighth release permission**, chosen over Google's code scanner, whose ML Kit sends Google usage analytics); `BandIdInput.fromScan` needs the prefix. No rules, notice or consent change. Pairing **device-tested** on the new circuit and **`CAMERA` approved**, both 2026-12-16. The live share mirror is `feature/band-live-tracking`'s. [docs/device-pairing.md](docs/device-pairing.md) §11. **Committed as `daf4a07`**; not merged, not pushed. |
| `feature/band-live-tracking` | Cut from `feature/band-pairing-qr` at `daf4a07` (2026-12-16), which holds both the web share page and the new firmware. The band writes the live incident page during a panic ([docs/web-share.md](docs/web-share.md) §15): it reads `devices/{band}/shareToken` and the band copy's `wearerName` with its own sign-in (once paired, and the token again at every panic; kept in flash, never printed), PUTs the start after the panic lands, PATCHes each tracking update (one per update, unchanged positions included; `SHARE_WRITE_INTERVAL_MS` 5 s, FR-09's real pace 60 s), and PATCHes the end ahead of a cancel's check-in and at tracking's 30 minutes (retried 5 s, 15 s, then 60 s for 5 min). The bodies and timing are `share_wire.h` (pure C++, host-tested); the OLED shows `LIVE`, and Serial has `LIVE`. No rules, app, notice or permission change. **Merged into `mvvm-main` as `def14cd`** (2026-12-17) with `feature/band-pairing-qr`. |
| `feature/band-bench-no-gps` | Cut from `mvvm-main` at `def14cd` (2026-12-17). The firmware for the bench circuit as it is now (button GPIO14, LED GPIO25, OLED 21/22; the NEO-6M and the Air780E removed with their code and pins; the laptop's `GPS,` line is the only real position, else simulated; the OLED's `Pos:` and `Live page:` rows). The panic cancel is **two taps within 2 s** during a panic (pending or tracking), the 5 s hold gone, on the band and in the Mock Sender's `BandButtonDecoder`; a hold during a panic does nothing. **The cancel's CHECKIN stops the panic alarm**: any CHECKIN after a panic (`PanicAlertDecider.cancelledOnBand`, from the alert watch's existing history listener), reversing "a check-in never ends a panic" (chosen 2026-12-17 over a cancel field; notifications.md §9, §10). No rules, schema, notice or permission change. Committed as `11dd5c2`, **merged into `mvvm-main` (`70d9861`) and pushed to `dev` on 2026-12-17**; `main` not moved. |
| `feature/web-share` | Cut from `mvvm-main` at `96b72ee` (2026-12-12). The live incident page: a per-band share token (`devices/{band}/shareToken`, 128 bits, written once by the owner's app), a mirror `shares/{token}` the band writes during a panic, and `/live#<token>` on Hosting, which anyone holding the link can watch with no app (2 h expiry, enforced by the rules). The Mock Sender mirrors (temporary); the panic text carries the live link plus the Maps link; Safety → Contacts has a Live tracking link card for the wearer. Notice 1.9, `CONSENT_VERSION` 1.9, **`MINIMUM_VERSION` 1.9** (everyone agrees again). [docs/web-share.md](docs/web-share.md) is the firmware's contract; the rules are database-rules.md §18. **Its rules (§18) are published and Hosting is deployed** (with notices 1.8 and 1.9), both by James, confirmed 2026-12-12. **Merged into `mvvm-main` (`9988275`), pushed to `dev` and `main` fast-forwarded on 2026-12-12**; the branch itself is not pushed. See "Live incident page" below. |

Do not port MVVM code into the MVP checkpoint branches, or MVP code into the MVVM branches.

## Architecture (MVVM, on the `mvvm-*` and `feature/*` branches)

View ↔ ViewModel ↔ Repository. Pre-auth screens are Activities. After login, everything lives in one host Activity, `HomeActivity`, whose tabs and pushed screens are **Fragments**. That's the one deliberate exception to "every screen is an Activity" (see "Home host" below and `docs/home-host-and-bottom-nav.md`). There is no MVP code left (no Contracts, Presenters or `base/`).

```
com/example/guardband/
├── data/
│   ├── model/            User, UserRole, EmergencyContact, Alert (+ AlertType), AlertStatus, CheckIn,
│   │                     ConsentRecord, ProfileState, SignInProvider, GoogleSignInOutcome, Place,
│   │                     PairedBand (+ BandRelation), Circle (+ CircleMember, CircleRole)
│   │                     (plain data classes; no passwords)
│   ├── repository/       AuthRepository (suspend, Result<T>)
│   │                     ContactRepository (observe = Flow<Result<T>>; CRUD = suspend)
│   │                     AlertRepository (Flow<Result<T>>, live reads)
│   │                     BandRepository → FirebaseBandRepository (the worn band and every guarded
│   │                     Circle's band; claimBand, and Delete account's removeOwnBandRecords and
│   │                     wipeOwnBandReports), BandList (pure: worn band + Circle bands, no demo band
│   │                     since 2026-12-06), BandIdInput (pure: what a band id may be), BandSelection
│   │                     (pure: which band is shown), BandSelectionStore (the band Track shows, per
│   │                     phone; a tapped notification writes it too), WatchedBandAlertRepository (the
│   │                     AlertRepository that follows them)
│   │                     CircleRepository → FirebaseCircleRepository (+ CircleError),
│   │                     CircleSelectionStore (Track's view choice, per phone; see "Circles"),
│   │                     InviteCode (8 characters), PendingInviteStore (a /join link waiting for
│   │                     sign-in), ServerTime (the server clock offset, for invite expiry)
│   │                     UserProfileRepository (reads/writes users/{uid}, incl. the atomic finalize)
│   │                     AuthError + FirebaseAuthErrorMapper (typed auth failures)
│   │                     ContactError + AlertError + FirebaseDatabaseErrorMapper (typed RTDB failures)
│   │                     AlertParser (wire map → Alert; pure, so it is unit-testable)
│   │                     ContactFields (the one on-disk shape of a contact)
│   │                     ProfileProvisioning (when a sign-in may write users/{uid}; both paths)
│   │                     PlaceRepository → GeocoderPlaceRepository (alert coordinates → place names)
│   │                     Firebase* = live; InMemory* + InMemoryStore = test doubles
│   ├── DeviceConstants.kt      DEFAULT_DEVICE_ID = "guardband-001", the retired demo band:
│   │                           claimBand refuses it, and the test seed still uses it
│   ├── FirebaseProvider.kt     the one FirebaseAuth / FirebaseDatabase instance
│   └── RepositoryProvider.kt   manual wiring; swap implementations here
├── ui/
│   ├── registration/   RegistrationActivity: sign-up's screens extend it, always light (see "Dark mode")
│   ├── splash/         Splash → Home if signed in, else Welcome on a fresh install, else Login (2 s countdown)
│   ├── welcome/        WelcomeActivity: once per phone, signed out, before Login (WelcomePrefs; 2026-12-10)
│   │                 WelcomeIllustrationView draws its picture (map circle, rim, AI-generated face pins;
│   │                 WelcomeIllustrationGeometry, pure); the map is OpenStreetMap data, credited on screen
│   ├── auth/           GoogleIdTokenProvider + GoogleIdTokenResult (the only androidx.credentials users)
│   ├── avatar/         AvatarPhoto (pure: which Google photo, if any) + AvatarImage (the Coil binder);
│   │                 the Device tab's avatar, photo or initials (Track's avatar was removed 2026-10-19)
│   ├── login/          Google only since 2026-12-05: picture in a bubble on the green hero, "Continue with" and a
│   │                 square Google button (Stitch mockup, 2026-12-11)
│   │                 (ui/signup/, the old sign-up Contacts, Consent and Welcome screens, was deleted
│   │                 2026-12-06: a new account meets the consent gate, then onboarding)
│   ├── consent/        ConsentRequiredActivity: the consent step the Home gate sends an account with
│   │                 no consent record, or one older than 1.9 (1.6 before feature/web-share), to (sign-up's layout, relabelled);
│   │                 ConsentGate (pure) decides
│   ├── onboarding/     after consent, behind the Home gate: role (wearer or guardian), pair a band,
│   │                 then (linear, never gate steps) an optional Circle with its code and optional
│   │                 emergency contacts (wearer, gate mode), or join one; the gate mode ends on "You're all
│   │                 set" (OnboardingScreen.DONE, 2026-12-11). OnboardingMode GATE / PAIR
│   │                 (Device tab: pair only, no Circle) / JOIN / CREATE (Track's New Circle);
│   │                 the gate mode runs as OnboardingGateActivity, always light. The pair step scans
│   │                 the band's QR code (BandQrScanner, the only ZXing user; 2026-12-16) or takes a typed id
│   ├── invite/         JoinLinkActivity: the /join App Link, which holds an invite code
│   ├── reset/          New Credentials, opened by the App Link in a reset email (no request screen
│   │                 since 2026-12-05: a dead link leads back to Login);
│   │                 EmailActionLink routes the other email links (verifyEmail) away first
│   ├── verify/         VerifyEmailActivity: applies the code from the verification email;
│   │                 VerifyRequiredActivity: the gate an unverified password account meets instead of Home
│   │                 ResetLinkParser (pure; the trust boundary) + ViewModel
│   ├── loading/        1.8 s transition → Home (Back blocked)
│   ├── home/           HomeActivity: bottom-nav host + second auth gate and the account gate (HomeViewModel:
│   │                 deletion, consent, onboarding); a tapped alert notification's band
│   ├── track/          Track tab (default): one band at a time: the signal stub (TrackSignal, 2026-12-07:
│   │                 the band's latest check-in or alert; a tap shows it on the map), the switcher pill
│   │                 (TrackViews: "My band", then each Circle guarded, plus Join and Manage; a sheet
│   │                 from the top over a dim since the Stitch mockups, 2026-12-12),
│   │                 the emergency-contact prompt (ContactPromptPrefs), and the map, always shown but
│   │                 with the band on it only during a panic or tracking (2026-12-07); bell + gear (top right),
│   │                 round re-centre (target) button, layers button
│   │                 (MapLayer: Auto / Street / Satellite / Outdoor / Topo), and the recent-alerts
│   │                 bottom sheet (RecentAlertsPanel, with the Circle's members; See all → Alert history)
│   │                 BandStatus + OsmdroidConfig (pure helpers; see "Track and map")
│   │                 BandMarkerFace (pure: photo or initials) + BandMarkerIcon (draws the band's marker)
│   ├── circle/         CircleManagementActivity: rename, invite code, members, leave (a guardian) or
│   │                 delete (the owner). **Deleted on `feature/single-circle`**: the Safety tab manages
│   │                 the one Circle there
│   ├── contacts/       Safety tab ("Contacts" until 2026-12-05; names in code still say contacts): three
│   │                 pills, one section at a time (SafetySection, SafetyPanels; 2026-12-11): Circles,
│   │                 Contacts, Watching; HomeViewModel.safetySection asks for one. Contacts: at most
│   │                 three (SafetyContactRules), Pick from contacts (PhoneContactPicker, no permission) or
│   │                 Add manually into one editor (First and Last name over the one stored name, ContactNames), delete (the
│   │                 contact dialog, opened by holding the row; a tap does nothing), a reason on
│   │                 each row the band does not text. (Search, relationship, the Emergency star and the
│   │                 Assigned guardian card were removed 2026-12-09.) Stitch safety_* mockups (2026-12-12):
│   │                 a card per contact (item_safety_contact; onboarding keeps item_contact), the Circles
│   │                 list starts with "You" and holding a guardian's row (not a tap) opens a member dialog (Make primary /
│   │                 Remove primary status, Remove from circle; RoleBadge), Watching cards have View Map
│   │                 (HomeViewModel.onViewCircleOnTrack → HomeEvent.ShowTrack), the wearer's photo (one
│   │                 members read per guarded Circle) and a band strip + Reporting dot from one
│   │                 devices/{band}/latest listener per guarded band, **only while Watching is on screen**
│   │                 (SafetyCircleViewModel.setWatchingVisible; BandReport, BandPosition, short place name)
│   │                 No roles: everyone gets the same three tabs (rolled back 2026-11-02)
│   ├── alert/          AlertHistoryFragment (pushed from Track's See all): latest status + incident history;
│   │                 AlertViewModel is host-scoped and also feeds Track's recent-alerts panel;
│   │                 panic status chips (incidentStatus/{band}/{seq} since 2026-12-06); Clear history
│   │                 was removed 2026-12-06
│   ├── device/         Device tab (the Profile tab until 2026-10-27; Stitch device mockups 2026-12-12):
│   │                 account header, band picture, band card (Reporting strip + battery), display
│   │                 name (2026-12-12, in place of the contacts count; DisplayNameRepository), own
│   │                 phone number, Pair a band / Switch to a new band → onboarding's pair step
│   │                 (OnboardingMode.PAIR); both editors are Stitch dialogs.
│   │                 (The Connect dialog and the watcher classes were deleted 2026-12-06.)
│   ├── bandviewer/     BandViewer (the interface the Device tab knows) + ModelBandView: the band as a
│   │                 3D model (assets/guardband.glb, Filament; feat/stitch-ui, 2026-12-14), else
│   │                 TurntableBandView: a turntable of frames from assets/band_turntable/;
│   │                 TurntableMotion (pure maths)
│   ├── settings/       pushed from Track's gear; holds Log Out, the Account information row and, on debug builds only, the Mock Sender row (utils/MockSenderLink).
│   │                 A chevron means another screen of the app (no Device information row since 2026-10-28)
│   ├── display/        DisplayActivity, opened from Settings: the theme (ThemeChoice, DisplayPrefs)
│   ├── about/          AboutActivity, opened from Settings: version and the Privacy Notice row
│   │                 (a web page, so no chevron)
│   ├── account/        AccountActivity (Account information), opened from Settings;
│   │                 its Password section (PasswordOption) shows a Google account a "Managed by Google"
│   │                 empty state (Change password was removed 2026-12-05); Delete account sits in its
│   │                 danger zone (DeleteAccountViewModel)
│   ├── changelog/      ChangelogActivity, opened from Settings; Changelog.entries is the progress log
│   └── notifications/  pushed from Track's bell: a menu, Inbox then Alerts (NotificationsPage, 2026-12-15;
│                     Back on a page returns to the menu). Alerts: the band's non-tracking alerts by day with place
│                     names (NotificationsViewModel, Fragment-scoped, its own history subscription),
│                     filtered by chips: All, Panic, Check-in, Low battery (InboxFilter, 2026-12-11). Inbox:
│                     messages from the team, empty (no source yet). Also the opt-in alert watch:
│                     AlertNotificationsActivity (the switch, opened from Settings),
│                     AlertWatchService (foreground service, one listener per band in AlertWatchTargets)
│                     + AlertWatch (start/stop), AlertNotifier (channels, wording, one tap intent per band),
│                     AlertNotificationDecider (pure) + AlertNotificationPrefs
└── utils/
    ├── InputValidator.kt       shared input predicates (no messages)
    ├── PasswordCriteria.kt     which password rules the typed pair satisfies
    ├── HostedPages.kt          URLs of the pages served from the Hosting domain
    └── MockSenderLink.kt       the debug-only Mock Sender's action + whether to offer its Settings row
                                (and the onboarding pair step's Open Mock Sender)
```

**Auth, the user profile, contacts and alerts are all on Firebase** (see "Firebase", "Contacts and profile data" and "Alert data" below). Nothing in the app reads `InMemoryStore` any more; it is the unit tests' backing store.

`InMemoryAuthRepository`, `InMemoryContactRepository` and `InMemoryAlertRepository` are still in the tree but are **not** wired into `RepositoryProvider` — they are the unit-test doubles for the Firebase implementations and return the same `AuthError`s / `ContactError`s / `AlertError`s, so each pair stays interchangeable. `InMemoryStore.replaceContacts` exists purely as a test seam, because `addContact` assigns its own id.

`ui/dashboard/` and `res/layout/activity_dashboard.xml` are gone, replaced by `ui/home/`. Their leftover strings are gone too. (The CardView dependency is in use again: the 2026-10-13 redesign wraps its pill buttons in CardViews.)

Conventions (copy `ui/login/*` as the reference):
- **State:** one `XUiState` data class per screen, held in a `MutableStateFlow` and exposed as a `StateFlow`. Update it only with `_uiState.update { it.copy(...) }`.
- **Events:** one-shot events (navigate, toast) go in a sealed `XEvent` sent through `Channel(Channel.BUFFERED)` and exposed with `receiveAsFlow()`. Never encode navigation as state. A screen with no state of its own (Splash, Loading) has events only.
- **ViewModels** take repositories through the constructor and hold no `Context` or View. They expose `companion object { val Factory = viewModelFactory { initializer { XViewModel(RepositoryProvider.…) } } }`, and Activities use `by viewModels { XViewModel.Factory }`; plain `by viewModels()` is fine when there are no dependencies. User-facing messages are `MSG_*` constants in the ViewModel — including the wording for every `AuthError`, which each screen maps itself in a private `messageFor(error)`. Those messages stay in Kotlin rather than `strings.xml` precisely because a ViewModel holds no `Context`.
- **Activities** bind views with `findViewById`, forward raw input and clicks, render state, and execute events (Toast, `startActivity`, `finish`). They collect each flow in its own `lifecycleScope.launch { repeatOnLifecycle(STARTED) { … } }`. Building `Intent`s stays in the Activity.
- **Wizard data** moves between screens as Intent extras. The Activity passes the extras into the ViewModel's click handler, and the navigation event carries the data back. (The sign-up wizard that used this is gone; onboarding keeps its steps in one ViewModel.)
- **Exception:** `ui/reset/ResetSuccessActivity` and `ui/changelog/ChangelogActivity` have no ViewModel. Each is a static screen whose only action is navigation. (`ForgotSuccessActivity` was another; it and the whole Forgot Password flow are gone. `NotificationsFragment` was another until the inbox got real data.)

### Home host (Fragments)

- **No Navigation Component.** `HomeActivity` drives a `BottomNavigationView` (`menu_home_bottom_nav.xml`) with a manual `FragmentManager`: each Fragment is added once by tag, then shown or hidden, so tab state survives switches. Don't add `replace()`, a back stack, or a nav graph. The tags, and how a saved one is read back, are `HomeDestinations`. **The one exception is the Incident view** (`HomeDestinations.INCIDENT`, 2026-10-27): `HomeActivity.showIncident` adds a new `IncidentFragment` (panic number in its arguments) each time one opens, and `show()` **removes** it whenever anything else is shown, so its live RTDB listener ends with it. Back from it returns to the screen that opened it (`incidentReturnTag`: Track or Alert history), not to the last tab. Don't make it added-once-and-hidden: its listener would then run until Log Out.
- **Tabs (three, labelled with an indicator since the Stitch Track mockups, 2026-12-12; icon-only before):** Track (default), Safety (Contacts until 2026-12-05), Device (Profile until 2026-10-27; a saved `home_profile` restores to Track). **Pushed screens:** Settings (gear) and Notifications (bell), opened from any tab's top bar, and **Alert history**, opened from "See all" on Track's recent-alerts panel. While one is showing, the bottom bar is hidden, and Back (or the screen's back arrow) returns to the last tab and brings the bar back. Back on a tab exits. There is no Alert tab (removed 2026-10-19): Track shows the newest alerts, and the full history is the pushed screen. A restored tag the host no longer has (the old `home_alert`) falls back to Track.
- **Edge swipe between tabs (2026-12-15, `ui/home/EdgeSwipe`, docs/home-host-and-bottom-nav.md §4):** a swipe in from a 24 dp strip at the right edge goes to the next tab, from the left edge to the previous one, no wrap-around, only on a tab. The strip sits **just inside the system's Back zone** (the `systemGestures` inset); never exclude that zone, or the edges lose Back. Watched in `HomeActivity.dispatchTouchEvent`, claimed only past the slop and clearly sideways, so taps and the map's pans elsewhere are untouched. **It moves like a pager** (both tabs' views translated with the finger, then a glide); the fade in `show()` is for bar taps only, so a swipe never goes through `show()`.
- **Auth gate (two checks):** `SplashViewModel` routes on `isLoggedIn()`, and `HomeViewModel` re-checks in `init` and emits `NavigateToLogin`. The second check used to be the load-bearing one, because the in-memory session died with the process; now that the session is `FirebaseAuth.currentUser` it rarely fires, and it is kept for a restore after the account was signed out or disabled elsewhere. Settings, Notifications and Alert history are inside the host, so they're covered too. Since 2026-10-14 the host also keeps the tabs covered until the account's record has been read (see "Consent gate").
- **Fragments follow the Activity conventions,** with these differences:
  - Use `Fragment(R.layout.x)`, and bind views in `onViewCreated` with `view.findViewById`.
  - Collect flows with `viewLifecycleOwner.lifecycleScope.launch { viewLifecycleOwner.repeatOnLifecycle(STARTED) { … } }`.
  - Get the screen's own ViewModel with `by viewModels { XViewModel.Factory }`. There are two exceptions, both host-scoped with `by activityViewModels { … }` so there is one instance and one listener: `AlertViewModel` (Track's panel, Alert history and the Device tab) and, since 2026-10-27, `ContactsViewModel` (the Contacts tab and the Device tab's count). **Don't turn either back into `by viewModels`**: the Device tab would then need a second listener.
  - Host navigation goes through the shared `HomeViewModel` via `by activityViewModels { HomeViewModel.Factory }` (e.g. Track's gear calls `homeViewModel.onSettingsClicked()`). The Activity executes the resulting `HomeEvent`; Fragments never cast `requireActivity()` to `HomeActivity`.
  - A pushed screen's back arrow calls `requireActivity().onBackPressedDispatcher.onBackPressed()`.
- **Lists** use `ListAdapter` + `DiffUtil` with `findViewById` in the ViewHolder (`ContactAdapter`, `AlertHistoryAdapter`).

Declared dependencies: AppCompat, Material, ConstraintLayout, CardView (the redesigned pill buttons), activity-ktx, fragment-ktx 1.8.2, RecyclerView 1.3.2, lifecycle-viewmodel-ktx and lifecycle-runtime-ktx 2.8.7, kotlinx-coroutines-android 1.9.0, kotlinx-coroutines-play-services 1.9.0, and the Firebase BoM 32.8.1 with **Auth** and Database (Analytics was dropped: no code called it, and it collected an advertising id on its own). The Track map adds **osmdroid-android 6.1.20** (see "Track and map"). Tests add kotlinx-coroutines-test and Robolectric. The Profile avatar adds **Coil 2.7.0** (pinned; the 2.x line works on a plain `ImageView`). On `feat/stitch-ui` (2026-12-14) the Device tab's 3D band adds **Filament 1.54.5** (`filament-android`, `gltfio-android`, `filament-utils-android`: compileSdk 34 fine, no permissions, about 29 MB of native libraries across four ABIs; [docs/band-viewer.md](docs/band-viewer.md) §9). OkHttp is declared `debugImplementation` for the mock sender, but release builds still ship it, transitively, as Coil's network fetcher. Everything except CardView now lives in `gradle/libs.versions.toml`. The pair step's QR scanner adds **zxing-android-embedded 4.3.0** and **zxing core 3.5.3** (2026-12-16: decodes on the phone, sends nothing; brings `CAMERA`). Not Google's code scanner: ML Kit sends Google usage analytics, and the notice says the app has none. Google sign-in adds **androidx.credentials 1.3.0**, **credentials-play-services-auth 1.3.0** and **googleid 1.1.1** — pinned there because newer versions need compileSdk 35 (see "Google sign-in" below).

## Firebase

Project `guardband-aae65` (RTDB only, `asia-southeast1`, Spark plan — so no Cloud Functions). Sign-in is **Google only** since 2026-12-05 (see "Google sign-in" below). Email sign-up, Forgot Password and Change Password were removed; what remains of password code serves accounts made before then, until the Email/Password provider is disabled in the Console (see "Email links and password accounts").

- **Firebase calls live only in repository classes.** No Firebase import belongs in an Activity, Fragment or ViewModel. `FirebaseProvider` owns the single `FirebaseAuth` and `FirebaseDatabase`; `FirebaseDatabase.getInstance()` takes the URL from `google-services.json`, so never hardcode it.
- **The session is `FirebaseAuth.currentUser`,** which the SDK persists, so it survives process death. `currentUser()` is synchronous and safe in a ViewModel's constructor, but it fills `id`, `name` (the Firebase display name, set at sign-up) and `email`, which is the whole of `User`. The Device tab's header still reads `users/{uid}` because the stored record is authoritative, but the screen is never blank while it waits.
- **Failures are typed.** Repositories return `Result.failure(AuthError)`, and `FirebaseAuthErrorMapper` maps `FirebaseAuthException.errorCode`, never the exception message — messages are localised and change between SDK versions. `AuthError` carries no message and suppresses its stack trace, so Firebase text cannot reach a log or a Toast.
- **No screen may tell an unknown account from a known one.** Email-enumeration protection stays on in the Console; nothing in the app may undo it (see "Error wording stays neutral" under "Google sign-in").
- **A reset email's link opens in the app, not a browser,** and there is **no typed verification code** — see "Email links and password accounts" below. Nothing like `otpPlain` or `pendingPassword` is ever written.
- **No PII in logs.** Never log a uid, an email, a token or Firebase error text.
- **Never overwrite `app/google-services.json` from another branch,** and don't touch it, `.firebaserc` or any signing config as a side effect of other work.
- **The Security Rules are deployed (2026-10-11), and `RTDBS-RULES.md` is the source of truth.** That file with every `"//"` key stripped *is* the live ruleset; the Console rejects the `"//"` keys. Change the file first, then paste the whole stripped file and publish, so the two cannot drift. **Since 2026-11-04 the Console runs Option A+ with band identity** (Jul's choice and publish): `devices/.../history` is append-only, and any band id but `guardband-001` can be written only by that band (`auth.uid == $deviceId`). **Since 2026-12-07 the Console runs the Circles and roles ruleset** (database-rules.md §12, the stripped file of `7d779f7`), confirmed live by the team that day; no agent diffed the Console text. **Since 2026-12-10 it runs `feature/single-circle`'s** (§13 to §15, the stripped file of `5e855ac`), published by James and confirmed that day, also not diffed. **Since 2026-12-12 it runs `feature/web-share`'s** (§18: `devices/{band}/shareToken` and `shares/{token}`), published by James and confirmed that day, not diffed. The A+ text of 2026-11-04 (§9) is the last earlier text on record. `RTDBS-RULES-CONSOLE.json` is the stripped copy: change the `.md`, then regenerate the JSON with `tools/rules-tests/strip.mjs`, never by hand. [docs/database-rules.md](docs/database-rules.md) has the path inventory, the `devices/` options, the Rules Playground tests (the only test suite rules get; the project has no emulator suite), the rollout and the live text to roll back to. The `devices/` block was world-readable and world-writable before; the live ruleset closes it (a band writes only its own id, signed in anonymously; reads go to the band, its owner and its Circles' guardians). **`history` needs its own `.read`**, not just `$sequenceId`'s: a child's read never grants the parent, and the alert screens and the mock sender both read the list. Before the deploy that line was missing and both got 401.

## Google sign-in

**Credential Manager only.** The legacy `GoogleSignIn` / `play-services-auth` sign-in API is never used. `play-services-auth` is on the classpath solely because `credentials-play-services-auth` needs it as its backend provider; nothing imports it. Do not copy the Google sign-in code, the `default_web_client_id` placeholder or `play-services-auth` from `mvp-checkpoint-local-backup` — that branch uses the legacy API.

**The token flow has three layers, and each one knows the least it can:**

1. **Activity layer.** `ui/auth/GoogleIdTokenProvider` is the *only* class in the app that touches `androidx.credentials`. Credential Manager renders a sheet, so it needs an Activity context — which is exactly why a ViewModel must not own it. It returns a typed `GoogleIdTokenResult`: `Success(idToken)`, `Cancelled`, `NoGoogleAccount`, `NotConfigured`, `TemporarilyBlocked`, `Unavailable`, `Network` or `Unknown`. It never swallows an exception into null, and it rethrows `CancellationException`.

   **`NoCredentialException` covers three unrelated causes**, and reporting all of them as "No Google account on this device" sent people hunting for an account they already had (2026-11-24). `ui/auth/GoogleIdTokenFailure` tells them apart from the Play Services status the message carries: status **10** is `NotConfigured` (this build is not authorised for the project — an unregistered signing SHA-1), the "temporarily blocked" wording is `TemporarilyBlocked`, and anything unrecognised keeps the caller's fallback rather than guessing. **Status 16 is matched on wording, never on the number** — Play Services uses it both for the block and for "cannot find a matching credential". The catch-all `GetCredentialException` branch goes through the same classifier, because some Play Services versions deliver the status-10 text there instead.
2. **ViewModel.** Receives nothing but the token string (`onGoogleIdToken`) or a `GoogleIdTokenResult` (`onGoogleError`). No Context, no Credential Manager type. `Cancelled` is **silent** — the user dismissed the sheet on purpose and does not need to be told.
3. **Repository.** `AuthRepository.signInWithGoogle(idToken)` exchanges it with Firebase via `GoogleAuthProvider.getCredential(idToken, null)` + `signInWithCredential`, and returns a `GoogleSignInOutcome(user, isNewUser)`.

**`default_web_client_id` is generated**, not written. The Google Services plugin derives it from the web (`client_type: 3`) `oauth_client` entry in `google-services.json` and emits it into `app/build/generated/res/processDebugGoogleServices/values/values.xml`. Never hardcode a client ID, and never commit one to a source file.

**Every developer must register their own debug SHA-1** in the Firebase Console, then download the regenerated `google-services.json`. Google sign-in fails on an unregistered machine even though the app builds fine — the signing certificate is part of what Google checks. The release keystore's SHA-1 has to be added before any signed build. (`google-services.json` currently holds one Android `oauth_client` entry with one certificate hash.) **The app now says so itself:** an unregistered build reads "Google sign-in isn't set up for this build of the app", and a debug build logs the diagnostic plus the fix under tag `GoogleIdTokenProvider`. Get the fingerprint with `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`.

**`setFilterByAuthorizedAccounts(false)`** on `GetGoogleIdOption`, so the chooser offers every account on the device. With it true a first-time user is shown an empty sheet.

**Routing:** every sign-in goes to Loading, then Home, whose gate decides (2026-12-06): a new account has no consent record, so it meets `ConsentRequiredActivity`, then onboarding (role, pair, an optional Circle). `isNewUser` is still returned but no longer routes; the sign-up screens it used to open (Contacts → Consent in complete-profile mode → Welcome) were deleted. Consent is written for the **live session's** uid, never one carried in an Intent.

**The profile write is conditional.** A sign-in has no location to offer, so writing the profile on every sign-in would put an empty one over whatever the user had already set. `ProfileProvisioning` writes only when the account was just created or the record is confirmed absent; a *failed* existence read writes nothing, because it cannot tell "absent" from "unreachable". A failed write does **not** fail the sign-in — the session already exists by then. It ran on the email login too until that was removed (2026-12-05), so every session has a `users/{uid}` record behind it. (It was `GoogleProfileProvisioning` until the Alert-tab pass renamed it.)

**Error wording stays neutral.** `ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL` maps to its own `AuthError.AccountExistsWithDifferentCredential`, shown as "This email uses a different sign-in method." It must not name the other provider: saying "that address uses a password" confirms the account exists, which is the whole thing the shared invalid-credentials message exists to prevent.

**Log out clears the credential state.** `ui/auth/LoginNavigation.clearCredentialsThenGoToLogin` calls `GoogleIdTokenProvider.clearCredentialState()` before navigating (Log Out in Settings and a finished Delete account in Account information both go through it), so the chooser reappears instead of silently reusing the last account. It is bounded by a 2 s timeout and its failures are ignored — the user is already signed out of Firebase, so nothing may keep them on that screen. It also empties Coil's memory and disk caches (2026-10-27), so the signed-out account's Google photo does not stay on the phone; Coil loads nothing else, and osmdroid's map tiles are a separate cache it leaves alone. `HomeViewModel`'s failed auth gate does **not** clear either: that is a dead session, not a user logging out.

**Never log a token**, an account name or an email, here or anywhere else. **The one sanctioned log in this path** is `GoogleIdTokenProvider.logFailure`, which runs only under `BuildConfig.DEBUG` and prints only the exception's class name, one of `GoogleIdTokenFailure`'s four allow-listed `DIAG_` tokens, and the chosen result's class name. It never passes the exception to `Log` — that would print the provider's message inside the stack trace — and never the message itself, which can name an account.

**Not covered by tests:** the Firebase exchange inside `signInWithGoogle` and `GoogleIdTokenProvider` itself. Both need a real `FirebaseAuth` / Credential Manager, and the project declares no mocking library. The testable logic was extracted instead — `ProfileProvisioning` for the write rule, `GoogleIdTokenFailure` for telling the failures apart, the ViewModels for routing and wording.

## Email links and password accounts

> What was removed, what remains and why, the App Link, hosting and the
> fingerprints: [docs/auth.md](docs/auth.md). It replaced `forgot-password.md`
> and `email-verification.md` on 2026-12-05.

**Nothing in the app can create a password account, sign in with one or ask
for a reset email any more.** What is left serves password accounts made
before 2026-12-05 that may still hold a session on a phone: the reset and
verification link screens, the verification gate, `reauthenticateWithPassword`
for Delete account, and `AuthRepository.createAccount` and
`UserProfileRepository.finalizeSignUp`, which nothing calls since the sign-up
screens were deleted (2026-12-06). **Once the Email/Password provider is disabled
in the Console, all of it goes in one pass** (docs/auth.md §1).

**No typed-code reset without a server. Ever.** The Spark plan has nowhere
trusted to mint, store and compare a code, and a client-only version puts the
thing that authorises a password change exactly where an attacker already is.
**Do not build the wireframe's five-box "Code Verification" screen**; the
`password_resets` node in the `RTDBS-RULES.md` draft is a leftover, not a
design.

**Every Firebase email link is Firebase's own default handler**,
`https://guardband-aae65.firebaseapp.com/__/auth/action`, claimed by an Android
App Link onto `ui/reset/ResetPasswordActivity`. The project cannot move it
(`EMAIL_TEMPLATE_UPDATE_NOT_ALLOWED`). Without the app, the link completes in
Firebase's page in the browser.

- **The host and path are declared once**, as `resetLinkHost` /
  `resetLinkPath` in `app/build.gradle.kts` (manifest placeholders and
  `BuildConfig`). The third copy, `hosting/public/.well-known/assetlinks.json`,
  is served, not built, and is kept in step by hand.
- **An exact `android:path`, never `pathPrefix`**: `/__/auth/handler`, the
  OAuth redirect, is on the same host. **Never host a page of your own under
  `/__/`**: Firebase serves that prefix itself.
- **`ResetPasswordActivity` is the one `exported="true"` Activity in the
  app.** `ui/reset/EmailActionLink.routeOf` runs first and hands `verifyEmail`
  (and any mode the app does not handle) to the non-exported
  `ui/verify/VerifyEmailActivity`, which applies the code only after
  `checkActionCode` says `VERIFY_EMAIL`.
- **The parser is the trust boundary**, because an intent filter is a router,
  not a validator. `ResetLinkParser` re-checks scheme, host, path, `mode` and
  a non-blank `oobCode`, keeps the **first** occurrence of a repeated
  parameter, and fails with a bare `null`, since the URL holds the code.
- **The `oobCode` lives only in the ViewModel**: never an Intent extra, saved
  state, a log or analytics.
- **No `ActionCodeSettings`.** Handle-in-app links needed Dynamic Links, which
  shut down on 25 August 2025.
- **Password rules are `PasswordCriteria`'s, which are `InputValidator`'s**,
  so the reset screen can never refuse a password it just ticked green.

**The verification gate (2026-10-14).** `HomeViewModel` sends an unverified
**password** account to `ui/verify/VerifyRequiredActivity` (task cleared)
before the tabs (`EmailVerification.requiredBeforeUse`). Google accounts, and
accounts with no known provider, are never gated. It offers "I've verified my
email", Resend (60 s cooldown on an injected `Clock` and ticker), Log Out and
"Wrong email? Delete this account". **It is a product gate, not a security
boundary**: the Security Rules do not check `email_verified`, and must not on
`users/$uid`, because sign-up wrote the profile before anyone could verify.

**Hosting is deployed** (last 2026-12-12, notice 1.9 and `/live`) with **four** debug
SHA-256s in `assetlinks.json`: James's and three teammates'. Any other
developer's, and a release one, still has to be added and Hosting redeployed
(docs/auth.md §3).

## Contacts and profile data

The signed-in user's own record, separate from the band's `devices/` tree:

```
/users/{uid}/name
/users/{uid}/email
/users/{uid}/emergency_contacts/{pushId}/{name, phone}   (older records may still hold relationship, emergency)
/users/{uid}/consent/{accepted, acceptedAt, version}
/users/{uid}/photoUrl          (2026-12-03: the Google photo link, https only)
/users/{uid}/role              (wearer or guardian: a UI hint, never trusted by a rule)
/users/{uid}/band              (the one band this account wears; must be a band it owns)
/users/{uid}/phone             (2026-12-10: the account's own mobile, +639..., optional)
/users/{uid}/displayName       (2026-12-12: a nickname for its Circles, 1-20 characters; absent = first name)
```

**The display name** (notice 1.8, `DisplayNameWritePlan`) is copied into the
account's member record in every Circle it is in
(`circles/{c}/members/{uid}/displayName`) in the same write, and shown to
others in place of the name: `PersonNames.shown`, `CircleMember.shownName`,
`Circle.ownerShownName`. `CircleMember.displayName` and `Circle.ownerName`
stay the **full** name (initials, tie-breaks), shown only to the account
itself. The band's text keeps the first name. [docs/circles.md](docs/circles.md) §19.

`photoUrl`, `role` and `band` are covered by notice 1.5. **The band's copy** of
the contacts, `devices/{band}/contacts` (`BandContactsCopy`: up to three
`{name, phone}` and the wearer's first name), is written in the same update as
every contact change and every pairing (`ContactWritePlan`), readable by the
band and its owner only; notice 1.6 covers it ([docs/database-rules.md](docs/database-rules.md) §12.1).

- **There is no `location`.** It was a city or region typed at sign-up, and it was dropped with the sign-up revamp: the band's GPS is the real location, and a stale self-reported city on the Track chip was worse than nothing. The field, its sign-up step and its Profile/Track rows are gone — don't reintroduce it without deciding what reads it.
- **`phone` is always E.164.** `InputValidator.normalizePhoneToE164` is the only thing that decides the stored form: it takes `09XXXXXXXXX`, `639XXXXXXXXX` and `+639XXXXXXXXX` and stores all three as `+639XXXXXXXXX`, and it accepts any other number that is already valid E.164 (`+` and 8–15 digits), stored as typed. It strips spaces, hyphens, parentheses and dots first. ViewModels pass the phone through **untouched** — normalising in a screen would mean two places could disagree. **The Safety tab is stricter** (2026-12-09): `SafetyContactRules` accepts Philippine mobiles only, stored `+639XXXXXXXXX`, no two alike; `InputValidator` is left for the old paths. There is no `relationship` any more; an old record's is dropped by its next rewrite.
- **At most three, no minimum** (2026-12-09). `SafetyContactRules.MAX_CONTACTS` (3) counts what is stored: an account holding more from before can edit and delete but not add. The band texts the first three valid ones (`BandContactsCopy.select`); every other row says why it is not texted. The last contact can be deleted and the list can be empty. The private list's rules **cannot** count children; the band's copy is capped by its fixed keys `0`-`2`. `InputValidator.MAX_CONTACTS` (`Int.MAX_VALUE`) is kept only so old callers compile.
- **No "other" (non-emergency) contacts yet, deliberately.** Everything under `emergency_contacts` is someone the band texts, and the Privacy Notice gives that as *the entire reason* the numbers are collected. Storing contacts the band never texts needs a stated purpose first, then the notice, `CONSENT_VERSION` and the notice's version changed in the same commit. (The `emergency` star, which only sorted and badged, was removed on 2026-12-09.)
- **Every mutation is a transaction** on the `emergency_contacts` node, not a write to one child, so each check (the contact still exists) commits with its change. It mattered most while there were count bounds; there are none now.
- **Contacts are added on the Safety tab, or in onboarding's optional contacts step** (2026-12-06). The old sign-up step that required them is gone. A wearer meets the onboarding step after the optional create step, by Done on the invite or Skip (gate mode only): one button, "Skip" with none and "Continue" with some, both to "You're all set", then Track; no minimum. It is **not** a Home gate step and stores nothing about itself, so no existing account is sent to it. Its Add contact opens the Safety tab's editor, which offers "Choose from phone contacts" (the same picker); it reuses the Safety tab's cap, dialogs (`ui/contacts/ContactDialogs`), checks and wording (`ui/contacts/ContactInput`) and rows (`ContactAdapter`, remove only): there is one contact-entry implementation, keep it that way. Leaving it by Skip or Continue writes Track's prompt dismissal (`ContactPromptPrefs`), so the prompt is not shown straight after; it returns under its usual rule. A wearer with none sees a dismissible prompt on Track. [docs/circles.md](docs/circles.md) §3 and §14; [docs/signup-flow.md](docs/signup-flow.md) is the history.
- **Consent is recorded, not just collected.** `recordConsent` (the consent gate's Agree) writes `accepted`, a server `acceptedAt` and `UserProfileRepository.CONSENT_VERSION` in one write. Bump the version whenever `label_signup_consent_statement` changes what is being agreed to. `finalizeSignUp`, the old sign-up's atomic profile + contacts + consent write, shares its builder and has no caller left; it goes with the password code.
- **`saveProfile` merges, never replaces.** It `updateChildren`s its three fields. A `setValue` on `users/{uid}` would delete every emergency contact under it.
- **Reads:** contacts come from a `callbackFlow` over a `ValueEventListener` and the list is never edited locally, so what is on screen is what is stored. The profile is a one-shot suspend read (`fetchProfile`); the Device tab's header falls back to the session's values when the record is missing or the read fails. Track reads no profile at all and has had no avatar since 2026-10-19; its band marker shows the session's Google photo or initials ("Track and map"). RTDB disk persistence is **not** enabled.
- **Failures are typed and mapped by code.** `ContactError` + `FirebaseDatabaseErrorMapper`, on `DatabaseError.getCode()`, never on a message. That code is only reachable through the SDK's completion-listener and `ValueEventListener` callbacks — an awaited `Task` fails with a bare `DatabaseException` carrying localised prose — which is why these repositories wrap the listener forms in `suspendCancellableCoroutine` instead of using `.await()`.
- **Contact phone numbers are never logged**, and neither are contact names. They are a third party's personal data, not the user's own. Nothing in `data/` logs at all.

## Account deletion

A destructive row in a red-outlined **danger zone** at the bottom of
**Account information** (`ui/account/AccountActivity`, opened from the
Settings row of that name), driven by `ui/account/DeleteAccountViewModel` —
its own ViewModel, because `AccountViewModel` only shows the account and this
flow has six steps, four guards and a credential prompt. It was a row at the
foot of Settings until 2026-10-14; one level deeper it is much harder to hit
by accident. The path users are told is **Track → gear → Settings → Account
information → Delete account**, and the hosted `/delete-account` page and the
Privacy Notice must say the same.

**The order of operations is the design, and reversing it loses data for good:**

1. **Re-authenticate.** Firebase refuses `delete()` on a session that has been
   sitting around (`AuthError.RequiresRecentLogin`). A password account types
   its password; a Google account goes back through the chooser.
2. **Leave every Circle and clear the band's shared records** (2026-12-06):
   owned Circles are deleted with their invites and grants, other
   memberships left (`CircleRepository.removeAccountFromCircles`); then every
   `incidentStatus` and `deviceViewers` entry of the own band
   (`BandRepository.removeOwnBandRecords`). Guard: `sharesRemoved`.
3. **Replace `users/{uid}` with the deletion marker** in **one** `setValue`
   (`UserProfileRepository.markDeletionPending`): profile fields, every
   emergency contact and the consent record go, and `{ "deletion_pending":
   true }` is all that is left — **while still signed in.** The rules
   authorise it with `auth.uid == $uid`, so once step 5 succeeds there is no
   session left that could make this write and the subtree is orphaned
   permanently. Data out and marker in are one commit, so there is never a
   moment when the data is gone and nothing says why. The marker keeps the
   `band` link for step 4 (`markDeletionPending(uid, keepBand)`).
4. **Wipe the band's reports** (2026-12-06): `devices/{band}/latest`,
   `history`, `contacts` (the band's copy, 2026-12-09) and the kept link, in one write
   (`BandRepository.wipeOwnBandReports`). The rules allow it only to the
   band's owner while the marker is there. Guard: `reportsWiped`.
5. **Delete the Auth user.**
6. **Go to Login** with the back stack cleared, through the same
   `LoginNavigation.clearCredentialsThenGoToLogin` that Log Out uses.

**Which credential it asks for comes from `AuthRepository.currentUserProviders()`,
and `PASSWORD` wins a mixed account.** Providers are read off
`FirebaseUser.providerData` — `getProviderId()` returns the literal
`"firebase"` for the user object and says nothing about how they sign in. A
mixed account cannot be created by this app anyway (Firebase's
one-account-per-email setting turns a second method into
`AccountExistsWithDifferentCredential` rather than a link), and for
re-authentication either credential satisfies Firebase equally, so the
tie-break is UX: a password needs no chooser and no second account picked by
mistake. An account whose providers are all unrecognised **refuses to start**
rather than guessing one.

**A half-finished delete must not strand anyone.** `profileDeleted` and
`reauthenticated` are the guards (with `sharesRemoved` and `reportsWiped`),
and Retry re-runs only what has not landed.
`profileDeleted` is the point of no return: from there the state may only
reach `DONE` or sit in `FAILED` offering Retry, **Cancel is ignored**, and the
failure is a card in the layout rather than a dialog, because a dialog can be
dismissed into nothing. Tapping the row again resumes instead of re-confirming.
A `RequiresRecentLogin` on step 3 clears `reauthenticated`, so Retry goes back
through the prompt rather than into a call Firebase will refuse again.

**Under `devices/` only step 4 writes, and only deletes the account's own
band's reports.** `ownerUid` is write-once and stays, so the band needs a new
identity to be paired again; a band still switched on keeps storing what it
sends afterwards, readable by nobody in the app. The dialog, the notice and
`/delete-account` say exactly that. **Residual risk:** the owner can write the
marker at any time, so someone holding the wearer's unlocked phone could
erase the band's history (database-rules.md §12). A guardian has no band;
step 4 finds nothing. Against rules older than the branch's, step 4 is
refused and the flow stops at Retry, with the profile already gone.

**The deletion marker closes the "comes back thin" gap (2026-10-14).** If step
2 succeeds, step 3 fails and the user gives up, the marker is what survives:
- **`ProfileState`** is three-valued — `ABSENT`, `PRESENT`, `DELETION_PENDING`
  (`UserProfileRepository.profileState`) — and `ProfileProvisioning` writes
  only on `ABSENT`. A marker is never re-provisioned; that used to bring the
  account back with a name and email but no contacts and no consent.
- **`HomeViewModel`'s gate reads it.** Every way in — a restored session from
  Splash, a Google sign-in — lands on Home, which sends a
  pending account to Account information with the task cleared
  (`HomeEvent.ResumeDeletion`) instead of into tabs that would write a contact
  under a deleted account. A failed read used to let them in; since the
  consent gate it is a Retry cover instead (see "Consent gate").
- **`DeleteAccountViewModel` reads it on start** and opens in the same state a
  failure after step 2 leaves: `FAILED`, `profileDeleted`, no fresh
  credential, wording `MSG_RESUME_PENDING`. Retry asks for the password or
  the Google account again before anything is called. **Log Out** is offered
  beside Retry once the data is gone, because the marker keeps the deletion
  waiting for the next sign-in, on any phone.
- **It is per uid**, so another account on the same phone is untouched, and a
  later sign-up with the same email gets a new uid and no marker.

**The marker outlives a finished deletion, by necessity.** Once the Auth user
is gone no session can write `users/{uid}`, so `deletion_pending: true` stays
under a uid that no longer belongs to anyone — no name, no email, no contacts.
Any marker cleared before the Auth delete would reopen the gap. A human can
sweep them from the Console. Both hosted pages say so (2026-10-24): a marker
under the account's internal identifier, holding no name, email or contacts.

**No rules change was needed, and that was checked.** `users/$uid` has
`".write": "auth != null && auth.uid == $uid"`, nothing at that level refuses
an unlisted child, and RTDB skips `.validate` on the children a replace nulls.
On 2026-10-14 the stripped `RTDBS-RULES.md` was loaded into the local Database
Emulator (a `demo-` project id): the owner's replace was allowed and left only
the marker, a stranger's and an unauthenticated one were denied, the retry and
the gate's read were allowed, and Playground test 2 still passed. **If a
`$other: { ".validate": false }` is ever added at `users/$uid`, give
`deletion_pending` a rule of its own first**, or every Delete account fails at
step 2 — safely, with nothing deleted, but it fails.

**Not covered by tests:** `reauthenticate`, `delete` and the RTDB write
themselves, which need a real Firebase. The sequencing, the wording, both
guards and every marker path (written before the Auth delete, resume on a later
visit, offline, recent-login, Log Out, another account, a failed read, the
Circle and band steps, the wipe after the marker) are
covered — `DeleteAccountViewModelTest` (54), `HomeViewModelTest` (43, with
the consent gate's) and
`ProfileProvisioningTest`.

## Consent gate

> The routes, the decisions and the manual pass:
> [docs/privacy-and-consent.md](docs/privacy-and-consent.md) §8 and §6.

**An account with no `users/{uid}/consent` never reaches the tabs
(2026-10-14).** `ProfileProvisioning` gives a Console-made account, and a
Google account whose record went missing, only a `name` and an `email`.
`HomeViewModel` now reads the record before anything is shown and sends such
an account to `ui/consent/ConsentRequiredActivity` (`HomeEvent.RequireConsent`,
task cleared).

- **Order:** no session → Login; unverified password account → the
  verification gate; `deletion_pending` → Account information; **then**
  consent; then onboarding (`HomeEvent.RequireOnboarding`: role, and a
  wearer's band) until it is done. **A Circle is never a gate step**
  (2026-12-07): the create step after pairing is optional and linear. A pending deletion always wins. Provisioning has already finished
  on every sign-in path by then: it runs inside
  `signInWithGoogle`, before it returns.
- **A missing record, or one older than 1.9, triggers it** (2026-12-06; 1.6 since 2026-12-10; **1.9 on `feature/web-share`**, 2026-12-12).
  `ConsentGate.needsConsent(record)` is `record == null ||
  isOlder(record.version, MINIMUM_VERSION)`, with `MINIMUM_VERSION = "1.9"`
  (notice 1.5 changed what other people can see, 1.6 put the contacts on the
  band, 1.9 let anyone with the band's link see its live position during an
  incident), compared as numbers; an
  unreadable version counts as older. The account agrees once; Agree rewrites
  the record at `CONSENT_VERSION`. Raise `MINIMUM_VERSION` only when existing
  accounts must agree again, never above `CONSENT_VERSION`. A node without
  `accepted: true` reads as no record; the rules refuse to store one anyway.
- **Three outcomes, never two.** `UserProfileRepository.consentRecord` returns
  a record, null, or a failure. A failure, or no answer within
  `HomeViewModel.GATE_READ_TIMEOUT_MS` (10 s), is `HomeGateState.FAILED`: a
  Retry cover, **never** the consent screen and never the tabs. The timeout is
  load-bearing: with no disk persistence an RTDB read made offline does not
  fail, it waits forever. This ends the deletion check's old "a failed read
  lets them in".
- **No flash.** `HomeActivity` adds no tab Fragment until the gate is `OPEN`;
  the cover `fl_home_gate` (spinner, or Retry) sits over everything until
  then, including Fragments a restore re-added.
- **The old sign-up layout.** The screen inflates
  `activity_signup_consent.xml` (kept when the sign-up screens were deleted)
  and relabels only the title and the two bottom buttons (Decline, Agree), so
  the statement, the checkbox and the notice button are that layout's views
  and strings. Agree calls `recordConsent` at `CONSENT_VERSION`, for the
  **live session's** uid. It is now the only route to a consent record, so
  every new account passes through it. Rewording the statement still means
  bumping `CONSENT_VERSION`.
- **Agree continues only after the write lands,** to `HomeActivity`, whose gate
  reads the record again. A failed write, or one that does not land within
  `ConsentRequiredViewModel.WRITE_TIMEOUT_MS` (an offline write queues rather
  than failing), stays on the screen with Try again.
- **Decline signs out and changes nothing else.** Nothing is written to
  `consent` and the profile and contacts are left alone. It leaves through
  `LoginNavigation.clearCredentialsThenGoToLogin`, with a toast saying why,
  and the next sign-in meets the screen again. There is no in-app delete from
  here, because Settings is behind the gate; the hosted `/delete-account`
  page's manual route covers it.
- **No flag says "already agreed":** the gate reads the record every time,
  so a stale flag cannot wave anyone through.
- **No rules change.** Checked on 2026-10-14 in the local Database Emulator
  against the stripped `RTDBS-RULES.md`: the owner's late write is allowed on
  an existing profile and on an absent one; a stranger's, an unauthenticated
  one, a partial one and `accepted: false` are denied; Playground test 2 still
  passes. **Still do not add `users/$uid/.validate: newData.hasChildren(['consent'])`.**
- **A product gate, not a security boundary,** like the verification gate:
  nothing server-side requires consent.
- **Known limits.** An account that reaches the gate with no record at all
  (`ABSENT`: its provisioning write failed) gets only `consent` written, and
  the Device tab falls back to the session's name and email. Emergency
  contacts are **not** required (notice 1.5): a wearer with none sees a
  dismissible prompt on Track, never a gate.

**Not covered by tests:** the RTDB read and write themselves and the two
Activities. The decision, every outcome, the timeouts, Agree, Retry and
Decline are covered: `HomeViewModelTest` (43), `ConsentGateTest`,
`ConsentRequiredViewModelTest`.

## Privacy, consent and the hosted pages

> The notice, the delete-account page, the consent version log, the rules'
> phone pattern and the human checklist:
> [docs/privacy-and-consent.md](docs/privacy-and-consent.md).

**Two static pages are served from the Firebase Hosting domain**:
`/privacy` (the Privacy Notice) and `/delete-account`, plus a root page that
links both and `/.well-known/assetlinks.json`. Both are **hosted rather than
in-app screens** on purpose - somebody who has uninstalled GuardBand still
needs to read what they agreed to and find out how to get their data removed.
Nothing there runs a script.

**The third page, `/live`, does run a script** (`feature/web-share`,
2026-12-12): the live incident page, read by anyone holding a band's link
(`/live#<token>`). It is not linked from the root page. Its headers (no-store,
no-referrer, noindex, a strict CSP) are set for `/live` only in
`hosting/firebase.json`. See "Live incident page".

**One host constant, two paths, declared once** at the top of
`app/build.gradle.kts`: `hostingHost` (`guardband-aae65.web.app`),
`privacyPath`, `deleteAccountPath`. They reach the code as `buildConfigField`s.
`utils/HostedPages` is the **only** place a URL on that domain is built;
nothing else may spell one out. The reset link has its own
`resetLinkHost` (`firebaseapp.com`) - see "Email links and password accounts".

**The notice's version and `CONSENT_VERSION` move together.** Bumping
`UserProfileRepository.CONSENT_VERSION` means editing
`hosting/public/privacy/index.html`'s displayed version and adding a row to
the log in `docs/privacy-and-consent.md`, **in the same commit**. The point of
storing a version with somebody's consent is being able to say which words
they agreed to, and that fails the moment the number cannot be matched to a
document. It is a **String** (`"1.3"`), not a number, so `"1.10"` can follow
`"1.9"`.

**The consent statement stays plain text and the link is a separate button.**
The statement is the `MaterialCheckBox`'s own `android:text` so that tapping
the words toggles the box and TalkBack reads the two as one control. A
`ClickableSpan` inside that label fights the toggle and loses that reading, so
the link is `btn_signup_consent_privacy` directly beneath it. Don't "improve"
it into a span.

**Opening either page is a plain `ACTION_VIEW`** - no custom-tabs dependency,
no permission. A phone with nothing registered for `https` throws
`ActivityNotFoundException`, which goes back through the ViewModel so the
wording stays with every other `MSG_*`.

**The Privacy Notice is a row of About** (Settings → About,
`ui/about/AboutActivity`, since 2026-10-20), which opens the hosted
document; it was a row of Settings itself before that. A "Privacy &
security" placeholder only said "Coming soon" and was removed on
2026-10-19. If a privacy settings screen is ever built, give it its own row
rather than pointing the notice row at it.

**The draft rules' `phone` `.validate` and `InputValidator` must stay in
step.** The app normalises to E.164 **before** writing
(`ContactFields.validated`), so the rule matches the *stored* form, never what
was typed. Its three branches are a PH mobile plus the generic E.164 case split
by first digit, because the app refuses anything starting `+63` that is not a
PH mobile and RTDB's regex has no negative lookahead. Change one, change the
other.

**The notice states only what the code does.** Undecided facts carry a
`DECISION: Jul` rather than a plausible default, and it claims compliance with
nothing. **Both pages are published without a DRAFT banner (2026-10-24, notice
1.2)**: the team decided to publish without the adviser review, so the pages
are the final word on what the app does, and a change to what the app
collects or who receives it must change the notice (and bump the version) in
the same commit. **Firebase Analytics was dropped** because no app code called it, yet it
collected an advertising id on its own; the notice now says the app has no
analytics, so **adding any analytics SDK back means changing the notice in the
same commit.** And **the map's tile provider sees the phone's IP and the area
being viewed** on every tile, which the notice discloses. That is MapTiler
since 2026-10-19, in the notice since 1.2.

**The "profile with no consent" gap is closed in the app (2026-10-14).**
`ProfileProvisioning` still writes only `name` and `email`, so `users/{uid}`
can still exist with no `consent` subtree (an account made in the Console, a
Google account whose record went missing), but such an account now meets the
consent step before the tabs - see "Consent gate". The failed account deletion
route is closed by the deletion marker - see "Account deletion". **Do not add
`users/$uid/.validate: newData.hasChildren(['consent'])`** anyway: it would
fail that legitimate provisioning write and leave the user with no profile at
all. The original options are in the doc.

## Firebase data contract

The band (or the mock sender) PUTs to the RTDB REST API, and Security Rules validate the payloads:

```
/devices/{deviceId}/latest                  → most recent alert
/devices/{deviceId}/history/{sequenceId}    → append-only history
```

`SCHEMA.md` is authoritative for the alert payload (v1.0). Its fields are:
- `schemaVersion`: the **string** `"1.0"`
- `deviceId`
- `type`: `PANIC | CHECKIN | LOW_BATTERY | TRACKING_UPDATE`
- `timestamp`: ISO 8601 UTC
- `location { lat, lng, accuracyMeters }`
- `battery { percent, isCharging }`
- `sequenceId`

`data/model/Alert.kt` mirrors it and `data/repository/AlertParser.kt` reads it — see "Alert data" below for how. Check the field names against the deployed Security Rules before relying on them.

**A check-in (FR-10) is a `CHECKIN` alert, and the main app never writes one.** It is the wearer's double-press on the band, sent with the payload above to `history` and `latest`; there is no separate check-in node. Nothing under `app/src/main` writes a report to `devices/` — only the band does, and the debug mock sender stands in for it. See "Signal stub" below. The app's only writes there are pairing's `ownerUid` (once), the owner's copy of the contacts (`devices/{band}/contacts`, 2026-12-09, written with every contact change and pairing), the band's share token (`devices/{band}/shareToken`, `feature/web-share`, once) and Delete account's deletion of its own band's `latest`, `history` and `contacts`, and of the token ("Account deletion"). **The band also writes `shares/{token}`** during a panic, a mirror for the live page that is not this payload ([docs/web-share.md](docs/web-share.md)). **The phone never sends an SMS** (no `SEND_SMS`): the band texts its copy of the contacts, as [docs/mock-sender-and-receiver.md](docs/mock-sender-and-receiver.md) §10 specifies. **The two November exceptions are gone (2026-12-06):** Clear history was removed, and panic statuses moved to `incidentStatus/{band}/{seq}`. **The branch's rules check the payload** against v1.0 (database-rules.md §12): `deviceId` is the path's band, `timestamp` ISO 8601 UTC with optional milliseconds, `location` complete and in range when present (it may be absent: the firmware omits it without a fix), and no field outside v1.0.

## Alert data

Track's recent-alerts panel and the Alert history screen read `devices/{deviceId}/history` live, through **one** host-scoped `AlertViewModel`: the panel shows `AlertUiState.recent` (the newest `RECENT_ALERTS_LIMIT`, 3), the history screen `AlertUiState.history`, both cut from the same emission. `SCHEMA.md` is the authority for the payload — if code, this file and `SCHEMA.md` disagree, `SCHEMA.md` wins and the disagreement gets reported rather than silently resolved.

**The locked decisions behind the alert screens:**
- **D1** — `PANIC`, `CHECKIN` and `LOW_BATTERY` are shown and colour-coded. `TRACKING_UPDATE` is hidden from the Alert list. An **unrecognised** type is *not* hidden: it is shown as "Unknown alert", so a type a future firmware adds still appears.
- **D2** — the latest-alert card is the newest **non-tracking** entry derived from history. It deliberately does **not** read `devices/{id}/latest`, because every payload overwrites that node, tracking updates included, so the card would read "Location update" while a panic sat one row below it. `observeLatestAlert` still exists, unsubscribed, for the Track tab.
- **D3** — read a window of 100 raw entries, drop tracking updates, show at most 50. The window is over *raw* entries, so a chatty band yields fewer than 50 displayable alerts. `AlertHistory` therefore carries `rawCount` and `malformedCount`, which is what lets the empty state say *which* kind of empty it is instead of implying the band is silent. **Since 2026-11-05** Alert history no longer cuts at 50 (`MAX_HISTORY` is unused) and the inbox reads with `UNLIMITED_HISTORY_WINDOW`, i.e. the whole history with no `limitToLast`; that unbounded listener is an open item (docs/alert-data.md §13). **Since 2026-12-11 (`feature/track-always-pin`) Track and Alert history read `AlertRepository.observeAlerts`**: one `orderByChild("type").equalTo(T).limitToLast(100)` query per shown type (PANIC, CHECKIN, LOW_BATTERY), merged by `AlertWindow`, so tracking updates no longer count against the 100 and a panic stays on screen however long the band tracks (the raw window lost it after about 8 min of 5 s tracking). It wants `".indexOn": "type"` on `history` (database-rules.md §16). `AlertUiState.newestReport` (the Device tab's status and battery) now comes from `latest`. The bell inbox and the notification watch still read `observeAlertHistory`. `observeLatestLocated` (`LatestLocatedFinder`: `latest` when located, else history paged back 25 at a time) is the band's newest message with coordinates: Track's face pin (`TrackUiState.located`).
- **D4** — ViewModels never see a device id for reading. `RepositoryProvider.alertRepository` is a `WatchedBandAlertRepository`, which follows the account's bands (`BandRepository`) through `BandSelection.watchedBandOf` and never captures an id, so one instance serves every account a process signs in; no band is `AlertError.NoBand`. Track's `BandSelectionStore` choice overrides the rule. **`BandList` is the one rule** (2026-12-06): the band the account wears (`users/{uid}/band`, set by pairing) and the band of every Circle it is in; **no demo band** (`guardband-001` is retired). **Never list an account uid as a band id**: nothing writes `devices/<account uid>`, and doing so emptied every screen on 2026-11-10.
- **D5** — `schemaVersion` is parsed as a String, so both `"1.0"` and a bare `1` work.

**Repository contract.** `AlertRepository` exposes `observeLatestAlert()` and `observeAlertHistory(limit)`, both `Flow<Result<T>>`. A failed read is `Result.failure(AlertError)` — never null, never an empty list — and the flow **stays open**, so a reconnect or a rules fix can make the next emission succeed. **An emission that says nothing new is dropped** (2026-11-24): `FirebaseAlertRepository.asFlow` ends in `distinctUntilChanged`, and `observeLatestCheckIn` again after its selector. RTDB fires for any write under the query and re-delivers the window on a reconnect, and every value these flows carry is a data class or an `AlertError` object, so an unchanged read never reaches a ViewModel — which is what stops the Track map re-rendering, the pins being re-chosen and the adapters re-submitting for a snapshot identical to the one on screen. A retry subscribes to a **new** flow, so it still reports its first emission, failure included. `AlertError` is mapped from `DatabaseError.getCode()` through `FirebaseDatabaseErrorMapper`, never from a message, and carries no message of its own.

**Ordering is `orderByKey().limitToLast(n)`, and needs no index.** History children are keyed by `sequenceId`, and RTDB sorts integer-like keys numerically and ahead of string keys, so this returns the newest entries. `orderByChild("sequenceId")` would need an `".indexOn": "sequenceId"` rule deployed; `orderByKey` needs none. The window is re-sorted by `sequenceId` in memory anyway, so a key that is *not* integer-like (a push id, a zero-padded number) degrades the window rather than the order within it.

**Parsing is a pure `Map` → `Alert` step in `AlertParser`,** not a method on the repository. A `DataSnapshot` cannot be built in a JVM test and the project declares no mocking library, so putting the logic behind one would have made all of it untestable. `sequenceId`, `type` and `timestamp` are required; a missing `schemaVersion`, `deviceId`, `battery` or `location` is salvaged rather than dropped, which is deliberately more forgiving than `SCHEMA.md`'s receiver-validation list — this is a *reader*, and refusing to show a panic because its battery node was missing would be the wrong failure. **A malformed history entry is skipped and counted, never fatal:** one bad row from a firmware bug must not hide every good row behind it. Only `latest` can fail as `AlertError.ParseFailure`.

**Locations are never logged.** An alert carries the wearer's coordinates; nothing in `data/` logs at all, and neither alert screen logs anything either. Same rule as contact phone numbers — see "Contacts and profile data". A place name is a location too.

**Rows show place names, not coordinates (2026-10-20).** `AlertViewModel` looks up each shown alert's point through `PlaceRepository` (Android's `Geocoder`: no key, no dependency, no permission; Google's service on Play-services phones), once per point rounded to 4 decimals, and keeps the names in memory only (`AlertUiState.placeNames`). Coordinates show until a name arrives, and for good when none exists. This sends the band's rounded positions to the geocoder's service, which the notice discloses (since 1.2). Details: [docs/alert-data.md](docs/alert-data.md) §7, "Place names".

**Every alert card is bound by `ui/alert/AlertCardViews` (2026-10-20)**, the
rows and Alert history's latest card alike: the type's symbol on a pale badge,
a panic's card pale red, a pin and a battery symbol (`AlertFormatting.batteryIcon`,
orange at FR-11's 20%). The panel and the card say "5 min ago"; Alert history
lists `AlertListItem`s, day headings (`AlertDays`, the phone's zone) over
clock times. `AlertUiState.nowMillis` ages them on a 30 s injected ticker,
empty by default so tests never hold a `delay`. [docs/alert-data.md](docs/alert-data.md) §8.

**Still in-memory:** `InMemoryStore`'s four seeded alerts, which only `InMemoryAlertRepository` reads, and only in tests.

## Track and map

> The map library itself - why osmdroid, the user agent, the MapTiler tile
> source and its key, attribution, and the blocked-tile trap:
> [docs/osmdroid.md](docs/osmdroid.md). Why the loading, caching and redraw
> rules exist, and the eight things that look slow and are not:
> [docs/map-performance.md](docs/map-performance.md).

The Track tab reads `devices/{deviceId}/latest` live and puts the band's last
known position on a map drawn from **MapTiler** raster tiles (OpenStreetMap
data). `SCHEMA.md` is the authority for the payload, as everywhere else.

**osmdroid, not the Maps SDK.** `osmdroid-android 6.1.20`, chosen because it
needs no billing-enabled GCP project. It is safe on compileSdk
34 without a bump: its POM declares **zero dependencies** and it publishes no
Gradle module metadata, so there is none of the `minCompileSdk` constraint that
pins androidx-credentials at 1.3.0.

**`ui/track/OsmdroidConfig` is the one place it is configured.** Two things must
be right before a single tile is requested, and the Fragment therefore calls it
in `onCreate`, before the layout inflates and builds the `MapView`:
- **The user agent is a fixed, app-specific string**, `OsmdroidConfig.USER_AGENT`
  — **not** the package name. OSM's usage policy wants a unique, identifiable
  User-Agent, and their servers block shared ones: both `osmdroid` (the library
  default) and the `com.example.*` prefix the project template generates, which
  is still this app's `applicationId`. The block arrives as **HTTP 200 with a
  PNG** reading "access blocked", not as an error, so osmdroid renders and
  caches it like a good tile and the log says nothing. The MapTiler key is now
  **restricted to this exact agent**, so changing it refuses every tile until
  the MapTiler dashboard matches. Deriving the agent from the package or the
  version is what `ui/track/MapTilerTileSource`'s policy exists to prevent —
  see below.
- **Both cache paths point at `cacheDir`**, so tiles live in app-specific
  storage and need **no storage permission** on any API level. osmdroid's own
  default wants external storage.

**`ui/track/MapTilerTileSource` is the one tile source class (2026-10-19), and the
only place a MapTiler URL, the key, the zoom range (0-22) or a credit is
spelled out.** It replaced `GuardBandTileSource` (OSM's public server). Never
fall back to `TileSourceFactory.MAPNIK` or any `tile.openstreetmap.org`
source, key or no key; MAPNIK is also the `MapView`'s default, which is why
the Fragment sets this source even without a key.
- **The key is `MAPTILER_API_KEY` in `local.properties`** (gitignored), into
  `BuildConfig`. Never put the real key in a tracked file; docs use
  `YOUR_MAPTILER_API_KEY`. A build without it succeeds; the Fragment then
  turns the data connection off, logs one warning and shows "Map
  unavailable", and no tile is requested from anywhere. The key ships in the
  APK and rides in every tile URL: never log a tile URL, and never turn on
  osmdroid's `isDebugMode` / `isDebugMapTileDownloader`.
- **The tile cache stays on; no bulk downloading, pre-fetching or offline
  regions.** `FLAG_NO_BULK` and `FLAG_NO_PREVENTIVE` stay in the policy.
- **The credits** ("© MapTiler © OpenStreetMap contributors", each linked)
  are `track_map_attribution`, from `MapTilerTileSource.attribution()`, above
  the collapsed sheet. `ui/track/MapAttribution` shows them on every Track
  view creation and collapses them to an ⓘ (`track_map_attribution_info`)
  after 5 s or the first pan: the OSMF attribution guidelines' rule, which
  MapTiler has not confirmed (ask before a public release). Never hide them
  by default, and keep them readable (10 sp is the floor).
- **The MapTiler logo** (the Free plan requires it) is `track_map_logo`,
  bottom left in the same row, linked to `MapTilerTileSource.LOGO_URL` by
  `MapAttribution`. **It never collapses**; only the text goes to the ⓘ.
  It sits straight on the map, transparent with no chip (2026-10-27), so
  **it follows the tiles, not the theme**: `logo_maptiler_white` on a style
  whose `MapTilerTileSource.drawsDark` is true (Streets Dark, Satellite),
  `logo_maptiler` (dark lettering) on the rest. `TrackFragment.applyLayer`
  swaps it with the tile source.
  Keep the row's fixed height and the ⓘ's 48 dp touch target. When the
  credit does not fit beside the logo (narrow screen, large font),
  `MapAttribution` moves it onto its own line above the logo, measured from
  its real width; the pill stacks on `barrier_track_credits`, so it moves
  only for a credit that wraps. Never shrink the credit below 10 sp to fit
  (`docs/osmdroid.md` §4.6).

**Its policy drops `FLAG_USER_AGENT_NORMALIZED`, and must keep dropping it.**
`MAPNIK` is built with `TileSourcePolicy(2, 15)`, and 15 is all four flags
including `FLAG_USER_AGENT_NORMALIZED`; with that flag osmdroid's
`TileDownloader` ignores `userAgentValue` and sends `packageName/versionCode`
instead — `com.example.guardband/1`, which OSM blocked and the MapTiler key's
user-agent restriction would refuse. The policy keeps every `MAPNIK`
restriction **except** normalization. Two consequences worth knowing:
- **Never call `Configuration.getInstance().load(context, prefs)`.** It is the
  only thing that computes the normalized agent, and it would re-break the map
  on any tile source that normalizes. Dropping the flag and avoiding `load()`
  are independent guards; keep both.
- **Its name, `MapTilerStreets`, is the cache key**, because osmdroid keys
  cache rows by `(key, provider)` where `provider` is the source name. A new
  name starts on clean rows rather than re-serving the OSM tiles (or the
  blocked images) cached under `GuardBandOsm` and `Mapnik`. Every style has
  its own name, so no two styles ever share cache rows.

**The layers button picks the base map (D7, 2026-10-27).** `track_layers_button`
opens `dialog_map_type.xml`, a bottom sheet with five choices, `ui/track/MapLayer`:
**Auto** (Streets, dark in dark mode; the default), **Street** (always the light
Streets), **Satellite** (`MapTilerSatellite`, no labels), **Outdoor**
(`MapTilerOutdoor`, terrain and trail data) and **Topo** (`MapTilerTopo`, elevation
contours and hill shading). `MapTilerTileSource.forLayer` is the one place a layer
becomes a tile source; the Fragment never picks one. The choice is
`TrackUiState.selectedLayer`, so it survives a theme change, and
`ui/track/MapLayerPrefs` saves it (SharedPreferences `map`, per phone, like
the display setting), so the map reopens on it; a name it does not know reads
as Auto. All styles are served on this key and plan (checked 2026-10-27: real 256 px tiles over Cebu City).

**No phone-location permission in the main app, ever.** The band supplies the
location, not the handset. osmdroid adds only four *optional*
`uses-feature` entries to the merged manifest (`location.network`, `location.gps`,
`telephony`, `wifi`, all `required="false"`) and **no** `uses-permission` at
all; `ACCESS_NETWORK_STATE` was already there via Firebase. (The release
permissions are `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES`, the
app's own receiver permission, since 2026-10-19 the three for alert
notifications (see "Alert notifications"), and since 2026-12-16 `CAMERA`, for
the pair step's QR scanner.) Never add
`ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION` to the main manifest, and
never use osmdroid's `MyLocationNewOverlay` — that is the class that would drag
them back in.

**The one deliberate exception: `app/src/debug/AndroidManifest.xml`.** The mock
sender stands in for the ESP32 + NEO-6M hardware, and it is correct for it to
report Phone A's own GPS fix — that is what the real band will do. Both
`ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` are declared there and
**only** there, so a release build contains neither permission. `MockSenderActivity`
requests them at runtime via `ActivityCompat.requestPermissions` and falls back
to the Cebu City random position if denied, so the permission refusal is always
survivable. If this exception is ever removed, remove the runtime request, the
`LocationListener` and the GPS badge from `MockSenderActivity` in the same
commit.

**Status first, one band at a time (2026-12-06, [docs/circles.md](docs/circles.md) §10).**
Track shows one band (`TrackView`: "My band", or a Circle the account guards,
from `TrackViews`), chosen in the top pill and kept per phone. **The status
card is gone (2026-12-07)**: the signal stub over the map says what the
band last sent (see "Signal stub"). `WearerStatus` and `alertAudience` are
still computed (the empty map's label; the no-Circle prompt to come) but
nothing shows last seen or battery on Track any more; the Device tab does.
**The face is always on the map (2026-12-11, `feature/track-always-pin`,
notice 1.7), at the band's last known position:** `TrackUiState.located`,
the newest message with coordinates of any type
(`AlertRepository.observeLatestLocated`, `LatestLocatedFinder`), however old.
This reverses 2026-12-07's "never a quiet wearer's last position"; notice 1.7
says so (no re-consent: `MINIMUM_VERSION` stays 1.6). **`TrackUiState.pinStyle`
(`PinStyle`) decides its look:** `PANIC` (the red ring, `RingStyle.PANIC`)
while the latest alert that is neither tracking nor low battery is a panic
**nobody has acknowledged** (**a low-battery alert never ends a panic**,
2026-12-11; a check-in still does: `TrackViewModel.latestPanic`)
(`PanicAcknowledgement`: any guardian ack, or status Acknowledged or
Resolved), however old, never faded; else **`ACKNOWLEDGED`** (2026-12-11)
while that panic is acknowledged, **not Resolved**, and under
`ACKNOWLEDGED_CAP_MS` (24 h from the panic's timestamp, `panicWithinCap`,
on the ticker): the full-colour face, never faded, in an amber ring
(`alert_low_battery`, the Acknowledged chip's colour in the rows and the
Incident view) with a 1 dp outline derived from it (`acknowledgedOutline`:
55% of each channel, `#875900` light, `#8C6E30` dark), a check badge, and
"Acknowledged · Last seen 2 hr ago" under it (`showAcknowledgedLabel`).
`PanicAcknowledgement.answerOf` is three-way (`PanicAnswer`: unanswered,
acknowledged, resolved; Resolved wins); a Resolved panic, or one past the
cap, follows the normal rules; else `STALE` once `located` is
`ACTIVE_WINDOW_MS` (30 min) old: grey face in a solid grey ring (Stitch, 2026-12-12: no dashes, no
fade) and a "Last seen 2 hr ago" text marker under it (`showStaleLabel`), aged on the
ticker, with no upper limit; else `LIVE`. A band that never sent coordinates
has no face, and the signal stub says "No location yet" (`noLocationYet`).
The stub says "Panic acknowledged" in amber and "Panic resolved" in
`brand_primary` green (`signalPanicAnswer`), always with the panic icon,
and "Last check-in: 3 hr ago" under another signal (`lastCheckInLine`).
**Low battery on the stub (2026-12-11):** a low-battery signal's header is
"Low battery · 15%" (`signalBatteryPercent`; plain "Low battery" with no
reading); an unanswered panic, and an acknowledged one within the cap,
stays the signal through the low-battery alerts after it (a resolved one,
or one past the cap, gives way); and under a check-in or such a panic, a last known
battery (`TrackUiState.battery`, from `latest`) at or below 20% puts
"Battery low: 15%" in orange on the second line (`signalBatteryLow`), in
place of the last check-in; "No location yet" keeps priority.
**The small alert pins are unchanged:** only during a panic or a tracking
session (a panic, or a `TRACKING_UPDATE` in `latest`, under 30 minutes old,
`ACTIVE_WINDOW_MS`, recomputed on the ticker: `TrackUiState.mapActive`;
`mapPins`, `mapPinLabel`; draw from those, never from `alertPins`). A tapped
signal (`focusedSignal`) moves the face to that alert's place (where the
band is, during a panic or tracking) until a newer signal, a band switch or
leaving Track; one with no location of its own says so and the face stays.
`checkInOnMap`, 2026-12-07's untapped recent check-in, is gone: the face
covers it. The re-centre button goes to `mapLocation`. A guardian still sees each
alert's place on its row, and a panic's path in the Incident view. The
Device tab shows the account's own band's status (2026-10-27).
**`ui/track/BandReport` is the one place these rules live** (retained
position and battery, reporting at under 180 s, last seen, low battery at
20%), used by Track (fed `latest`) and the Device tab (fed `latest` too,
through `AlertUiState.newestReport`, since 2026-12-11). Don't re-derive any of them in a ViewModel.

**"Reporting", not "Online".** `BandStatus.ONLINE_THRESHOLD_MS` is **180 s**,
three of FR-09's 60 s tracking intervals, so one dropped update does not flip
the badge. Be careful what it can mean: FR-09 tracking is *post-alert* and
stops after 30 minutes, so an **idle band legitimately sends nothing and will
read as stale**. The badge therefore says whether the band is reporting *right
now* — which is all a timestamp can honestly support — and the screen leads with
"Last seen X ago". Calling it "Online" would read as a claim about the wearer.
A future timestamp counts as reporting, not stale: the band's clock can run
ahead of the phone's.

**Staleness is recomputed on a timer, not only when data arrives.** A band that
goes quiet emits nothing, so without the ticker the badge could never leave
"Reporting" — it would hold whatever it said when the last report landed.
`TrackViewModel.TICK_INTERVAL_MS` is 30 s, and the ticker is **injected as a
`Flow<Unit>`** rather than looped internally so a test can drive it and never be
left holding an endless `delay`.

**The last known position is retained** across reports that carry none. A
tracking ping with no fix means the band is talking but cannot see the sky, and
blanking the map in that moment throws away the most useful thing on screen.
Battery follows the same rule. `hasReported` is separate from `hasFix` so the
screen can tell "the band has never said anything" from "it is reporting without
a fix" — both have no coordinates and read very differently.

**Recentring belongs to the Fragment, not the ViewModel.** Where the camera
points is view state, like a scroll offset. Following is switched off by a touch
listener on `ACTION_MOVE`, not a `MapListener`: a listener cannot tell the
user's pan from the camera moves the screen makes itself, and a tap gives only
DOWN and UP, so tapping the map keeps following. **A tap on the round target
button** (`track_navigate_button`, `ic_my_location`, "Center on band") turns it
back on and animates to the band's last known position (2026-10-27). If the
user has zoomed out past `FIX_ZOOM` (16, street level) it zooms back in to
that in the same animation; zoomed in closer, their zoom stays. **There is no
Google Maps hand-off any more:** D6 (a tap opened a maps app on the band's
coordinates, re-centring was a long-press) was removed on 2026-10-27, with
`NavigationUrl`, `TrackEvent.OpenNavigation` and the notice's Google Maps row
(notice 1.3). The button is disabled without a fix; `onRecenter` still falls
back to the default Cebu City view if it is ever reached without.

**The recent alerts are a draggable bottom sheet over the map (2026-10-19).**
`fragment_track.xml` is a CoordinatorLayout; `view_track_recent_alerts.xml` is
its `BottomSheetBehavior` child (not hideable), bound by
`ui/track/RecentAlertsPanel`: Material's drag handle, a header with "See all"
to Alert history, and the newest three alerts in `item_alert` rows. Collapsed,
it shows `@dimen/track_sheet_peek_height` (96dp: the handle and the header
only); dragged up, the three rows. The map's controls stack on a `Space` of that
same height, so the collapsed sheet never covers them; the expanded one does,
on purpose. The card is `clickable` so a tap on it never reaches the
`MapView`; drags are the behavior's. The CoordinatorLayout has an id
(`track_root`), which is what saves the sheet's state across a restore.
Don't remove either.

**The switcher's dim reaches the bottom bar (2026-12-12):** the sheet and
its dim are inside the Track Fragment, which cannot draw over the host's
bar, so `HomeViewModel.trackSwitcherOpen` has `HomeActivity` show
`view_home_nav_scrim` (same colour) over the divider and the bar; a tap
there closes the switcher. Track reports open and close, and closes on
`onDestroyView` too, so the host's dim never outlives the sheet.

**The Stitch Track mockups (2026-12-12, `feat/stitch-ui`)** restyle all of
it: an unanswered panic (`TrackUiState.panicChrome`) turns the top fade,
the pill's dot and ring, the bell, the round controls, the signal stub and
the sheet's edge red; a guarded band's card then shows "Panic triggered"
and Track incident (`showProfilePanic`); the face has soft halos in its
ring's colour and taps only on the face (`FaceMarker`); the sheet's peek
is measured (`measureSheetPeek`). The Incident view has one amber Mark as
button (`IncidentUiState.primaryAction`) and the wearer's face at the
path's end.

**The sheet changes with the band (2026-12-11, `feature/track-sheet-views`,
[docs/circles.md](docs/circles.md) §18).** One `BottomSheetBehavior`, two
contents switched by `TrackUiState.isOwnBand`: the own band's members and
recent alerts (`view_track_sheet_circle.xml`, ids unchanged), or a guarded
wearer's profile card (`view_track_sheet_profile.xml`). The invite plus
(`track_invite_button`, `showInviteButton`: own band, views read, its
Circle there) opens Safety → Circles and creates nothing. The card's
status chip is `profileStatus`, the Device tab's wording from `BandReport`:
**never "Online"**. Its address is `BandPosition.of`, the Device tab's rule
(now one function): only names `AlertViewModel` already found
(`placeNames`, handed over), tracking positions "On the move"; **Track
never calls the geocoder.** A band change collapses the sheet.

**The band's marker is a face (2026-10-19).** `ui/track/BandMarkerIcon` draws
a round photo or initials in a white ring with a pointer whose tip is the
anchor; `BandMarkerFace` decides photo or initials, reusing
`ui/avatar/AvatarPhoto` and Coil. **`TrackViewModel.faceFor(view)` decides whose face it is**: the signed-in
user's (`markerFace()`) on "My band", the Circle's wearer's on a guarded band. It is drawn only when the face changes, never per position; never log
the photo link. Details: `docs/osmdroid.md` §5.4.

**Recent alerts are pins under the face (2026-10-27).** `ui/track/AlertPinSelector`
(pure) picks the newest 10 panics, check-ins and low-battery alerts with
usable coordinates, one per 10 m and none under the face, from the list
`TrackFragment` hands over from `AlertViewModel` (`TrackViewModel.onAlertsChanged`):
**no listener of their own**. **Panics choose their spots first**, so a newer
check-in or low-battery alert never takes a panic's pin; the dedupe runs
before the cap. A panic pin opens its Incident view; other pins open a label
("Check-in, 5 min ago"). **The face's bubble is `BandBubbleWindow`**, not
osmdroid's stock one, because it offers "View incident" while
`TrackUiState.bandPanic` is set (the latest non-tracking alert, low
battery skipped, is a panic):
the way to a panic whose pin the face hides. Don't swap it back. **The
overlay order is load-bearing:** the pins' `FolderOverlay` at index 0, the face
above it, and a pass-through tap watcher last, which closes the label on every
tap and never consumes one. Add any new overlay under the watcher
(`addUnderTapWatcher`). Details: `docs/osmdroid.md` §5.5.

**Every way into an Incident view goes through `HomeViewModel.onOpenIncident(alert)`
(2026-10-27)**: a panic row in Track's sheet or Alert history, a panic pin, the
face's "View incident". It ignores non-panics (`IncidentEntry.opensIncident`);
add a new entry point by calling it, never by sending `HomeEvent.ShowIncident`
yourself. The view reads **its own** query, `AlertRepository.observeIncident`
(`history` from the panic on, `startAt` + `limitToFirst(400)`), because the
alert screens' 100-entry window loses a panic within minutes of a walking
band; it is the only reader of tracking updates, which stay out of every list
and every pin. `IncidentGrouper` ties them to the panic by `sequenceId` (after
it, before the next panic) and 30 minutes: SCHEMA.md has no incident id.
**The drawn line is thinned by `ui/incident/PathSimplifier`** (2026-11-24),
Ramer-Douglas-Peucker at 5 m - below the band's own GPS error, so what goes is
jitter along a straight run and never a real turn. Drawing only: the updates,
their count, the end marker and the fitted box still use the whole path.
Details: `docs/incident-view.md`.

**The `MapView` is detached by hand** in `onDestroyView` (plus `onResume` /
`onPause`). osmdroid holds a tile cache, a worker and overlay references, so
without it the Fragment's view leaks. **A tab switch does not pause the
Fragment** (2026-11-24): the host hides tabs rather than replacing them, and
`hide()` leaves a Fragment RESUMED, so `TrackFragment.onHiddenChanged` pauses
and resumes the map by hand - the Device tab's pattern. Nothing is detached
there, so coming back is instant.

**The camera survives a view recreation** (2026-11-24). The centre, the zoom,
`followBand` and `hasZoomedToFix` go through the Fragment's
`onSaveInstanceState`, and `setUpMap` restores them instead of applying D5's
default view, so a theme change no longer reopens on Cebu at zoom 13 and then
jumps to the band. Still **not** in the ViewModel (the camera is view state)
and still **not on disk**: a stored map centre would be the wearer's location
kept somewhere new, which needs a Privacy Notice change and a
`CONSENT_VERSION` bump first. So a restore after process death opens on the
default view, deliberately.

**Updates are incremental, by memo** (2026-11-24): `appliedLayer` for the tile
source, `markerLocation` for the band marker (a repeated position moves
nothing, animates nothing and invalidates nothing - the 30 s staleness tick
used to re-animate the map twice a minute for a band standing still), and
`appliedPins` + `pinMarkers` for the pins, which are now matched to their
markers by `sequenceId`: one new alert touches one pin instead of rebuilding
all ten. The folder's item order is the drawing order, so `reorderPins` keeps
it oldest-first and an open label follows its own pin. `docs/osmdroid.md` §5.6.

**osmdroid's cache budget is ours** (2026-11-24, `docs/osmdroid.md` §2.4).
The library defaults to **600 MB** of tiles in `cacheDir`; `OsmdroidConfig`
sets 20% of the free space there, clamped to 16-64 MB, with a 75% trim target,
computed once per process. `cacheMapTileOvershoot` is the memory cache's
off-screen buffer (12 tiles, **0** on a low-RAM phone, where
`MapTilerMap.prepare` also turns on `MapTileCache.setStressedMemory`); it is
not a pre-fetch, and `FLAG_NO_PREVENTIVE` stays. **`MapTilerTileSource`
refuses an image that is not a plausible tile** (square, 64-1024 px) in both
`getDrawable` forms and deletes the cached file when it can, which is the one
case osmdroid misses: a 200 response that decodes but is not a tile. Rejecting
the bytes before the write needs a custom `TileDownloader`, unreachable from an
XML-inflated `MapView` - §2.5.

**Coordinates are never logged.** Same rule as contact phone numbers and
alerts — see "Alert data". Neither the Track tab nor anything in `data/` logs.

**The two ISO-8601 patterns live once, in `AlertFormatting.ISO_PATTERNS`.**
`BandStatus` reads them through `AlertFormatting.newIsoUtcParser`, which hands
out a **new** parser per call: `SimpleDateFormat` is not thread-safe, and
`BandStatus` runs from a ViewModel. `AlertFormatting`'s own cached parsers are
main-thread only, so never share those instances with the Track side.

**Not for production as-is:** MapTiler's Free plan is for non-commercial use
and pauses at its monthly limit, and the key in the APK is protected only by
the user-agent restriction and that cap. A real release needs a paid plan.

**Not covered by tests:** `OsmdroidConfig`, the `MapView` lifecycle, the marker
and the D4 follow logic. All of it needs a real `Context`, a running map or an
instrumented test, and the project declares no mocking library. The testable
logic was lifted out instead — `BandStatus` and the ViewModel.

## Device tab

> What it shows, where each value comes from, the pairing shape and the
> phone checks: [docs/device-tab.md](docs/device-tab.md).

The third tab since 2026-10-27 (`ui/device/`, `home_device`), in place of
Profile. Four things are easy to break:

- **No listener of its own.** `DeviceFragment` hands `DeviceViewModel` the
  state of the host-scoped `AlertViewModel` (status and battery, from
  `AlertUiState.newestReport`) and `ContactsViewModel` (the
  own phone number; the contacts count row was replaced by the display name
  on 2026-12-12). Its only read is the one-shot `fetchProfile`, which also
  gives the display name; its writes are the phone and display name editors. "Now" is
  `AlertUiState.nowMillis`, so it has no ticker either.
- **No coordinates and no place** (2026-12-12): the Stitch mockup dropped
  the band id, the last alert, the last known position and "How the band
  works" (docs/device-tab.md §1a). The strip says **"Reporting" or "Not
  reporting"**, never the mockup's "Connected" (see "Reporting, not
  Online"). If a place comes back, it is `BandPosition.of`'s rule: naming a
  tracking point needs a notice change and a `CONSENT_VERSION` bump first.
- **It is the account's own band.** `DevicePairing` is `Loading`, `Unpaired`
  or `Paired`, from `RepositoryProvider.bandRepository` through
  `BandSelection.ownBandOf` (the band it *wears*; guarded bands belong to
  Track). No band means Unpaired: there is no demo band. "Pair a band"
  (only while Unpaired) and "Switch to a new band" (only while Paired) both
  open onboarding's pair step (`OnboardingMode.PAIR`), which asks before
  replacing a worn band; the first account to claim a band id owns it (no
  proof yet). The id is not shown (2026-12-12). No band
  nickname: new stored data needs the notice first (the account's own
  display name, 2026-12-12, went through notice 1.8 and a rule).
- **It ignores another band's data** (2026-12-06): while Track shows a
  guarded band, the alert screens read that band, so `DeviceViewModel`
  keeps its card at the last own-band values until Track is back on "My band"
  (a known limitation; a fix needs a listener of its own).
- **No contacts row any more** (2026-12-12): the display name row took its
  place (docs/device-tab.md §5a). Settings' Device information row, which
  opened this tab, was removed on 2026-10-28 (with `ShowDevice`); the bar is
  the only way in.

**The band viewer (2026-10-28,
[docs/band-viewer.md](docs/band-viewer.md))** sits at the top of the tab,
and is visual only: no data, no network, nothing stored. Keep it that way:
- **The tab knows only `BandViewer`.** On `feat/stitch-ui` (2026-12-14) the
  3D model is behind `BandViewer.create`: `ModelBandView` (Filament,
  `assets/guardband.glb`) when `ModelBandView.isAvailable`, else the
  turntable below (so JVM tests, with no native libraries, get the
  turntable). The dependency and release manifest checks were done
  (docs/band-viewer.md §9.1). Still no WebView. **Onboarding's role step
  shows the same model, still** (`BandViewer.createModel`, not interactive;
  2026-12-15, reversing 2026-12-14's `art_band`, whose strap is white while
  the model's band is black), made on the step's first show and drawn only
  while it shows; `art_band` stays under it as the fallback.
- **Filament destroys its own engine when the view detaches**, and a
  Fragment detaches its view before `onDestroyView`. So `ModelBandView.release()`
  after a detach must touch nothing of Filament's (a destroyed `Scene`
  throws); it checks `engineGone`. Keep that, or Log Out and a theme change
  crash once the Device tab has been opened.
- **The 3D model draws on demand:** a few frames (`SETTLE_FRAMES`) after a
  touch, a reset, a resize or `setActive(true)`, plus while the surface or
  the model is not ready, and while it coasts or zooms (`ModelMotion`).
  Never a frame callback per vsync while still.
- **Tap, double-tap and coast (2026-12-15, docs/band-viewer.md §9.2):** a
  tap focuses it (the Device tab grows its space to 78% of the page and
  centres it; tap or Back undoes), a double-tap toggles 1.8× and 1×, and a
  released drag coasts and slows. **The focus never resizes the GL
  surface:** `ModelBandView.view` is a clipping frame, the surface is sized
  once (`setLargestHeight`) and the focal length follows the frame. Don't
  make the TextureView itself follow the frame.
- **Frames are `app/src/main/assets/band_turntable/band_turn_NNN.webp`,
  counted at run time.** Never hard-code a frame count, and never commit
  stand-in frames as if they were the real ones. Today the folder does not
  exist and `res/drawable-nodpi/art_band.png` shows (2026-12-12: the user's
  transparent picture, also onboarding's role step; drawn centred with no
  shadow while there are no frames). The vector placeholder is gone.
- **No loop, no timer** (the turntable): redraws come from `postInvalidateOnAnimation` or one
  `postDelayed`, and only between `setActive(true)` and `setActive(false)`,
  which `DeviceFragment` drives from `onResume`/`onPause`/`onHiddenChanged`.
  Inactive, it holds no decoded frame.
- **It claims only clearly horizontal drags** (`requestDisallowInterceptTouchEvent`
  after the slop), so the tab's vertical scroll still starts on the band.
  Both viewers; the 3D model also claims a pinch.
- **Three round elements on the concept** are labelled an HR/SpO2 sensor
  array. Showing one as a sensor would imply health data the app does not
  collect: a notice change first (handoff §3, item 14).

## Circles

> The design, the rollout, the two-phone test and what is not safe yet:
> [docs/circles.md](docs/circles.md). The rules: [docs/database-rules.md](docs/database-rules.md) §12.

Circles and roles (`feature/circles-roles`, 2026-12-06) replace the 3 Dec
Circles and the 10 Nov watchers. **`feature/single-circle` changes this
section's model; see "Single Circle" below,** which wins where they differ.

- **A Circle belongs to one wearer and that wearer's band.** The wearer
  pairs a band (`devices/{id}/ownerUid`, write-once, first account wins) and
  creates the Circle; everyone else joins as a guardian with an invite code.
  Guardians cannot create Circles: the rules require owning the band.
- **Never made automatically (2026-12-07).** Creating one is optional: the
  create step after pairing has Skip for now and an empty name, Pair a band
  from the Device tab makes none, and Track offers Create a Circle (no
  Circle) and New Circle (any wearer). A wearer may own several, all for one
  band. The owner deletes a Circle from Manage Circle; guardians leave.
- **Sharing goes one way:** a Circle shares its owner's band only. Two
  people who look out for each other need two Circles (docs/circles.md §2).
- **Losing a Circle ends its band at once (2026-12-07).** A `NotMember` or
  `PermissionDenied`/`NoBand` read (`AlertError.endsAccess`) clears what the
  alert screens, the inbox, an Incident view and Track held for that band;
  Track drops the view and forgets the stored choice. Don't turn those back
  into "keep the last data": that kept a removed guardian seeing the band.
- **Nodes:** `circles/{id}` (name, owner, band, count, active invite,
  `members/{uid}` with role, join time, code used, name and photo link),
  `userCircles/{uid}/{id}`, `invites/{code}`, `deviceViewers/{band}/{uid}/{id}`
  (read access, one entry per Circle), `incidentStatus/{band}/{seq}`.
- **Invite codes are 8 characters** (`InviteCode.LENGTH`, 34 symbols, shown
  `XXXX-XXXX`) and last 24 hours: a join needs the server's `createdAt` under
  24 h old **and** `expiresAt` in the future (2026-12-07); a new code or a
  removal cancels the old one. Expiry on the phone uses the server time
  offset (`ServerTime`); without it the app says to check the phone's date and
  time. `invites/{code}` is readable by any signed-in account **holding the
  code**: the Circle id, band id, creator's uid and both times (docs/circles.md).
- **"Admin" means the owner, and only the owner** (2026-12-07). Manage
  Circle's invite card (code, Copy, Share, Regenerate), Rename and member
  removal are the owner's (`CircleManagementUiState.isOwner`, from
  `ownerUid`, never a member's role); a guardian sees the members and
  Leave. The rules refuse a non-owner's invite writes (emulator cases), but
  members can **read** the code: database-rules.md §12 says so. No
  "guardians may invite" setting (a handoff backlog idea only).
- **Leaving versus removal** (2026-12-07): a guardian who leaves may
  rejoin with the same code while it is live; the owner's removal revokes
  the code, and Regenerate cuts one off at any time. A rejoin is an
  ordinary join (docs/circles.md §4).
- **The owner cannot leave or hand a Circle over** (2026-12-07, not
  built): a Circle is built on its owner's band. Manage Circle says so
  under Delete Circle (`tv_circle_mgmt_delete_note`), and so does the first
  delete dialog. Transfer, co-admins and multi-wearer Circles are a data
  model change (docs/circles.md §16).
- **Deleting a Circle asks twice** (`DeleteStep`: the warning, then a final
  dialog naming the Circle); only the final Delete deletes, and the steps
  are ViewModel state so the flow is tested.
- **Joining:** by code, or by the `/join?c=CODE` App Link (`ui/invite/`).
  A link opened while signed out waits in `PendingInviteStore`. **No second
  join** (2026-12-07): before Join is offered the code is looked up
  (`CircleRepository.circleAlreadyJoined`); for a Circle the account is
  already in, owner included, the join step shows "You're already in this
  Circle." instead of Join, and the Home gate sends such a link to Track on
  that Circle (`HomeEvent.ShowCircleOnTrack`). The rules refuse a member's
  re-join and any `memberCount` +1 by a member anyway.
- **Track, notifications, Delete account and re-consent all know about
  Circles**: see "Track and map", "Alert notifications", "Account deletion"
  and "Consent gate".
- **Code:** `CircleRepository` / `FirebaseCircleRepository`,
  `CircleSelectionStore`, `ui/circle/`, `ui/onboarding/`, `ui/track/TrackViews`.
  Tests use `FakeCircleRepository`; the Firebase repository has none (the
  rules have emulator cases instead).
- **Not safe to rely on yet:** the first account to claim a band id owns it
  (no proof of holding the band); `ownerUid` is never released, so a band
  that changes hands needs a new identity. Don't treat either as a precedent.

## Signal stub

The card over the map, just above the recent-alerts sheet (`card_track_checkin`, the Check-in pill until
2026-12-07, which kept its ids) shows the **band's latest check-in or
alert** (`TrackUiState.signal`, a `TrackSignal`): "Last check-in · 5 min
ago", "Panic alert · just now", "Low battery · 2 hr ago", in the type's
colour and symbol. It replaced the status card. The app never sends a
check-in; only the band does (see "Firebase data contract").

- **No listener of its own.** It is the newest non-tracking alert of the
  history `AlertViewModel` already reads, handed over with the pins
  (`onAlertsChanged(alerts, loaded, failed)`), for the band on screen only.
  `observeLatestCheckIn` is no longer read by the app (kept, tested).
- **Loading, None ("Nothing recent": the window holds no alert),
  Unavailable** (a failed read with nothing to show), **NoBand** (it reads
  "Join Circle" and a tap opens the join step).
- **A tap shows it on the map** (`onSignalClicked` → `TrackEvent.ShowBandOnMap`):
  the Fragment centres on the face and opens its bubble, which offers
  **View incident** when the latest alert is a panic (`bandPanic`). A
  signal with no location says so in a toast instead.
- **The face needs no tap at all** (2026-12-11): it stands at the band's
  last known position (see "Track and map"); `checkInOnMap` is gone. The
  stub says "Panic acknowledged" in amber or "Panic resolved" in green for
  an answered panic (2026-12-11), "Last check-in: 3 hr
  ago" under another signal, and "No location yet" when the band has never
  sent coordinates. **Low battery** (2026-12-11): "Low battery · 15%" as
  the header; "Battery low: 15%" in orange under a check-in, an
  unanswered panic or an acknowledged one within 24 h; a low-battery alert
  never takes the stub off such a panic (see "Track and map").
- **It ages on the existing ticker**, worded with the alert rows' plurals.
- **It fades after 12 s (2026-12-12, `SignalStubTimer`)**: a message from
  the band, or "Nothing recent", since the sheet says the same; a newer
  message, a panic's answer, another band or a return to Track shows it
  again. Loading, Unavailable and NoBand ("Join Circle") never fade. It
  goes invisible, never gone, so the re-centre button stacked on it stays put.
- **One line, short words (2026-12-12; supersedes the wording quoted
  above and in "Track and map"):** "Check-in · 5m", "Panic · now",
  "Acknowledged by Ana · 5m" (+2, or plain "Acknowledged"), "Resolved · 2h",
  "Battery 15% · 5m", "Alert · 5m", "Checking…", "Nothing recent",
  "Unavailable", "Join a Circle". No second line: "No location yet" is the
  map's empty label, and the battery and the last check-in are left to the
  sheet (`lastCheckInLine` and `signalBatteryLow` are still computed and
  tested, unused by the stub). TalkBack reads the time in words.

## Single Circle (`feature/single-circle`, 2026-12-10)

> [docs/circles.md](docs/circles.md) §17; the rules
> [docs/database-rules.md](docs/database-rules.md) §13 to §15 (published
> 2026-12-10); the alarm [docs/notifications.md](docs/notifications.md) §9
> and its limits §10.

The product is for parents and their children. On this branch:

- **One Circle per band, its id the band's id, no name.** Pairing creates
  it in the claim's write; the Home gate creates a missing one in the
  background (`ensureOwnCircle`), never as a gate step. Re-pairing ends the
  old band's Circle. No create step, New Circle, rename, Manage Circle or
  Delete Circle; the **Safety tab** manages it (guardians, Primary, Remove,
  invites made only on a tap; a guardian's view has Leave and Stop being
  primary). It is named after the wearer's display name, else their first
  name (`PersonNames.shown`, 2026-12-12).
- **Up to three primary guardians** (`circles/{band}/primaryGuardians/0..2`),
  set by the wearer only. Leaving or removal clears the slot in the same
  write.
- **Phone numbers** (optional, both roles): `users/{uid}/phone`, and a
  guardian's copy for the wearer only at `circlePhones/{band}/{uid}`, all
  rewritten in one write (`PhoneWritePlan`). Notice 1.6 covers it (not
  deployed).
- **The panic alarm** (Batch C1): a primary guardian's phone rings for a
  PANIC on a guarded band, through the alert watch. `PanicAlertDecider`
  (pure, every row tested) decides; `PanicAlarmReconciler` (pure) latches a
  stopped alarm and caps the sound at 5 minutes; `AlertWatchService.BandAlarm`
  applies it; `AlarmPlayer` loops the sound chosen on the phone (the phone's
  alarm sound by default; see "Alert notifications") on the **alarm
  stream, never touching a volume**; channel `alert_panic_alarm` (high,
  insistent, repeating vibration; private, "New band alert" on the lock
  screen). It stops on Acknowledge (own, or any primary's), on opening the
  incident or tapping its notification on that phone, on a Resolved **whose `by` is the wearer or a
  current primary**, on **the wearer's cancel on the band** (any CHECKIN
  with a larger `sequenceId` than the panic, `PanicAlertDecider.cancelledOnBand`,
  read from the watch's own history listener; 2026-12-17, reversing "a
  check-in never ends a panic": the band's cancel is two taps, which send
  one CHECKIN, and SCHEMA.md v1.0 has no cancel type), and at 30 minutes.
  A supporting guardian's Acknowledge never stops a primary's alarm. Never a full-screen intent or a DND
  override: both need a permission.
- **Acknowledge** writes `incidentAcks/{band}/{seq}/{uid}` (`{ at }`, a
  guardian's, for a PANIC only). From the notification it is a broadcast to
  the unexported `PanicAckReceiver`, so it works **without unlocking**: it
  marks the panic in `PanicAlarmSignals` first (the alarm stops at once),
  then writes. Screens show "<first name> is on it" (`OnIt`), "A guardian is
  on it" for a name not found. Resolved is hidden from supporting guardians
  (`PanicChoices`, UI only). Every status write carries `by` (the writer's
  uid, checked by the rules); a status with no `by` never ends the alarm.
- **Clean-up is best effort:** a guardian's acknowledgements are deleted
  after its leave or removal (3 s read, deletes not awaited) and never block
  it; Delete account's band step deletes every entry it could read.
- **Debug only:** the Mock Sender's **Test alarm** (`TestAlarm`, 5 s, real
  channel, nothing sent; it plays the chosen alarm sound). The release dex has no trace of it, and the
  release manifest still has exactly seven permissions (eight since
  `CAMERA`, 2026-12-16, for the band's QR code).

## Live incident page (`feature/web-share`, 2026-12-12)

> The firmware's contract, the page, the SMS text, the security notes and
> the device checklist: [docs/web-share.md](docs/web-share.md). The rules:
> [docs/database-rules.md](docs/database-rules.md) §18.

A wearer's emergency contacts have no app. During a panic the band writes a
small mirror of the incident to `shares/{token}`, and anyone holding
`https://guardband-aae65.web.app/live#<token>` watches it live.

- **The token** is 16 bytes from `SecureRandom`, base64url (22 characters,
  `ShareToken`), at `devices/{band}/shareToken`: readable by the band and
  its owner, written **once** by the owner, deleted only under the deletion
  marker. The app makes it after a pairing, at the open Home gate and from
  the Safety card (`ShareTokenRepository.ensureShareToken`), **each on its
  own write, best effort**: never inside the pairing or Delete account
  multi-path writes, so a ruleset without it can never fail those. Never
  rotated (future work).
- **The token is in the fragment**, so no server log and no Referer ever
  sees it. It is a credential: never logged, by the app, the Mock Sender,
  the page or the firmware. `HostedPages.liveLink` is the one place the
  link is built (`livePath` in `app/build.gradle.kts`).
- **Only the band writes the share**, as itself, under its own token; the
  owner cannot write or delete it. `updatedAt` must be the server's now, and
  the read is refused 2 h after the last write: the expiry is the server's.
  `shares` itself is never readable, so tokens cannot be listed. An ENDED
  share may hold no position (proved on partial PATCHes too).
- **The page shows no location outside an active incident**, and only the
  wearer's first name (the band copy's `wearerName`), never a device id,
  phone, email, Circle or token. Stale ladder: amber at 3 min without an
  update, faded "Last known location" at 30 min (the app's window), gone at
  2 h.
- **The page is static** (`hosting/public/live/`): Leaflet 1.9.4 vendored
  and checked, OSM tiles with `referrerPolicy: 'strict-origin'` (OSM
  requires a Referer; the document itself sends none), REST streaming with a
  5 s polling fallback, no SDK, no build step. Its logic is `state.js`,
  tested with `node --test`. `tools/web-share/` runs it locally against the
  emulators through the real rules.
- **The app's part is the Live tracking link card** on Safety → Contacts,
  for an account that wears a band (`TrackingLinkViewModel`): the link,
  Share (`ACTION_SEND`), Copy (marked sensitive). Guardians see none.
- **The band firmware mirrors too** (`feature/band-live-tracking`, 2026-12-16, docs/web-share.md §15), with the same bodies byte for byte (`share_wire.h`, checked against `ShareWireTest`'s strings and through the rules in the emulator).
- **The Mock Sender mirrors, marked temporary** (`ShareWire`, `AlertSender`):
  PUT on a panic, PATCH per tracking update, PATCH to end on the cancel and
  at 30 minutes, nothing on leaving the screen. Its `devices/` writes are
  unchanged. Its simulated text has the live link and the Maps link
  (`PanicSmsText`, option B).
- **Known limits (accepted):** a guardian's Resolved is not shown on the
  page; the owner cannot delete the share node (it turns unreadable in 2 h).
  No permission, dependency or Cloud Function was added.

## Alert notifications

> The design, the rules, the channels, the permissions and the device
> checklist: [docs/notifications.md](docs/notifications.md).

**Opt-in, from Settings → Alert notifications (2026-10-19).** The switch,
on its own screen since 2026-10-20 (`AlertNotificationsActivity`, an
Activity like Account information so Back returns to Settings), starts `ui/notifications/AlertWatchService`, a `specialUse` foreground
service that keeps the band's history listener open and posts each new
alert as a system notification on this phone. **No server, no FCM, no paid
plan:** sending FCM needs a service-account key or Blaze, so it waits for
pairing and roles.

- **`AlertNotificationDecider` decides what is new** (pure, tested): a stored
  high-water `sequenceId` per device, a baseline with no posts the first
  time, a 30-minute window on the first emission after a restart, a
  re-baseline when history is reset, never `TRACKING_UPDATE`, at most 3 per
  emission plus a summary.
- **It watches every band Track offers** (2026-12-06, `AlertWatchTargets`):
  the own band and each guarded Circle's, one listener per band through
  `RepositoryProvider.alertRepositoryFor(id)`, each with its own mark. It
  ignores which one Track shows. A change of bands or Circles restarts the
  listeners; no band posts nothing.
- **The wording never carries a location, a person's name, the photo or the
  device id.** A guarded band's alert names its **Circle**, in the private
  text only (on `feature/single-circle`, the wearer's first name: Circles
  have no name there). Every alert is `VISIBILITY_PRIVATE` with a public version that
  says only "New band alert", and one shared status-bar icon
  (`ic_stat_alert`). Each band has its own notification tag (a hash of its id). **The panic channel is
  silent** (one short vibration, no heads-up), because the wearer may be next
  to the person they fear. Channels cannot be changed after creation; a
  change means a new channel id.
- **The panic alarm sound (2026-12-12, `feature/alarm-sound`,
  [docs/notifications.md](docs/notifications.md) §15)** is chosen on the
  same screen, by everyone: the phone's alarm sound (first, the default) or
  one of five bundled tones (`AlarmSound`; `res/raw/alarm_*.wav`, generated
  by `tools/alarm-sounds/generate.py`, own work, CC0; retune loudness
  there and regenerate). Saved per phone (`AlarmSoundPrefs`, SharedPreferences
  `alarm_sound`, the sound's stable key, never a resource id), never in
  Firebase. **A panic is never silent because of it:** an unknown or
  unreadable choice is the default, and the phone's alarm, ringtone and
  notification sounds stay behind every tone (`AlarmSoundCandidates`). The
  alarm reads the choice when it starts, so a ringing alarm never changes.
  **The preview is `AlarmPlayer` in preview mode** (same stream and
  attributes), driven by ViewModel state, never an event: 4 s, stopped by
  `onStop`, another sound or a real alarm (`AlarmPlayback` stops previews
  before an alarm starts), and refused while one rings. A preview never
  touches a real alarm. Notification channels and the supporting guardian's
  sound are untouched; keep it that way (a channel's sound cannot change
  after creation).
- **Offered during setup (2026-12-11, docs/notifications.md §11):** after a
  join (every mode) and after a wearer's pairing in the gate mode,
  onboarding asks "Turn on alert notifications?" (`AlertOffer`) unless the
  watch is on and allowed; the next step waits for the answer. The invite
  text and the invite cards say so too.
- **Asked again on a promotion to primary guardian (Batch A, 2026-12-11,
  docs/notifications.md §12):** the Home host watches the account's Circles
  from the open gate on and offers alert notifications once per promotion
  (`PrimaryPromotions`, `PrimaryPromptStore`: local, per account), only while
  they are off or blocked. Onboarding and the host share `AlertOfferFlow`,
  `AlertOfferDialog` and `AlertOffer` (`ui/notifications/`): keep it one
  implementation. A hard block (`AlertPermission`: asked before, not
  granted, rationale false; or Android 12 and below) makes the button Open
  settings from the start. Being made primary still does not turn the watch
  on: a guardian who says Not now gets no alarm, only the Track reminder.
  The wearer-side indicator (Batch C) is deferred.
- **Track's reminder (Batch B, 2026-12-11, docs/notifications.md §13):** a
  card for a **primary guardian** whose alerts are off or blocked
  (`AlertReminder`, `HomeViewModel.alertReminder`, from the same Circles
  listener): no dismiss button, gone once they are on and allowed.
  Re-checked on `HomeActivity.onResume` (`onNotificationsChecked`). A tap is
  `AlertOfferFlow.fix`, never a second implementation. It takes the contact
  prompt's slot. Supporting guardians get none (decision B1).
- **Started only from foreground code** (`AlertWatch.start`): the switch,
  setup's offer, and `HomeActivity` once its gate opens. **Stopped** by the switch and every
  sign-out (`LoginNavigation`). No boot receiver: after a restart it resumes
  when the app is opened.
- **A tap goes through the Home gate, and opens the band that alerted.**
  `HomeActivity.launchIntent` carries a `HomeLaunchTarget` and the band id, in
  an immutable PendingIntent per band (never in the words); `HomeViewModel`
  holds them until the gate is `OPEN`, drops them on every other outcome, then
  writes the band to `BandSelectionStore`, which Track turns into its view. A
  band no view has any more is refused. **A guarded band's panic** (alarm or
  ordinary) opens **Track** on that band (`TRACK_PANIC`, with the panic's
  number, 2026-12-12; the alarm opened the Incident view before) and still
  counts as opening it, so the alarm stops; everything else opens Alert history.
- **Panic auto-navigation (2026-12-12, `feature/panic-autonav`,
  [docs/notifications.md](docs/notifications.md) §14).** While the app is
  open, `HomeViewModel` reads each **guarded** band's newest panic
  (`AlertRepository.observeLatestPanic`, the `type` index, no rules change)
  and `PanicAutoNav` (pure) decides: a newer panic, or on the first read one
  under 5 minutes old, unanswered, not yet handled on this phone
  (`PanicNavStore`, per account) writes the Circle and band into the two
  selection stores and sends `HomeEvent.ShowPanicOnTrack`. Once per panic,
  never the own band, never a check-in or an answered panic; it never stops
  an alarm. A screen over the host or the app in the background holds the
  jump until `onHostStarted`; dialogs stay open over Track. A later panic
  wins (no queue).
- **Three release permissions came with it:** `POST_NOTIFICATIONS` (asked
  from the switch, never at launch), `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_SPECIAL_USE`. **James, the owner, approved the release
  manifest with these three on 2026-10-27** (seven permissions in all; list in
  `docs/notifications.md` §5). The eighth, `CAMERA`, came on 2026-12-16 for
  the band's QR code (docs/device-pairing.md §11). Any permission beyond those needs his approval
  again, first: don't add `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`,
  `USE_FULL_SCREEN_INTENT` or `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` without it.
- **The notice has a paragraph** for it, published in notice 1.2
  (2026-10-24).

## Mock sender

> Operating manual for both ends, start to finish: [docs/mock-sender-and-receiver.md](docs/mock-sender-and-receiver.md).

For demos without hardware, Phone A runs `MockSenderActivity` and Phone B runs the receiver screens. Both belong to **one install** — same `applicationId` — so a single phone can play both ends. `MockSenderActivity` is intentionally *not* MVVM because it is a throwaway harness, so don't refactor it into the architecture. It lives in the **debug source set** (`app/src/debug/java/.../ui/mocksender/`, plus `app/src/debug/AndroidManifest.xml`), so release builds contain neither the code nor any way to reach it. OkHttp is `debugImplementation` for the same reason (release still gets it through Coil, but nothing in `main` calls it).

**Settings' Mock Sender row is the main way in (2026-11-27); the onboarding pair step's "Open Mock Sender" is the second (2026-12-06)**, shown only when `MockBandSources` gives a mock band, so debug builds only, and sent through the same `MockSenderLink.intent`. The row sits at the foot of Settings and is `GONE` unless `BuildConfig.DEBUG`. `main` cannot name `MockSenderActivity` (a release build would not compile), so it sends an **implicit intent** on `com.example.guardband.action.MOCK_SENDER`, declared in the debug manifest. **`utils/MockSenderLink` is the one place that action is spelled out**, and the one thing that decides whether the row is offered; it takes a package name rather than a `Context` so it stays unit-testable, like `HostedPages.url`. Don't add a second entry point without putting it through `MockSenderLink`. The harness has a back arrow (`ibBack`) that goes through `onBackPressedDispatcher`, so it returns to whichever screen opened it.

**The harness had its own launcher icon until then, and losing it has a cost worth remembering.** It signs in as its own band over REST and never touches the app's `FirebaseAuth` session, so that icon let a demo phone play the band with **no account**; now the sender is behind login, the verification gate and the consent gate like anything else under Settings, and `exported="false"` means `adb shell am start` cannot reach it either. Putting the `MAIN`/`LAUNCHER` filter back and setting `exported="true"` restores the old route in one edit — the reasoning and the demo-day consequence are in [docs/mock-sender-and-receiver.md](docs/mock-sender-and-receiver.md) §1 and §2.

**`AlertSender` writes straight to the RTDB REST API,** as the band will: one `PUT` to `/devices/{id}/history/{sequenceId}.json`, then one to `/devices/{id}/latest.json`. There is no Cloud Function in the path — the Spark plan cannot host one, and the `devices` Security Rules already do the validation `ingestAlert` was going to do. (`SCHEMA.md`'s "Receiver validation requirements" still describes that Function; the payload shape it specifies is unchanged.)

- **History is written first, then `latest`.** The alert screens (Track's recent-alerts panel and Alert history) derive everything from history, so a send that got as far as history is still visible there and only leaves the Track-facing `latest` stale. The reverse would show the alert on neither and leave a permanent hole in the history. The sequence id is consumed as soon as its history row lands, so a retry cannot overwrite a good row.
- **The sequence id is seeded from the server,** by reading the history keys with `?shallow=true` once per harness instance and taking the highest integer-parseable one, so a relaunched harness appends instead of overwriting the rows it wrote last run. `shallow` rather than an ordered `limitToLast(1)`: RTDB sorts integer-like keys *ahead* of string keys, so taking the last one would return a string key if the node ever picked one up from the Console — the one case this read exists to survive. A missing node reads as `null` (not an error) and starts at 1; a genuine read failure fails the send, because the `PUT` was about to fail the same way.
- **It is one band button and a battery slider (2026-10-27), like the hardware.** `BandButtonDecoder` (pure, tested in `app/src/testDebug/`) holds the firmware's timings: **hold 1.5 s = PANIC**, fired while still held; **double-press within 2 s = CHECKIN**; **during a panic (being sent or tracked), two taps within 2 s = cancel**, which stops tracking, ends the live page and sends one CHECKIN (the firmware's rule since 2026-12-17; the 5 s hold is gone); a hold during a panic and a single tap send nothing. During a panic there is no check-in of its own, and **that CHECKIN is the cancel signal**: any CHECKIN after a panic stops its alarm ("Single Circle"). Change a timing there and only there, to match the firmware. The six old buttons (Simulate Panic/Check-in/Low Battery/Tracking, Double-press, Start walk) are gone.
- **A panic starts tracking:** a `TRACKING_UPDATE` every 5 s for 30 min (FR-09's span; the interval is deliberately far below its real 60 s so a demo shows a path in seconds), at Phone A's GPS fix, or around a ~165 m synthetic loop without one. It starts once the panic has landed, and stops after 30 min, on a cancel, on a failed step, or in `onPause` (a loop still writing under a backgrounded harness would make a dead band look alive). There is no tracking without a panic.
- **The battery slider** is the level every message reports (never charging). Dropping it to 20% or below sends a `LOW_BATTERY` by itself (FR-11), once until it goes back above 20%.
- **`AlertSender` sends one message at a time** (a `Mutex`): a check-in pressed while a tracking step is in flight would otherwise read the same `nextSequenceId` and overwrite that step's history row.
- **The database URL comes from `FirebaseProvider`,** not a constant, so the harness follows `google-services.json`. That is a Firebase import outside a repository, which the app's layering forbids — the harness sits outside that layering, and the alternative was a hardcoded URL, which is forbidden everywhere.
- The status line reports the history key each send landed under, so a demo can be checked against the Console.
- **It signs in as its own band (2026-11-02).** `BandIdentity` signs up once as a Firebase **anonymous** user over the Auth REST API (the key comes from `FirebaseProvider.auth.app.options.apiKey`, never a copy) and keeps the uid and refresh token in its own SharedPreferences (`mock_sender_band`); the uid is the band's own id, shown on screen. It never touches the app's `FirebaseAuth` session. Every call carries `?auth=`. Since 2026-12-06 it always writes to `devices/<its band id>` (`guardband-001` is retired), which the branch's rules let only that band write; the app reads it once an account pairs it (onboarding's "Use this phone's mock band", or Device → Pair a band). "New band id" forgets the identity, like the firmware's RESETID. **A stale identity heals itself on the pair step (2026-12-06):** "Use this phone's mock band" replaces, once per tap and with no message, an identity Firebase no longer knows (`USER_NOT_FOUND`, a revoked refresh token; `BandAuthReplies.isIdentityGone`) or an id another account owns (never taken over), then claims the new id; a second failure is a fading Snackbar, the reason goes to Logcat under `MockBand`, and "Reset mock band" does the replacement by hand. The policy is `OnboardingViewModel.pairMockBand` (main, against the `MockBandSource` interface and its typed `MockBandError`); the debug `DebugMockBandSource` only sorts the failure ([docs/circles.md](docs/circles.md) §5). Never log or show a token. The firmware does the same (README, "Band identity"). [docs/device-pairing.md](docs/device-pairing.md) §2.

The payload itself follows `SCHEMA.md` and satisfies the `devices` validation: all six required children, `type` one of the four enum names, `percent` 0–100, `isCharging` boolean, `sequenceId` numeric. Its timestamps carry milliseconds (`...SSS'Z'`) where `SCHEMA.md`'s example does not; both are valid ISO 8601 and `AlertFormatting` parses both. **The harness no longer duplicates anything.** `ui/mocksender/AlertType` used to be a second private copy of the enum, on the reasoning that de-duplicating it would mean editing `app/src/debug/`. That rationale did not hold — the debug source set imports from `main` freely — and a drifting enum or device id would have the harness writing alerts the app never reads. It now uses `data/model/AlertType` and `DeviceConstants.DEFAULT_DEVICE_ID` directly. The dependency only ever points one way: nothing in `main` knows the harness exists.

## Dark mode

**The theme is DayNight (2026-10-20)**, chosen in **Settings → Display**
(`ui/display/DisplayActivity`): Use phone setting (the default), Light or
Dark. `ThemeChoice` maps each to AppCompat's night mode; `DisplayPrefs`
saves it (SharedPreferences `display`, per phone), and
`GuardBandApplication`, the app's one Application class, re-applies it on
every start, because AppCompat keeps it in memory only.

- **Colours are names, and `values-night/colors.xml` gives each its dark
  value.** A layout never picks a mode. A screen, a card, a top bar or the
  bottom bar is `surface_bg`; a control floating over the map (the round
  buttons, the pills) and the tabs' top buttons are `surface_elevated`.
  **`white` and `black` are literal in both modes**: only for text and icons
  on a green or dark button, and a badge's icon. A new `@color/white`
  background is a dark-mode bug.
- **The dark palette is a placeholder** on Material's dark guidance, marked
  `DESIGN: Jul`; retune it in `values-night/colors.xml` alone. The brand and
  alert colours are a step lighter there so they keep their contrast.
- **The map goes dark too** (on the Auto layer, the default): `MapTilerTileSource.forNightMode` picks
  MapTiler's `streets-v2-dark` (checked on this key and plan, 2026-10-20),
  cached apart as `MapTilerStreetsDark`. A theme change recreates the
  Fragment, which picks again. **The credits stay a light chip** in dark
  mode (`map_attribution_bg`, `map_attribution_text`); the MapTiler logo has
  no chip and turns white on the dark map (see "Track and map"). See
  [docs/osmdroid.md](docs/osmdroid.md) §4.8.
- The status bar follows: `surface_bg`, with `@bool/theme_light_status_bar`
  for its icons.
- **Sign-up is always light (2026-12-11).** Splash, Welcome, Login, Loading,
  the consent and verification gates, the email-link screens, the join
  link's hand-off and onboarding's gate mode extend
  `ui/registration/RegistrationActivity`, which sets the Activity's night
  mode to "no" in `attachBaseContext`, **before** `super` (any later and
  AppCompat recreates the Activity, which sets it again: a loop). Their
  manifest theme, `Theme.GuardBand.Registration` (Login's extends it), makes
  the starting window white from `registration_window_bg`, which has no
  night value. Onboarding's gate mode is its own class,
  `OnboardingGateActivity` (`OnboardingActivity.intent` picks it), because
  the Intent cannot be read that early; onboarding opened from a tab, the
  Home host and everything after it follow the theme, **except the Home
  gate's cover** (`fl_home_gate`, between consent and onboarding): its
  content, `view_home_gate.xml`, is inflated from
  `RegistrationActivity.lightContext`, and `HomeActivity` keeps the status
  bar white while it shows.

## UI workflow (agent vs. designer)
- Figma is the visual source of truth and is owned by Jul. The agent does not need the wireframes pasted in.
- The agent builds: layout skeletons with stable snake_case view IDs, binding to state, buttons and click handlers, state/event plumbing, strings in strings.xml, and accessibility labels. It uses theme tokens only.
- The agent does NOT: tune spacing, colors, typography, or icons beyond placeholders. Mark such spots with `<!-- DESIGN: Jul -->`.
- Each screen's KDoc lists its view IDs so the layout XML can be restyled without touching logic.
- **On `feature/ui-design` the Stitch mockups are the source of truth, and the agent implements them**: spacing, colour, type, corner radii and icons included. A `<!-- DESIGN: Jul -->` marker is removed once its spot matches a mockup and stays everywhere else. Data, rules, permissions and dependencies are still out of scope there.
- **Text sizes and small screens (2026-12-15).** Text is in `sp` through the Stitch type styles, so it follows the phone's font size; there are no per-screen-size values, and there should not be. **Never shrink a size to make a screen fit one phone**: a screen whose text can outgrow it scrolls instead (a `ScrollView` with `fillViewport="true"`, which looks the same when everything fits). The consent screen did not, and at a large font size its checkbox was cut off, so nobody could agree (Jedd, 2026-12-15). The dialogs and the verify and reset screens scroll the same way. Login and Welcome do not need to: their artwork shrinks (`0dp`) to make room. **A row's title is 16 sp** (`Stitch.BodyLg`, `Widget.GuardBand.SettingsRow`), its second line 14 sp (`Stitch.BodyMd`), on every screen; buttons are 14 sp and a pushed screen's top-bar title 20 sp (`Stitch.TitleMd`).

## Changing the launcher icon

The 2026-10-13 icons were generated from `res/drawable-nodpi/logo_mark.png` by a
PowerShell script that was never committed. **That script is gone; don't try to
recreate it** — a guess at its sizing would silently change the icons. Use
Android Studio's **Image Asset** tool instead (right-click `res` → New → Image
Asset → Launcher Icons, name `ic_launcher`):

- **Foreground:** `logo_mark.png`, resized so the logo stays inside the safe
  zone and no launcher mask clips it.
- **Background:** colour, white (`ic_launcher_background`, `#FFFFFF`).
- **No monochrome layer.** Themed icons are drawn from a layer's transparency,
  and the logo is an opaque picture on white, so it would theme as a plain
  square. Without one, Android shows the colour icon.

Image Asset rewrites `mipmap-anydpi-v26/ic_launcher.xml` and
`ic_launcher_round.xml`, so check afterwards that neither gained a
`<monochrome>` line, and put back their header comment. There is only one
launcher icon to change: the mock sender lost its own on 2026-11-27 and is
reached from Settings.

## Changelog

Settings → Changelog opens `ui/changelog/ChangelogActivity`, a progress log
for the team and the instructor, built from the `mvvm-main` history. The
content is `Changelog.entries`: one entry per day that work landed, newest
first, each with the short hash of that day's last commit. **When work merges
into `mvvm-main`, add (or extend) the entry for that day at the top, in the
same merge.** `ChangelogTest` checks the order, the dates and the hashes.

It is an Activity rather than a Fragment pushed over the Home host because the
host's Back always returns to a tab, and Back from here must return to
Settings. It is outside the host's auth gate, which is fine: it shows nothing
about the user.

## Gotchas

- `README.md` is UTF-8 since 2026-10-29 (it was UTF-16 LE before, so older commits of it diff as binary). It holds the firmware docs and the demo day checklist too; there is no `firmware/README.md` or `docs/demo-checklist.md` any more.
- Layouts use plain `findViewById` with snake_case IDs prefixed by screen (`tv_login_title`, `login_google_button`). There is no ViewBinding or Compose.
- Every Activity is locked to portrait in the manifest. New Activities must be added there.
- **An unescaped apostrophe in a string resource** fails `mergeDebugResources` with `Can not extract resource from ParsedResource`, naming neither the string nor the line. Write it `\'`.
- **A `--` inside an XML comment** fails `mergeDebugResources` with a `SAXParseException` — "The string “--” is not permitted within comments". Unlike the apostrophe it does name the file and line. Don’t rule off a comment with a row of dashes.
- **A duplicated `<string name="…">`** fails with "Found item String/x more than one time". Shared names like `cd_back` already exist — grep before adding one.
- JVM unit tests need **Robolectric** wherever `InputValidator` is reached, because it uses `android.util.Patterns`, and wherever a `FirebaseException` is constructed, because its constructor calls `android.text.TextUtils`.

## Working agreements

- Work happens in scoped passes: discovery (read-only) first, then decisions, then a scoped implementation, then build confirmation.
- Pass prompts contain explicit "do NOT touch" lists. Follow them, and put anything ambiguous in the report instead of improvising.
- The agent does not run builds, Gradle or the emulator unless the pass prompt explicitly asks for build confirmation (Prompt 08 did). The emulator is always the developer's.
- No state-changing git commands (commit, checkout, merge, reset, push, …) unless explicitly asked. Delete or move files with filesystem operations, not `git rm`/`git mv`.
- Never port MVP code into MVVM branches, or the reverse.
- **The developer tests on their own phone in every development session.** James checks each change on a personal phone while the session runs, so don't ask whether something has been tried on a device, and don't end reports with repeated "needs a phone pass" reminders. When a change adds device behaviour, still write its manual checklist into the relevant doc once; just don't chase it.
