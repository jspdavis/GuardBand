# The Device tab

The third tab of the Home host, in place of the Profile tab since
2026-10-27. It shows the account, the band (whether it is reporting and its
battery), the way to pair or switch a band, and the account connected to
it. Since 2026-12-12 it follows the Stitch `device` mockups (§1a). It also replaced Settings' "Device information
(Coming soon)" row, which opened this tab from 2026-10-27 until the row was
removed on 2026-10-28; the bar is the way in.

| | |
|---|---|
| **Branch** | `feature/device-tab`, merged into `mvvm-main` |
| **Code** | `ui/device/` (`DeviceFragment`, `DeviceViewModel`, `DeviceUiState`), `ui/track/BandReport.kt`, `res/layout/fragment_device.xml` |
| **Tests** | `DeviceViewModelTest` (46), `BandReportTest` (16), plus `HomeViewModelTest`, `HomeDestinationsTest`, `AlertViewModelTest` additions |
| **Related** | [home-host-and-bottom-nav.md](home-host-and-bottom-nav.md), [alert-data.md](alert-data.md), CLAUDE.md "Track and map" |

**Pairing is not part of this.** The tab shows the band the account wears,
from `BandRepository` (2026-11-02), which today gives every account the one
hard-coded band, `DeviceConstants.DEFAULT_DEVICE_ID`. `devices/` is
unchanged. Nothing here writes anything. Pairing: [device-pairing.md](device-pairing.md).

---

## 1. What the tab shows

A scrolling column, top to bottom:

| Part | Shows |
|---|---|
| **Top bar** | "Device" with the bell and the gear on one row, the Safety tab's (2026-12-12). |
| **a) Header** | Avatar (Google photo, else initials, else the person icon) in a green-tint ring, the **full** name, email. Account information in Settings still holds the rest. |
| **Band picture** (2026-10-28; 176 dp from 2026-12-12; full width × 220 dp since 2026-12-14) | A `BandViewer`: on `feat/stitch-ui` (2026-12-14) the band as a 3D model to turn, pinch and double-tap back (`ModelBandView`); where it cannot load, the turntable once rendered frames exist, until then `art_band`, the band's transparent picture (one file for both themes, the one onboarding's role step shows). Visual only. [band-viewer.md](band-viewer.md) §9. |
| **b) Band card** | The watch icon and "GuardBand". **No band worn:** "No band paired yet" and **Pair a band** (`btn_device_pair`). **A band worn:** under the name its last report, **"Last seen 5 min ago"** ("No reports yet" when it never reported, or the read's failure); a **Paired** chip; once it has reported, a strip with a dot and **"Reporting"** (green, under 180 s) or **"Not reporting"** (grey), and the battery with the alert rows' symbol, orange at 20% or below; then **Switch to a new band** (`btn_device_switch`). No map, no coordinates, no place. |
| **c) Connected account** | Sign-in method (Email and password, Google, or both); email Verified / Not verified, with a **Google** chip when Google is a provider and the email is verified; **Display name** over the name (2026-12-12, in place of the emergency contacts count), which opens its editor; **"Your phone number: ..."**, which opens its own. |
| **Pair a band / Switch to a new band** | Both open onboarding's pair step (`OnboardingMode.PAIR`), which claims a band by its id (or, on a debug build, this phone's mock band). For an account already wearing a band, that step asks before replacing it (`confirmReplaceBand`): re-pairing ends the old band's Circle. Pair a band was a row under the card until 2026-12-11; the **Connect** dialog it opened from 2026-11-10 is deleted; Circles replace it ([circles.md](circles.md)). |

### 1a. The Stitch mockups (2026-12-12)

The `device`, `device_paired`, `device_display_name_dialog` and
`device_phone_number_dialog` mockups (each light and dark) replaced the
placeholder layout. Decisions the user made that day:

- **Dropped with the mockup:** the band id, the last alert, the last known
  position and the "How the band works" card. (`LastAlert`,
  `BandCard.lastAlert`, `BandCard.position` and `DeviceViewModel.positionOf`
  went with them. `BandPosition` stays: Track's profile card uses it.) The
  how-to lines were shown nowhere else; bring them back from git if wanted.
- **The mockup's "Connected" and "Synced just now" are not used:** the strip
  says "Reporting" or "Not reporting" and the line under the name "Last
  seen ...", by `BandReport`'s rules ("Reporting", never "Online", §3).
- **The dialogs** are Stitch cards (`bg_dialog_card`, close button, Cancel and
  Save), as the Safety tab's are. The phone dialog has **no Remove** any
  more: Save with the field empty removes the number, and the helper says so
  while a number is stored. Its line under the title is the accurate
  `label_own_phone_note`, not the mockup's ("...guardians and emergency
  contacts use to reach you"). The display name keeps its 20-character
  counter.

---

## 2. Where each value comes from

**The tab adds no Firebase listener.** It reads two host-scoped ViewModels
that already listen, and makes one one-shot read of its own.

| Value | Source | Notes |
|---|---|---|
| Name, email | The session (`AuthRepository.currentUser()`), then `users/{uid}` (`fetchProfile`, one-shot) | As Profile did: the stored record replaces the session's values; a missing record or a failed read keeps them. |
| Avatar | `BandMarkerFace.of(user, providers)`: `AvatarPhoto.urlFor` + the marker's initials | The same face as the band's marker on Track. Shown by `ui/avatar/AvatarImage`, which gained an initials overlay. Same 288 px photo link, so it shares Coil's cache with the marker. |
| Paired or not | `RepositoryProvider.bandRepository` through `BandSelection.ownBandOf` | The id itself is not shown since 2026-12-12. Which band is read is the repository's wiring, never the ViewModel's (D4). |
| Reporting / Last seen | `BandReport` fed `AlertUiState.newestReport` | See §3. "Now" is `AlertUiState.nowMillis`, which `AlertViewModel` moves on every 30 s, so "Last seen" ages with no ticker in this tab. |
| Battery | `BandReport.battery`, retained across reports without one; orange when `BandReport.isBatteryLow` | Symbol and colour from `AlertFormatting.batteryIcon` / `batteryColor`, the alert rows' own. |
| Sign-in method | `AuthRepository.currentUserProviders()` | Both providers read "Email and password, Google". None known: "Unknown". |
| Verification | `EmailVerification.of(providers, isEmailVerified())` | Google accounts are always Verified, as in Account information. Read from the session once, not reloaded: the verification gate keeps unverified password accounts out of the tabs anyway. |
| Display name | `users/{uid}/displayName`, read with the profile (`User.displayName`); none shows the first name (`PersonNames.shown`) | Saved through `DisplayNameRepository` with every Circle copy in one write; the stored value comes back as the save's result. See "Display name" below. |
| Own phone number | `ContactsViewModel.uiState.ownPhone` | The contacts count that came from the same state was removed on 2026-12-12. |

**Two ViewModels became, or stayed, host-scoped for this:**

- `AlertViewModel` was already host-scoped. `AlertUiState` gained
  `newestReport`, the newest entry in the window **of any type**, tracking
  updates included. The lists still hide tracking updates (D1).
- `ContactsViewModel` is now host-scoped too (`activityViewModels` in both
  `ContactsFragment` and `DeviceFragment`), so there is still one contacts
  listener. Contacts' behaviour did not change: its Fragment was already
  added once and kept for the host's life.

Both listeners end when the host's `ViewModelStore` is cleared: Log Out,
an account switch, the host finishing. The Fragment never collects either
ViewModel's events; they belong to their own screens.

**Why the history window and not `latest`.** Track's `TrackViewModel`, which
reads `devices/{id}/latest`, is Fragment-scoped, and a second `latest`
subscription would be a new listener. The band writes `history/{seq}` first
and `latest` second, with the same payload, so the window's newest entry is
what `latest` holds, give or take the moment between the two writes. The
Device tab can therefore run a moment **ahead** of Track, never behind.

---

## 3. Band status: one set of rules, `BandReport`

`ui/track/BandReport` is a small immutable data class that both Track and
this tab use. It was lifted out of `TrackViewModel` without changing what
Track does; Track's tests are untouched and pass.

- `after(report)` folds in the band's newest report. **Position and battery
  are retained** across reports without them (Track's D3). A null report
  (the band has never reported) clears everything.
- `isReporting(now)`: reported less than **180 s** ago
  (`BandStatus.ONLINE_THRESHOLD_MS`, three of FR-09's 60 s intervals).
  Exactly 180 s is no longer reporting. A future timestamp counts as
  reporting (the band's clock may run ahead).
- `elapsed(now)`: how long ago, for "Last seen". Null when the timestamp
  could not be read, which reads "Last seen: time unknown", never as fresh.
- `isBatteryLow`: `percent <= AlertFormatting.LOW_BATTERY_PERCENT` (20).
- `locationFromTracking`: whether the retained position came from a
  `TRACKING_UPDATE` (§4).

Track keeps one `BandReport` fed from `latest`; the Device tab keeps its own
fed from the window's newest entry. Same rules, two inputs.

---

## 4. The last known position, and why it is sometimes not named

> **Not on this tab since 2026-12-12** (the Stitch mockup dropped the
> line). The rule below lives on as `BandPosition.of`, used by Track's
> profile card; the Device tab names no place at all now.

**Only an alert's position is ever named, and only with the name the alert
screens already looked up.** The Privacy Notice says the geocoder is asked
about "each alert's position… only while you are looking at alerts". A
tracking update's position has never been sent to it, and this tab does not
start doing so: that would be a new data flow, which needs a notice change
and a `CONSENT_VERSION` bump.

| Retained position | Line reads |
|---|---|
| None yet | "No position yet" |
| From a panic, check-in, low-battery or unknown alert, name known | The place name |
| From an alert, no name yet (or none exists) | "Place name not available" |
| From a tracking update | "On the move. See the map on Track." |

The tab makes **no geocoder call of its own**: names come from
`AlertUiState.placeNames`. If notice wording ever covers tracking
positions, this is the one function to change: `BandPosition.of`.

---

## 5. Pairing: Unpaired and Paired

`DeviceUiState.pairing` is a sealed `DevicePairing`, decided by the
ViewModel from `BandRepository.observeBands()` through
`BandSelection.ownBandOf` (2026-11-02):

- `Loading`: the bands have not been read. Never seen today: the fixed band
  answers before the first frame. The card shows its spinner.
- `Unpaired`: the account wears no band, even if it watches friends' (those
  belong to Track's selector). The band card hides its details and shows
  Pair a band (2026-12-11; it said "Coming soon" before).
- `Paired(bandId, band: BandCard)`: **always this today**, with the
  hard-coded band. A different band starts its card from nothing.

When pairing exists, `FirebaseBandRepository` replaces the fixed one and the
"Pair a band" row gets a real action ([device-pairing.md](device-pairing.md)
§3). Nothing on the screen needs reshaping.

**2026-11-10: this happened early, in a different shape**
([device-pairing.md](device-pairing.md) §9). `FirebaseBandRepository` is
wired, and with nothing written under `users/{uid}/bands` it gives the
account **two** worn bands, its own uid first, then `guardband-001`.
`ownBandOf` takes the first, so the card is `Paired` with the **account's
uid as the band id** (printed in `tv_device_band_id`) and "No data from the
band yet", because nothing writes to `devices/<account uid>`. The "Pair a
band" row opens the invite-code dialog rather than a claim. Showing a uid on
screen is not logging it, but it is an internal identifier the tab was never
meant to show.

**Fixed 2026-11-11 (`feature/band-claim`):** `BandList` gives an account
with nothing claimed `guardband-001` alone, so the card is the demo band
again; Connect's **My band** tab claims a band, which then shows here with
its id. No account uid is ever a band id.

**2026-12-06 (`feature/circles-roles`):** no demo band any more. `BandList`
gives only the band the account wears (`users/{uid}/band`) and its Circles'
bands; with no band worn the card is `Unpaired`, and Pair a band opens
onboarding's pair step. The Connect dialog is deleted.

---

## 5a. Display name (2026-12-12)

A nickname the account chooses for its Circles, up to 20 characters
(`DisplayNameWritePlan`). **Until one is chosen it is the first name**,
worked out on the phone that shows it; nothing is stored for the default,
so no account needed a backfill.

- **Where it is stored:** `users/{uid}/displayName` (private), and a copy in
  the account's member record in every Circle it is in,
  `circles/{c}/members/{uid}/displayName`, all in one write. A join, a
  pairing and the Home gate's Circle creation include it; the Home gate's
  `refreshMyMemberships` mends a copy that missed a change.
- **Where it shows:** wherever another person is named: the Safety tab's
  Members rows, the member dialog, the Watching cards,
  Track's pill, member strip, profile card and sheet, the alert
  notifications' text, "<name> is on it", the setup and promotion offers.
  All through `PersonNames.shown`, `CircleMember.shownName` or
  `Circle.ownerShownName`. **The full name is shown only to its own
  account** (the Device header, Account information). Faces keep the full
  name's initials.
- **Not the band's text:** `BandContactsCopy.wearerName` stays the first
  name; an emergency contact may not know the nickname.
- **Editor rules** (`DeviceViewModel.onDisplayNameSubmitted`): blank, or the
  first name itself, goes back to the first name (removes the stored value
  and every copy); the same name again writes nothing; over 20 characters
  or a line break writes nothing and says why. Spaces are trimmed and
  collapsed.
- **Notice 1.8**, no re-consent. Rules: database-rules.md §17, published
  2026-12-12 (a save is refused without them).

## 6. Navigation

- **Tab:** `HomeDestinations.DEVICE` (`home_device`), menu item `nav_device`,
  icon `ic_watch` (a placeholder, DESIGN: Jul), label "Device". A saved
  `home_profile` from before the rename restores to Track.
- **No Settings row** (2026-10-28). Settings' Device information row opened
  this tab through `HomeViewModel.onDeviceInfoClicked()` →
  `HomeEvent.ShowDevice` for a day; both were removed with the row. To bring
  it back, send a tab event the way the contacts row below does.
- **The emergency contacts row is gone** (2026-12-12): the display name
  row took its place. Track's contact prompt still opens the Safety tab
  through `HomeViewModel.onContactsSummaryClicked()`.
- Gear and bell, as on the other tabs.

---

## 7. What it must not do

- Write to `devices/`, or anywhere: no commands, test alerts or
  acknowledgements.
- Add a Firebase listener, or a second subscription to one that exists.
- Show a coordinate, or geocode a tracking update's position (§4).
- Show firmware version, signal strength or GPS-fix quality: none is in
  `SCHEMA.md`.
- Hold wearer medical or identifying details, or a band nickname: new
  personal data, which means a notice change first. (The account's own
  display name, 2026-12-12, went through exactly that: notice 1.8 and a
  rule of its own, database-rules.md §17.)
- Log anything: the state holds an email, a phone number and a photo link.

---

## 8. Phone checks

With the Mock Sender on a second phone (or the same phone):

- [ ] An account with no band: the band card reads "No band paired yet"
      with **Pair a band**, no chip and no strip; the button opens
      onboarding's pair step. After pairing, the card shows the Paired chip
      and **Switch to a new band** instead.
- [ ] A paired band with no data (empty `history`): "No reports yet" under
      the name, the Paired chip, no strip.
- [ ] Send a check-in: within a second or so the line reads "Last seen just
      now" and the strip shows a green dot, **Reporting**, and the battery
      at the slider's level with its symbol.
- [ ] Drop the battery slider to 20% or below: a Low battery alert arrives
      and the battery turns orange with the nearly-empty symbol. At 21% or
      above it is green again.
- [ ] Stop the sender (cancel the panic, or background it). After three
      minutes the dot turns grey and the strip reads **Not reporting**; the
      line keeps aging ("Last seen 4 min ago", ...) without any new data.
- [ ] Switch to a new band: onboarding's pair step; claiming a different
      band asks before replacing the worn one. Cancel there leaves the card
      as it was.
- [ ] Turn the connection off, then reopen the app cold: the gate's cover
      first, then (if the read fails) "Couldn't load your band's status."
      With data already on screen, losing the connection keeps it.
- [ ] Email account: header shows initials on green; Sign-in method "Email
      and password"; Email "Verified", with no chip.
- [ ] Google account: header shows the Google photo in its green-tint ring
      (initials first, while it loads, and if offline); Sign-in method
      "Google"; Email "Verified" with the **Google** chip.
- [ ] Display name (2026-12-12): with none chosen the row reads "Display
      name" over the first name. Tap it: a Stitch card (title, close button,
      one line, the field with its counter, Cancel and Save). Type "Big Al", Save: the row and a
      toast say so. On a guardian's phone the Safety tab's Members row,
      the Watching card, Track's pill, sheet and profile card, the
      notification text and "Big Al is on it" all show it. Tap again and
      clear the field (or type the first name), Save: the first name is
      back everywhere. The close button and Cancel change nothing. Over 20
      characters cannot be typed. Offline: "No connection..." and the row
      keeps the old name.
- [ ] Phone number: the row opens a Stitch card with the flag in the
      field and the stored number in it. The helper shows the stored form as
      you type; clear the field and it says Save removes the number; Save
      does. With no number stored, an empty Save changes nothing.
- [ ] The band picture: the transparent band, centred, no shadow, in light
      and dark mode alike.
- [ ] Settings has no Device information row; Display is followed by
      Changelog with a single divider between them.
- [ ] The bar shows Track, Contacts and Device (a watch icon); TalkBack reads
      "Device".
- [ ] Dark mode: every card, both chips, the strip, both dialogs, the initials and the battery colours
      read well; switch the theme with the tab open and it comes back on the
      Device tab.
- [ ] Log Out and sign in as another account: the header, sign-in method
      and display name are the new account's, and no old photo shows.
