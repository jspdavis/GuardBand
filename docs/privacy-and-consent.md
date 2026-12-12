# Privacy and consent

The Privacy Notice, the delete-account page, the consent version log, and the
rules that keep them in step with the app.

| | |
|---|---|
| **Branch** | `feature/safety-tab` (notice 1.6), first written on `feature/trust-gaps` |
| **Status** | **Both pages published without a DRAFT banner** on 2026-10-24 (notice 1.2), at the team's decision and without the adviser review — see §1. **Notice 1.5** (Circles and roles) deployed 2026-12-07 and is the live text. **Notice 1.6** (the Safety tab: the band's copy of the contacts) written 2026-12-10 on `feature/safety-tab`, **not deployed and not shipped to anyone**: each changed passage carries a `REVIEW 1.6 (Jul)` comment in the page source. The single-circle work amends 1.6 before it is deployed; Jul deploys Hosting. **Notice 1.9** (the live incident page; 1.6 to 1.8 with it) **deployed 2026-12-12 by James and is the live text.** |
| **Consent version** | `1.8` (`UserProfileRepository.CONSENT_VERSION`; `ConsentGate.MINIMUM_VERSION` is `1.6`) |
| **Notice** | [`../hosting/public/privacy/index.html`](../hosting/public/privacy/index.html) → `https://guardband-aae65.web.app/privacy` |
| **Delete page** | [`../hosting/public/delete-account/index.html`](../hosting/public/delete-account/index.html) → `https://guardband-aae65.web.app/delete-account` |
| **URLs built by** | [`utils/HostedPages.kt`](../app/src/main/java/com/example/guardband/utils/HostedPages.kt), from constants in [`../app/build.gradle.kts`](../app/build.gradle.kts) |
| **Related** | [`../RTDBS-RULES.md`](../RTDBS-RULES.md), [`auth.md`](auth.md), [`../CLAUDE.md`](../CLAUDE.md) |

---

## 1. What needs a human

**Everything here is done.** The pages are live, final (notice 1.2) and
carry no DRAFT banner. Each future change to what the app collects or who
receives it changes the notice and bumps the version in the same commit (§2).

| # | Step | Status |
|---|---|---|
| 1 | **Fill the placeholders.** `REPLACE_WITH_RESPONSIBLE_PARTY` and `REPLACE_WITH_CONTACT_EMAIL` appear in both pages. Then resolve every `DECISION: Jul` — the list is in §4. | **Done** 2026-10-11 |
| 2 | **Have the notice reviewed** by the project adviser or the university's data privacy contact, then remove the `DRAFT, pending review` banner from both pages. **This text describes how real people's data is handled, including third parties who never signed up. It was drafted by an AI from the code and must not be treated as final because of that.** | **Done differently** 2026-10-24: the team chose to publish without the adviser review (the adviser is unavailable). Every claim was re-checked against the code that day, the banners were removed and Hosting redeployed as notice 1.2. |
| 3 | **Deploy Hosting:** `firebase deploy --only hosting` from `hosting/`. Then open `/privacy` and `/delete-account`, and confirm `/.well-known/assetlinks.json` still returns JSON — §5 explains why that last one is the one to check. | **Done** 2026-10-11 |
| 4 | **Back up, then delete the legacy nodes** in the Console: `password_resets`, `phone_index`, `email_index`. **Export the JSON first.** Removing a rule does not remove stored data; it makes it unreachable instead. The grep that justifies this is in §3. **Only after step 5 is published.** | **Done** 2026-10-11 |
| 5 | **Deploy the Security Rules.** The live rules were merged with `RTDBS-RULES.md` (how is recorded at the top of that file), tested against the local emulator, and published. | **Done** 2026-10-11 |
| 6 | **Manual app test** — §6. | Consent, forgot password and Delete account **passed** 2026-10-11. Alert, Track and mock sender handed to a teammate. |

---

## 2. Consent version log

Bump `UserProfileRepository.CONSENT_VERSION` whenever the consent statement
changes what is being agreed to, and add a row here in the same commit. **The
notice page's own displayed version must equal it** — the point of storing a
version with somebody's consent is being able to say which words they agreed
to, which fails if the number cannot be matched to a document.

| Version | Date | What changed |
|---|---|---|
| `1.0` | before this pass | The original statement: agree to the Privacy Notice, confirm 18-or-older or guardian's permission, confirm the wearer knows and agrees to be tracked. **"Privacy Notice" was plain text — there was no notice to read**, which is what this pass fixes. |
| `1.1` | 2026-10-11 | Wording changed from "I agree to the Privacy Notice" to **"I have read the Privacy Notice and agree to it"**, and the notice became a real, reachable document at `/privacy`. The claim being made is materially different: under 1.0 the user could not have read it. |
| `1.2` | 2026-10-24 | The statement is unchanged; **the notice it points to changed**, and was published without its DRAFT banner. New recipients: **MapTiler** (map tiles, replacing OpenStreetMap; sees the IP and the area viewed), **Google's place-name service** (each shown alert's position, rounded to about 11 m), **Google's image servers** (the profile picture on Profile and the map marker). Also: the opt-in alert notifications, email verification, the Emergency mark on contacts, what the phone stores (picture cache, display setting), the Delete account path (now via Account information) and the deletion marker it leaves, and the consent gate. |
| `1.3` | 2026-10-27 | The statement is unchanged; **the notice it points to changed.** The **Google Maps** row came out of the sharing table: Track's round button no longer hands the band's coordinates to a maps app, it re-centres the map on them instead. Nothing new is collected and no one new receives anything; one recipient is gone. |
| `1.4` | 2026-11-18 | The statement is unchanged; **the notice it points to changed.** New: **claiming your band** (My band) links a band's reports to the account (`users/{uid}/bands`); **connected accounts** (invite codes holding the account's uid and times, readable by any signed-in account with the code; watcher links under both uids); a new recipient, **watchers**, who see the name and the band's alerts, and whom the rules also let read the email, contacts and consent record; **panic statuses**, stored in the open `devices/` area and changeable by anyone; the open-area card rewritten (reads open, only a band writes its own id, the rules do not check the invite code); two **on-phone** settings (map style, the chosen band); invite codes not deleted on expiry; Delete account now removes the band link but **not** watcher links or invite codes. Fixed: "Profile tab" became the Device tab. Connected accounts shipped on 2026-11-10 (`5f0b254`) without a notice change; this version covers them. |
| `1.5` | 2026-12-06 | The statement is unchanged; **the notice it points to changed** (`feature/circles-roles`; Hosting deployed 2026-12-07, so 1.5 is live ahead of the branch's rules). New: the **role** (wearer or guardian); **pairing** makes the account the band's owner (first account wins, no proof yet); **Circles** replace connected accounts: name, band, owner, count, and per member their **name, Google photo link**, role, join time and the invite code used; **invite codes** of 8 characters for 24 hours, cancelled by a new code or a removal, readable by any signed-in account with the code; guardians see the wearer's band and can change panic statuses. The **photo link is stored** (it was not, under 1.4's wording). Watchers, their wider read (email, contacts, consent) and the open `devices/` area are gone: band reports are readable by the band, its owner and its Circle's guardians, and the account's own record by the account only. Contacts are no longer a required step. On the phone: the chosen Circle and a waiting invite link. Delete account removes the account's Circles (owned ones deleted, others left), its band's panic statuses and read grants, **the band's reports (`latest`, `history`, location history included)** and the band link; it leaves the band's write-once owner record, so the band needs a new identity to be paired again, and anything a still-running band sends afterwards. The notice's retention section says band reports are kept until the wearer deletes their account. The notice, `/delete-account` and the in-app dialog say so; the earlier promise that the team deletes reports from the Console on request is gone. **Alert notifications** also watch each guarded Circle's band and name the Circle in the private text (never a person or a place). **Re-consent:** an account whose record is older than 1.5 is asked to agree again, once, before onboarding or the tabs (the first version to do so). Also corrected: the notice still described **password sign-in** (the password row, verification and reset emails, initials for password accounts), removed from the app on 2026-12-05; it now says sign-in is Google only and that a password from an account made before then is held by Firebase Authentication, never the app's database. |
| `1.6` | 2026-12-10 | **The consent screen's contacts line changed** ("GuardBand does not read your phone's contact list. If you choose Pick from contacts, only the one name and number you tap are copied into the app."), and **the notice it points to changed** (`feature/safety-tab`; not deployed). New: **the band's copy** of the contacts (`devices/{band}/contacts`): up to three names and Philippine mobile numbers and the wearer's **first name**, readable by the band and its owner only, written by the owner, removed on re-pair and by Delete account; a **new row** in the sharing table for it; the security card no longer says the contacts are readable by the account alone. **Pick from contacts** (the system picker: one name and number copied, the contact list never read). **Removed:** the contact's relationship field and the Emergency mark, both gone from the app. At most **three** contacts. The emergency-contacts row says what the band's text holds (first name, a Google Maps link or "no GPS fix"). Delete account's list (notice and `/delete-account`) names the band's copy. **Re-consent:** `MINIMUM_VERSION` is 1.6, so every account agrees again, once, because the contacts now leave the account's own record. The single-circle work amends this version (phone number, primary guardians, acknowledgements) before it ships; it does not bump again. |
| `1.7` | 2026-12-11 | The statement is unchanged; **the notice it points to changed** (`feature/track-always-pin`; not deployed). **The last known position stays on the map:** the Track tab shows the band at its newest report with a location, however long ago, and keeps it there after the band goes quiet, faded with "Last seen" after 30 minutes. It says that the band reports only on events (panic, check-in, low battery, 30 minutes of tracking after a panic), so this is where the wearer last signalled and not where they are now. "What members see" now says guardians see the **last known location, even long after the band has gone quiet**. Before this the map showed the band only during a panic or tracking session (2026-12-07). Nothing new is collected or sent to anyone new. **No re-consent:** `MINIMUM_VERSION` stays 1.6 (decided 2026-12-11). |
| `1.8` | 2026-12-12 | The statement is unchanged; **the notice it points to changed** (`feature/display-name`; deployed 2026-12-12 with 1.9). New: the **display name**, an optional nickname of up to 20 characters set on the Device tab (`users/{uid}/displayName`), with a copy in the account's member record in every Circle it is in (`circles/{c}/members/{uid}/displayName`). The other members see it in place of the name; until one is chosen they see the first name and nothing extra is stored. "What members see" now says members see each other's display name, and that the full name is still kept in the Circle but shown only to its owner. Delete account's lists (notice and `/delete-account`) name it. The band's text keeps the wearer's first name. **No re-consent:** `MINIMUM_VERSION` stays 1.6 (decided 2026-12-12). |
| `1.9` | 2026-12-12 | The statement is unchanged; **the notice it points to changed** (`feature/web-share`; deployed 2026-12-12, the live text). New: the **live incident page**. Every band has a **tracking link** (`https://guardband-aae65.web.app/live#<token>`, a 128-bit random token the wearer's app writes once at `devices/{band}/shareToken`). During a panic the band publishes `shares/{token}`: the wearer's **first name**, the status, the start and update times, the **position**, a **path of at most 60 points** and the **battery**. **Anyone holding the link can read it with no sign-in**, for as long as it is under 2 hours old (enforced by the rules on the server's clock). The position and path are removed when the band ends the incident (a cancel, or the end of its 30 minutes of tracking). A guardian's Resolved does not end it. The band's text to the emergency contacts now carries the link as well as the Maps link. Two **new rows** in the sharing table: anyone holding the link, and **OpenStreetMap** (the page's map tiles, which see the viewer's IP and the area). The retention section covers the page's one record per band, and Delete account removing the token. **Re-consent:** `MINIMUM_VERSION` is 1.9, so every account agrees again, once (decided 2026-12-12), because the wearer's location becomes readable by people outside the app. |

**Re-consent at 1.5 (2026-12-06, `feature/circles-roles`).** Until 1.5 nobody
was re-prompted. Notice 1.5 changes what other people can see (a Circle
member's name and Google photo), so the consent gate (§8) now also fires for a
record **older than `ConsentGate.MINIMUM_VERSION`** (`"1.5"`), compared as
numbers, and an unreadable version counts as older. The account meets the same
screen once; Agree overwrites the record at `CONSENT_VERSION` with a new
server `acceptedAt` (the rules allow the owner to), and Decline signs out and
changes nothing, as before. `MINIMUM_VERSION` is separate from
`CONSENT_VERSION` on purpose: raise it only when existing accounts must agree
again, never above `CONSENT_VERSION`. A record keeps whichever version was last
agreed to; the earlier one is not kept.

---

## 3. What was removed from the rules draft, and why

Three blocks came out of `RTDBS-RULES.md`. Each was grepped against `app/src`
for its path string first:

| Node | References in `app/src` | What it was |
|---|---|---|
| `password_resets` | **0** | An abandoned typed-code password reset. It was `".read": true, ".write": true` — **world-readable and world-writable**, on the node that would have held the thing authorising a password change. See `auth.md` §5 for why that design cannot work without a server. |
| `phone_index` | **0** | `".read": true`. An MVP-era lookup. |
| `email_index` | **0** | `".read": true`. Same, and a read of it would have answered exactly the "does this email have an account?" question the app deliberately never answers. |

**The rules and the data are separate.** Deleting these rules does not delete
what is stored under those paths — it makes it unreachable. Step 4 in §1 is
export-then-delete for that reason.

---

## 4. Every `DECISION: Jul` left in the pages

| Where | Decision | Status |
|---|---|---|
| Both pages, header | Operator and contact address | **Decided 2026-10-11:** USC Evictees, BS Information Technology, University of Cebu–Banilad; julianmiguelroldan@gmail.com |
| Notice, version line | The notice's publication date | **Decided:** 11 October 2026 |
| Notice, analytics | Whether to keep Firebase Analytics | **Dropped.** The dependency is gone and the notice says the app has no analytics. Adding any back means changing the notice in the same commit. |
| Notice, "How long it is kept" | A retention period for band reports | **None yet**, and the notice says so. Revisit if a schedule is ever built. |
| Notice, "Questions" | A contact to escalate to | **None**, so the line was removed. |
| Notice, "Children" | A minimum age for the **account holder** | **18, or a guardian's permission** - the same as the consent checkbox, so no version bump. An account found to break that is deleted. |
| Delete page, "If you cannot open the app" | Whether a manual deletion process exists | **Yes.** Requests to the contact address, acted on only when sent from the account's own email, within 30 days, with a confirming reply. The deletion is done by hand in the Console: `users/{uid}` first, then the Authentication user, the same order as the app. |
| Notice, sharing table, MapTiler row (2026-10-19) | Whether a different company now receiving the IP address (MapTiler instead of OpenStreetMap) needs the notice's version and `CONSENT_VERSION` bumped | **Decided 2026-10-24: bumped.** Published in notice `1.2`. |
| Notice, sharing table, Google profile picture row (2026-10-19) | Whether showing the Google profile picture on the map, loaded from Google's image servers (which see the IP address), needs the notice's version and `CONSENT_VERSION` bumped. The Profile tab has shown the same picture since 2026-10-14 without a line in the notice. | **Decided 2026-10-24: bumped.** Published in notice `1.2`. |
| Notice, "Where it is stored, and on your phone", alert notifications paragraph (2026-10-19) | Whether the opt-in alert notifications need the notice's version and `CONSENT_VERSION` bumped. Nothing new is collected and no new company receives anything; the new things are a background connection to the same database and alert text (type, time, battery; never a location) in the phone's notification shade. | **Decided 2026-10-24:** published in notice `1.2`, which was bumped for the other rows anyway. |
| Notice 1.6, "Your emergency contacts", the sharing table's "Your band" row, the security card, the deletion lists (2026-12-10) | Whether putting a copy of the contacts and the wearer's first name on the band, readable by the band, needs re-consent rather than a quiet version bump | **Decided 2026-12-10: re-consent.** `CONSENT_VERSION` and `ConsentGate.MINIMUM_VERSION` are both `1.6`. The consent screen's contacts line changed with it. Not deployed: Jul reviews the `REVIEW 1.6` passages and deploys Hosting once the single-circle amendments are in. |
| Notice, sharing table, Google place names row (2026-10-20) | Whether sending each shown alert's position (rounded to about 11 m) to the phone's geocoder, Google's on Play-services phones, needs the notice's version and `CONSENT_VERSION` bumped. This one is a real new flow: until now the band's positions went only to Firebase (and to a maps app on Navigate). | **Decided 2026-10-24: bumped.** Published in notice `1.2`. |

**2026-10-19: the Google profile picture.** The Track map's marker now
shows the signed-in user's Google profile picture (initials for an email
account), as the Profile tab already did. It is loaded from Google's image
servers, which see the phone's IP address; it is kept only in the app's own
image cache on the phone, never written to the database or uploaded. The
notice says so since 1.2 (2026-10-24).

**2026-10-19: alert notifications.** An opt-in switch in Settings
starts a foreground service that keeps the band's history listener open and
posts new alerts as notifications ([`notifications.md`](notifications.md)).
The phone stores only the switch and the last alert number it handled. The
notice says so since 1.2 (2026-10-24).

---

## 5. How the URLs are wired

One host, two paths, declared once at the top of `app/build.gradle.kts`:

```kotlin
val hostingHost = "guardband-aae65.web.app"
val privacyPath = "/privacy"
val deleteAccountPath = "/delete-account"
```

| Consumer | Via |
|---|---|
| Consent screen, Settings row | `HostedPages.privacyNotice` / `.deleteAccount`, from `BuildConfig` |

The password-reset App Link used to share this host, at `/reset`. It now has
its own `resetLinkHost`, Firebase's default handler on `firebaseapp.com`,
because the project cannot change the Console's action URL
(`auth.md` §2). The `/reset` page is gone.

**`HostedPages.url` is forgiving about slashes** — a host that picked up a
trailing one or a path that lost its leading one both still produce a working
URL, because those are edits somebody will make in the build file and neither
should 404. `HostedPagesTest` also asserts the two real URLs, so a slip there
fails a test rather than shipping a dead link.

**Hosting serves the pages directly.** `firebase.json` sets `cleanUrls: true`
and `trailingSlash: false`, so `/privacy` and `/delete-account` are
each a 200 rather than a 301 to a trailing-slash form. Neither setting touches
`/.well-known/assetlinks.json` — `cleanUrls` only strips `.html`, and the file
is not a directory index — but **check it after every deploy anyway**, because
a 404 there breaks the password-reset App Link silently. `auth.md`
§3 has the dotfolder trap that causes it.

---

## 6. Manual test pass

Needs §1 steps 1–3 done.

1. **Sign up a new account.** The consent step shows **"Read the Privacy
   Notice"** below the checkbox. Tapping it opens the live notice in a browser.
2. Tapping the **statement text** still toggles the checkbox, and does **not**
   open the browser. (That is why the link is a separate button — §7.)
3. With TalkBack on, the checkbox and its statement still read as **one
   control**, and the link reads as a separate button after it.
4. Finish sign-up. In the Console, the new `users/{uid}/consent` shows
   **`version: "1.6"`**, `accepted: true` and a server `acceptedAt`.
5. **Settings → About → Privacy Notice** opens the same page.
6. The notice's displayed version reads **1.6**, matching step 4 (once
   Hosting carries 1.6).
7. Open `/delete-account` and follow its in-app steps exactly as written —
   Track → gear → Settings → Account information → Delete account (the
   page names this path since 2026-10-24). The wording should match what the
   app actually does.
8. An **existing** account that accepted `1.5` or earlier is asked to agree
   again, **once**; afterwards the Console shows `1.6` and a new
   `acceptedAt`.

**The consent gate (§8).** Use throwaway accounts.

9. **Console-created account.** Add an email/password user in Firebase
   Console → Authentication and sign in with it on the phone. It is
   unverified, so **Verify your email** comes first: Resend, open the link,
   return. Then **Before you continue** appears before any tab, with sign-up's
   statement and "Read the Privacy Notice". Tap **Agree**: the Console shows
   `users/{uid}/consent` with `version: "1.6"`, `accepted: true` and a server
   `acceptedAt`, and the app opens.
10. **Missing Google profile.** For a Google account, delete only
    `users/{uid}` in the Console (leave its Authentication user) and sign in
    again. The record comes back with a name and email, then the consent
    screen appears. Agree writes consent as in step 9.
11. **Decline.** On the consent screen, tap **Decline**: a message says
    consent is required, Login opens, and the Google chooser is offered again.
    Nothing appears under `consent`; the name, email and any contacts are
    unchanged. Relaunching opens Login, not the app; signing in again shows the
    consent screen again.
12. **Normal accounts.** An account with consent at `1.6` goes straight in
    with no prompt, and its `acceptedAt` does not change. One whose
    `version` you set to `"1.5"` in the Console meets the consent screen.
13. **New sign-up.** A first Google sign-in's consent step is shown once; after Welcome,
    the app opens with no second prompt.
14. **Pending deletion.** Set `users/{uid}/deletion_pending: true` on an
    account with no consent: sign-in goes to Account information to finish
    the deletion, not to the consent screen.
15. **Offline.** Sign-in itself needs a connection, so sign in first, then turn
    on airplane mode and relaunch. A spinner, then after about 10 s "We
    couldn't check your account" with **Try again**: not the consent screen
    and not the tabs. Turn the network back on and tap Try again. Also: on the
    consent screen in airplane mode, Agree shows a no-connection message with
    Try again after about 10 s, and Decline still works.
16. **Back and recents.** On the consent screen, the system Back leaves the
    app, and relaunching shows the consent screen again. Switching away and
    back from recents, and force-stopping then reopening, also land on the
    consent screen. None of them reach the tabs.

**Not testable here:** the Security Rules. There is no emulator suite in this
project, so the Rules Playground tests in
[`database-rules.md`](database-rules.md) §5 are the test suite for them. Run
all of them before publishing.

---

## 7. Decisions worth not reversing

**The consent statement stays plain text; the link is a separate button.** The
statement is the `MaterialCheckBox`'s own `android:text`, deliberately — so
tapping the words toggles the box and TalkBack reads the two as one control. A
`ClickableSpan` inside that label fights the toggle (a tap near the link either
follows it or ticks the box, depending on the pixel) and loses the single-control
reading. The link is therefore `btn_signup_consent_privacy`, directly beneath.

**The notice and the delete page are hosted, not in-app screens.** Someone who
has uninstalled GuardBand, or never had it, still needs to read what they
agreed to and find out how to get their data removed. An in-app-only notice
cannot serve either.

**Neither page runs a script.** No analytics, no fonts, no Firebase web SDK. A
page about data handling should not itself be a data-collection surface.

**The notice states only what the code does.** Where a fact is undecided it
carries a `DECISION: Jul` rather than a plausible-sounding default. A notice
that describes practices the project does not follow is worse than one with a
visible gap, and the gaps are the point of the review in §1 step 2.

**It claims no compliance with anything.** It describes practices, names no
statute, and says in its own opening that it is not a legal opinion. Nobody on
this project is in a position to assert otherwise.

**The rules' phone pattern must stay in step with `InputValidator`.** The app
normalises to E.164 **before** writing (`ContactFields.validated`), so the
`.validate` matches the *stored* form, never what was typed. The pattern is:

```
^\+(639[0-9]{9}|[0-57-9][0-9]{7,14}|6[0-24-9][0-9]{6,13})$
```

The three branches are a PH mobile, then the generic E.164 case split by first
digit — because the app refuses anything starting `+63` that is **not** a PH
mobile, and expressing that needs a negative lookahead, which RTDB's regex
does not have. It was checked against a reimplementation of
`normalizePhoneToE164` over 137 inputs: the pattern accepts exactly the 118
values the app would store and nothing it refuses. **Change one, change the
other, and re-run that check.**

---

## 8. Profiles with no consent record: closed in the app

`ProfileProvisioning.ensureProfile` writes **only `name` and `email`** when a
sign-in finds `users/{uid}` absent. So a profile **can** exist with no
`consent` subtree, by two routes:

- an account created in the Console, on its first sign-in;
- a Google account whose record went missing.

**Both are closed by an in-app consent gate (2026-10-14,
`feature/consent-gate`).** The Home host reads the record before it shows any
tab. An account with no consent record is sent to **Before you continue**,
which is sign-up's consent screen: the same statement on the same checkbox,
the same "Read the Privacy Notice" button, and Agree writes the same three
fields (`accepted: true`, a server `acceptedAt`, `version` =
`CONSENT_VERSION`) through the same code as sign-up. **Decline** signs the
user out and changes nothing: no consent is written and the account and its
data are left as they were. The next sign-in meets the screen again.

What it covers, and what it does not:

| Covered | Not covered |
|---|---|
| A **missing** record, on every way in: sign-in, Google, a restored session, a return from recents. | **Versions.** Since 1.5 a record older than `ConsentGate.MINIMUM_VERSION` meets the screen once (§2). |
| A record that **cannot be read** (offline, refused, no answer in 10 s): a Retry cover, never the consent screen and never the tabs. | **Contacts.** An account let in with consent may still have no emergency contacts (a Google first-timer who abandoned that step). |
| A pending deletion, which still wins over consent. | **Server-side enforcement.** The rules still do not require consent, and must not (below). |

**No rules change was needed.** The late write was tested in the local
Database Emulator against the stripped `RTDBS-RULES.md`: the owner may add
`consent` to an existing profile, or to a record that does not exist yet; a
stranger, an unauthenticated client, a partial record and `accepted: false`
are all refused.

**Declining has no in-app delete.** Settings is behind the gate, so a user who
declines and wants their data gone uses the hosted `/delete-account` page's
manual route, by email. The hosted pages do not describe the gate yet (a human
decision).

**The third route is closed (2026-10-14, `feature/account-safety`).** An
account whose data was deleted but whose Auth user survived a failed delete
used to have a thin record repopulated on the next sign-in. Delete account now
replaces `users/{uid}` with `{ "deletion_pending": true }` in the same write
that removes the data; `ProfileProvisioning` never re-provisions over it, and
the next sign-in is sent to finish the deletion instead. It needed **no rules
change** (checked in the local emulator). It differs from Option B below in
one respect worth knowing: the marker lives **inside** `users/{uid}`, and after
a finished deletion it stays there, a uid and one boolean with no personal data,
because no session is left that could clear it. CLAUDE.md, "Account
deletion", has the details. The table below is the original analysis.

**The original analysis, kept for the record.** Two options, neither taken at
the time (that pass was scoped to the notice and the rules):

| | Option A — leave it documented | Option B — a deletion-pending marker |
|---|---|---|
| What | Record the gap, change nothing. | Before deleting `users/{uid}`, write a marker outside it; `ProfileProvisioning` refuses to provision when the marker is present, and `finalizeSignUp` clears it. |
| Cost | A deleted-then-recreated account looks active with no consent record. | A new node, a new rule, a change to a provisioning path that two sign-in flows depend on, and a decision about what the marker means for a user who signs up again with the same email. |
| Risk | Low, and visible. | Moderate: `ProfileProvisioning` is the reason a session always has a record behind it, and a marker that fails to clear locks a legitimate user out of having a profile at all. |

**Recommendation: Option A for now, Option B when pairing lands.** The gap is
real but narrow — it needs a failed delete *and* the user giving up *and* a
later sign-in — and nothing leaks: the recreated record holds only the name and
email the session already carries. Option B touches the one path that
guarantees every session has a profile, and doing that properly wants the same
work that device pairing needs anyway. **Do not add
`users/$uid/.validate: newData.hasChildren(['consent'])` as a shortcut** — it
would fail the legitimate provisioning write and leave the user with no profile
at all. There is a note saying so at the top of `RTDBS-RULES.md`.
