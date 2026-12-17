# GuardBand QA checklist

- Two phones, same **debug** build: **Phone A = wearer** (also runs Settings → Mock Sender as the band), **Phone B = guardian**. Two Google accounts.
- Build / commit: ______
- Tester: ______  Date: ______
- Mark each item **Pass / Fail**. For any Fail, write one line: what happened and on which screen.
- `[S]` = smoke test. Re-run only these in later rounds.

## 1. Sign-in and setup

- [ ] [S] Phone A, fresh install: Welcome → Login → Continue with Google → pick account -> consent screen; Agree -> "Have a GuardBand?"
- [ ] Phone A: I have a band -> "Add your mobile number"; Skip -> "Connect your GuardBand"
- [ ] [S] Phone A: Use this phone's mock band -> paired; "Turn on alert notifications?" appears; Turn on -> "Invite your guardians"
- [ ] Phone A: Create invite -> 8-character code (XXXX-XXXX) with Share invite; Done → Skip -> "You're all set" → Track
- [ ] Phone B, fresh install: sign in with Google, Agree, I am a Guardian, type a 09… number, Continue -> "Connect as a Guardian"
- [ ] Phone A: close the app and reopen it -> straight to Track, no Login or setup screens

## 2. Building the circle

- [ ] [S] Phone B: enter Phone A's code → Join -> "Turn on alert notifications?"; tap **Not now** (on purpose) -> Track shows Phone A's wearer
- [ ] Phone A: Safety → Circles -> lists "You" (Wearer) and Phone B's account (Guardian)
- [ ] [S] Phone A: hold Phone B's row → Make primary -> row shows Primary; Phone B gets "You're a primary guardian" → Turn on → Allow
- [ ] Phone B: Settings → Notifications -> switch is on
- [ ] Phone A: Safety → Contacts → Add manually, a PH mobile (09…) -> contact card appears, saved as +639…
- [ ] Phone A: add contacts up to 3 -> "3 of 3 contacts. Remove one to add another." and no more can be added
- [ ] Phone A: hold a contact → delete it -> card disappears
- [ ] Phone A: Safety → Contacts -> "Live tracking link" card with Share and Copy; Phone B (guardian) has no such card

## 3. Everyday use

- [ ] [S] Phone A: Settings → Mock Sender (keep it open), double-press the band button -> both phones' Track: stub "Check-in · now", wearer's face pin on the map
- [ ] Phone B -> notification "Check-in from <name> at <time>" (silent)
- [ ] Phone B: Track bottom sheet -> wearer's profile card with a status chip (never "Online")
- [ ] Mock Sender: drag battery slider to 15% -> stub "Battery 15% · now"; Phone B gets "<name>'s band is at 15%". Slider back above 20%
- [ ] Track bell (either phone) -> inbox lists the check-in and low battery; Panic / Check-in / Low battery chips filter the list
- [ ] Send nothing for 30 min -> face turns grey in a grey ring with "Last seen …" under it

## 4. Panic flow

Before this group: Phone B swiped out of recents (not force-stopped) and locked. Phone A keeps Mock Sender in front.

- [ ] [S] Mock Sender: hold the band button 1.5 s -> Phone B (locked, app closed) rings a looping alarm and shows "Panic alert from <name>" within seconds
- [ ] [S] Both phones' Track -> face in a red ring, stub "Panic · now", position updating every few seconds
- [ ] Mock Sender's simulated text has the live link and a Maps link; open the live link in a browser (not signed in) -> map with the wearer's first name and a moving position
- [ ] [S] Phone B: tap **Acknowledge** on the notification, without unlocking -> alarm stops at once
- [ ] [S] Both phones' Track -> amber ring with a check badge, "Acknowledged · Last seen …"; stub "Acknowledged by <name>"
- [ ] Mock Sender: two taps during a panic -> panic cancelled, the primary guardian's alarm stops, tracking stops, a check-in is sent; live page shows "Incident ended" and no position
- [ ] Phone B: new panic, then tap the notification → Track incident -> app opens on the wearer's band; opening the incident stops the alarm
- [ ] [S] New panic; leave Phone B alone. Phone A: Track sheet → panic row → Mark as Resolved -> Phone B's alarm stops; stub "Resolved"; pin no longer red
- [ ] Phone A: Safety → hold Phone B → Remove primary status, then new panic -> Phone B gets a normal "Panic alert from <name>" (one buzz), **no** alarm
- [ ] Phone B (now supporting): open the incident -> only Mark as Acknowledged; after it, no Mark as Resolved button
- [ ] Optional, third phone as a second guardian: supporting guardian acknowledges -> primary's alarm keeps ringing

## 5. Account and housekeeping

- [ ] Both phones: Settings → Log Out, sign back in -> straight to Track (no consent or setup); Phone A's Circle still lists Phone B; Phone B still watches Phone A
- [ ] Phone A: Settings → Account information → Delete account → confirm → pick Google account -> back at Login
- [ ] Phone B -> Phone A's wearer gone from the Track switcher and Safety → Watching
- [ ] Phone A: sign in again with the same Google account -> consent screen, then setup from the start (a new account)
- [ ] Release APK (Build → Analyze APK in Android Studio) -> manifest has exactly 7 `uses-permission`, no location permission

## Bug log

| ID | Screen | Steps | Expected | Actual | Severity |
|---|---|---|---|---|---|
| B-01 | | | | | |
| B-02 | | | | | |
| B-03 | | | | | |
