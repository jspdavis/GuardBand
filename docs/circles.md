# Circles and roles

> Branch `feature/circles-roles` (2026-12-06), **merged into `mvvm-main` on
> 2026-12-07**; the rules are published (confirmed live 2026-12-07, the
> ruleset of `7d779f7`) and the rollout below is finished. Batches 1 to 4 are in (§10 to §14 are batch 3; batch 4
> removed the watcher code, the Connect dialog and the old sign-up screens). Rules and
> their emulator cases are in [database-rules.md](database-rules.md) §12.
>
> **On `feature/single-circle` (2026-12-10, not merged, its rules not
> published) the model is one Circle per band**, made at pairing, with up to
> three primary guardians, phone numbers and the panic alarm. **§17 describes
> it and wins wherever an earlier section disagrees**; the earlier sections
> describe the merged `feature/circles-roles` model, with a short note where
> the branch changed them.

## 1. Circles and contacts are different things

| | Circle members | Emergency contacts |
|---|---|---|
| Who | People **with the app** and a Google account | Anyone with a phone number, **no app needed** |
| How they are added | They join with the wearer's invite code or link | The wearer types them in (Safety tab) |
| What they get | The wearer's band in the app: alerts, location, battery, panic status | An SMS **from the band** when it raises an alert (FR-05, FR-06) |
| Stored at | `circles/{id}/members/{uid}` | `users/{uid}/emergency_contacts` |
| Can see each other | Yes: name and Google photo | No: nobody but the wearer reads them |

They do not overlap and neither replaces the other. A guardian in a Circle is
not texted unless the wearer also adds their number as a contact. A contact
never sees anything in the app. Stored contacts are never deleted by any of
this work.

**Contacts are no longer a sign-up step.** A new account meets consent, then
onboarding, and adds contacts later from the Safety tab. A wearer with none
gets a dismissible prompt on Track (§14), never a gate. A guardian has no band to
send texts, so contacts are optional for them.

## 2. Roles

`users/{uid}/role` is `wearer` or `guardian`. **It is a starting point, not
a permission.** It decides which onboarding steps show. What an account may do
is decided by the rules: only the owner of a band can create a Circle for it.
A guardian who pairs a band (Device → Pair a band) becomes a wearer, in the
same write as the claim.

**Sharing goes one way: a Circle shares its owner's band, and nothing of
anyone else's.** Being a guardian in Ana's Circle lets you see Ana's band;
it sends Ana nothing of yours. **Two people who look out for each other need
two Circles**: each pairs a band, creates a Circle and invites the other.
Track's switcher calls the own band **My band** (2026-12-07). Which Circles
its alerts go to is computed (`TrackUiState.alertAudience`: the Circles the
account owns, never the ones it only guards) but is not shown since the
status card was removed the same day; the no-Circle prompt comes back in a
later pass.

## 3. The flow

```
Login (Google) → Loading → Home gate
   no consent              → ConsentRequiredActivity → Home
   no role                 → Onboarding: role
   wearer, no band         → Onboarding: pair a band
                             → create a Circle (optional: Skip for now)
                                 → invite (share), only once a Circle exists
                             → emergency contacts (optional) → tabs
   otherwise               → tabs (a waiting /join link → Onboarding: join)
```

*On `feature/single-circle` the create step, its name, New Circle and
Manage Circle are gone: pairing makes the band's Circle, then an optional
invite follows (§17).*

**A Circle is never made automatically, and never a gate step
(2026-12-07).** The gate asks only for consent, a role and a wearer's band.
After pairing, during setup, the create step follows in a line: the name
starts empty (Create with no name says "Give your Circle a name…"), and
**Skip for now** goes on to the contacts step with nothing made. Pair a band
from the Device tab (`OnboardingMode.PAIR`) says "Band paired." and returns
to the tabs; it never shows the create step. Every wearer has **New
Circle** in Track's switcher (`OnboardingMode.CREATE`: create, invite, back
to the tabs, or **Not now**). Guardians with no band are offered neither;
the rules would refuse them anyway. A wearer may own several Circles, all
for the one band.

*Why it changed:* in the two-phone test, B (removed from A's Circle) paired
its own band from the Device tab. The claim stored `role: wearer`; the pair
step then asked the gate, which sent a wearer with a band and no Circle to
the create step. That step had no skip and its name was prefilled "My
Circle", so one tap created a Circle, and the Home gate would have demanded
one at every launch.

**The owner deletes, a guardian leaves.** Manage Circle shows **Delete
Circle** to the owner (confirmation: every member loses the band's alerts
and location at once, the code stops working, the band and its history are
kept) and **Leave Circle** to everyone else. Deleting the last Circle lands
on Track's own band, not in onboarding. The owner cannot leave or hand the
Circle to someone else (§16): a line under Delete Circle says so ("This
Circle shares your band, so it can't be handed to someone else. Deleting
it ends the Circle for everyone."), and the first delete dialog opens with
its first sentence.

**The contacts step (2026-12-06) is linear, not a gate.** Done on the invite,
or Skip for now on the create step, leads a wearer, in the gate mode only, to "Emergency contacts": the numbers
the band texts on a panic, typed in by hand (the app never reads the phone's
contacts). It uses the Safety tab's editor dialog, delete confirmation, rows
and checks (`ContactDialogs`, `ContactInput`, `ContactAdapter` with remove
only), and has one button: **Skip for now** with none, **Continue** with one
or more; both go to Track with no warning, and no minimum exists anywhere.
Nothing is stored about the step, so `OnboardingGate` never sends anyone to
it: an account set up before it existed, or one closed on it, lands on Track,
where the prompt (§14) covers it. Guardians never see it. Leaving by Skip or
Continue counts as having seen Track's prompt (§14).

`OnboardingGate` (pure) decides; `OnboardingReader` does the reads for the
Home gate and the onboarding screen, so both decide the same way. A failed
read is a Retry, never a step. No Circle is read: nobody is made to create
one.

## 4. Invites

- Codes: 8 characters from `A-Z` and `2-9` (`InviteCode`), valid 24 hours
  from their **server** `createdAt`. Shown as `ABCD-2345` everywhere: the
  invite step, Manage Circle, Copy, and the share message (which also has
  the full link with the bare code). The join field puts the hyphen in as
  it is typed (`InviteCode.asTyped`); any case, spaces and hyphens are
  accepted. Stored and sent to the rules without the hyphen.
- A new code revokes the old one. Removing a member revokes the current code.
- **Only the owner makes, regenerates, revokes or shares a code**
  (2026-12-07). The rules refuse anyone else (emulator cases,
  database-rules.md §12), and Manage Circle shows the invite card (code,
  Copy, Share, Regenerate) to the owner only; a guardian sees the members
  and Leave circle, and Track's switcher has no invite control. Members can
  still **read** the active code at the data level (they read the Circle
  node), and nothing can stop someone repeating a code they have seen.
  Letting guardians invite is a backlog idea, not built (handoff.md).
- **No second join** (2026-12-07). Before Join is offered, the code's
  invite is looked up (`CircleRepository.circleAlreadyJoined`): for a
  Circle the account is already in, owner included, the join step shows
  "You're already in this Circle." instead of Join, and a `/join` link for
  one opens Track on that Circle's band instead of the join step. The
  rules refuse a member's re-join and any `memberCount` +1 by a member
  anyway, so the 10-member cap cannot be burnt.
- The phone writes `expiresAt`, which the rules cap at the server's now +
  25 h. A join needs both times live: `createdAt` under 24 h old and
  `expiresAt` in the future (database-rules.md §12). It is worked out from the **server's** time: the phone's clock plus
  Firebase's `.info/serverTimeOffset` (`ServerTime`), so a phone with a wrong
  clock can still make invites. With no offset to read, making a code fails
  with "Check your phone's date and time" (`CircleError.ClockUnavailable`).
- The link is `https://guardband-aae65.web.app/join?c=<code>`
  (`HostedPages.joinLink`, host and path in `app/build.gradle.kts`).
  `JoinLinkActivity` (exported, App Link) runs `InviteLinkParser` and only
  **holds** the code in `PendingInviteStore`; nobody joins without signing
  in, passing the gates and tapping Join. Every sign-out clears it.
- Without the app, or before the App Link verifies, the link opens
  `hosting/public/join/`, a static page with no script.
- **What a non-member can read.** Of a circle, only `memberCount` (so a
  joiner can write +1). Circle ids are `push()` ids, hard to guess but not a
  cryptographic secret, and `circles/` cannot be listed. (On
  `feature/single-circle` a Circle's id **is its band id** (§17), so the
  code, not the id, is all that stands between a stranger and a join.) **Anyone signed in
  who holds a live code** can also read `invites/{code}`: the circle id, the
  band id, the creator's uid, `createdAt` and `expiresAt`. The join needs
  them to be one atomic write. That is accepted because **the code is the
  secret**: codes cannot be listed and there are 34^8 of them.

### Leaving versus removal

The two ways out of a Circle treat the invite code differently, on purpose
(2026-12-07, kept as built):

- **Leaving is voluntary, and leaves the code alone.** A guardian who leaves
  can join again with the same code, or the same link, for as long as that
  code is live: until it expires (24 hours) or the owner regenerates or
  revokes it. Leaving removes the member record, `userCircles` and the
  `deviceViewers` grant and moves `memberCount` down by one; rejoining puts
  them back and moves it up by one, as for any first join. A rejoin is a
  fresh join: the band's history is read again from the server, the same
  rows any member sees, and nothing the phone showed before leaving is
  carried over.
- **Removal by the owner revokes the active code**, in the same write, so
  the removed member cannot rejoin with it (rules case "removed G rejoins
  with the revoked code"). The owner shares a new code with everyone else.
- **The owner can cut off a code at any time** with Regenerate on Manage
  Circle: the old code stops working at once, for a guardian who left and
  for anyone it was passed on to.

## 5. The debug mock band

There is no separate Firebase app. The Mock Sender (debug only) signs in as
its own **anonymous** user over the Auth REST API (`BandIdentity`); that uid is
the band id, kept in the `mock_sender_band` SharedPreferences. It never touches
the app's Google session.

"Use this phone's mock band" on the pair step reads that same id through
`MockBandSources` (`app/src/debug`; the `app/src/release` copy returns null, so
the button never shows in release) and claims it under the **Google** session.
That satisfies the rules exactly: the band writes as itself
(`auth.uid == $deviceId`, anonymous), and its owner is a non-anonymous account.
The Mock Sender always writes to its own id now; `guardband-001` is retired.

"New band id" in the Mock Sender makes a new anonymous user, so a new band
that has to be paired again.

**A stale mock identity heals itself (2026-12-06).** The identity lives on
the phone, so a Console cleanup (deleted test users, a wiped database) can
leave it dead. "Use this phone's mock band" then recovers **once per tap,
with no message** (`OnboardingViewModel.pairMockBand`):
- Firebase no longer knows the stored identity (`USER_NOT_FOUND`, a revoked
  or invalid refresh token): a new anonymous identity, then the claim.
- Another account already owns the id (the database kept, the band paired
  to another test account): a new identity and one more claim. The owned id
  is never taken over; `ownerUid` stays write-once and the rules refuse it.

If that one recovery fails too, or the band cannot sign in at all (offline,
Anonymous sign-in off, a disabled identity), a Snackbar says "Couldn't set up
the mock band. Check your connection and try again." and fades. No reason or
code is shown there: `adb logcat -s MockBand` has it, and the Mock Sender's
status line shows it when it signs in. A claim the rules refuse reads as it
does for a typed id ("The band couldn't be paired…").

The pair step also offers, on debug builds only, **Reset mock band** (a new
identity; its id lands in the field, and pairing it is still a tap) and
**Open Mock Sender** (through `MockSenderLink`, the same way as Settings'
row), so a new wearer never needs another account to see why. None of this
is in a release build: its `MockBandSources` returns null, and the buttons
show only when there is a mock band.

**A band's owner is written once and never cleared.** `devices/{id}/ownerUid`
is write-once on purpose, so a new owner can never read the previous wearer's
history. A physical band that changes hands, or whose owner deleted their
account, is **re-provisioned with a new identity** (a new anonymous uid, so
a new band id) and paired again; the old id and its data stay behind.

## 6. Firmware

The Wi-Fi prototype (`firmware/guardband_band/`) still writes
`guardband-001`, which these rules refuse. **It cannot be paired until it
writes under its own anonymous uid**, as the README's "Band identity" section
describes. That is firmware work, outside this branch.

## 7. Rollout

1. Every team phone gets a build of this branch.
2. Publish the rules (stripped `RTDBS-RULES.md` = `RTDBS-RULES-CONSOLE.json`).
   Save the live text first, to roll back to. **Done:** confirmed live on
   2026-12-07 (the ruleset of `7d779f7`); the earlier text was saved by
   the team outside the repo, to roll back to (database-rules.md §12).
3. Deploy Hosting: Privacy Notice 1.4 and 1.5 together, and `/join`.
   **Done** 2026-12-07.
4. Delete the old nodes in the Console: `circle_invites`, `user_circles`,
   `user_peers`, `device_owners`, `invite_codes`, `wearer_watchers`,
   `watcher_wearers`, `devices/*/status`, and `users/*/bands`. **Done**
   2026-12-07.

## 8. Two-phone test (batch 2 gate)

Phone A is the wearer and runs the mock band. Phone B is the guardian. Both
use debug builds of this branch, signed with a debug key whose SHA-256 is in
`assetlinks.json`, so the link opens the app.

**Before you start:** the new rules must be live, since nothing on this branch
works against the old ones. Anonymous sign-in must be on in the Console.
Use two Google accounts that have never used the app, or delete their
`users/{uid}` records first.

**Order (decided 2026-12-06):** save the live rules text, enable Anonymous
sign-in, publish these rules, deploy Hosting (`/join` and the notice), run
the test, roll the rules back. Older builds on team phones are broken while
these rules are live.

**Enabling Anonymous sign-in lets anyone create anonymous accounts** in the
project, with no app and no Google account. What the rules let such an
account do: under `devices/`, write only its own `devices/<its uid>/latest`
and `history`, checked against SCHEMA.md v1.0 (history append-only, nothing
deleted). It can't claim a band, so it can't create a circle or an invite.
Outside `devices/` it can write nothing (2026-12-06): not `users/`, not a
join, even holding a live code. Like any signed-in account it can still read
a circle's member count and, with a code, that invite.
[database-rules.md](database-rules.md) §12. Turning the provider off again
stops new anonymous sign-ins, and the mock band with them.

1. **A: sign up as the wearer.**
   1. Sign in. On the consent screen the contacts row reads "Any emergency
      contacts you add, during setup or later in the Safety tab, are stored
      with your account so the band can text them." Agree.
   2. Choose **I wear a GuardBand**, then **Use this phone's mock band**.
      If the Console was cleaned since this phone last used its mock band,
      this still goes straight on, with no message: the dead identity is
      replaced silently (§5). If a brief "Couldn't set up the mock band"
      message appears instead, check Anonymous sign-in and the connection;
      **Open Mock Sender** on the same step shows the reason (no guardian
      account needed), and **Reset mock band** makes a new identity.
   3. Expect the Create Circle step, with an empty name and **Skip for
      now**. Tap Create with no name: "Give your Circle a name…", nothing
      made. Type a name and Create.
   4. Expect an `XXXX-XXXX` code and Share invite. The shared text has the
      full `https://guardband-aae65.web.app/join?c=…` link and the code as
      `XXXX-XXXX`.
   5. Console: `devices/<band>/ownerUid` is A's uid, `users/A/band` is the
      band, and `users/A/role` is `wearer`. `circles/<id>` has `memberCount: 1`
      and `invites/<code>` exists.
2. **A: share, then the contacts step.**
   1. Share invite, and send it to B (message or email). Back on the invite,
      tap Done.
   2. Expect "Emergency contacts": the numbers the band texts on a panic,
      typed in by hand, never read from the phone's contacts. The list says
      "No contacts added yet." and the button reads **Skip for now**.
   3. Add a contact (the Safety tab's dialog): it appears in the list and
      the button reads **Continue**. Remove it (trash, then Delete): the
      button reads **Skip for now** again. No warning at any point.
   4. Tap **Skip for now**. Expect Track, **without** the "Your band has no
      one to text yet" prompt (skipping counts as having seen it; batch 3
      check 4 brings it back).
3. **B: join by code.**
   1. Sign in, Agree, then choose **I look out for someone**.
   2. Type the code in lower case without the hyphen: the field shows it as
      `XXXX-XXXX` while you type. Tap Join.
   3. Expect a "You joined …" toast and the tabs.
   4. Console: `memberCount: 2`, `circles/<id>/members/B` with `role:
      guardian`, `userCircles/B/<id>`, and `deviceViewers/<band>/B/<id>`.
4. **Member count.** A: Manage Circle shows two members, with B's name and photo.
5. **Panic reaches B.**
   1. A: Settings → Mock Sender. Hold the band button 1.5 s.
   2. B: Track's recent alerts shows the panic within seconds, and the map
      follows the tracking updates.
   3. With Alert notifications on, B gets the notification.
6. **Removal (the removed-member check, 2026-12-07).**
   1. Before: A sends a panic so B's Track shows the map with A's band, its
      pins and the panic.
   2. A: Manage Circle → remove B.
   3. B, within seconds and without touching anything: A's Circle leaves the
      switcher, the panic, pins, face and recent alerts go, and Track falls
      back to "My band" (if B has a band) or the empty state with Join
      Circle. Wait a minute (two 30 s ticks): nothing comes back.
   4. A: Manage Circle → Regenerate. B still sees nothing of A's band. (In
      the device test it came back here; the cause was the app re-using the
      last alert list it had, not the rules. The emulator proves a removed
      member's reads of `latest`, `history`, `incidentStatus` and the Circle
      are refused before and after a new code.)
   5. Leave and reopen the app on B: it opens on "My band" or the empty
      state, never on A's Circle.
   6. Console: `deviceViewers/<band>/B` is gone, `memberCount` is 1, and the
      old `invites/<code>` is gone.
   7. B: Track → Join Circle with the old code is refused as not found.
7. **B: join by link.** `/join` must be deployed first (`firebase deploy
   --only hosting`): on 2026-12-07 `https://guardband-aae65.web.app/join`
   returned 404 and the served notice was still 1.3, so Hosting had not
   been deployed for this branch. The served `assetlinks.json` matches the
   repo (four SHA-256s, this machine's debug key among them); a build from
   another machine needs that machine's SHA-256 added
   (`keytool -list -v -keystore ~/.android/debug.keystore -alias
   androiddebugkey -storepass android -keypass android`) and Hosting
   redeployed. Check verification with
   `adb shell pm get-app-links com.example.guardband` (expect `verified` for
   `guardband-aae65.web.app`); `adb shell pm verify-app-links --re-verify
   com.example.guardband` asks again.
   1. A: Manage Circle → Regenerate, then Share.
   2. B: tap the link. The app opens through Splash. Back on the tabs, the
      join step shows with the code filled in. Tap Join.
   3. If the link opens the browser instead, the App Link has not verified
      for this build. Turn on the link in Settings → Apps → GuardBand → Open
      by default, or run
      `adb shell am start -a android.intent.action.VIEW -d "https://guardband-aae65.web.app/join?c=CODE"`.
8. **Expiry (optional).** The rule needs **both** of the invite's times
   to be live (2026-12-07): `createdAt` (the server's time when the code was
   made, in milliseconds since 1970) under 24 hours old, **and** `expiresAt`
   still in the future. Editing **either** field to an expired value must
   make the join fail. Needs the rules published after that change.
   1. A: Manage Circle → Regenerate. Note the code.
   2. Console: open `invites/<code>` (the code without its hyphen), and set
      `createdAt` to the number `1700000000000` (14 Nov 2023; any number
      more than 86400000 below the current value works). Keep it a number, not
      text.
   3. B (not in the Circle): Join with that code. Expect "That code has
      expired. Ask for a new one." and no change under `circles/<id>/members`.
   4. A: Regenerate again. In the Console, leave `createdAt` alone and set
      `expiresAt` to the number `1700000000000`.
   5. B: Join with that code. Expect the same message and no change under
      `circles/<id>/members` (the app reads only `createdAt` before trying,
      so this refusal is the server's; the app words it the same way).
   6. A: Regenerate again for the remaining checks.

### Batch 3 checks (same session, same two phones)

Run these after step 8, with the same rules and build. Phone A is the wearer
with the mock band, Phone B the guardian in A's Circle. "Console" is the
Realtime Database data view.

1. **Track's signal stub, every state** (2026-12-07: the status card is
   gone; the stub over the map, just above the sheet, took its place).
   The map is always shown. With no panic, no tracking session and nothing
   tapped it is **empty**: the default Cebu view, no face, no pins, no
   re-centre button and no label (its "No active alert" was removed on
   2026-12-11). It never shows a quiet
   wearer's last position by itself.
   1. *No band:* a third Google account. Sign in, Agree, choose **I look out
      for someone**, then **Not now** on the join step. The stub says "No
      band to show yet / Join Circle"; tapping it opens the join step. The
      map is empty.
   2. *Nothing yet:* A, right after pairing and before the mock band sends
      anything. The stub says "Latest from the band / Nothing recent".
   3. *Check-in:* A sends a check-in (Mock Sender, double-press). On A and on
      B (viewing A's Circle) the stub turns green, "Last check-in / Just
      now", and ages ("1 min ago", …) within 30 seconds of each minute,
      without reopening the app. Since the last notes (2026-12-07) the
      band's face appears **at the check-in's place without a tap**, with
      no pins; see "Checks for the last notes", 3.
   4. *Tap the check-in:* the map centres on the band's face at the
      check-in's place and opens its bubble (no View incident). Switch tabs
      and back: the map is empty again. The stub's place matches the
      check-in row's place in the sheet.
   5. *Panic:* A holds the band button 1.5 s. On both phones the stub turns
      red, "Panic alert / Just now"; the map zooms in on the band, its face
      and pins appear, and it follows the tracking path. Tap the stub: the
      map centres on the face where the band is now and its bubble offers
      **View incident**, which opens the Incident view. Tap twice to cancel:
      the band sends a check-in, the stub turns back to "Last check-in",
      and the map goes back to empty Cebu. Without a
      cancel, the band stays on the map until the last tracking update is
      30 minutes old.
   6. *Low battery:* drop the Mock Sender's slider to 20%. The stub turns
      orange, "Low battery / Just now"; a tap shows its place as in 1.4.
   7. *TalkBack (optional):* the stub is read as one control, "Last
      check-in, 5 min ago". On an alert row in Alert history, the location
      line is read as "Place: …", or "Coordinates: …" before a place name
      arrives. Only a panic row opens a map (the Incident view); check-in and
      low-battery rows do nothing when tapped.
2. **Switcher between "My band" and a guarded Circle.** B: Device → Pair a
   band → Use this phone's mock band, so B wears a band and guards A's
   Circle. Expect "Band paired." and the Device tab: **no** create step, and
   in the Console no new `circles/` entry for B. B's Track pill now lists
   "My band" and A's Circle. Being in A's Circle shares nothing of B's
   band (the no-Circle prompt is not on Track for now).
   1. Pick each in turn: the stub, the members strip, the sheet's alerts and
      Alert history all change together.
   2. Leave and reopen the app: Track opens on the last choice.
   3. While B shows A's Circle, B's Device tab keeps B's own band card at its
      last values (known limitation, handoff.md); "My band" brings it up to date.
3. **Notifications.** On B: Settings → Alert notifications on.
   1. *Unlocked:* A sends a panic. B's notification reads "Panic alert from
      <A's Circle name> at <time>". Never A's name, never a place.
   2. *Lock screen:* set B's lock screen to hide sensitive content, lock it,
      A sends a check-in. The lock screen says only "New band alert. Unlock to
      see it.", with no Circle name.
   3. *Tap opens the right band:* put B's Track on "My band". A sends a panic; tap
      B's notification. Alert history opens on A's band (the panic is there),
      and Track's pill has switched to A's Circle. Then send a check-in from
      B's own mock band with Track on A's Circle; tapping it opens B's own
      band and the pill shows "My band".
   4. *Two bands:* both bands alert within a minute; both notifications stay
      in the shade, neither replaces the other.
4. **Emergency-contact prompt.**
   1. A skipped the contacts step, so the prompt is hidden. On A's Safety
      tab add a contact, then delete it (the last one can be deleted):
      Track now shows "Your band has no one to text yet". Add opens
      the Safety tab. (A wearer who closed the app on the contacts step,
      without Skip or Continue, sees the prompt straight away.)
   2. Tap the close button: the prompt goes and does not come back after
      leaving and reopening the app.
   3. Add a contact: the prompt stays hidden. Delete it again (the last one
      can be deleted): the prompt comes back, because the dismissal ends once
      the wearer has a contact.
   4. The Safety tab with no contacts shows its empty state ("No contacts
      added yet.") and no "0 of 1 minimum" line.
   5. B, viewing A's Circle, never sees it. Nor does a guardian with no band.
5. **Re-consent below 1.5.** In the Console, set
   `users/<A>/consent/version` to `"1.4"`. On A, close the app fully and
   reopen it.
   1. The consent screen shows before the tabs. Agree: the tabs open, and the
      Console shows `version: "1.5"` with a new `acceptedAt`.
   2. Close and reopen: no consent screen this time.
   3. Set `"1.4"` again and Decline: A is signed out with a toast, and the
      Console still shows `"1.4"`.
6. **Delete account, guardian (B).** Settings → Account information → Delete
   account. If B paired a band in check 2, it is a wearer too; use a third
   guardian account instead, or read the band lines of check 7 for B.
   1. The dialog lists: profile, emergency contacts, consent record, "your
      Circle, and your place in other Circles", "your band's alerts and
      location history", sign-in, then "It cannot be undone. To use your band
      again afterwards, it has to be set up with a new identity."
   2. Confirm, choose the Google account: back on Login.
   3. Console: `users/<B>` holds only `deletion_pending: true`;
      `circles/<A's id>/members/<B>` is gone and `memberCount` dropped by one;
      `userCircles/<B>` and `deviceViewers/<A's band>/<B>` are gone. A's
      band's `latest` and `history` are untouched.
   4. A: Manage Circle no longer lists B.
7. **Delete account, wearer (A).** Same path, same dialog.
   1. Console afterwards: `users/<A>` holds only `deletion_pending: true` (no
      `band`); `circles/<id>`, `userCircles/<A>`, the Circle's `invites/<code>`,
      every `deviceViewers/<A's band>` entry and every
      `incidentStatus/<A's band>` entry are gone; under `devices/<A's band>`
      only `ownerUid` is left (no `latest`, no `history`).
   2. B: A's Circle disappears from Track, and its alerts with it.
   3. If the mock band sends again, a new `latest`/`history` appears under
      `devices/<A's band>`; nobody can read it in the app.
   4. *Against the old live rules* (not part of this run): the new build stops
      at "Your profile is deleted, but your band's reports are not yet" with
      Retry and Log Out, and finishes once these rules are published.

### Checks for the 2026-12-07 fixes (same session)

1. **Create and delete.**
   1. B (wearing its own band, no Circle): Track → switcher → **New
      Circle**. The create step has an empty name and **Not now**; Not now
      returns to Track with nothing made. Again, type "B's Circle", Create:
      the invite, then Done returns to Track.
   2. B: switcher → **New Circle**, make a second one, "Family". The
      switcher shows a Manage button for each.
   3. A third, guardian-only account (no band): the switcher has no New
      Circle.
   4. B: Manage "Family" → only **Delete Circle** shows (no Leave). The
      first confirmation says every member loses the band's alerts and
      location at once; **Continue** opens the second, final one (see
      "Checks for the last notes", 2). Delete: back on Track, the switcher
      has only B's Circle's Manage.
   5. A (guardian in B's Circle, if A joined it): Manage Circle shows only
      **Leave Circle**.
   6. B: delete the last Circle. Track stays on "My band", with New Circle
      in the switcher. Close and reopen the app: the tabs open, no
      onboarding.
2. **Setup's optional create step.** A fresh wearer account: after pairing,
   **Skip for now** on the create step goes to Emergency contacts, then
   Track, with no Circle in the Console. Reopen the app: no onboarding.

### Checks for the last notes (2026-12-07, same session)

A owns the Circle (the wearer), B is a guardian in it. Items 1 and 4's
rules cases are in the emulator (database-rules.md §12); these are the
app's side.

1. **Only the owner sees an invite control.**
   1. B: Track → switcher → Manage. The screen shows the members and
      **Leave Circle** only: no invitation code, no Copy, Share or
      Regenerate, no Rename, no remove buttons on rows.
   2. B: Track's switcher has Join a Circle and Manage, no invite or share
      item. (New Circle shows only if B wears a band; that makes B's own
      Circle, not one in A's.)
   3. A: Manage Circle shows the invitation card (code, expiry, Copy,
      Share, Regenerate), Rename and Delete Circle.
2. **Deleting a Circle takes two confirmations.** A: Manage → Delete
   Circle.
   1. The first dialog says every member loses access. **Cancel**: nothing
      happens, the Circle is still in the Console. Again, then **Back**:
      the same.
   2. Delete Circle → **Continue**: a second dialog, "Delete “<name>”?",
      says it cannot be undone, with a red **Delete** and Cancel.
      **Cancel** (and, another time, **Back**): nothing happens, the Circle
      is still there.
   3. Delete Circle → Continue → **Delete**: "Circle deleted.", back on
      Track; in the Console `circles/<id>`, its invite and every member's
      `userCircles` and `deviceViewers` entry are gone.
3. **Check-ins appear on the map.**
   1. *By tap* (as before): with the map empty, tap the stub on a check-in
      older than 30 minutes: the map centres on the band's face at the
      check-in's place and opens its bubble. The re-centre button returns
      to that same place after a pan (it went to the band's last report
      before).
   2. *Without a tap:* A sends a check-in. On A and on B (viewing A's
      Circle) the face appears at the check-in's place with no tap, no
      pins; its bubble is not opened.
   3. *Clears:* each of these takes it off and leaves the map empty on the
      default view: waiting 30 minutes from the check-in's time (the stub
      still says "Last check-in · 30 min ago", and a tap still shows it);
      a newer alert (drop the battery slider to 20%: the low battery is
      **not** put on the map, only on a tap); switching the pill to another
      band (switching back does not restore it); switching to another tab
      and back (it stays off).
   4. *No location:* a check-in sent without a fix (the firmware with no
      GPS) puts nothing on the map; a tap on the stub says "The band sent
      no location with this one."
4. **A member is never offered a second join.**
   1. B: Track → switcher → Join a Circle, type A's live code. Once all 8
      characters are in, Join is replaced by "You're already in this
      Circle." Change one character: Join comes back.
   2. A: the same with A's own code: the same line.
   3. B: open A's `/join?c=<code>` link (from A's Share). The app opens
      **Track on A's Circle** with the toast "You're already in this
      Circle.", not the join screen; in the Console `memberCount` is
      unchanged.
   4. A third account not in the Circle: the same link opens the join step
      with the code filled in and Join offered.

### Checks for the close-out (2026-12-07, same session)

A owns the Circle (the wearer), B is a guardian in it, with a live code on
A's Manage Circle. Note `circles/<id>/memberCount` in the Console before
starting (2 with A and B).

1. **Leaving, then rejoining with the same code.**
   1. B: Track → pick A's Circle; note the stub and the sheet's rows. Then
      switcher → Manage → **Leave Circle**.
   2. B: Track is back on "My band" (or the empty state for a guardian with
      no band). A's Circle is gone from the switcher; the stub, the sheet,
      Alert history and the map show nothing of A's band: no pins, no
      panic, no face. Console: `circles/<id>/members/<B>` gone,
      `memberCount` 1, `userCircles/<B>/<id>` and
      `deviceViewers/<band>/<B>` gone, `invites/<code>` still there.
   3. B: Join a Circle with **the same code** (or A's same link). Join is
      offered (no "already in" line) and succeeds. Console: **one**
      `members/<B>` entry, `memberCount` 2, `userCircles` and
      `deviceViewers` entries back.
   4. B: pick A's Circle. The stub reads Loading, then A's latest signal;
      the sheet lists A's band's history as read now. Alerts from before B
      left are there because they are the band's history (any member sees
      them), not because the phone kept them; nothing B had on screen
      before leaving (a tapped signal, a check-in's face) comes back by
      itself.
   5. With alert notifications on: alerts B was already notified of are not
      posted again. An alert A's band sent while B was out, under 30
      minutes old, may be posted once when B's watch picks the band up
      again (the same rule as after a phone restart, notifications.md §3).
   6. *Removal, for contrast:* A removes B on Manage Circle. B's same code
      now says "That code doesn't match a Circle. Check it and try again."
      and `memberCount` stays 1. A's card shows no code until Regenerate.
   7. *Regenerate cuts off a code:* with B back in on a new code, B leaves;
      A taps Regenerate; B's old code now fails the same way.
2. **The owner is told why there is no Leave or hand-over.**
   1. A: Manage Circle. Under **Delete Circle**: "This Circle shares your
      band, so it can't be handed to someone else. Deleting it ends the
      Circle for everyone." There is no Leave Circle.
   2. B: Manage Circle shows **Leave Circle**, with no Delete and no line.
   3. A: Delete Circle. The first dialog starts "This Circle shares your
      band, so it can't be handed to someone else.", then says every member
      loses access. **Cancel**: nothing happens. (The second dialog is
      unchanged.)

## 10. Track: one band, its latest signal first

Track always shows **one band** (`TrackView`, chosen by `TrackViews`): the
account's own, or the wearer's band in a Circle it guards. The top pill's
dropdown lists them ("My band" first, then each Circle guarded), plus Join a
Circle, **New Circle** (an account with a band only), and Manage: on "My
band" one Manage button for each Circle the account owns, on a guarded band
that Circle's. The choice is kept per phone
(`CircleSelectionStore`) and written to `BandSelectionStore`, so the recent
alerts, Alert history and the Device tab's alert reads follow it. A Circle the
account owns is not a separate view: its members (the first one's) are
listed under "My band".

**Losing a Circle ends its band at once (2026-12-07).** When the account is
removed from a Circle, or it is deleted, the members read fails with
`NotMember` and the alert reads with `PermissionDenied` (or `NoBand` once
the band list catches up). Track drops the view straight away, forgets the
remembered choice once a good Circles read confirms it, and falls back to
"My band" or the empty state; the alert screens, the inbox and an open
Incident view clear what they had (`AlertError.endsAccess`), and the pins
Track is handed are only ever the shown band's. A failure that is not about
access (offline) still keeps what is on screen.

**The signal stub (2026-12-07).** The status card (`WearerStatus`, whose
band, last seen, battery) is gone. In its place, over the map just above the
sheet, the old check-in pill shows the band's **latest check-in or alert**
(`TrackSignal`): its type's colour and symbol and how long ago, or "Nothing
recent", or, with no band, "Join Circle". A tap puts the band's face on the
map at that alert's place (where the band is now, during a panic or
tracking) and opens its bubble, which offers **View incident** for a panic
(`focusedSignal`; cleared by a newer signal, a band switch or leaving
Track). Alert places are already on the sheet's rows, so this shows nothing
new. **Superseded 2026-12-11** (`feature/track-always-pin`, notice 1.7): the
face now always stands at the band's last known position, faded once stale
and red while a panic is unacknowledged, and `checkInOnMap` is gone (CLAUDE.md,
"Track and map"). What follows is the 2026-12-07 rule, kept as history.
**A check-in is on the map without a tap** (last notes, 2026-12-07):
while the latest signal is a check-in with a location under 30 minutes old
(`ACTIVE_WINDOW_MS`), the face is drawn at its place (`checkInOnMap`; face
only, no pins, bubble closed). It goes at 30 minutes on the ticker, when a
newer alert arrives, on a band switch or on leaving Track, and does not
come back for that check-in (the tap still shows it). A low-battery alert
is tap-only; a check-in with no location shows nothing. This is the same
place the check-in's row already shows, for at most the 30 minutes a panic
would keep the map open.

**When the stub says "Nothing recent".** There is no age limit. The stub
reads the same history window as the sheet: the newest **100** raw entries
of `devices/{band}/history` (`AlertRepository.DEFAULT_HISTORY_WINDOW`),
tracking updates included. It shows the newest entry in that window that
is not a `TRACKING_UPDATE`, however old ("3 days ago"); "Nothing recent"
means none of the 100 is a check-in, panic, low-battery or unknown alert.
So it depends on how much tracking came after the last alert, not on time:
at the firmware's 60 s interval an alert stays in the window for 100
minutes of tracking, at the Mock Sender's 5 s for about 8 (handoff.md,
"Open on `feature/circles-roles`"). In the sheet, the members of the Circle behind the view (avatar strip;
a tap opens Manage) and the recent alerts. **The map is always shown (2026-12-07), but the band is on it only
during a panic or a tracking session**: a panic, or a `TRACKING_UPDATE` in
`latest`, under 30 minutes old (FR-09's span,
`TrackViewModel.ACTIVE_WINDOW_MS`), recomputed on the 30 s ticker
(`TrackUiState.mapActive`). Only then (or at a tapped signal or a recent
check-in, the face alone) do the face, the pins, a pin's label and the re-centre button show (`mapLocation`, `mapPins`, `mapPinLabel`), and
the camera centres on the band. Otherwise the map is empty on the default
Cebu view, unlabelled (`track_empty_view` said "No active alert" until
2026-12-11); with no band at all,
just the empty map and the stub's Join Circle. The camera goes back to Cebu
each time the map stops being active, so an empty map never sits over the
wearer's last position. No location permission; the map is paused while the
tab is hidden, and tile caching is unchanged. (Until 2026-12-07 a cover,
`track_status_idle`, hid the map and paused it instead.) A panic older than
that still offers its incident from the face's bubble and the sheet, but no
longer leads. The layout is a skeleton (DESIGN: Jul).

Removed with this: the many-member map (one marker per member, fit-all, the
selected-member card), Track's own create and join dialogs (join goes to the
onboarding join step), and the "Individual wearers" switcher of the 10 Nov
watcher model.

## 11. Alert notifications per Circle

The opt-in watch (`AlertWatchService`) follows **every band Track offers**
(`AlertWatchTargets`): the own band and each guarded Circle's, one history
listener each with its own high-water mark, whatever the switcher shows. A
guarded band's notification names **the Circle** in its private text ("Panic
alert from Ana's Circle at 14:05"; on `feature/single-circle`, the wearer's
first name, "Panic alert from Ana at 14:05", and a primary guardian's panic
is an alarm, §17); the public, lock-screen version says only
"New band alert". Never a person's name, a place or the band id: each band's
notifications have their own tag, a hash of the id. A tap opens Alert
history **on the band that alerted** (a guarded band's panic: Track on that
band since 2026-12-12, notifications.md §14): the band id rides in the tap's immutable
PendingIntent (never in the words), the Home gate writes it to
`BandSelectionStore` once it opens, and Track switches to the view that has
that band. A band no view has any more (a Circle since left) is refused and
Track keeps its own view. See [notifications.md](notifications.md).

## 12. Delete account

Before the Auth delete (CLAUDE.md, "Account deletion"), Delete account now
also, while still signed in:

1. **Circles:** deletes each Circle the account owns (members, invites, the
   members' `userCircles` and `deviceViewers` grants) and leaves every Circle
   it is a member of (`CircleRepository.removeAccountFromCircles`).
2. **Its band's shared records:** every `incidentStatus/<band>/*` and every
   `deviceViewers/<band>/*` grant (`BandRepository.removeOwnBandRecords`),
   and on `feature/single-circle` every `incidentAcks/<band>/*/*` entry
   (added only when they could be read, so an older ruleset cannot stop it).
   A guardian's own acknowledgements go best effort with its leave (§17).
3. **The marker:** `users/{uid}` is replaced by `{ deletion_pending: true,
   band: <band> }`. Profile (with the photo link and role), contacts and
   consent go; the `band` link is kept for step 4 only
   (`UserProfileRepository.markDeletionPending(uid, keepBand)`).
4. **The band's reports** (approved 2026-12-06): `devices/<band>/latest`,
   `devices/<band>/history` (location history included) and the kept `band`
   link, in one write (`BandRepository.wipeOwnBandReports`). The rules allow
   it only to the band's owner while the account carries the marker
   ([database-rules.md](database-rules.md) §12).

A failure stops there, and Retry runs only what has not landed
(`DeleteAccountUiState.sharesRemoved`, `profileDeleted`, `reportsWiped`). A
deletion resumed on a later sign-in wipes the reports before the sign-in goes,
reading the band from the marker. A guardian has no band: the marker keeps no
link and step 4 finds nothing.

**What stays, and why.** `devices/<band>/ownerUid`, which is write-once so
that no later owner can read the history (§5); the band needs a new identity
to be paired again. And anything the band sends **after** the wipe, if it is
still switched on: stored under its id, readable by nobody but the band and
the Console. The in-app dialog, the Privacy Notice and `/delete-account` say
exactly this; the old promise that the team would delete reports from the
Console on request is gone.

**Residual risk.** An owner can write the deletion marker themselves at any
time, so the rules check "the owner, after starting a deletion", not a
finished one. Someone holding the wearer's unlocked phone could start Delete
account (its Google re-sign-in is usually one tap on the wearer's own phone)
and erase the band's history. History stays append-only for everyone else,
the band included.

## 13. Re-consent at 1.5

Notice 1.5 lets other people see an account's name and Google photo (Circle
members). Any account whose stored consent is older than 1.5 meets the consent
screen once, before onboarding or Track (`ConsentGate.MINIMUM_VERSION`); Agree
stores 1.5. No extra read: the Home gate already reads the record.

## 14. The contact prompt

On the own band's view, while the emergency contact list has loaded empty,
a small card under the top bar says "Your band has no one to text yet" with Add (opens
Safety) and a close button. Dismissing it is kept per account on this phone
(`ContactPromptPrefs`, a hash of the uid as the key) while the list stays
empty; once the account has a contact the dismissal is cleared, so deleting
back down to none shows the prompt again. A failed contacts read neither shows
it nor clears a dismissal, and guarded Circles never show it: only a wearer's
band texts. Contacts have no minimum (2026-12-06), so the last one can be
deleted.

Onboarding's contacts step (§3) writes the same dismissal when the wearer
leaves it by Skip for now or Continue, so Track does not repeat the question
just answered. With a contact, Track clears it at once (the rule above);
with none, it holds until a contact comes and goes.

## 15. Not safe to rely on yet

- **No proof of possession.** The first account to pair a band id owns it,
  and `ownerUid` is write-once, so a deleted account's band cannot be paired
  again; it gets a new identity instead (§5).
- **Codes can be shared on.** Anyone holding a live code (or link) can join,
  up to 10 members.
- **Not unit-tested.** `FirebaseCircleRepository` and `FirebaseBandRepository`
  are covered by the emulator rules cases and the device test above only.

## 16. Why an owner can't leave or hand over a Circle

Not built, on purpose (2026-12-07, James). A Circle is built around its
owner's band:

- **Every Circle has one band, and the owner is the wearer who owns it.**
  The rules allow a Circle's `bandId` only for a band whose `ownerUid` is
  the Circle's owner, and the owner alone creates, renames, re-points,
  manages invites for, removes members from and deletes it.
- **Guardians' read access to the band is granted per Circle**
  (`deviceViewers/{band}/{uid}/{circleId}`), checked against that Circle's
  `bandId` and membership.
- **A Circle without its wearer has no band to show.** If the owner could
  leave, the guardians would be left in a Circle that shares nothing, or
  (if their grants stayed) still reading the band of someone who had left.
- **Handing "admin" to a guardian** would leave them managing a Circle for
  someone else's band, while the wearer's alerts kept flowing to everyone
  after the wearer had "left".

So the owner's only way out is **Delete Circle**, which ends it for
everyone; Manage Circle says so under the button, and the first delete
dialog repeats it (§3). A wearer who wants different people looking out
for them makes another Circle (New Circle on Track) for the same band.
(On `feature/single-circle` there is neither Delete Circle nor a second
Circle: the band's one Circle ends with a re-pair or Delete account, and
the wearer removes guardians instead, §17.)

**What supporting it would take** (a data model change, not a screen):

1. Separate the Circle's **admin** from the **band's owner**: a Circle
   would carry both, and every place that reads `ownerUid` as "may manage"
   would have to choose one.
2. **Rules changes for every owner check**: creating, renaming,
   re-pointing and deleting a Circle, the invite writes and `activeInvite`,
   member removal, `userCircles` deletes, `deviceViewers` grants and
   deletes, and `memberCount`'s owner branch.
3. **Viewer-grant handling when a wearer leaves**: whether guardians'
   `deviceViewers` entries end at once, and who may delete them, since
   today the band's owner and the Circle's owner are the same account.
4. **A Circle with no wearer**: what Track, the alert screens, the
   notifications and Manage Circle show for it, or a rule that such a
   Circle is deleted with the wearer's departure.
5. **New emulator cases** for each of the above, and the existing owner
   cases re-checked against the split.
6. **A full retest**: the two-phone script (§8) again, Delete account
   (§12) for both an admin and a wearer, and re-consent if what other
   people can see changes (a notice change and a `CONSENT_VERSION` bump).

Possible future work, in the handoff's open items: ownership transfer, a
co-admin, and Circles with more than one wearer.

## 17. One Circle per band (`feature/single-circle`, 2026-12-10)

**Pushed to `origin` on 2026-12-10 for team testing, not merged;
device-tested by James that day.** Its rules are
[database-rules.md](database-rules.md) §13 to §15 (emulator 426 of 426),
**published by James, confirmed 2026-12-10**.
The product is for **parents and their children**: one child's band, the
few people who look out for that child. `feature/safety-tab` stays
mergeable on its own as the fallback.

### 17.1 The Circle

- **One per band, its id the band's id, no name** (Batch A). The claim that
  pairs a band creates its Circle **in the same write**
  (`CircleWritePlan.creation`); the rules allow a Circle only with
  `$circleId === bandId`, made by the band's owner while absent, so a
  second Circle for a band cannot exist. A wearer whose band has none (paired
  before this branch, or a create that failed) gets one from the Home gate
  in the background, best effort (`ensureOwnCircle`), never a gate step.
- **It is called after its wearer**: the wearer's first name
  (`PersonNames`), with a last initial when two wearers on one Track share a
  first name. No rename: there is nothing to rename. Since 2026-12-12 the
  wearer's **display name** when one is chosen (§19).
- **Re-pairing to another band ends the old band's Circle**: the claim
  deletes it with its members' lists, grants and invite, and creates the new
  band's empty. Guardians must join again. The Device tab's Pair a band asks
  first when a band is already worn.
- **Gone:** the create step and its name, `OnboardingMode.CREATE`, Track's
  New Circle, Manage Circle (`CircleManagementActivity`), Rename and Delete
  Circle. Delete account still deletes the owned Circle (§12).

### 17.2 Where it is managed: the Safety tab

The Safety tab has three pills since 2026-12-11 (`SafetySection`): **Circles**,
**Contacts** and **Watching**, one section at a time; the Device tab's
contacts row opens Contacts, Track's Manage opens Circles (the account's
own) or Watching (a guarded one).

The wearer's **Circles** pill holds who watches over them: the Circle's
guardians, each with a **Primary** switch and **Remove**, and the invite
controls (Create invite on a tap, Share, Copy, New code, Cancel code). The
invite step after pairing opens with **no code**: one is made only when the
wearer taps Create invite, because a live 24-hour code nobody asked for is
a credential the wearer does not know exists. Track's Manage and member
strip open the Safety tab.

An account with no band sees "Not on a band yet" with Pair a band under
Circles and Contacts, and **Watching** lists each Circle it guards, with
**Leave** and, for a primary guardian, **Stop being primary** (with none,
a line and Join Circle).

### 17.3 Primary and supporting guardians

- **Up to three primary guardians** per Circle, in the slots
  `circles/{band}/primaryGuardians/0..2` (the cap is the structure). Only
  the wearer sets them; a guardian can step down but never step up. A slot
  must name a guardian member, no two alike. The rest are **supporting**.
- **What the tier changes:** a primary guardian's phone gets the **panic
  alarm** (sound, vibration, Acknowledge); a supporting guardian's gets the
  ordinary silent panic notification. Everyone in the Circle still sees the
  band, its alerts and the incident. Each phone learns its tier from the
  Circle record it already reads.
- **Leaving or removal clears the slot** in the same write (the rules
  refuse a removal that leaves it).

### 17.4 Phone numbers

- **Optional, for both roles**: a phone step after the role in onboarding
  (Skip for now writes nothing), and **Device → Your phone number** to edit
  or remove it. Stored at `users/{uid}/phone` as `+639XXXXXXXXX`,
  unverified.
- **A guardian's number is shared with the wearer only**, at
  `circlePhones/{band}/{uid}`, outside the Circle node so other guardians
  cannot read it. A join carries it (the join step says so in one line);
  every change of the number rewrites every copy in one write; leaving,
  removal and the Circle's deletion clear it.
- **The wearer may text it**: the texted list's **Add from your Circle**
  offers the guardians who shared a number; each pick is a copy in the
  ordinary emergency contacts, editable afterwards (§1 still holds: a
  Circle member is texted only if added there). A contact may not be the
  account's own number. **Since 2026-12-12 (Stitch
  safety_contacts_add_from_circle_dialog)** it is a dialog with a checkbox
  per guardian: several may be picked, up to the room left of the three
  (`CirclePick`); a guardian whose number is already a contact is dimmed
  with an "Added" pill; Add (n) saves them in order with no editor in
  between, and the first refusal or failure stops the rest
  (`ContactsViewModel.onCircleMembersPicked`).
- Notice 1.6 covers the number and who sees it (in the files, marked for
  review; Hosting not deployed).

### 17.5 The panic alarm and Acknowledge (Batch C1)

[notifications.md](notifications.md) §9 and §10 have the whole of it; in
short:

- **Acknowledge** ("I'm on it") is a guardian's, for a panic only:
  `incidentAcks/{band}/{seq}/{uid}`. It is offered on the alarm
  notification (works on the lock screen without unlocking), the Incident
  view and the status menu. Everyone in the Circle, wearer included, sees
  **"<first name> is on it"** (and "and N more"); a name that cannot be found
  reads "A guardian is on it".
- **A primary's Acknowledge stops the alarm on every primary's phone.** A
  supporting guardian's shows "<name> is on it" and does not stop a primary's
  alarm.
- **Resolved** is offered to the wearer and primary guardians only (UI
  only; the rules let any viewer write a status). Every status now records
  its writer (`by`), and a Resolved ends the alarm only when `by` is the
  wearer or a guardian who is primary when the alarm is decided. A status
  with no `by` never ends it.
- **Clean-up:** a guardian's acknowledgements go **best effort, after** its
  leave or removal (and so after its Delete account): a slow or refused read
  gives no deletes and never blocks the leave. The wearer's Delete account
  deletes every acknowledgement of the band.
- **Escalation** (a supporting guardian alerted after 120 s with no
  Acknowledge) is Batch C2, not built: it waits for a decision.

### 17.6 Rollout (by hand, the user publishes)

database-rules.md §13.3: publish the rules, then delete `deviceViewers`,
`invites`, `circles` and `userCircles` in the Console, in that order, then
install the new build everywhere. Each wearer's Home gate makes the band's
Circle; guardians join again with a new code; wearers set primaries again.
§14.3 and §15.4 there say what older builds lose.

## 18. Track's sheet per view (`feature/track-sheet-views`, 2026-12-11)

Track's bottom sheet changes with the band shown. Only the sheet and one
button over the map change; the map, the face, the pins and the signal
stub do not.

- **One sheet, two contents.** It is still the one `BottomSheetBehavior`
  (`view_track_recent_alerts.xml`), with `view_track_sheet_circle.xml`
  (the members with Manage, then the recent alerts with See all: the
  layout it always had, ids unchanged) and `view_track_sheet_profile.xml`.
  `TrackUiState.isOwnBand` (`selectedView is TrackView.Own`) and
  `showProfileSheet` (a guarded band) decide which shows. With no view at
  all the Circle layout stays, with nothing in it, as before.
- **Own band** ("My band"): as before, plus the **invite plus**
  (`track_invite_button`) above the layers button. It opens the Safety tab
  on Circles (`TrackEvent.OpenInvite`, `HomeViewModel.onSafetySectionRequested`),
  where the invite card's **Create invite** is still the only tap that
  makes a code (24 h). Nothing is created by the plus. The member cap (10)
  is still enforced at join, as before: a full Circle can still make a
  code, and the person joining is told the Circle is full.
- **When the plus shows** (`showInviteButton`): the own band, once the
  views are read, and once the account's Circle exists. Hidden on anyone
  else's band (a wearer looking at someone they guard included), for a
  guardian with no band, while the Home gate is still making a missing
  Circle, and while views load. Ownership decides, never the `role` hint:
  an account that said "guardian" but paired a band gets it.
- **Someone else's band:** the wearer's profile card. Name (the wearer's
  member record), battery chip (the alert rows' symbol; orange text at
  `LOW_BATTERY_PERCENT` or below), the address with "Last updated", a
  **status chip in the Device tab's words** (`profileStatus`: "Reporting"
  within 180 s, else "Last seen 30 min ago" or "time unknown"; hidden for
  a band that never reported) and **"Check-in · 4:12 PM"** (hidden when the
  band never checked in). **Never "Online"**: the band sends only on
  events, so nothing can know that. **View alerts** is Alert history,
  which already follows the band Track shows. **See members** reveals the
  Circle's existing member strip in the sheet and opens it (the members
  listener Track already had, the rules guardians already have); a band
  change closes it again. No new screen: Safety's Watching lists no members.
- **The address uses the Device tab's rule** (`BandPosition.of`, now the
  one function both call): an alert's position by a name `AlertViewModel`
  **already** found (handed over as `placeNames`), a tracking update's as
  "On the move", else "Place name not available". **Track makes no
  geocoder call**: the notice covers alert positions only.
- **Switching** collapses the sheet to its peek, only when the band
  changes. The profile card has its own peek, **measured** to end at its
  buttons' row (`ll_track_profile_actions`), so collapsed it never shows
  View alerts or See members, even for a band with no location or status
  yet, whose chips are gone (`PROFILE_SHEET_PEEK_DP`, DESIGN: Jul, only
  until the card is first laid out). The sheet holds no scrolling list, so
  there is no scroll position to keep.
- **Known limit:** the plus lands on Safety's Circles section, whose invite
  card sits under the guardian list. With many guardians the user scrolls
  to it; landing on the card itself would need a change to the Safety tab.

### 18.1 Device checks

Two phones: **A** wears a band (Mock Sender, or a paired band) and owns its
Circle; **B** is a guardian in A's Circle. A third account **C**, a guardian
with no band of its own, helps with the last checks.

1. On A, Track on "My band": the sheet shows "Circle Members (N)" with
   Manage, then Recent alerts with See all, as before. The green plus is
   above the layers button.
2. On A, tap the plus: the Safety tab opens on Circles. No code is made
   until **Create invite** is tapped; the code shows with its 24 h expiry.
3. On A, if A also guards someone (join another Circle with A), pick that
   person in the top pill: the plus goes, the sheet becomes the profile
   card. Back to "My band": the plus is back and the sheet is collapsed.
4. On B, Track opens on A's band (B has no band): profile card with A's
   name, battery, address line, status chip and check-in chip. **No plus.**
5. On B, status chip: right after a Mock Sender message from A it reads
   "Reporting" in green; three minutes later it reads "Last seen 3 min ago"
   (it ages every 30 s). It never says "Online".
6. On A's Mock Sender, double-press for a check-in: B's address line names
   the place (once the alert rows have its name) and the check-in chip
   shows its clock time. Hold for a panic so tracking starts: the address
   line reads "On the move" while the newest position is a tracking update.
7. Drop A's battery slider to 20% or below: B's battery chip text turns
   orange; above 20% it goes back.
8. On B, **View alerts** opens Alert history for A's band. **See members**
   opens the sheet and shows the member strip; the button reads Hide
   members. Switch away and back: the strip is closed again.
9. A band that has never checked in (a fresh Mock Sender identity paired on
   A, only a panic sent): B's card has no check-in chip. A band that never
   reported at all: no status chip.
10. Sign in as C (guardian role, no band, in A's Circle): no "My band" in the
    pill, no plus anywhere, the profile card on A's band.

## 19. Display names (`feature/display-name`, 2026-12-12)

Each account may choose a **display name**, a nickname of up to 20
characters, on the Device tab ([device-tab.md](device-tab.md) §5a). Its
Circles see it in place of its name; until one is chosen they see its first
name, as before.

- **The copy lives in the member record** (`members/{uid}/displayName`),
  beside `name` and `photoUrl`, so nobody reads anybody else's profile.
  `DisplayNameWritePlan` writes the private value and every copy in one
  update; joins, pairing and `ensureOwnCircle` include it, and
  `refreshMyMemberships` mends a stale copy.
- **Read through two names:** `CircleMember.nickname` and
  `Circle.ownerNickname` hold the copy; `CircleMember.displayName` and
  `Circle.ownerName` are still the **full** name, used only for a face's
  initials and the "Ana C." tie-break. Screens use `shownName`,
  `ownerShownName` or the two-list `PersonNames.shortLabels`.
- **A chosen display name is never altered**, even when another label
  matches it; only first names get the last initial.
- **The full name is still stored in the Circle** (any member's client could
  read it); the app shows it only to its own account. Notice 1.8 says so.
- **The band's text keeps the first name** (`BandContactsCopy.wearerName`).
- Rules: [database-rules.md](database-rules.md) §17, published 2026-12-12.

