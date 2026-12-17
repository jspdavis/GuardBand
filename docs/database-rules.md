# Realtime Database rules

Every path the app touches, what the rules allow on each, the open decision on
`devices/`, the Playground tests, and how to publish and roll back.

| | |
|---|---|
| **Rules file** | [`../RTDBS-RULES.md`](../RTDBS-RULES.md): JSON with `"//"` comment keys; stripped, it is the ruleset |
| **Live rules** | **One Circle per band, phone numbers and primary guardians, acknowledgements (§13, §14, §15, `feature/single-circle`): published by James, confirmed on 2026-12-10.** The text is the stripped `RTDBS-RULES.md` of `5e855ac` (= `RTDBS-RULES-CONSOLE.json`; unchanged since, through `bcf64cd`). Recorded on James's word; an agent did not diff the Console. Before it: **Circles and roles (§12)**, the stripped file of `7d779f7`, confirmed live on 2026-12-07, then §12.1 below; that text is [`rules-archive/RTDBS-RULES-CONSOLE.pre-single-circle.json`](rules-archive/RTDBS-RULES-CONSOLE.pre-single-circle.json), to roll back to. The last text before Circles is §9 (Option A+ with band identity, published by Jul on 2026-11-04) |
| **Also live** | **`devices/{id}/contacts`, the band's copy of the emergency contacts (Safety tab, `feature/safety-tab`, 2026-12-09), with the `list` tightening of the same day: published by Jul** (§12.1). Recorded on Jul's word, 2026-12-10; an agent did not diff the Console. The stripped `RTDBS-RULES.md` of `8dbccc8` (= `RTDBS-RULES-CONSOLE.json`) is the text. |
| **Not recorded** | Whether the Console clean-up of §13.3 step 2 (deleting the old `deviceViewers`, `invites`, `circles` and `userCircles`) was done. Builds older than `feature/single-circle` lose Circle creation and some pairing (§13.3). |
| **Proposed** | Nothing for `feature/single-circle`: all of it is live (above). Earlier, historical: **unclear from 2026-11-10 to 2026-12-07.** `5f0b254` added watcher reads to `users/$uid` and three nodes (`invite_codes`, `wearer_watchers`, `watcher_wearers`) to `RTDBS-RULES.md`, plus a second, stripped copy, `RTDBS-RULES-CONSOLE.json`, and the two differ in one rule. Whether either was published is not recorded. §10 |
| **Circles (3 Dec, 5 Dec)** | Historical, replaced by §12. `74bf7dc` added Circle nodes and claimed-band read rules to both files; no publish recorded. On 5 Dec three holes were closed in the files, not published. §11 |
| **Tested** | All four `devices/` options against the test list in §5, in the local Database Emulator under a `demo-` project id (§6); the band-identity writes on 2026-11-02 (§6). Never against the real project |
| **Related** | [`privacy-and-consent.md`](privacy-and-consent.md) §3 (the legacy nodes), [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md), [`../SCHEMA.md`](../SCHEMA.md) (the payload), [`../CLAUDE.md`](../CLAUDE.md) |

**Nobody but a human deploys rules.** An agent edits `RTDBS-RULES.md` and
this file; publishing is §7, by hand, in the Console.

---

## 1. In one paragraph

The rules already match what the app does: everything the app and the mock
sender do is allowed, and nothing else under `users/` is. Root, `users` as a
list, and the three legacy nodes are all denied by default. The one real gap
is `devices/`, which is world-readable and world-writable by design until
device pairing exists. The live rules (A+) leave it open, but make `history`
**append-only**: anyone can still add an entry, but nobody can rewrite or
delete one. The proposal (§4.1, 2026-11-02) also lets only a band write its
**own** id (its Firebase anonymous uid), leaving just the shared
`guardband-001` open to anyone.

---

## 2. Inventory: every path the app reads or writes

**As of `feature/circles-roles`, 2026-12-06, with the Safety tab's contacts
(`feature/safety-tab`, 2026-12-09), and one Circle per band, phone numbers,
primary guardians and acknowledgements (`feature/single-circle`, 2026-12-10,
§13 to §15, published 2026-12-10).** Found by reading every
`child(...)`, `getReference` and REST path in `app/src/main` and
`app/src/debug`, and the callers of the repository methods behind them, and
checked against `RTDBS-RULES.md` (§12 has the rules in prose). `{uid}` is the
signed-in account's own uid. `{band}` is a band id: the anonymous uid of the
band (or of the debug Mock Sender) that writes it, never an account uid and
never the retired `guardband-001`. "Owner" means the account whose uid is in
`devices/{band}/ownerUid`; "viewer" means an account with an entry under
`deviceViewers/{band}/{uid}`. An anonymous account writes nothing outside
`devices/`.

### The account's own record

| Path | Read by | Written by | Rules | Screen |
|---|---|---|---|---|
| `users/{uid}` (whole record) | `FirebaseUserProfileRepository.fetchProfile` (Device tab header), `.profileState` (`ProfileProvisioning`, the Home gate, Delete account on start) | `.markDeletionPending`: one `setValue` replacing the record with `{ deletion_pending: true, band? }` (Delete account, step 3) | owner reads and writes; never anonymous | Device tab, Home gate, Account information |
| `users/{uid}/name`, `/email` | inside the record reads | `.saveProfile` (`updateChildren`, from `ProfileProvisioning` when the record is absent) | owner | every sign-in |
| `users/{uid}/photoUrl` | `.fetchProfile` | `.updatePhotoUrl` (`HomeViewModel`, the Google photo, when the Home gate opens) | owner; `https://`, at most 512 characters | Home |
| `users/{uid}/role` | `.role` (`OnboardingReader`: Home gate and onboarding) | `.saveRole` (onboarding's role step); `FirebaseBandRepository.claimBand` sets `wearer` | owner; `wearer` or `guardian`. A UI hint only: no rule trusts it | Onboarding |
| `users/{uid}/band` | `.ownBand` (onboarding, Delete account), `FirebaseBandRepository.observeBands` (live), `FirebaseCircleRepository.createCircle` | `.claimBand` (with `ownerUid` in the same write); cleared by `.wipeOwnBandReports` | owner; must name a band whose `ownerUid` is this account | Onboarding pair step, Device → Pair a band |
| `users/{uid}/bands` | **nobody** | `.claimBand` writes `null`: the 10 Nov to 5 Dec shape, removed on every claim | owner | (legacy) |
| `users/{uid}/emergency_contacts/{pushId}` `{ name, phone }` (older records may still hold `relationship` and `emergency`, dropped by the next rewrite) | `FirebaseContactRepository.observeContacts` (live); a one-shot read of `users/{uid}` before every change, and in `FirebaseBandRepository.claimBand` | `addContact`, `updateContact`, `deleteContact`: the whole node rewritten in **one multi-path update with `devices/{band}/contacts`** (`ContactWritePlan`, 2026-12-09); `toggleEmergency` (one child, until the Safety tab drops the star) | owner, never anonymous; `phone` E.164 (§3). The cap of 3, the PH-only rule and duplicates are the app's (`SafetyContactRules`): rules cannot count children | Safety tab, onboarding's contacts step |
| `users/{uid}/consent` `{ accepted, acceptedAt, version }` | `.consentRecord` (the Home gate) | `.recordConsent` (`ConsentRequiredViewModel`: Agree); `acceptedAt` a server timestamp | owner; `accepted` must be `true`, version `N.N` | Consent screen |
| `users/{uid}/deletion_pending` | `.profileState` | `.markDeletionPending` | owner | Account information |
| `users/{uid}/phone` (Batch B) | `FirebasePhoneRepository.observeOwnPhone` (live); `FirebaseContactRepository` (a contact may not be the account's own number) | `FirebasePhoneRepository.savePhone`: set or removed in **one update with the account's `circlePhones` copies** (`PhoneWritePlan`) | owner; `^\+639[0-9]{9}$`. Unverified: what the person typed | Onboarding's phone step, Device → Your phone number |

### Bands

| Path | Read by | Written by | Rules | Screen |
|---|---|---|---|---|
| `devices/{band}/ownerUid` | `FirebaseBandRepository.claimBand` (is it free?) | `.claimBand`, once, in the same write as `users/{uid}/band` and `role` | read while absent or by the owner; written once, by a Google account, never for `guardband-001` or the account's own uid | Onboarding pair step, Device → Pair a band |
| `devices/{band}/latest` | `FirebaseAlertRepository.observeLatestAlert` (Track's status card and map) | **the band**: Mock Sender `AlertSender` `PUT latest.json`, second; the firmware. Deleted by `FirebaseBandRepository.wipeOwnBandReports` (Delete account, step 4) | read by the band, the owner and viewers. Written by the band only (anonymous, `auth.uid == {band}`), never deleted by it; payload checked against SCHEMA.md v1.0 (§12). Deleted only by the owner while `users/{uid}/deletion_pending` is true | Track; Mock Sender (debug) |
| `devices/{band}/history/{sequenceId}` | `.observeAlertHistory` (`orderByKey().limitToLast(100)`, or unbounded for the inbox): Track's sheet, Alert history, the Check-in status, the Device tab, the inbox, the alert watch; `.observeIncident` (`startAt` + `limitToFirst(400)`); Mock Sender `GET history.json?shallow=true` (its next sequence id) | **the band**: `PUT history/{n}.json`, first. The whole node deleted by `.wipeOwnBandReports` | read as for `latest` (`history` has its own `.read`). Append-only: an entry is written once, by the band. The node is deleted only by the owner under the marker | every alert screen; Mock Sender |
| `devices/{band}/command` | **nobody in the app** | **nobody in the app** | the owner writes, the band reads | (LED test node) |
| `devices/{band}/contacts` `{ updatedAt, wearerName?, list?: { "0".."2": { name, phone } } }` (2026-12-09, §12.1) | **the band**: Mock Sender (debug) and, later, the firmware, which texts these on a panic | the owner's app, whole node: every contact change (with the private copy, one update); `FirebaseBandRepository.claimBand` (the new band's copy, and the old band's removed, in the claim's update); deleted by `.wipeOwnBandReports` (Delete account, step 4) | read by the band and its owner only (no viewers). Written by the owner only, never anonymous, so never by the band; deletable by the owner at any time. Keys `0`-`2` only, `phone` `+639` and nine digits, `name` 1-100, `wearerName` 1-40, `updatedAt` the server's now, nothing else | Safety tab, onboarding, pairing, Delete account; Mock Sender (debug) |
| `devices/{band}/shareToken` (web share, §18) | `FirebaseShareTokenRepository.ensureShareToken` (the owner); **the band** with its contacts (Mock Sender `readShareToken`, later the firmware) | the owner's app, **once**: after a claim (`claimBand`, on its own write), at the open Home gate, or from the Safety tab's card; deleted by `.wipeOwnBandReports` (Delete account, its own write, before the wipe) | read by the band and its owner only. Written by the owner, never anonymous, write-once; deleted only under the deletion marker. 22 characters of base64url | Safety → Contacts (Live tracking link), pairing, Delete account; Mock Sender (debug) |
| `shares/{token}` (web share, §18) | **anyone holding the token, unsigned**: the hosted page `/live` (REST stream, or a `GET` every 5 s) | **the band**: Mock Sender `AlertSender` (PUT on a panic, PATCH per tracking update, PATCH to end), later the firmware ([web-share.md](web-share.md) §5) | read while `updatedAt` is under 2 h old; `shares` itself is never readable. Written only by the anonymous band whose `shareToken` it is; `updatedAt` the server's now; an ENDED share holds no position | `/live` (Hosting); Mock Sender (debug) |
| `incidentStatus/{band}/{sequenceId}` `{ status, updatedAt, by? }` | `.observeStatuses` and `.observePanicRecords` (live): `AlertViewModel`, `IncidentViewModel`, `NotificationsViewModel`, the alert watch's panic alarm (`AlertWatchService`) | `.updateStatus` (`setValue`, with `by` the session's uid since Batch C1): the status menu in Alert history and the Incident view. Each entry deleted by `FirebaseBandRepository.removeOwnBandRecords` (Delete account, step 2) | the owner and viewers read and write, never anonymous; `ACTIVE`, `ACKNOWLEDGED` or `RESOLVED`; `by`, when present, the writer's own uid (§15) | Alert history, Incident view, inbox |
| `incidentAcks/{band}/{sequenceId}/{uid}` `{ at }` (Batch C1) | `.observePanicRecords` (live, with the statuses): the same four readers | `FirebaseAlertRepository.acknowledgePanic` (`at` the server's time): the Incident view's Acknowledge, the status menu's Acknowledge, and the panic alarm's Acknowledge action (`PanicAckReceiver`). Deleted, best effort, after a leave or a removal (`FirebaseCircleRepository`, which Delete account's leave goes through), and every entry by `.removeOwnBandRecords` | read like `incidentStatus`; written only by the guardian it names, while a viewer, and only for a `PANIC` in `history`; deleted entry by entry by that guardian or the owner (§15) | Incident view, Alert history, Track's signal stub, the alarm notification |

### Circles

| Path | Read by | Written by | Rules | Screen |
|---|---|---|---|---|
| `circles/{band}` `{ ownerUid, bandId, createdAt, memberCount, activeInvite, activeInviteExpiresAt, members, primaryGuardians? }`: **one per band, its id the band's id, no name** (§13) | `FirebaseCircleRepository.observeMyCircles` (one listener per Circle in `userCircles/{uid}`), `.observeCircleMembers`, `.ensureOwnCircle` (does it exist?), and a one-shot read before every owner write, leave and Delete account | `FirebaseBandRepository.claimBand` creates it **in the claim's write** (and deletes the old band's Circle on a re-pair); `.ensureOwnCircle` (the Home gate, for a band with none); `.regenerateInviteCode` and `.revokeInvite` (`activeInvite*`); `.deleteCircle` | members, or the band's owner, read; created only by the band's owner with `$circleId === bandId`, while absent; `bandId` never changes; deleted by the owner | Track, the Safety tab (the wearer's Circle), onboarding |
| `circles/{band}/primaryGuardians/{0..2}` = uid (Batch B) | inside the Circle reads: each phone learns its tier (primary or supporting) from them | `.setPrimary` (the owner, on the Safety tab); `.stepDownAsPrimary` (the guardian itself); cleared with a leave or removal | slots `0`-`2` only, each a guardian member, no two alike; the owner writes, a guardian deletes its own (§14) | Safety tab |
| `circlePhones/{band}/{uid}` (Batch B) | `.sharedPhones` (the owner, the Safety tab's guardian rows) | the guardian: on joining (in the join's write) and with every `savePhone`; deleted with a leave or removal and with the Circle | read by the Circle's owner (whole node) and the guardian (own entry); written by a guardian member; `^\+639[0-9]{9}$` (§14) | Safety tab, onboarding, Device tab |
| `circles/{id}/memberCount` | `.joinCircleByCode` (before joining) | every join (+1) and leave or removal (-1), in the same write as the member record | **readable by any signed-in account**, anonymous included (accepted, §12); 1 to 10 | Join |
| `circles/{id}/members/{uid}` `{ role, joinedAt, inviteCode, name, photoUrl }` | inside the Circle reads | `.joinCircleByCode` (yourself, as a guardian, carrying a live code for this Circle, and your number for `circlePhones` if you have one); `.refreshMyMemberships` (your own name and photo, once each time the Home gate opens); `.leaveCircle`, `.removeMember`, `.deleteCircle` | never anonymous; join, refresh and leave as in §12 | Join, Safety tab |
| `userCircles/{uid}/{circleId}` = `true` | `.observeMyCircles`, `.countMyCircles` (onboarding), `.joinCircleByCode` (already a member?), `FirebaseBandRepository.claimBand` | create, join, leave, removal, delete; `.refreshMyMemberships` drops entries for Circles that are gone | read by that account; written by it while a member, never anonymous; the Circle owner may delete it | everywhere Circles show |
| `invites/{code}` `{ circleId, bandId, createdBy, createdAt, expiresAt }` | `.joinCircleByCode`; `.regenerateInviteCode` (is the code free?) | `.regenerateInviteCode` (the old code deleted in the same write); deleted by `.revokeInvite`, `.removeMember`, `.deleteCircle` and a re-pairing | **readable by any signed-in account that holds the code**, anonymous included (accepted, §12), never listable; created by the Circle's owner with the Circle's `bandId`; `createdAt` the server's now, `expiresAt` at most 25 h ahead | Safety tab, Join |
| `deviceViewers/{band}/{uid}/{circleId}` = `true` | `FirebaseBandRepository.removeOwnBandRecords` (the owner, Delete account); `.refreshMyMemberships` (your own entry) | `.joinCircleByCode`, `.refreshMyMemberships` (re-adds a missing one); removed with every leave, removal and Circle deletion; moved by `.claimBand` when an owner re-pairs; all of a band's removed by `.removeOwnBandRecords` | grants read access to the band. Read by the band's owner, or by `{uid}` itself. Written by yourself or the Circle owner while you are a member of a Circle on this band, never anonymous; deleted by yourself, the Circle owner or the band's owner | Join, Delete account |
| `.info/serverTimeOffset` | `ServerTime`, via `FirebaseCircleRepository` (invite expiry) | (Firebase's own) | not a database path; no rule | Safety tab, Join |

### Nothing reads or writes

`password_resets`, `phone_index`, `email_index` (removed 2026-10-11,
[`privacy-and-consent.md`](privacy-and-consent.md) §3); and the nodes of the
3 Dec Circles and 10 Nov watchers, which these rules no longer have:
`circle_invites`, `user_circles`, `user_peers`, `device_owners`,
`invite_codes`, `wearer_watchers`, `watcher_wearers`, `devices/{id}/status`.
They are deleted by hand in the Console at rollout ([circles.md](circles.md)
§7). Anything not listed above is denied by default.

`mvvm-main` still has the old inventory (watchers, the shared demo band, the
world-writable `status`); its text is in the history of this file.

---

## 3. The rules against the inventory

> Written against the `mvvm-main` inventory and the live rules (§9). On
> `feature/circles-roles` the rules were rechecked path by path in §12 and its
> 253 emulator cases; the table below is kept as the record of the A+ review.

**Paths the app uses with no rule:** none. `deletion_pending` has no rule of
its own, which is deliberate: `users/$uid`'s `.write` covers it and there is
no `$other` at that level (CLAUDE.md, "Account deletion").

**Rules for paths nothing uses:**

| Rule | Note |
|---|---|
| `devices/$deviceId/command` (`led`) and `.../status` (`led`, `online`, `lastUpdate`) | World-readable and world-writable, used by nothing in the repo. They look like an early ESP32 LED test. **Kept in every option**, because a teammate's firmware sketch might still use them. **Ask the firmware teammate; if nobody does, delete both blocks** (one edit, any option). |
| `password_resets`, `phone_index`, `email_index` | **No rules at all**, confirmed: no key in the file, and tests 22a to 22f are denied under every option. |

**Rules looser than the app needs:**

| | Today | Proposed |
|---|---|---|
| 1 | **Anyone can overwrite or delete a history entry** (tests 24, 25): an unauthenticated client can erase a panic. The app never does either; `SCHEMA.md` calls history append-only. | **Fixed in A+**: `".write": "!data.exists()"`. |
| 2 | History entries are checked less than `latest`: no check on `sequenceId` or `battery` (test 27 lets a 150% battery through). | **Fixed in A+**: the same checks as `latest`. |
| 3 | A history key can be anything (test 26). The app orders by key and relies on whole-number keys. | **Fixed in A+**: `$sequenceId.matches(/^[0-9]+$/)`. |
| 4 | **Anyone can read the wearer's position history.** | **The decision in §4.** |
| 5 | Any device id can be written (test 33), so anyone can create `devices/<anything>`. | **Fixed since 2026-11-02** (§4.1): any id but `guardband-001` is writable only by the band whose uid it is. A signed-in user can still create `devices/<their own uid>`, a band nobody sees until it is claimed. |
| 6 | `users/{uid}` accepts any extra child from its owner (no `$other`); `name` may be an empty string; `email` has no format check. | Not changed: owner-only, so the owner can only clutter their own record. **Adding a `$other` at `users/$uid` needs a rule for `deletion_pending` first**, or Delete account fails at step 2. |
| 7 | `emergency_contacts/$contactId` repeats its parent's `.read` and `.write`. | Not changed. Redundant and harmless; RTDB grants cascade down. |

**Things the rules cannot enforce:** the contact minimum (1) and maximum (3), both since removed from the app (the minimum on 2026-12-06).
RTDB rules cannot count children, so a 4th contact (test 16) and the last
contact's deletion (test 21) are both allowed. The repository's transaction
is the last line (CLAUDE.md, "Contacts and profile data").

**Anything the app does that the rules would block:** nothing, under the
deployed rules or A+. Every app operation in §2 passed in the emulator.
Under B and C the mock sender breaks, and under C the receivers do too (§4).

---

## 4. `devices/`: the decision (DECISION: Jul)

The tradeoff: today, anyone who has the database URL (it is inside every APK,
in `google-services.json`) can read the band's reported positions and write
fake alerts. Every option that closes the read breaks the mock sender
or the receivers without app changes, and app changes are out of scope for
this pass.

| | A: as deployed | **A+: append-only history (recommended)** | B: sign-in to read | C: paired reads |
|---|---|---|---|---|
| Read `latest`, `history` | anyone | anyone | any signed-in account | a signed-in account listed under `device_members/{deviceId}/{uid}` |
| Write `latest` | anyone, validated | same | same | same |
| Write `history/{n}` | anyone, **including overwrite and delete** | anyone, **new entries only**; whole-number key; `latest`'s checks | as A+ | as A+ |
| **Receiver** (Track, Alert history, Check-in pill) | works | works | works: every receiver is signed in | **broken for everyone** until each account's uid is added by hand in the Console. There is no pairing flow, and no client may write `device_members` (test 34) |
| **Mock sender** | works | works. **One new failure mode:** if a history PUT lands but its response is lost, the retry reuses the id and gets `HTTP 401` until the harness is relaunched (relaunching re-reads the keys). Two senders at once refuse each other's ids the same way | **broken**: its seed read (`GET history.json?shallow=true`) is unauthenticated, so every send fails with "HTTP 401 reading the history keys". Fixing it means teaching `AlertSender` to send `?auth=` (an app change) | **broken**, same as B |
| **Band firmware** (future) | PUTs work | PUTs work; must never reuse a sequence id, and must treat a 401 on a retried PUT as "already stored" | as A+ (it only writes) | as A+ |
| **Privacy Notice** | accurate ("can be read, and written, without signing in") | accurate | **overstates the exposure**: reads would need an account. Reword in the next deploy | needs rewording |
| Real protection | none | stops anyone erasing or rewriting the history | little: sign-up is open, so anyone can make an account and read | real, for reads; writes stay open until the band has a token |

**Decided: A+ (Jul, 2026-11-04), live with the band-identity writes of §4.1
since that day** (§9). Why A+: it breaks neither end of the
demo, keeps the notice accurate, and closes the worst write (erasing a panic).
B costs the mock sender for little gain while anyone can sign up. C is the
right end state, but it belongs with device pairing: a pairing record the
app writes, a token for the band, and `AlertSender` sending `?auth=`. A+
leaves B and C as one-block swaps.

### 4.1 Band identity: who may write (2026-11-02, every option)

Bands now sign in as Firebase **anonymous** users whose uid is their band id
([device-pairing.md](device-pairing.md) §2). So the `.write` on `latest` and
on `history/$sequenceId` becomes, under A+, B and C alike:

```
latest:              $deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId)
history/$sequenceId: !data.exists() && (the same)
```

`guardband-001`, the one band the app reads and the demo uses, stays
writable by anyone until it is retired (pairing step 6); every other id can
be written only by its own band. It breaks nothing: the mock sender and the
firmware still write to `guardband-001` by default, signed in when they can
be. `command` and `status` are not changed. The B and C blocks below carry
the same lines. The live rules (A+ without §4.1, §9) do not; they are the rollback.

**Switching is one block.** Replace the whole `"devices"` block in
`RTDBS-RULES.md` with the option's block below; for C, also add the
`"device_members"` block beside `"users"` and `"devices"`. Option A's block is
in git history (`6ade00c`); §9 is A+ as live. A+ with §4.1 is what `RTDBS-RULES.md` holds now. The
`"//"` comments inside the file's A+ block go with it.

<details>
<summary>Option B: the <code>devices</code> block</summary>

A+ with every `".read": true` under `devices/` changed to `"auth != null"`.

```json
"devices": {
  "$deviceId": {
    "latest": {
      ".read": "auth != null",
      ".write": "$deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId)",
      ".validate": "newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
      "type": {
        ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
      },
      "sequenceId": { ".validate": "newData.isNumber()" },
      "battery": {
        "percent": { ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100" },
        "isCharging": { ".validate": "newData.isBoolean()" }
      }
    },
    "history": {
      ".read": "auth != null",
      "$sequenceId": {
        ".read": "auth != null",
        ".write": "!data.exists() && ($deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId))",
        ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
        "type": {
          ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
        },
        "sequenceId": { ".validate": "newData.isNumber()" },
        "battery": {
          "percent": { ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100" },
          "isCharging": { ".validate": "newData.isBoolean()" }
        }
      }
    },
    "command": {
      ".read": "auth != null",
      ".write": true,
      "led": { ".validate": "newData.isBoolean()" }
    },
    "status": {
      ".read": "auth != null",
      ".write": true,
      "led": { ".validate": "newData.isBoolean()" },
      "online": { ".validate": "newData.isBoolean()" },
      "lastUpdate": { ".validate": "newData.isNumber()" }
    }
  }
}
```

</details>

<details>
<summary>Option C: the <code>devices</code> block, plus <code>device_members</code></summary>

A+ with every `".read": true` under `devices/` changed to the membership
check. `device_members` has no `.write` anywhere, so only the Console (or a
future server) can pair an account; a user may read only their own row.

```json
"devices": {
  "$deviceId": {
    "latest": {
      ".read": "auth != null && root.child('device_members').child($deviceId).child(auth.uid).val() === true",
      ".write": "$deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId)",
      ".validate": "newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
      "type": {
        ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
      },
      "sequenceId": { ".validate": "newData.isNumber()" },
      "battery": {
        "percent": { ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100" },
        "isCharging": { ".validate": "newData.isBoolean()" }
      }
    },
    "history": {
      ".read": "auth != null && root.child('device_members').child($deviceId).child(auth.uid).val() === true",
      "$sequenceId": {
        ".read": "auth != null && root.child('device_members').child($deviceId).child(auth.uid).val() === true",
        ".write": "!data.exists() && ($deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId))",
        ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
        "type": {
          ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
        },
        "sequenceId": { ".validate": "newData.isNumber()" },
        "battery": {
          "percent": { ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100" },
          "isCharging": { ".validate": "newData.isBoolean()" }
        }
      }
    },
    "command": {
      ".read": "auth != null && root.child('device_members').child($deviceId).child(auth.uid).val() === true",
      ".write": true,
      "led": { ".validate": "newData.isBoolean()" }
    },
    "status": {
      ".read": "auth != null && root.child('device_members').child($deviceId).child(auth.uid).val() === true",
      ".write": true,
      "led": { ".validate": "newData.isBoolean()" },
      "online": { ".validate": "newData.isBoolean()" },
      "lastUpdate": { ".validate": "newData.isNumber()" }
    }
  }
},
"device_members": {
  "$deviceId": {
    "$uid": {
      ".read": "auth != null && auth.uid == $uid"
    }
  }
}
```

To pair an account by hand under C: Console → Data → add
`device_members/guardband-001/<uid>: true`.

</details>

---

## 5. Rules Playground tests

Console → Realtime Database → Rules → **Rules Playground**. Choose the
simulation type (read or write), the location, and "Authenticated" with a
custom uid where a row says so. Use a real uid for `AUTH_UID` and a different
one for `OTHER_UID`. A simulated write is **not** stored.

**The Playground simulates against the live data,** which matters for the
append-only rule: test 8 needs a sequence id that does **not** exist yet
(`999999`), and tests 24 and 25 one that **does** (look in Data, under
`devices/guardband-001/history`, and use any key you see; `1` below). For
`acceptedAt = now`, use the current time in milliseconds (or a few seconds
ago); a future value must be denied.

Payload `P` (a valid alert, per `SCHEMA.md`):

```json
{"schemaVersion":"1.0","deviceId":"guardband-001","type":"PANIC","timestamp":"2026-10-19T08:00:00.000Z","location":{"lat":10.3157,"lng":123.8854,"accuracyMeters":8.5},"battery":{"percent":80,"isCharging":false},"sequenceId":999999}
```

Tests 1 to 9 are the nine that used to be listed in `RTDBS-RULES.md`. "As" is
who is authenticated; "unauth" means unauthenticated. The four right-hand
columns are the expected result under each `devices/` option; for `users/` and
the legacy nodes they are the same under all four.

| # | Op | Path | As | Data | A | **A+** | B | C |
|---|---|---|---|---|---|---|---|---|
| 1 | read | `/users/AUTH_UID` | AUTH_UID | | allow | **allow** | allow | allow |
| 2 | write | `/users/AUTH_UID` | AUTH_UID | `null` | allow | **allow** | allow | allow |
| 3 | read | `/users/AUTH_UID` | OTHER_UID | | deny | **deny** | deny | deny |
| 4 | read | `/users/AUTH_UID` | unauth | | deny | **deny** | deny | deny |
| 5a | write | `/users/AUTH_UID/emergency_contacts/c1` | AUTH_UID | `{"name":"A","phone":"0917123456","relationship":""}` | deny | **deny** | deny | deny |
| 5b | write | same | AUTH_UID | same, phone `"+639171234567"` | allow | **allow** | allow | allow |
| 6a | write | `/users/AUTH_UID/consent` | AUTH_UID | `{"accepted":false,"acceptedAt":0,"version":"1.1"}` | deny | **deny** | deny | deny |
| 6b | write | same | AUTH_UID | `{"accepted":true,"version":"1.1"}` | deny | **deny** | deny | deny |
| 6c | write | same | AUTH_UID | all three, `acceptedAt` in the future | deny | **deny** | deny | deny |
| 6d | write | same | AUTH_UID | all three, `acceptedAt` = now | allow | **allow** | allow | allow |
| 7 | read | `/devices/guardband-001/latest` | unauth | | allow | **allow** | deny | deny |
| 8 | write | `/devices/guardband-001/history/999999` | unauth | `P` | allow | **allow** | allow | allow |
| 9 | read | `/devices/guardband-001/history` | unauth | | allow | **allow** | deny | deny |
| 10 | read | `/` | AUTH_UID | | deny | **deny** | deny | deny |
| 11 | read | `/users` | AUTH_UID | | deny | **deny** | deny | deny |
| 12 | write | `/users/AUTH_UID` | AUTH_UID | `{"deletion_pending":true}` | allow | **allow** | allow | allow |
| 13 | write | `/users/OTHER_UID/name` | AUTH_UID | `"X"` | deny | **deny** | deny | deny |
| 14 | write | `/users/AUTH_UID/name` | unauth | `"X"` | deny | **deny** | deny | deny |
| 16 | write | `/users/AUTH_UID/emergency_contacts` | AUTH_UID | four valid contacts | allow ¹ | **allow ¹** | allow ¹ | allow ¹ |
| 17 | write | `/users/AUTH_UID/emergency_contacts/c1` | AUTH_UID | a valid contact plus `"note":"x"` | deny | **deny** | deny | deny |
| 18 | write | same | AUTH_UID | `{"name":"A","relationship":""}` (no phone) | deny | **deny** | deny | deny |
| 19 | write | same | AUTH_UID | phone `"+6321234567"` (PH landline) | deny | **deny** | deny | deny |
| 20 | write | same | AUTH_UID | phone `"+14155550123"` | allow | **allow** | allow | allow |
| 22a | read | `/password_resets` | unauth | | deny | **deny** | deny | deny |
| 22b | write | `/password_resets/x` | AUTH_UID | `{"code":"1"}` | deny | **deny** | deny | deny |
| 22c | read | `/phone_index` | AUTH_UID | | deny | **deny** | deny | deny |
| 22d | write | `/phone_index/x` | unauth | `"x"` | deny | **deny** | deny | deny |
| 22e | read | `/email_index` | AUTH_UID | | deny | **deny** | deny | deny |
| 22f | write | `/email_index/x` | unauth | `"x"` | deny | **deny** | deny | deny |
| 23 | write | `/devices/guardband-001/latest` | unauth | `P` | allow | **allow** | allow | allow |
| 24 | write | `/devices/guardband-001/history/1` (exists) | unauth | `P` with `"sequenceId":1` | allow | **deny** | deny | deny |
| 25 | write | same | unauth | `null` (a delete) | allow | **deny** | deny | deny |
| 26 | write | `/devices/guardband-001/history/abc` | unauth | `P` | allow | **deny** | deny | deny |
| 27 | write | `/devices/guardband-001/history/999999` | unauth | `P` with `"percent":150` | allow | **deny** | deny | deny |
| 28 | write | `/devices/guardband-001/latest` | unauth | `P` with `"type":"FOO"` | deny | **deny** | deny | deny |
| 30 | read | `/devices/guardband-001/history` | AUTH_UID | | allow | **allow** | allow | allow ² |
| 31 | read | `/devices/guardband-001/latest` | OTHER_UID | | allow | **allow** | allow | deny ² |
| 34 | write | `/device_members/guardband-001/OTHER_UID` | OTHER_UID | `true` | deny | **deny** | deny | deny |
| 36 | write | `/devices/BAND_UID/latest` | BAND_UID | `P` with `"deviceId":"BAND_UID"` | allow | **allow** | allow | allow |
| 37 | write | same | unauth | same | allow | **deny** | deny | deny |
| 38 | write | same | OTHER_UID | same | allow | **deny** | deny | deny |
| 39 | write | `/devices/BAND_UID/history/999999` | BAND_UID | `P` with `"deviceId":"BAND_UID"` | allow | **allow** | allow | allow |
| 40 | write | same | unauth | same | allow | **deny** | deny | deny |
| 41 | write | `/devices/guardband-001/history/999998` | BAND_UID | `P` with `"sequenceId":999998` | allow | **allow** | allow | allow |

Tests 36 to 41 are band identity (§4.1, 2026-11-02). `BAND_UID` is any uid
that is not `guardband-001`, authenticated as itself (the Playground cannot
mark it anonymous, and the rule does not ask).

¹ RTDB rules cannot count children; the repository refuses the 4th contact
(and the last one's deletion). This row shows the rule does not, so nobody
relies on it.
² Under C, only if `device_members/guardband-001/AUTH_UID` is `true` and
`OTHER_UID`'s is not.

The gaps in the numbering are emulator-only checks (§6) that the Playground
cannot express: a `PATCH` merge (15), a single contact delete (21), the
`shallow` and ordered queries (29, 30 as a query, 32), a made-up device id
(33) and `command/led` (35).

---

## 6. What was tested, and how

On 2026-10-19 every row above, plus the emulator-only ones, ran against all
four options in the local Database Emulator (firebase-tools 15.33.0, project
id `demo-guardband`), with the rules loaded by `PUT /.settings/rules.json`
into the `demo-guardband-default-rtdb` namespace, fresh seed data before each
test, and unsigned test tokens for the users. **Every result matched the
table**, and `users/` and the legacy nodes gave identical results under all
four. The extra checks: a `PATCH` of `name` and `email` (saveProfile) and a
single contact delete are allowed; the mock sender's
`history.json?shallow=true` read is allowed under A and A+ and denied under B
and C; the receiver's `orderBy="$key"&limitToLast=100` query is allowed for
a signed-in user under A, A+ and B, and under C only for a paired one; a write
to `devices/not-a-band/latest` and to `command/led` are allowed under all four.

**2026-11-02, band identity (§4.1):** the A+ block as it now stands in
`RTDBS-RULES.md`, same emulator and recipe, 18 cases, all as expected:
`guardband-001` still writable unsigned and by a signed-in band, and still
append-only; a band writing its own `latest` and new history rows; its own
rows not rewritable or deletable; on a band's id, unsigned writes, another
band's, and an app account's all refused; a bad `type` still refused; reads
of a band's `latest` and its `shallow` keys open; `users/` unchanged. So the
`devices/not-a-band/latest` write above is now refused under A+ unless made
by `not-a-band` itself. The B and C blocks carry the same writes and were not
re-run.

The recipe is in [`handoff.md`](handoff.md) §6 ("Test rules without touching
production") and its traps in §7. The harness itself was a scratch script and
is not in the repo.

---

## 7. Rollout (by hand)

1. **Decide the `devices/` option** (§4). If it is not A+, swap the block in
   `RTDBS-RULES.md` first (for C, add `device_members` and pair the accounts
   in the Console **before** publishing, or every receiver goes blank).
2. **Save the live rules.** Console → Realtime Database → Rules: copy the
   whole text somewhere safe. It should equal §9. **If it does not, stop**:
   someone changed the Console without changing the file, and that needs
   merging first.
3. **Strip the comment keys.** From the repo root, in PowerShell:

   ```powershell
   python -c "import json;s=lambda o:{k:s(v) for k,v in o.items() if not k.startswith('//')} if isinstance(o,dict) else o;print(json.dumps(s(json.load(open('RTDBS-RULES.md',encoding='utf-8'))),indent=2))" | Set-Clipboard
   ```

   The clipboard now holds the ruleset (ASCII only, 115 lines for A+).
4. **Paste it over the editor's text. Do not publish yet.**
5. **Run §5 in the Playground** against the pasted text. Every row must match
   your option's column. If one does not, do not publish.
6. **Publish.**
7. **Check the app** on a phone, signed in: Profile shows your name; Contacts
   lists, adds and edits a contact; Track shows the marker, the Check-in pill
   and the recent-alerts sheet; See all opens Alert history. Then the **Mock
   Sender**: a 1.5 s hold on the band button reads "✓ Sent PANIC as #n" and
   the receiver shows it; the tracking that follows moves the marker; cancel
   it (tap twice), relaunch the sender and send again
   (the seed read). Under B or C, expect the sender to fail with HTTP 401.
8. **Back in the repo:** delete the STATUS paragraph at the top of
   `RTDBS-RULES.md`, replace §9 below with the newly live text, and update the
   status rows here and in `handoff.md` §1. Commit.

**Rolling back:** paste §9 (the text saved in step 2, if it differs) and
publish. Nothing in the app needs to change back, because the app never
depended on the old looseness.

---

## 8. Leftover data

**Removing a rule never removes data.** It only makes the data unreachable
from clients.

- **`password_resets`, `phone_index`, `email_index`: should already be
  gone.** The whole database was exported and the three nodes deleted in the
  Data tab on 2026-10-11, after the rules that served them were removed
  (`privacy-and-consent.md` §1, step 4). With no rule, no client can have
  written them since; only the Console or an Admin SDK could. **Check once:**
  Console → Data, and look at the root. Expect only `devices` and `users`.
- **If any of them is there:**
  1. Export it first: hover the node, ⋮ → **Export JSON**, and keep the
     file with the 2026-10-11 export.
  2. Delete it: hover the node, click the **✕** (or ⋮ → Delete), confirm.
  3. Reload the Data tab to make sure it is gone. Rules need no change.
- **Other leftovers worth a look while you are there**, none urgent:
  `devices/guardband-001/command` and `status` (if anything ever wrote them);
  any device id other than `guardband-001` (open writes let anyone create
  one, §3 row 5); a history key that is not a whole number (A+ refuses new
  ones but leaves stored ones alone); and finished deletions'
  `users/{uid}: { deletion_pending: true }` markers (harmless, `handoff.md`
  §4). Export before deleting any of them, too.

---

## 9. The live rules (published 2026-11-04)

Published by Jul on 2026-11-04, and checked the same day against the stripped
`RTDBS-RULES.md` and the ruleset the 18 emulator cases of §6 ran on:
identical to both.

**Rolling back** to what was live just before (A+ without band identity, as
read from the Console that morning) is three edits to this text: `latest`'s
`.write` back to `true`, `history/$sequenceId`'s back to `"!data.exists()"`,
and the `favorite` block under `emergency_contacts` removed. The rules
deployed on 2026-10-11 (Option A) are in git history (`6ade00c`).

```json
{
  "rules": {
    "users": {
      "$uid": {
        ".read": "auth != null && auth.uid == $uid",
        ".write": "auth != null && auth.uid == $uid",
        "name": {
          ".validate": "newData.isString() && newData.val().length <= 100"
        },
        "email": {
          ".validate": "newData.isString() && newData.val().length <= 254"
        },
        "emergency_contacts": {
          "$contactId": {
            ".read": "auth != null && auth.uid == $uid",
            ".write": "auth != null && auth.uid == $uid",
            ".validate": "newData.hasChildren(['name','phone'])",
            "name": {
              ".validate": "newData.isString() && newData.val().length > 0 && newData.val().length <= 100"
            },
            "phone": {
              ".validate": "newData.isString() && newData.val().matches(/^\\+(639[0-9]{9}|[0-57-9][0-9]{7,14}|6[0-24-9][0-9]{6,13})$/)"
            },
            "relationship": {
              ".validate": "newData.isString() && newData.val().length <= 50"
            },
            "emergency": {
              ".validate": "newData.isBoolean()"
            },
            "favorite": {
              ".validate": "newData.isBoolean()"
            },
            "$other": {
              ".validate": false
            }
          }
        },
        "consent": {
          ".validate": "newData.hasChildren(['accepted','acceptedAt','version'])",
          "accepted": {
            ".validate": "newData.isBoolean() && newData.val() == true"
          },
          "acceptedAt": {
            ".validate": "newData.isNumber() && newData.val() <= now"
          },
          "version": {
            ".validate": "newData.isString() && newData.val().matches(/^[0-9]{1,3}\\.[0-9]{1,3}$/)"
          },
          "$other": {
            ".validate": false
          }
        }
      }
    },
    "devices": {
      "$deviceId": {
        "latest": {
          ".read": true,
          ".write": "$deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId)",
          ".validate": "newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
          "type": {
            ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
          },
          "sequenceId": {
            ".validate": "newData.isNumber()"
          },
          "battery": {
            "percent": {
              ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
            },
            "isCharging": {
              ".validate": "newData.isBoolean()"
            }
          }
        },
        "history": {
          ".read": true,
          "$sequenceId": {
            ".read": true,
            ".write": "!data.exists() && ($deviceId === 'guardband-001' || (auth != null && auth.uid === $deviceId))",
            ".validate": "$sequenceId.matches(/^[0-9]+$/) && newData.hasChildren(['schemaVersion','deviceId','type','timestamp','battery','sequenceId'])",
            "type": {
              ".validate": "newData.val() === 'PANIC' || newData.val() === 'CHECKIN' || newData.val() === 'LOW_BATTERY' || newData.val() === 'TRACKING_UPDATE'"
            },
            "sequenceId": {
              ".validate": "newData.isNumber()"
            },
            "battery": {
              "percent": {
                ".validate": "newData.isNumber() && newData.val() >= 0 && newData.val() <= 100"
              },
              "isCharging": {
                ".validate": "newData.isBoolean()"
              }
            }
          }
        },
        "command": {
          ".read": true,
          ".write": true,
          "led": {
            ".validate": "newData.isBoolean()"
          }
        },
        "status": {
          ".read": true,
          ".write": true,
          "led": {
            ".validate": "newData.isBoolean()"
          },
          "online": {
            ".validate": "newData.isBoolean()"
          },
          "lastUpdate": {
            ".validate": "newData.isNumber()"
          }
        }
      }
    }
  }
}
```

---

## 10. The watcher rules (2026-11-10): what is in the files, and what is open

`5f0b254` changed `RTDBS-RULES.md` and added `RTDBS-RULES-CONSOLE.json`, a
stripped copy meant for pasting into the Console. **Nobody recorded whether
either was published**, so §9 may no longer be the live text. The
connection screens' own error ("Have the invite_codes rules been
published?") suggests they were published at some point. Copy the live
rules out of the Console before changing anything.

**What changed, in both files:**

- `users/$uid/.read` and `users/$uid/emergency_contacts/.read` also allow
  `root.child('wearer_watchers').child($uid).child(auth.uid).exists()`: a
  watcher can read the wearer's **whole record**, name, email, emergency
  contacts and consent included. (The `emergency_contacts` line adds nothing,
  because the `users/$uid` read already covers it.) The app reads only `name`
  and `bands`.
- `invite_codes/$code`: read and write for anyone signed in.
- `wearer_watchers/$wearer_uid/$watcher_uid`: read and write for either side.
- `watcher_wearers`: write for either side; read for the watcher.

**Resolved by 2026-12-05 (the two files match again); kept for history.**
The two files differed in one rule. `RTDBS-RULES.md` puts `watcher_wearers`'s `.read` on each
`$wearer_uid` child; `RTDBS-RULES-CONSOLE.json` puts it on `$watcher_uid`.
The app reads the list `watcher_wearers/{uid}`, and **a child's `.read`
never grants the parent** (the `history` trap of 2026-10-11, §9 of the
handoff), so under the `.md` text the switcher's read is denied,
`FirebaseBandRepository` falls back to an empty band list, and every alert
screen says no band is linked. CLAUDE.md makes `RTDBS-RULES.md` the one
source; a second copy is exactly how the two drifted. Fix the `.md`, then
delete the JSON or regenerate it from the `.md`.

**The rules do not check the invite.** Any signed-in account can write
`wearer_watchers/{victim uid}/{itself}` without a code, and the `users/$uid`
read above then hands it the victim's emergency contacts (a third party's
phone numbers). It needs the victim's uid, which is not public, but the
rules, not the app, are the boundary. Also: anyone signed in can overwrite
an existing invite code (the write has no `!data.exists()`), and codes are
never single-use or deleted.

**A rule shape that would close it**, to be emulator-tested (§6) before
anyone publishes it:

```
invite_codes/$code
  .read   auth != null
  .write  auth != null && !data.exists() && newData.child('wearer_uid').val() === auth.uid
          (|| the wearer deleting their own code)
wearer_watchers/$wearer/$watcher
  .write  removal by either side (!newData.exists()), or adding:
          auth.uid === $watcher && an invite_codes/<code> exists with
          wearer_uid === $wearer and expires_at > now
```

The add case needs to know which code was used; RTDB rules cannot search
`invite_codes`, so the redeem write has to carry the code (for example
`wearer_watchers/$wearer/$watcher: "<code>"`, validated against
`root.child('invite_codes').child(newData.val())`). That is an app change
too. Narrow the `users/$uid` read for watchers to `name` and `bands` at the
same time.

**Also still open on `devices/`:** Alert history's Clear history deletes
`history`, which the append-only rules refuse (keep refusing it: the band is
shared); Acknowledge / Resolve writes `status`, which is world-writable.

---

## 11. Circles (3 Dec), watchers and the 5 Dec fixes

**Neither the 3 Dec rules nor the 5 Dec fixes have a recorded publish.**
`RTDBS-RULES-CONSOLE.json` was regenerated from `RTDBS-RULES.md` on 5 Dec, so
the two match apart from the comments.

| Path | Used by | Who may |
|---|---|---|
| `circles/{id}` `{ name, owner_uid, invite_code, invite_expires_at, created_at, members/{uid} }` | `FirebaseCircleRepository` | members read; owner writes; a user adds or removes itself |
| `user_circles/{uid}/{circleId}` | same | that user reads; that user or the owner writes |
| `circle_invites/{code}` | same | any signed-in account reads one code; the owner creates |
| `user_peers/{uid}/{peer}` = a circle id | same | either of the two; both must be members of it |
| `device_owners/{deviceId}` = a uid | `FirebaseBandRepository.claimBand` | any signed-in account reads; first writer owns it |
| `users/{uid}/photoUrl`, and `name`, `bands` | Circle members, watchers | owner, watchers, Circle peers read |

**Closed on 5 Dec** (each was reproduced in the emulator first):

1. A claimed band was readable by any account that listed its id under its own
   `users/{uid}/bands`. The read now needs `device_owners/{id}` to be the
   reader.
2. Any account could create an invite for any Circle and join with it. Only the
   owner can create one now, and a join must carry the Circle's own current,
   unexpired `invite_code`.
3. A new Circle could include other accounts, and an owner could add anyone,
   which then gave read access to their name, photo, band and its alerts. A
   member can now only be added by itself.

**Still open**

- `device_owners` is first come, first served: whoever claims an id first owns
  it. Any signed-in account can also read who owns an id. Proof from the band
  is pairing stage 2 ([device-pairing.md](device-pairing.md)).
- A removed member saw the code while a member and can rejoin with it until it
  expires (24 hours) or the owner regenerates it. Removing a member does not
  regenerate it.
- `user_peers` holds one Circle per pair.

**Before publishing**

- A band claimed before 3 Dec has no `device_owners` row, so its wearer loses
  the read until they claim it again (Connect → My band).
- Look in the Console for memberships or invites made through the holes; the
  new rules do not remove stored data.

**Emulator cases run on 5 Dec** (§6's method; all 21 pass on the new rules, six
of the attacks succeeded on the old ones):

- Refused: list another band id then read `latest`, and `history`; take over
  `device_owners`; invite for another Circle; join with a stored self-made
  invite; new Circle including another account; owner adding an account; join
  with an expired old code.
- Allowed: demo band signed out; wearer and Circle co-member read a claimed
  band; claim then read; swap bands; create; join and link peers; regenerate;
  rename; remove; leave; leave as owner with hand-over; last member leaves.

### Watcher fix (5 Dec, in the files, not published)

Closes §10's gap. On the old rules all ten attacks below succeeded.

- `wearer_watchers/{wearer}/{watcher}` stores **the invite code**. A rule
  accepts it only from the watcher itself, for that wearer's unexpired code.
  Either side may delete. Links stored as `true` still count.
- `watcher_wearers` can be written only alongside such a link.
- `invite_codes/{code}` can be created or changed only by the wearer it names.
- A watcher reads `name`, `photoUrl` and `bands` only, not the record, the
  email, the emergency contacts or the consent.

**Publishing breaks redeeming on older app builds**, which write `true`: every
phone needs a build with this change. Links stored before this are kept,
including any made without a code, so check `wearer_watchers` in the Console.
Codes can still be redeemed by several people within their hour, and their
expiry comes from the wearer's phone clock.

Emulator cases: refused: add without a code, with a made-up, expired or other
wearer's code; push into another's watch list; make or overwrite a code for
another account; read the whole record, the contact list or one contact.
Allowed: make a code; redeem; read name, bands and the band's alerts; read own
list; stop watching; remove a watcher; owner reads own contacts. With the
Circle cases above, 40 of 40 pass.

---

## 12. Circles and roles (`feature/circles-roles`, 2026-12-06): published

**Live: confirmed 2026-12-07.** The team confirmed that the Console holds
this ruleset, the stripped `RTDBS-RULES.md` of `7d779f7` (identical to
`RTDBS-RULES-CONSOLE.json`, and unchanged through the branch's later
commits). It is recorded on that word: no agent diffed the Console text.
The text that was live before it was saved by the team outside the repo
(2026-12-07), to roll back to; the last earlier text in this file is §9.
The old 3 Dec Circle and 10 Nov watcher nodes were deleted from the
Console the same day. A rule change from here on is a new publish: change the
`.md`, regenerate the JSON, run the emulator cases, publish, and record
the date in this section and the header table.

This **replaces §11** in the files. The 3 Dec Circle nodes and the 10 Nov
watcher nodes are gone from the rules. Nothing is migrated: the team deletes
the old nodes in the Console, and publishes this ruleset only **after every
team phone has the new build**. Older builds write nodes these rules don't
have, so on those builds Circles, watching and claiming stop working.

| Path | Who may |
|---|---|
| `users/{uid}` (`name`, `email`, `photoUrl`, `role`, `band`, `emergency_contacts`, `consent`) | **The owner only, and never an anonymous account** (2026-12-06). No cross-user reads. Circle members see a name and photo copied into the member record. `role` must be `guardian` or `wearer`. `band` must be a band whose `ownerUid` is this account. |
| `devices/{id}/ownerUid` | Written once, by a Google account, and never for `guardband-001` or for the account's own uid. Readable while absent or by the owner. |
| `devices/{id}/latest`, `history` | **Written only by the band itself** (`auth.uid == $deviceId`, anonymous sign-in), never deleted by it. History is append-only. **Deleted only by the band's owner while the account carries the deletion marker** (Delete account, 2026-12-06). The payload is checked against SCHEMA.md v1.0 (below). Readable by the band, its owner, and anyone with a `deviceViewers` entry. |
| `devices/{id}/command` | The owner writes it and the band reads it. |
| `devices/{id}/contacts` | **Live (§12.1).** The band and its owner read it; the owner writes it whole; at most three entries. |
| `incidentStatus/{id}/{seq}` `{ status, updatedAt }` | The band's owner and viewers, never an anonymous account. `status` is one of `ACTIVE`, `ACKNOWLEDGED` or `RESOLVED`. This replaces `devices/{id}/status`, which was world-writable. |
| `circles/{id}` `{ name, ownerUid, bandId, memberCount, activeInvite, activeInviteExpiresAt, createdAt, members/{uid} }` | Members read it. `memberCount` is readable by anyone signed in, so a joiner can write +1; it is the **only** child of a circle a non-member can read. The id is a `push()` id (8 time characters, 12 random), hard to guess but not a cryptographic secret, and `circles/` cannot be listed. A wearer can create a circle only for a band they own: role `wearer`, `memberCount` 1. The owner renames it, re-points it and deletes it. |
| `circles/{id}/members/{uid}` `{ role, joinedAt, inviteCode, name, photoUrl }` | **Never an anonymous account. Join:** only you can add yourself, as a guardian. You must carry a code whose invite names this circle and is live by **both** its times (2026-12-07): a numeric server `createdAt` under 24 h old **and** a numeric `expiresAt` still in the future. In the same write, `memberCount` must go up by 1, to at most 10. **Leave or removal:** by yourself (not the owner) or by the owner, with `memberCount` down by 1 and the `deviceViewers` entry gone in the same write. |
| `userCircles/{uid}/{circleId}` | Read by that user. Written by that user while they are a member, never by an anonymous account. The circle owner may delete it. |
| `invites/{code}` `{ circleId, bandId, createdBy, createdAt, expiresAt }` | Anyone signed in **who holds a code** may read that invite, but nobody can list them. So a non-member with a live code reads the circle id, the band id, the creator's uid and both times; the join needs them to be one write. **The code is the secret** (8 characters from 34, so 34^8). Created only by the circle's owner, with the circle's own `bandId`, and only for codes matching `^[A-Z2-9]{8}$`. Deleted by its creator or the owner. |
| `deviceViewers/{band}/{uid}/{circleId}` = `true` | Grants read access to the band. Never written by an anonymous account. There is one entry per circle, so leaving one of two circles with the same band keeps access. It is set by yourself or the circle owner, while you are a member and the circle's `bandId` is this band. It is deleted by yourself, the circle owner or the band's owner. |

**The rules enforce these, not just the app:**

- **A guardian cannot create a circle:** creating one needs a band the account owns.
- **The 10-member cap:** every join and leave moves `memberCount` by one in the same write.
- **A member cannot join again or move `memberCount` up** (checked
  2026-12-07, no rule change needed). The join branch of
  `members/$uid` requires `!data.exists()`, and `memberCount`'s +1 branch
  requires that the writer had **no** member record before the write and
  has one after it, so a guardian or the owner who is already in cannot
  re-write their record as a join (record and count +1), cannot write +1
  alone, and the owner cannot join its own Circle as a guardian. A member
  may still re-write its own record with the same role (that is the
  name and photo refresh), which moves nothing. The app also stops it
  sooner: Join is not offered for a code whose Circle the account is
  already in ([circles.md](circles.md) §8).
- **Expiry: both times must be live (2026-12-07, approved by James).**
  Until then the join read only `createdAt`, so an `expiresAt` that said
  the code was dead changed nothing; two times that can disagree was a
  defect. A join is refused when the invite's `createdAt` is missing, not a
  number, or 24 hours or more behind the server's `now` (it is written as
  the server's `now`, so the phone cannot back-date it), **or** when
  `expiresAt` is missing, not a number, or not after the server's `now`.
  Whichever runs out first ends the code. Creation is unchanged: the code's
  format, `createdAt === now`, and `expiresAt` at most the server's now +
  **25 h** (90,000,000 ms; the app writes its server-time estimate + 24 h). Editing **either** field to an expired value in
  the Console makes the join fail ([circles.md](circles.md) §8, step 8).
- **Revoking an invite:** removing a member deletes the invite.
- **Leaving versus removal** (2026-12-07, kept as built, no rule change).
  A guardian who **leaves** keeps nothing but may rejoin with the same
  code while it is live (until it expires, or the owner regenerates or
  revokes it): leaving does not touch the invite, and the rejoin is an
  ordinary join, record and `memberCount` +1 in one write (cases "G leaves
  (member, count, list, viewer)" then "G rejoins with the live code").
  **Removal** by the owner deletes the active invite in the same write, so
  the removed member cannot rejoin with it (case "removed G rejoins with
  the revoked code"). The owner can cut off a code at any time with
  Regenerate ([circles.md](circles.md) §4, "Leaving versus removal").
- **Only the owner makes, regenerates or revokes a code** (checked
  2026-12-07, no rule change: the existing rules already refuse it). A
  member who is not the owner cannot create an invite (naming itself or the
  owner as `createdBy`), regenerate in the app's shape (old invite deleted,
  new one created, `activeInvite` and `activeInviteExpiresAt` set), revoke
  the live code (alone or in the app's shape), or write or clear
  `circles/{id}/activeInvite` or `activeInviteExpiresAt`; afterwards the
  owner's code is still live and `activeInvite` still names it. The
  `invites/$code` write needs `circles/{circleId}/ownerUid === auth.uid`
  (or, for a delete, the invite's `createdBy`, which only the owner can
  have been), and the two `activeInvite` fields have owner-only `.write`s.
- **What the rules cannot stop: a member can read the code.** Members read
  `circles/{id}`, `activeInvite` included, so a guardian's phone can fetch
  the live code at the data level even though the app no longer shows it to
  them (Manage Circle shows the invite card to the owner only, 2026-12-07).
  The rules stop a non-owner from **creating** a code; they cannot stop
  someone repeating a code they have seen, any more than they could stop
  the person the owner first sent it to. A code still dies after 24 hours,
  and the owner can end it at once with Regenerate. No workaround is built:
  hiding the code from members would mean moving it out of the Circle node,
  which the owner's own screen reads.
- **`guardband-001` is retired:** it can't be claimed or written, and its reads are closed.

**Still open:**

- **`ownerUid` goes to whoever claims a band id first.** Proof that you hold the band is pairing stage 2 ([device-pairing.md](device-pairing.md)).
- **`ownerUid` is write-once, on purpose:** a new owner must never read the previous wearer's history. So a band whose owner deleted their account can't be paired again, and a re-provisioned physical band gets a **new identity** (a new anonymous uid) rather than a cleared owner.
- **An anonymous account can write any band id equal to its own uid.** That is the band's identity, by design, and anyone can make an anonymous account once Anonymous sign-in is on. Under `devices/` it can write only `devices/<its uid>/latest` and `history`, with the payload checks below, and never delete them. Outside `devices/` it can write nothing (2026-12-06): not `users/`, not a member record, `userCircles`, `deviceViewers` or `incidentStatus`. It can't claim a band (`ownerUid` refuses anonymous), so it can't create a circle or an invite. It **can still read** a circle's `memberCount` and, with a code, that invite (circle id, band id, creator uid, times), like any signed-in account. **Accepted (James, 2026-12-06):** an anonymous account can read nothing else, and neither read is closed. The member count is a number from 1 to 10; the invite gives away nothing a guardian holding the same code could not already read, and the code is the secret.
- **The Wi-Fi prototype firmware still writes `guardband-001`.** It can't be paired until it writes under its own id, which is firmware work.

**Applied 2026-12-06 (approved by James), in the files; live since (confirmed 2026-12-07, above).**

1. **The owner may wipe its band's reports, only while deleting the
   account.** On `devices/$deviceId/latest` (its `.write`) and a new `.write`
   on `devices/$deviceId/history`:

   ```
   "latest": {
     ".write": "auth != null && ((auth.uid === $deviceId && auth.token.firebase.sign_in_provider === 'anonymous' && newData.exists()) || (!newData.exists() && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid && root.child('users').child(auth.uid).child('deletion_pending').val() === true))"
   },
   "history": {
     ".write": "auth != null && !newData.exists() && root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid && root.child('users').child(auth.uid).child('deletion_pending').val() === true"
   }
   ```

   This is the proposal as written, plus `&& newData.exists()` on the band's
   branch of `latest`: the old rule let a band delete its own `latest`, and
   the brief was that the band itself cannot. Only a delete
   (`!newData.exists()`; `.validate` does not run on a delete), only by the
   band's owner, and only once `users/{uid}` carries the deletion marker, so
   Delete account wipes after its marker write and before the Auth delete.
   The marker keeps the `band` link until the wipe has used it
   ([circles.md](circles.md) §12). `ownerUid` stays write-once.

   **Limits, and the residual risk.** The owner can write the marker
   themselves at any time, so this is "the owner may wipe, after starting a
   deletion", not a server-checked deletion: **a person holding the wearer's
   unlocked phone could erase the band's history** (Delete account's Google
   re-sign-in is usually one tap on the wearer's own phone). History stops
   being append-only for its owner in that state, and only then. A band that
   keeps running writes new reports afterwards, readable by nobody but the
   band and the Console.

2. **Anonymous accounts outside `devices/`.**
   `&& auth.token.firebase.sign_in_provider !== 'anonymous'` is on the
   `.write` of `users/$uid` (and of `emergency_contacts/$contactId`, which
   grants on its own), `circles/$id/members/$uid` (join, refresh, leave),
   `userCircles/$uid/$circleId`, `deviceViewers/$band/$uid/$circleId` and
   `incidentStatus/$band/$seq`. A band can do nothing but report. No app path
   writes those as an anonymous user (the Mock Sender only writes `devices/`).

3. **The band's payload, as far as SCHEMA.md v1.0 allows.** Checked first
   against the Mock Sender (`AlertSender.buildPayload`) and the Wi-Fi
   prototype (`buildPayload` in `guardband_band.ino`); both send exactly the
   v1.0 fields, the path's band id as `deviceId`, and a timestamp with
   milliseconds. On `latest` and every `history` entry:
   - `deviceId === $deviceId`;
   - `timestamp`: ISO 8601 UTC, `YYYY-MM-DDTHH:MM:SS` with optional `.s`,
     `.ss` or `.sss`, then `Z` (no offset, month 01-12, day 01-31);
   - `location`, **when present**: `lat` (-90..90), `lng` (-180..180) and
     `accuracyMeters` (>= 0), all numbers, nothing else. **Not required**,
     although SCHEMA.md lists it: the firmware leaves it out when it has no
     GPS fix and `SIMULATE_WITHOUT_FIX` is false, and the app reads a report
     without one. Requiring it would break that firmware;
   - `battery` must have both `percent` and `isCharging`, nothing else;
   - `schemaVersion` must be a string;
   - **no field outside v1.0**, at the top level, in `location` or in
     `battery` (`$other: false`): v1.0 defines none and neither sender writes
     one.

**Emulator cases.** The harness is `tools/rules-tests/` (`strip.mjs`, `test.mjs`, `firebase.json`). On 2026-12-07, **253 of 253 passed** against the stripped `RTDBS-RULES.md` (234 after the expiry change above, then the owner-only invite and the already-a-member cases, added with no rule change; 218 earlier that day, 199 on 2026-12-06, 125 before the changes above). One earlier run of the same rules failed the two "open listener is cancelled" checks and passed on both reruns: those checks wait a fixed 700 ms for the server's cancel event, so they can flake on a cold emulator. Run against the previous rules, every new refusal is allowed and the owner's wipe is refused, so the new cases test the changes. The cases cover:

- Band writes: own band only, and anonymous sign-in only.
- The retired demo band.
- Claiming once, and the claim's guards.
- `command`.
- Creating a circle as a wearer, and the refusal for a guardian.
- Invites: the owner only, and the matching `bandId`. A member who is not the owner (2026-12-07) cannot create a code (as itself or naming the owner), regenerate or revoke one (alone or in the app's shape), or write or clear `activeInvite` and `activeInviteExpiresAt`; it can read the active code; the owner's code is untouched afterwards.
- Joining: with a valid code, an expired one, another circle's code, or a made-up one; plus the cap and a stale count. A member already in (2026-12-07): a guardian re-writing its record as a join with `memberCount` + 1, or + 1 alone, and the owner joining as a guardian, re-writing its record with + 1, or + 1 alone, are refused; a guardian's same-role refresh is allowed and the count stays 2. Expiry reads both times (2026-12-07): allowed only with both fresh; refused with an old `createdAt` and a future `expiresAt`, a fresh `createdAt` and a past `expiresAt`, both old, `expiresAt` missing, a string or `true`, `createdAt` missing or a string, and at the exact limits (`createdAt` exactly 24 h old, `expiresAt` exactly now, both at once); allowed 10 s inside either limit. Creation still caps `expiresAt` at now + 25 h (one case each side).
- Incident status.
- Leaving, which must decrement the count and drop the viewer entry.
- Owner removal, which revokes the code. The removed member (2026-12-07): reads of the band's `latest`, `history`, `incidentStatus` (the list and one status) and the Circle (record, members, `bandId`) are refused, before and after the owner makes a new code, and listeners it had open on `latest` and the Circle are cancelled by the server and never receive the band's next alert.
- Two circles sharing one band.
- Re-pairing to a new band, which moves the viewers.
- The owner deleting the circle.
- `users/` reads by the owner only.
- The payload: milliseconds and a missing location allowed; another band's `deviceId`, five bad timestamps, an incomplete or out-of-range location, extra fields at each level, an incomplete battery and a numeric `schemaVersion` refused, on `latest` and `history`.
- Anonymous accounts: refused on `users/`, contacts, the marker, a join with a live code, `userCircles`, `deviceViewers`, `incidentStatus` and a member record; the same writes still allowed for Google accounts.
- Delete account as the app writes it: a guardian leaving, the owner deleting its Circle, the band's statuses and a leftover grant, the marker with the `band` link, then the wipe (`latest`, `history`, the link), twice; afterwards only `ownerUid` is under the band and only the marker under the account.
- The wipe's refusals: the owner without the marker, the band itself, a guardian (with and without its own marker) and a stranger with its own marker; the owner with the marker overwriting `latest`, adding a history row or clearing `ownerUid`.

To run them:

```
cd tools/rules-tests
node strip.mjs ../../RTDBS-RULES.md rules.json
# JAVA_HOME unset: the emulator needs the Java on PATH, not Studio's JBR
firebase emulators:exec --only database --project demo-guardband "node test.mjs rules.json"
```

On Windows the emulator's `java` process can outlive the run and hold port 9000. If the next run prints nothing, stop that process.

### 12.1 The band's copy of the contacts (`feature/safety-tab`, 2026-12-09): published

**Status: published by Jul**, the node on 2026-12-09 and the `list`
tightening after it (recorded 2026-12-10 on Jul's word; not diffed by an
agent). The text is `RTDBS-RULES.md` at `8dbccc8`, stripped by `strip.mjs`
into `RTDBS-RULES-CONSOLE.json`. It added one node,
`devices/$deviceId/contacts`; no other rule changed. A build from
`feature/safety-tab` writes the node in the same update as every contact
change and every pairing, so against older rules both would fail as a whole
on a band-wearing account; older builds never write it.

**Why it exists.** The band sends the panic SMS over its own cellular module,
without the phone. It signs in anonymously and can read nothing outside
`devices/`, so the owner's app mirrors the contacts to the band's own tree.
The Mock Sender plays the band until the firmware does
([mock-sender-and-receiver.md](mock-sender-and-receiver.md)).

**Shape** (`BandContactsCopy`, written whole, never a child at a time):

```
devices/{band}/contacts
  updatedAt:  server timestamp
  wearerName: "Ana"                     first name only; absent when unknown
  list:                                 absent when nobody is texted
    "0": { name: "Mama", phone: "+639171234567" }
    "1": { ... }
    "2": { ... }
```

The list holds the first three contacts, in the order they were added, whose
number is a Philippine mobile and whose name is usable, skipping a repeated
number. Contacts that do not fit stay in `users/{uid}/emergency_contacts`,
never deleted, and the Safety tab says why each one is not texted.

| | Rule |
|---|---|
| `.read` | `auth.uid === $deviceId` (the band) or the band's `ownerUid`. **No `deviceViewers` branch**: guardians cannot read it, and no other band can. |
| `.write` | A non-anonymous account whose uid is `newData.parent().child('ownerUid')`. `newData`, not `root`, so the claim that writes `ownerUid` may write the first copy in the same commit; `ownerUid` is write-once, so the two agree on every later write. The band is anonymous, so it can never write it. The owner may delete it at any time, which is all Delete account needs: **no deletion-marker rule** (unlike `latest` and `history`, which the band writes). |
| `.validate` | `updatedAt === now` (required); `wearerName` a string of 1-40; `list` an object when present (`newData.hasChildren()`, 2026-12-09: a string or a number has no children, so without it no `$index` check would run); `list/$index` with `$index` matching `^[0-2]$` and `{ name, phone }` only, `name` a string of 1-100, `phone` matching `^\+(639[0-9]{9})$`; `$other: false` at both levels. |

- **At most three, enforced by the rules.** They cannot count children, so
  the list has fixed keys `0`, `1` and `2` and nothing else: a fourth entry,
  a push-id key or `"01"` is refused.
- **One branch per country.** The phone pattern is a group with one
  alternative per country, in step with `SafetyContactRules.PhoneCountry`;
  adding a country is one alternative here and one entry there, in the same
  commit. `users/$uid/emergency_contacts`' own phone rule is unchanged (it
  still accepts any E.164 number), so a contact stored from abroad before the
  Safety tab can still be rewritten as it is; it just never reaches the band.
- **An empty list is still a list.** The copy is always written with its
  `updatedAt`, so a band can tell "the owner removed everyone" (present, no
  `list`) from "never synced" (absent).
- **The parent is unchanged, and checked** (2026-12-09).
  `devices/$deviceId` has only its id-format `.validate` and no
  `$other: false`, so a `contacts` child is not refused by it; the id rule
  still applies to it (case "contacts under an id the device rule refuses").
- **Concurrent edits: last write wins (documented limitation, accepted
  2026-12-09).** Each change reads the list, applies itself and rewrites both
  copies whole. Two phones editing the same account at the same moment end
  with the second write's list: one edit can be lost, but the two copies
  always match each other and the band never holds a fourth entry. A
  revision check in the rule was considered and left out.
- **`wearerName` can go stale.** It is copied from `users/{uid}/name` on each
  contact change and each pairing, not when the name changes.

**Emulator cases** (`tools/rules-tests/test.mjs`, "contacts: the band's
copy", plus additions to the claim, re-pair and Delete account sections).
**311 of 311 passed on 2026-12-09** (253 before; 58 new); **316 of 316**
after the `list` tightening the same day (string, number and `true` lists
refused, an object list and no list allowed). Both are published (above). They cover:

- Reads: the owner and the band allowed; another band, an unpaired anonymous
  account, another wearer, a stranger, an unsigned client and a guardian of
  the band (through a Circle) refused; the band still cannot read
  `devices/{its id}` as a whole, its owner's profile or private contacts.
- Writes: the owner writes three, an empty list, and no `wearerName`; a
  copy on an unclaimed band without the claim is refused, and the claim
  with its copy in one write is allowed (both wearers); another wearer, a
  stranger, a guardian, the band itself (whole node or one phone), another
  anonymous account and an unsigned client refused.
- Shape: a fourth entry (whole node, or added alone), keys `01` and a push
  id, a phone as typed (`09...`), without `+`, from abroad, a PH landline,
  one digit short, or a number, an entry without a phone, an empty and a
  101-character name, an entry with a relationship, a 41-character, empty
  or numeric `wearerName`, an extra field, no `updatedAt` and a
  client-supplied `updatedAt` are refused; a 100-character name is allowed.
- The app's update: both copies in one write allowed; both copies with a
  bad band copy refused, and afterwards **neither** copy changed.
- Re-pair: the claim of a new band that writes the new copy and removes the
  old one is allowed, the old copy is gone, the new band reads its copy and
  the old band cannot; the owner may remove an old band's copy on its own
  (a re-pair's Retry); another account may not.
- Delete account: a guardian cannot delete the copy; the wipe in the app's
  shape (`latest`, `history`, `contacts`, the band link) is allowed twice,
  and afterwards only `ownerUid` is left under the band.

---

## 13. One Circle per band (`feature/single-circle`, 2026-12-10): published

**Status:** in `RTDBS-RULES.md` and the regenerated `RTDBS-RULES-CONSOLE.json`,
run against the emulator (**335 of 335**, against 316 before), **published
by James with §14 and §15, confirmed 2026-12-10** (on his word; not diffed). The ruleset before it is
[`rules-archive/RTDBS-RULES-CONSOLE.pre-single-circle.json`](rules-archive/RTDBS-RULES-CONSOLE.pre-single-circle.json)
(the published text of `8dbccc8`), for rollback.

### 13.1 What changed

| Where | Before | Now |
|---|---|---|
| `circles/$circleId` `.write` (create) | any id; `bandId` a band the creator owns (`root`) | `$circleId === bandId`, the band owned by the creator in **`newData`** (so the claim and the Circle land in one write), only while absent, never by an anonymous account. A second Circle for a band is therefore impossible. |
| `circles/$circleId` `.read` | members | members, **or the band's owner** (so the app can read "absent" for its own band) |
| `circles/$circleId` `.validate` | requires `name` | no `name`; `$other: false` at circle level (no name, nothing unlisted) |
| `name` | owner renames, 1-60 characters | gone (refused by `$other`) |
| `bandId` | owner re-points it at a band it owns | no `.write`; must equal `$circleId`. Re-pairing deletes the old Circle and creates the new band's. |
| `invites/$code` `.validate` | | also `circleId === bandId` |

Unchanged: joining, leaving, removal, `memberCount` and its cap, `userCircles`,
`deviceViewers` (the grant keeps its shape, `deviceViewers/{band}/{uid}/{band}`
now), `incidentStatus`, `users/`, `devices/`.

### 13.2 Emulator cases that changed, and why

- **Every Circle id** (`c1`, `c3`) became its band's (`bandW0001`, `bandW0002`)
  in every later section: a mechanical rename, same expectation.
- **Claiming:** W2's claim now creates its Circle in the same write (allowed);
  new: the claim with a Circle under another id (refused), **the Home gate's
  create racing that claim** (refused) and a check that the claim's Circle is
  untouched. W2's separate "creates C3" case (anonymous section) went.
- **Creating a Circle:** rewritten for one per band. New: the owner reads its
  absent Circle (allowed), another wearer and a stranger cannot; a push id, a
  Circle naming another band, a name, the band itself creating it, a second
  create and an overwrite are refused. The guardian, W2's band, extra member
  and wrong-owner refusals are kept.
- **Invites:** new: `circleId` not equal to `bandId` (refused).
- **Joining:** "W renames C1" was allowed, now refused; new: the owner changes
  `bandId`, the owner adds an unknown field (refused).
- **"A guardian in two Circles of the same wearer"** became **"one Circle per
  band"**: W's second Circle for the same band is refused; the C2 invite, join
  and leave went; G joining C1 again and the two contacts refusals stay.
- **"A wearer moves to a new band"** became the re-pair: moving C1 onto the new
  band (the old model) is refused, a new Circle carrying the old guardians is
  refused, and the app's one write (claim, copy moved, old Circle deleted with
  its lists, grants and invite, new Circle created) is allowed; then the old
  Circle and grants are gone, G reads neither band nor the new Circle, W reads
  it. The contacts-copy cases stay.
- **"The owner deletes a Circle":** W2 and G cannot delete W's Circle, W can,
  and afterwards W reads it as absent again.

### 13.3 Publishing: order, and what older builds lose

Other builds on the team use the same project. **Order:**

1. Publish the stripped `RTDBS-RULES.md` (= `RTDBS-RULES-CONSOLE.json`). From
   then on no build can make a push-id Circle.
2. In the Console, delete, in this order: **`deviceViewers`** (cuts every
   guardian's access first), **`invites`**, **`circles`**, **`userCircles`**.
   Leave `incidentStatus`, `devices/` and `users/` alone.
3. Install the new build. Each wearer's Home gate creates their band's Circle
   on the next open; guardians join again with a new code.

**What stops working in builds older than `feature/single-circle`:**

- **Creating a Circle** (onboarding's create step, Track's New Circle): refused.
- **Renaming a Circle:** refused.
- **Pairing a band, for a wearer who owns a Circle:** the old pairing write
  re-points the Circle's `bandId`, which is refused, so the **whole pairing
  fails**. A wearer with no Circle can still pair; the Circle then comes from
  the new build's Home gate.
- Still works: joining with a code, leaving, removal, invites (for a Circle
  made by the new build), deleting a Circle, Delete account. An old build
  shows a Circle with **no name** (blank) on Track and Manage Circle.

## 14. Phone numbers and primary guardians (`feature/single-circle`, Batch B, 2026-12-10): published

**Status:** in `RTDBS-RULES.md` and the regenerated `RTDBS-RULES-CONSOLE.json`,
run against the emulator (**388 of 388**, against 335 for §13), **published
by James, confirmed 2026-12-10**. Additive to §13: nothing in §13's text changes except the member
removal rule, which gains two checks. Publish it after §13 (or with it); it
needs no data deleted.

### 14.1 What changed

| Where | Now |
|---|---|
| `users/$uid/phone` | `.validate`: a string matching `^\+639[0-9]{9}$` (the Safety tab's stored form). Unverified: what the person typed. Written by the account like the rest of `users/$uid`. |
| `circlePhones/$circleId/$uid` (new node) | A guardian's number shared with the wearer only. **Not** under `circles/`, because members read the whole Circle node and a read grant cannot be taken back lower down. Read: the Circle's owner (whole node) and the guardian (own entry). Write: the guardian, while it is a **guardian** member in the same write or already (so a join can carry it); delete: the guardian or the owner; the owner may delete the whole node (with the Circle). Same `.validate` as `phone`. |
| `circles/$circleId/primaryGuardians/$slot` (new) | Slots `0`, `1`, `2`, each a uid whose member role is `guardian`, no two alike: the cap of three is the structure. Written by the owner; a guardian may delete the slot that names it. Members read them with the Circle, which is how a guardian's phone learns its tier. |
| `circles/$circleId/members/$uid` `.write` (leave or remove branch) | Also requires, in the same write, that no slot names `$uid` and that `circlePhones/$circleId/$uid` is gone, like the `deviceViewers` check. A removed guardian keeps neither. Deleting the whole Circle is still the owner's write at `circles/$circleId`, which is not held to this. |

Unchanged: everything else in §13.

### 14.2 New emulator cases (53)

- **`users/$uid/phone`** (7): the stored form allowed; the typed form, a
  non-PH number, a number type, another account's phone and an anonymous
  account refused; removing one's own allowed.
- **`circlePhones`** (18, one of them the owner making the code for the join): a guardian shares, changes (with `users/…/phone`
  in one write) and removes its number; the typed form, another guardian's
  copy, a non-member, the wearer's own copy and the owner writing a guardian's
  copy refused; the owner reads the node, a guardian, another guardian and a
  stranger cannot; a guardian reads its own entry; a copy before joining is
  refused alone and allowed in the join's write.
- **`primaryGuardians`** (16): the owner sets slots, one at a time and two in
  one write, and swaps two in one write; a guardian setting any slot, itself
  included, the same guardian in two slots, a fourth slot, the wearer, a
  non-member, a non-string and a stranger's delete refused; a guardian drops
  its own slot but not another's, and cannot take it back.
- **Leaving and removal** (9): the owner's removal leaving the slot or the
  number refused, with both allowed; a guardian leaving with its number kept
  refused, with it removed allowed; a primary leaving with its slot kept
  refused, with it cleared allowed; a removed guardian cannot read the
  numbers; only the remaining guardian's number is left.
- **Deleting the Circle** (3): a guardian cannot delete the numbers node; the
  owner's deletion write (now with `circlePhones/{c}`) is allowed and leaves
  no number.

### 14.3 What older builds lose

Nothing they had: no earlier build writes `phone` in a form the rule refuses
(only the dormant `finalizeSignUp` wrote it), and none writes
`primaryGuardians` or `circlePhones`. **But a build without Batch B cannot
remove a primary guardian or a guardian who shared a number, and such a
guardian on that build cannot leave**: its write lacks the slot and the copy,
so it is refused whole. That only matters once someone on a Batch B build has
set a slot or shared a number.

## 15. Acknowledgements (`feature/single-circle`, Batch C1, 2026-12-10): published

**Status:** in `RTDBS-RULES.md` and the regenerated `RTDBS-RULES-CONSOLE.json`,
run against the emulator (**426 of 426**, against 388 for §14), **published
by James, confirmed 2026-12-10**: the live text is the stripped file of
`5e855ac`. Additive to §14: one new node and one optional child of
`incidentStatus`; no existing line changes. Publish it after §14 (or with
it); it needs no data deleted.

### 15.1 What changed

| Where | Now |
|---|---|
| `incidentAcks/$deviceId/$sequenceId/$uid` (new node) | `{ at }`, a guardian's Acknowledge ("I'm on it") of one panic. Read like `incidentStatus`: the band's owner and the accounts with a `deviceViewers` entry for it. Written only by the guardian it names (`auth.uid === $uid`), never anonymous, while that guardian holds a `deviceViewers` entry for the band (so never the wearer, a stranger or the band itself), and only when `devices/$deviceId/history/$sequenceId` has `type` `PANIC`. `at` is a number no later than `now` (the app writes the server timestamp), nothing else is allowed, and the sequence key is digits. Deleted by that guardian or by the band's owner, **entry by entry**: there is no write on the panic or band level. |

**What rules cannot do here.** They cannot list a guardian's entries, so
nothing forces a guardian's acknowledgements to go when it leaves or is
removed, the way §14 forces its slot and phone copy. The app clears them
**best effort, after** the leave or removal (and so after a guardian's
Delete account, which leaves through the same call): it reads the band's
acknowledgements first (at most 3 s), then sends the deletes without waiting
on them, so a slow or refused read can never block the leave or removal.
The wearer's panic records wipe and Delete account clear every entry (added
only when they could be read, so an older ruleset cannot stop Delete
account). A removed
guardian's stale entry, if one were left, is readable by nobody it was not
already readable by, and its name is not in it.

| `incidentStatus/$deviceId/$sequenceId/by` (new, optional) | The writer's own uid (`newData.val() === auth.uid`). Optional, so a status from an older build still saves without it. Who may write a status does not change: the owner and any viewer, any of the three values. |

Unchanged: everything else in §14.

### 15.2 New emulator cases (32)

- **Writing** (15): a primary and a supporting guardian acknowledge a panic,
  and a guardian acknowledges again; refused: for another guardian, a
  check-in, a sequence the history does not hold, a key that is not a number,
  the wearer, a stranger, the band, a guardian of another band, a bare value,
  a time in the future, a time that is not a number, an extra field.
- **Reading** (4): a guardian and the wearer read the band's
  acknowledgements; a stranger and the band cannot.
- **Deleting** (4): a guardian cannot delete another's entry or a panic's
  entries whole; it can take its own back, and acknowledge again.
- **Leaving, removal and the wipe** (9): a guardian leaves with its entry in
  the same write, then can neither acknowledge nor read; the owner removes a
  guardian with its entry; a guardian cannot delete the band's
  acknowledgements whole; the owner wipes statuses and acknowledgements
  entry by entry, and none is left.

- **`incidentStatus/…/by`** (6): the wearer's Resolved and a guardian's
  Acknowledged in their own names allowed; a guardian writing in the
  wearer's name, a `by` that is not a string, and a stranger in its own name
  refused; a status with no `by` (an older build) still saves.

### 15.3 Who set Resolved (decided 2026-12-10)

Before this, `incidentStatus/{band}/{seq}` held `{ status, updatedAt }` only,
so a phone could not tell a Resolved that should end the alarm from one that
should not. Now the app writes `by` on every status, and a RESOLVED ends the
panic alarm only when `by` is the band's owner or a uid in the Circle's
primary slots **when the alarm is decided** (not when the status was
written). A status with no `by` never ends the alarm; Acknowledge, opening
the incident and the 30-minute limit still do. The rules leave who may write
a status as it was; the app hides Resolved from supporting guardians
(UI only), so they cannot show "Resolved" while the alarm still rings.

### 15.4 What older builds lose

Nothing: no earlier build reads or writes `incidentAcks`.

## 16. The `type` index on history (`feature/track-always-pin`, 2026-12-11): published

Published from the Console and confirmed on 2026-12-11 (not diffed by an
agent), after the Phase 1 device test.

The alert screens stopped counting tracking updates against their window
(`AlertRepository.observeAlerts`, `AlertWindow`): one live
`orderByChild("type").equalTo(T).limitToLast(100)` per shown type (PANIC,
CHECKIN, LOW_BATTERY), merged on the phone. A band tracking every 5 s
pushed a panic out of the old 100-entry raw window in about 8 minutes.

### 16.1 What changed

One line, in `devices/$deviceId/history`:

```diff
         "history": {
+          ".indexOn": "type",
           ".read": "auth != null && (auth.uid === $deviceId || ...)",
```

An index grants and refuses nothing: who may read and write `history` is
unchanged. **Until it is published the app still works**: the Android SDK
answers an unindexed `orderByChild` by downloading the whole history and
filtering on the phone, with a warning in Logcat. Correct, just heavier.
The REST API is stricter and refuses the query (HTTP 400), which is what
the emulator cases rely on to prove the index is there. Nothing but the app
makes these reads; the band and the Mock Sender never query history by type.

The located lookup (`observeLatestLocated`, `LatestLocatedFinder`) pages
history backward with `orderByKey().endAt(...).limitToLast(25)`, which, like
the Incident view's `startAt`, needs no index.

### 16.2 New emulator cases (8)

On `bandIX0001` (owner W, guardian G), 300 entries with panics at 9, 10 and
100, a check-in at 152, a low-battery alert at 261 and tracking updates
everywhere else: the owner and a guardian read by type, a stranger is
refused; the three typed reads hold exactly the five alerts; the old raw
window of 100 holds none of the panics (the bug); `limitToLast(2)` on the
panics returns 10 and 100 (equal values ordered by key, numerically); a
backward page `endAt("99").limitToLast(25)` holds 75 to 99, and a stranger
is refused it. **434 of 434** on 2026-12-11. A control run with the index
removed fails exactly the four typed-read cases (HTTP 400).

### 16.3 What older builds lose

Nothing: older builds never query history by type.

## 17. Display names (`feature/display-name`, 2026-12-12): published

**Published by James from the Console and confirmed on 2026-12-12** (the
stripped file of this branch; not diffed by an agent), after a save on
phone A was refused without it. Before it was published, a
member record with a `displayName` child is refused by
`members/$uid/$other: { ".validate": false }`, so on such a build:
saving a display name fails ("Your display name couldn't be saved.") for
any account in a Circle; and an account whose `users/{uid}/displayName` is
already set (possible only for one in no Circle) would have its next join,
pairing or Circle creation refused, and the Home gate's membership refresh
for each Circle would fail quietly. Nothing is lost; it all works once the
rules are published.

### 17.1 What changed

Two rules, the same text, no `.read` or `.write` change:

```diff
       "$uid": {
         ...
         "phone": { ... },
+        "displayName": {
+          ".validate": "newData.isString() && newData.val().length >= 1 && newData.val().length <= 20 && !newData.val().beginsWith(' ') && !newData.val().endsWith(' ') && !newData.val().contains('\\n') && !newData.val().contains('\\r') && !newData.val().contains('\\t')"
+        },
```

and the same `displayName` rule in `circles/$circleId/members/$uid`, beside
`name` and `photoUrl`, above `$other`. Who may write a member record is
unchanged: a member writes its own (the role unchanged), so only the
member can set or clear its copy. `users/$uid` had no `$other`, so the
private value would have been accepted unvalidated; the rule caps it like
the copy.

The length is the app's `DisplayNameWritePlan.MAX_LENGTH` (20). The rules
regex has no `\S`, and a `\n` inside a character class is not a line
break, and `.` matches one; `contains('\n')` with the escape does work
(an emulator case proves it).

### 17.2 New emulator cases (27)

On a fresh `circles/bandD0001` (wearer D, guardian G): own value, 20
characters, 21 refused, accents and an emoji, ten surrogate-pair emoji
(20 as the app counts), empty, a space at either end, two lines and a
number refused, someone else's and an anonymous account's refused, removal;
the member's own copy, the app's one-write save (private value and copy),
the wearer's own, the Home gate's refresh (photo and display name in one
write), each other's copy refused both ways, a stranger's refused, a copy
too long or ending in a space refused, each side reads the other's copy in
the Circle, a guardian cannot read the wearer's private value, removing
every copy, and the member record intact after. **461 of 461** on
2026-12-12.

### 17.3 What older builds lose

Nothing: they never write `displayName`, and they ignore it when reading.

## 18. The live incident page (`feature/web-share`, 2026-12-12)

**Published by James from the Console and confirmed on 2026-12-12** (the
stripped file of this branch; not diffed by an agent). Until it is published, the
token write is refused (quietly: pairing, the Home gate and Delete account
carry on, and the Safety tab's card says it couldn't load the link), the
band cannot write its share, and the page reads nothing. Nothing else
changes. The contract is [web-share.md](web-share.md).

### 18.1 What changed

Two additions, nothing else touched:

```jsonc
// devices/$deviceId: a new child, beside contacts
"shareToken": {
  ".read":  "auth != null && (auth.uid === $deviceId || root.child('devices').child($deviceId).child('ownerUid').val() === auth.uid)",
  ".write": "auth != null && auth.token.firebase.sign_in_provider !== 'anonymous' && newData.parent().child('ownerUid').val() === auth.uid && (!data.exists() || (!newData.exists() && root.child('users').child(auth.uid).child('deletion_pending').val() === true))",
  ".validate": "newData.isString() && newData.val().matches(/^[A-Za-z0-9_-]{22}$/)"
}

// top level: no .read or .write on "shares", so tokens cannot be listed
"shares": {
  "$token": {
    ".read":  "data.child('updatedAt').val() > now - 7200000",
    ".write": "auth != null && auth.token.firebase.sign_in_provider === 'anonymous' && root.child('devices').child(auth.uid).child('shareToken').val() === $token",
    ".validate": "$token.matches(/^[A-Za-z0-9_-]{22}$/) && newData.hasChildren(['schemaVersion','status','startedAt','updatedAt']) && (newData.child('status').val() === 'ACTIVE' || !(newData.hasChild('lat') || newData.hasChild('lng') || newData.hasChild('accuracyMeters') || newData.hasChild('locatedAt') || newData.hasChild('trail')))",
    // schemaVersion '1.0'; status ACTIVE | ENDED; name 1-40; startedAt, endedAt,
    // locatedAt <= now; updatedAt === now; lat, lng in range; accuracyMeters
    // 0-100000; battery 0-100; sequenceId >= 0; trail/$i: slot 0-59 with
    // {lat, lng, t}, nothing else; $other refused (the whole text is in RTDBS-RULES.md)
  }
}
```

- **`shareToken` is checked from `newData.parent()`**, so a pairing write
  that sets `ownerUid` and the token together would pass (a case proves
  it). The app does not do that: it writes the token **on its own** after
  the claim, so this ruleset not being published can never fail a pairing.
  The same goes for Delete account: the token's deletion is its own write,
  before the band wipe.
- **Write-once** (`!data.exists()`): the app reads first, writes only when
  absent, and reads again on a refusal (another phone of the account won
  the race). No transaction, because a transaction's no-op commit rewrites
  the value, which write-once refuses.
- **The read is public but time-limited by the server.** An absent node and
  one last written over 2 hours ago both answer 401, so the page cannot tell
  an expired token from an unknown one, and neither can anyone else.
- **Only the band writes the share**, as itself (anonymous, its uid the band
  id), and only under the token its own `devices/{uid}/shareToken` holds.
  The owner's account cannot write or delete it: the rules cannot map a
  token back to its band without a reverse index, which was decided against
  ([web-share.md](web-share.md) §11).
- **`updatedAt === now`** makes the band write the server's time
  (`{".sv":"timestamp"}`), which is what makes the 2-hour expiry hold
  whatever the band's clock says.
- **The `$token`-level `.validate` runs on partial PATCHes too**, against
  the merged node, so an ENDED share can never be left holding a position,
  and a PATCH into a share that does not exist is refused (it has no
  `startedAt`).

### 18.2 Two behaviours proved before relying on them

Both on the Database Emulator, through the REST API the band uses:

1. **`{".sv":"timestamp"}` resolves inside a multi-path PATCH** and passes
   `updatedAt === now`. (Without it, every tracking update would have to be
   a full PUT, with the band holding the trail.)
2. **The `$token`-level `.validate` runs on a partial PATCH.** Refused:
   ENDED by PATCH while the position stays (2a); a position PATCHed into an
   ENDED share (2b); a trail point PATCHed into an ENDED share (2c).

### 18.3 New emulator cases (55)

- **The token (14):** wrong length and a character outside base64url
  refused; the band and a stranger refused; the owner writes it; the owner's
  overwrite and its deletion without the marker refused; the band and the
  owner read it, a guardian, another band and unsigned do not; the pairing
  write with `ownerUid` and the token in one commit; the token from such a
  write is write-once too.
- **The share (39):** unsigned, the owner's account, another band and the
  band under another token refused; a stale `updatedAt`, a future
  `startedAt`, an unknown status, a field outside the contract (`deviceId`),
  a 41-character name, a latitude out of range, a battery over 100, trail
  slot 60, a trail point with an extra field, a missing `startedAt`, an
  ENDED share with a position and a key that is not a token, all refused;
  the band's start (PUT, server times); an unsigned read; nobody can list
  `shares` (unsigned or the band); an unknown token reads as a refusal; the
  tracking PATCH with server times (proof 1) keeping the rest; a stale or
  out-of-ring PATCH refused; a report with no fix; the stream delivers the
  PATCH to an unsigned reader; proofs 2a, 2b, 2c; the end; the next panic's
  PUT over an ended share; over 2 hours refused, just under read; the band
  deletes its share; a deleted share reads as a refusal.
- **Delete account (2):** with the marker the owner removes the token, and
  the band can no longer write its share.

**516 of 516** on 2026-12-12.

### 18.4 What older builds lose

Nothing: they never read or write either path. A build of this branch
against a Console without §18 loses only the link: the card shows "Couldn't
load your tracking link." and the band sends the text without it.
