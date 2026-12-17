# Alert notifications

The wearer's phone shows a system notification when the band raises an
alert, including while the app is in the background and the phone is
locked. Opt-in, from **Settings → Alert notifications**. Added 2026-10-19 on
`feature/alert-notifications`.

Since 2026-12-10 (`feature/single-circle`, Batch C1) a **primary guardian**
also gets a **panic alarm**: a looping alarm sound and a repeating vibration
until someone deals with it (§9). Its known limits are §10. Since
2026-12-12 (`feature/alarm-sound`) each phone chooses which sound that alarm
loops, on the same screen (§15).

The code is `ui/notifications/` (`AlertWatchService`, `AlertWatch`,
`AlertNotifier`, `AlertNotificationDecider`, `AlertNotificationPrefs`, and for
the alarm `PanicAlertDecider`, `PanicAlarmReconciler`, `AlarmPlayer`,
`PanicAlarmSignals`, `PanicAckReceiver`, and for its sound `AlarmSound`,
`AlarmSoundPrefs`, `AlarmSoundCandidates`, `AlarmPlayback`), the
switch on its own screen (`AlertNotificationsActivity` + `AlertNotificationsViewModel`,
opened from the Settings row; it was a switch on the Settings list until
2026-10-20), and the tap route through the Home host
(`HomeLaunchTarget`, `HomeViewModel.onLaunchTargetRequested`).

## 1. Why a foreground service, and not push

There is no server. The Firebase project is on the free Spark plan, which
has no Cloud Functions, and the project is meant to stay free.

| Option | Verdict |
|---|---|
| **Local notifications from the existing RTDB listener, in an opt-in foreground service** | **Chosen.** No server, no secret, no new company, no new dependency, no cost. Works with the app in the background and the phone locked. The cost is three permissions (§5), a persistent "Watching your band" notification, and phones whose own battery manager may still stop it (§6). |
| Local notifications only while the app runs | Rejected. Android freezes a backgrounded app within seconds and Doze cuts its network, so the phone would be silent exactly when it is in a pocket. |
| Firebase Cloud Messaging push | Rejected **for now**. FCM itself is free, but something has to *send* each message, and since July 2024 the only sending API (HTTP v1) needs a Google **service account** key: an admin credential. Free senders would be a laptop script holding that key and running during demos (the laptop becomes part of the system) or the band holding it (an admin key on an ESP32). The clean route, a Cloud Function on `history` writes, needs the **Blaze** plan, which requires a billing account even when usage stays inside its free quota. Revisit when pairing and roles exist, and only if the project accepts Blaze. |
| SMS from the app | Not this design. FR-05 gives SMS to the band's Air780E, so it works when the phone is left behind. Deferred; may change later. |

**Free, checked:** nothing here needs a subscription or a paid plan. The
watch holds one RTDB connection per phone that turns it on (Spark allows 100
at once) and downloads the same 100-entry history window the alert screens
already read, so the 10 GB/month Spark download allowance is not a concern
for a demo. MapTiler is untouched: no map tiles load in the background.

## 2. Who is told, and what they see

**Every band the account can open on Track (2026-12-06,
[circles.md](circles.md) §11):** its own band, worded to the wearer ("your
band"), and the band of each Circle it guards, worded with **the wearer's
first name** ("Panic alert from Ana at …"; Circles have had no name since
2026-12-10), in the private text only. A **primary** guardian's panic goes to
its own louder channel instead, `alert_panic_alarm` (§9); a supporting
guardian's, and the wearer's own, stay on the silent `alert_panic`.

| Type | Channel | Importance | Title | Text (unlocked) |
|---|---|---|---|---|
| PANIC (wearer, supporting guardian) | `alert_panic` Panic alerts | default, **no sound**, one short vibration | Panic alert sent | Your band sent a panic alert at Oct 19, 9:05 PM. / Panic alert from Ana at Oct 19, 9:05 PM. |
| PANIC (primary guardian) | `alert_panic_alarm` Panic alarm (primary guardians) | **high**, no channel sound (the sound is `AlarmPlayer`'s), repeating vibration, insistent | Panic alert sent | Panic alert from Ana at Oct 19, 9:05 PM. Action: **Acknowledge** (§9) |
| LOW_BATTERY | `alert_battery` Band battery | default, default sound | Band battery low | Your band is at 18%. Charge it soon. ("Your band's battery is low." without a percent.) / Ana's band is at 18%. |
| CHECKIN | `alert_checkin` Check-ins | low, silent | Check-in received | Your check-in at Oct 19, 9:05 PM reached GuardBand. / Check-in from Ana at Oct 19, 9:05 PM. |
| unknown type | `alert_other` Other band alerts | default | New band alert | Your band sent an alert at Oct 19, 9:05 PM. Open GuardBand to see it. / New alert from Ana at … |
| more than 3 at once (per band) | `alert_other` | default | GuardBand | 2 more band alerts. |
| the watch itself | `alert_watch` Alert watch | low, silent, ongoing | GuardBand | Watching for band alerts |

`TRACKING_UPDATE` is never notified.

**Why the panic is silent.** The wearer pressed it, maybe with the person
they are afraid of standing next to them. A phone that rings or shows a
heads-up banner at that moment draws attention to the band. One short buzz
tells the wearer it landed. The user can make it louder in the system's
channel settings; the app cannot change it after the channel exists. This
is a `DESIGN: Jul` decision; changing it means a new channel id.

**Never in a notification:** coordinates, an address, a map link, a
person's name other than the wearer's first name on a guarded band (in the
private text only), the profile photo (no large icon), the device id or an
email. Each band's
notifications have their own tag (`AlertNotifier.alertTag`, a hash of the
id), so two bands at the same `sequenceId` do not replace each other. The claim "your contacts were texted" is not made either: the
app cannot know it until the firmware reports it.

**Lock screen.** Every alert is `VISIBILITY_PRIVATE` with a public version
reading "GuardBand / New band alert. Unlock to see it." (no name), the
panic alarm's too, and all
of them share one status-bar icon (`ic_stat_alert`, the GuardBand mark as a
one-colour silhouette since 2026-10-27; it was a plain bell), so the
status bar does not show a panic octagon either. The public version only
appears when the phone's lock screen is set to **hide sensitive content**; on
"show all content" Android shows the full text, which is why the full text
is kept free of anything sensitive.

**Tap.** Opens `HomeActivity` at Alert history **on the band that alerted**
(2026-12-06), except a **guarded band's panic**, alarm or ordinary
notification, which opens **Track on that band** (2026-12-12,
`HomeLaunchTarget.TRACK_PANIC`, §14), and the watch's own notification opens the Alert notifications
screen over Settings, so Back lands on Settings. The band id is an extra of
the tap's PendingIntent, never in the words: `FLAG_IMMUTABLE`, an explicit
Intent to the unexported host, one PendingIntent per band (the band's request
code plus `AlertNotifier.ACTION_OPEN_ALERT`, because extras alone do not tell
two PendingIntents apart and `FLAG_UPDATE_CURRENT` would point every alert at
the last band). Once the gate opens, `HomeViewModel` writes the band to
`BandSelectionStore`; the alert screens follow it and `TrackViewModel`
switches to the view that has it. A band the account no longer sees is
refused: Track writes its own band back. No new permission. The target waits
for the Home gate: a signed-out,
unverified, consent-less or deletion-pending account meets its gate as
usual, and the target is dropped. A failed gate read keeps it for Retry.

## 3. Which alerts are notified (`AlertNotificationDecider`)

Pure Kotlin, covered by `AlertNotificationDeciderTest`. The phone stores a
high-water mark, the newest `sequenceId` it has handled, per device id.

1. **No mark yet** (first watch on this phone): store the newest and post
   nothing, so an old history is not dumped onto the shade. An empty history
   stores 0, so the band's first ever alert is still posted.
2. **New** means a `sequenceId` above the mark.
3. **The first emission after a (re)start** posts only alerts from the last
   30 minutes (`MISSED_ALERT_WINDOW_MS`, FR-09's tracking window). Older ones
   and unreadable timestamps are absorbed. A timestamp ahead of the phone's
   clock counts as recent.
4. **History reset** (newest below the mark: `history` cleared in the
   Console, or a band that restarted at 1): re-baseline, post nothing.
5. Tracking updates are never posted but advance the mark. An unknown type is
   posted (D1).
6. At most 3 per emission, newest first; the rest become one summary.
7. A failed read changes nothing.

## 4. The service (`AlertWatchService`)

- A plain `Service` with its own coroutine scope; no `lifecycle-service`
  dependency. `foregroundServiceType="specialUse"` with the
  `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` explanation, not `dataSync`, which gets
  a 6-hour daily limit once the app targets API 35.
- Subscribes with `AlertRepository.DEFAULT_HISTORY_WINDOW`, the alert
  screens' own window, so while both run the SDK serves them from one listen.
- **Which bands (2026-12-06):** `AlertWatchTargets`, the list Track offers:
  the own band (`BandSelection.ownBandOf`) and each guarded Circle's band,
  one history listener per band with its own high-water mark. It ignores
  the Track switcher's choice. A change of the list restarts the listeners
  (the marks make that harmless); a failed Circles read keeps the last list.
  A tap opens Alert history on the band that alerted, or Track on it for a
  guarded band's panic (§2, "Tap").
- **Started only from foreground code** (`AlertWatch.start`): the
  switch, and `HomeActivity` once its gate opens, if the switch is on, the
  user is signed in and the phone allows the app's notifications
  (`AlertWatch.shouldRun`). Android 12+ refuses a foreground-service start
  from the background.
- **Stopped** by the switch, by `LoginNavigation.clearCredentialsThenGoToLogin`
  (Log Out, a finished Delete account, Decline on the consent screen, Log Out
  on the verification gate), and by the Home gate's `NavigateToLogin`. The
  switch is kept, so the next sign-in on this phone resumes it.
- `START_STICKY`. **No boot receiver**: after the phone restarts, watching
  resumes the next time GuardBand is opened. The Settings help text says so.
  That keeps `RECEIVE_BOOT_COMPLETED` out of the manifest.
- Logs "Alert watch started" / "stopped" / "could not start in the
  foreground" only. Never an alert, a uid or a coordinate.

**Stored on the phone** (`AlertNotificationPrefs`, private SharedPreferences
file `alert_notifications`): whether the switch is on, and one high-water
mark per band, keyed by the band id. No alert content. The switch is per
phone, not per account; the marks are per band, so two accounts signed in
one after the other on the same phone, guarding the same band, share its
mark (neither is re-notified of what the other already saw), and a band
neither guards any more keeps a stale mark that nothing reads.

## 5. Permissions

The release manifest gained exactly three, all from the app's own manifest:

| Permission | Kind | Why |
|---|---|---|
| `POST_NOTIFICATIONS` | runtime, API 33+ | Any notification on Android 13+. Asked for **when the user turns the switch on**, never at launch: in Settings, or in setup's offer (§11). In Settings a refusal leaves the switch off and offers "Open notification settings"; in setup's offer it leaves the switch on and offers "Open settings" once. The app never asks in a loop. |
| `FOREGROUND_SERVICE` | install-time | The watch. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | install-time | The watch's type on API 34+. |

**The panic alarm (2026-12-10) added none.** `AlarmPlayer` is a
`MediaPlayer` on the alarm stream with no wake lock (the foreground service
keeps the process, and the system's audio service keeps an active stream
playing with the screen off; not yet checked on a device), the vibration is the
channel's, and `PanicAckReceiver` is an unexported receiver with no
permission of its own. Checked with `assembleRelease`: still exactly seven.

**The alarm sound picker (2026-12-12, §15) added none either:** the tones
are bundled raw resources played by the same `MediaPlayer`, the choice is a
SharedPreferences value, and the preview uses transient audio focus like the
alarm. No manifest change.

Not added, on purpose: `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`,
`USE_FULL_SCREEN_INTENT`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `VIBRATE`,
any location or SMS permission. Below API 26 there are no channels, so the
panic is posted fully silent there rather than vibrating (which could need
`VIBRATE`).

**Approved by the owner (James) on 2026-10-27.** Checked that day with
`./gradlew :app:processReleaseManifest`, the release build asks for exactly
seven: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES` (reCAPTCHA, via
Firebase Auth), the app's own `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, and
the three above. `AlertWatchService` is the only foreground service
(`specialUse`, not exported), and nothing of the mock sender is in it.

**Any permission beyond these needs the owner's approval again, before it
ships.** Re-check after a dependency change by reading the `uses-permission`
lines of `app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml`.

**The eighth, `CAMERA` (2026-12-16, `feature/band-pairing-qr`),** has nothing
to do with notifications: it scans the band's QR code on the pair step
([device-pairing.md](device-pairing.md) §11), asked only when Scan is
tapped. Chosen over Google's code scanner, which needs no permission but
sends Google usage analytics. Checked that day with
`processReleaseMainManifest`: exactly eight.

## 6. Phones that stop it anyway

A foreground service is necessary but not always sufficient. Google's Doze
documentation does not promise network access to a foreground service, and
some manufacturers (Realme/ColorOS, Xiaomi, Samsung, Huawei) add their own
battery manager on top. "Keep watching while the phone sleeps", under the
switch, opens the system's battery optimisation list (no permission needed).
Google lists safety apps as an acceptable reason for that exemption.

**Realme (the test phone, RMX5111, Android 15):** Settings → Apps →
GuardBand → Battery usage → turn on **Allow background activity** (and
**Allow auto launch** if shown), and set battery to **Unrestricted** if the
phone offers it. Then check §7, step 4, both before and after.

## 7. Device checklist

Use the mock sender as the band. Results go in the table below; a check that
was not run says so. The full step-by-step cases, with expected results and
a column to fill in, are [`notifications-test-cases.md`](notifications-test-cases.md).

1. Fresh install, Android 13+: no prompt at launch. Settings → Alert
   notifications → the switch → the prompt. Refuse: the switch stays off and shows "Open
   notification settings". Allow: the watch notification appears.
2. App on screen: PANIC, LOW_BATTERY, CHECKIN each post one notification
   (wording, channel and sound as in §2). The panic makes no sound and no
   heads-up banner. The tracking a panic starts (TRACKING_UPDATE) posts nothing.
3. App in the background (Home pressed): the same.
4. Screen locked and phone asleep 10+ minutes: send PANIC; note whether and
   how late it arrives. Then `adb shell dumpsys deviceidle force-idle`, send,
   `adb shell dumpsys deviceidle unforce`. Both with the default battery
   setting and with §6's setting.
5. Lock screen with "hide sensitive content": only "New alert from your band.
   Unlock to see it." With "show all": the full text, still with no location.
6. Tap a notification: Home → Alert history (a guarded band's panic: Track on
   that band, §14). Signed out: Login, not the app.
7. Swipe GuardBand from recents with the switch on: does the watch survive?
8. Reopen the app: old alerts are not posted again.
9. Clear `devices/guardband-001/history` in the Console (only on purpose),
   then send a panic: posted once (rule 4 then rule 1's empty case).
10. Log Out: the watch notification goes and nothing more is posted. Sign back
    in: watching resumes only if the switch is still on.
11. Reboot: no watch until the app is opened (expected).
12. logcat throughout: no coordinates, uid, email or alert text.

| Step | Result (2026-10-19) |
|---|---|
| 1-12 | **Not run.** The implementation pass did not drive the phone. |
| 13-20 (2026-12-10) | **Run by James on his phones: nothing broken found.** Per-step results were not recorded; the volume and Do Not Disturb observations (check 19) are still to write down. |

## 8. Tests

`AlertNotificationDeciderTest` (every rule in §3), `AlertNotifierTest`
(Robolectric: channels and their importance, the silent panic, content per
type, no coordinates, the private/public split, no large icon, the immutable
tap intent, summary and watch notifications, nothing posted while blocked),
`AlertWatchTest` (`shouldRun`), `AlertNotificationsViewModelTest` (the switch: off by
default, the prompt, a refusal, blocked in settings, off) and
`HomeViewModelTest` (a tapped target waits for the gate and is dropped by
every other outcome).

**The panic alarm:** `PanicAlertDeciderTest` (every one of the 384 rows of
the decision table, plus a Resolved with no `by`, from a supporting
guardian, from one no longer primary), `PanicAlarmReconcilerTest` (the latch,
the 5-minute cap, upgrade from normal to alarm), `PanicRecordParserTest`,
`IncidentAckPlanTest`, `PanicChoicesTest`, `OnItTest`, and the alarm's cases
in `HomeViewModelTest`, `AlertViewModelTest`, `IncidentViewModelTest` and
`WatchedBandAlertRepositoryTest`.

**The alarm sound (§15):** `AlarmSoundTest` (the list, the default, the
fixed keys, unknown keys), `AlarmSoundPrefsTest` (Robolectric: saved,
replaced, unknown and wrong-type values), `AlarmSoundCandidatesTest` (the
phone's chain behind every sound), `AlarmPlaybackTest` (a real alarm stops
previews and blocks new ones), `AlarmPlayerTest` (Robolectric's
`MediaPlayer`: the saved tone is what plays, the fallback when it cannot
load, a real alarm stopping a preview, a preview never stopping an alarm)
and `AlertNotificationsAlarmSoundTest` (the picker's state: selection,
preview start, stop, switch and timeout, a hidden screen, a real alarm).

**Not covered by tests:** the service itself, `ServiceCompat.startForeground`,
the permission prompt and the system settings pages, real audio output and
audio focus (`AlarmPlayer` runs only against Robolectric's shadow), the
alarm channel's vibration and `PanicAckReceiver`. They need a device.

## 9. The panic alarm (primary guardians, 2026-12-10)

Batch C1 of `feature/single-circle`. The data is
`incidentAcks/{band}/{seq}/{uid}` and `incidentStatus/…/by`
([database-rules.md](database-rules.md) §15); who is primary is the
Circle's `primaryGuardians` slots (§14 there, [circles.md](circles.md) §17).

**Who gets it.** A primary guardian of a band, for a **PANIC** only, through
the same opt-in alert watch: the service must be running (§4). A supporting
guardian gets the ordinary silent panic notification; the wearer's own phone
never alarms for its own band. Low battery, check-ins and tracking never
alarm.

**What it does.**
- A high-importance notification on `alert_panic_alarm`, category alarm,
  ongoing, insistent, with the panic's time and the wearer's first name in
  the private text, and an **Acknowledge** action. On a lock screen that
  hides sensitive content it reads "New band alert" and still carries
  Acknowledge (the action names nothing).
- `AlarmPlayer`: the sound chosen in Settings → Alert notifications (§15),
  by default the phone's alarm sound; behind every choice the phone's alarm
  sound, else its ringtone, else its notification sound, so a tone that
  cannot load never leaves the alarm silent. **Looping on the alarm
  stream**, with transient
  audio focus. **It never changes a volume**: the alarm stream's own volume
  is what plays. The sound stops after **5 minutes** (`SOUND_CAP_MS`); the
  notification then stays, still ongoing, but no longer insistent.
- The channel's repeating vibration (`ALARM_VIBRATION`), repeated by the
  insistent flag.

**What stops it** (`PanicAlertDecider`, pure, every row tested):

| Viewer | Ends the alarm (or, for a supporting guardian, the pending state) |
|---|---|
| primary | its own Acknowledge; **any primary's** Acknowledge; opening that incident, or tapping its notification, on this phone; a Resolved by the wearer or a primary **as the slots stand when the alarm is decided**; **the wearer's cancel on the band** (a CHECKIN after the panic, 2026-12-17); 30 minutes from the panic |
| supporting | its own Acknowledge; anyone's Acknowledge; opening the incident; the same Resolved; the wearer's cancel on the band; 30 minutes |

**The wearer's cancel (2026-12-17).** The band cancels a panic with two
taps within 2 s, which stops tracking, ends the live page and sends one
CHECKIN; during a panic a double tap is never a check-in of its own (the
firmware and the Mock Sender's `BandButtonDecoder` alike). SCHEMA.md v1.0
has no cancel type, so **a CHECKIN with a larger `sequenceId` than the
panic is the cancel** (`PanicAlertDecider.cancelledOnBand`). The watch reads
it from the band history listener it already holds (`AlertWatchService.watchBand`
hands each read to `BandAlarm.onHistory`; the newest CHECKIN of that read
window only, never kept across reads, so a band whose history restarts does
not cancel its new panics). It is handed over before a new panic is
tracked, so a panic already cancelled when the phone first sees it posts the
ordinary notification and never rings. This reverses 2026-12-10's "a
check-in never ends a panic" (chosen 2026-12-17, recorded in §10): a forced
double tap now silences the alarms, as a forced cancel would. The panic's
notification, the incident and its statuses stay; nothing is written.

A supporting guardian's Acknowledge shows "<name> is on it" to everyone but
**does not stop a primary's alarm**. A Resolved with no `by` (an older
build) never ends it, and neither does one by a supporting guardian or by a
guardian who is no longer primary; the app hides Resolved from supporting
guardians anyway (UI only). Once stopped on a phone, a panic's alarm does
not come back there (`PanicAlarmReconciler`'s latch): it is re-posted
calmly, as the ordinary panic notification, silent.

**Acknowledge from the notification** is a broadcast to `PanicAckReceiver`,
not an Activity, so it runs **without unlocking** the phone. In one step it
marks the panic acknowledged in memory (`PanicAlarmSignals`: the service
stops the sound and re-posts calmly at once) and writes
`incidentAcks/{band}/{seq}/{uid}` with the server's time (8 s budget; an
offline write queues in the SDK and lands later; a refusal changes nothing
else). Tapping the notification opens **Track on that band** through the
Home gate (`HomeLaunchTarget.TRACK_PANIC`, 2026-12-12; it opened the
Incident view before), which still counts as opening the panic and stops
the alarm on this phone. The Incident view is a tap away on Track
("Track incident").

**"<name> is on it"** shows on the Incident view, Alert history's panic rows
and Track's signal stub: the first acknowledging member's first name,
earliest first, "and N more" after it. A name that cannot be found (a
guardian who left) reads "A guardian is on it", never a blank.

**Debug: Test alarm.** The Mock Sender's "Test alarm" plays the alarm and
posts an insistent notification on the real channel for 5 s, on that one
phone, sending nothing (`app/src/debug/…/TestAlarm.kt`; not in the release
dex). Without notification permission only the sound plays. Since
2026-12-12 it plays the **sound chosen on that phone** (§15), and while it
plays the picker's previews are blocked like for a real alarm: handy for
checking a tone on the alarm path.

**Device checks** (add to §7's table when run):

13. Two phones, the guardian's set primary on the Safety tab, the watch on:
    a panic from the Mock Sender rings and vibrates on the guardian's phone,
    screen on, screen off and locked. The wearer's phone stays silent.
14. Acknowledge from the locked screen, without unlocking: the sound and
    vibration stop at once; the wearer's Incident view shows "<name> is on
    it". Both lock-screen settings (show all, hide sensitive).
15. Two primaries: one acknowledges, the other's alarm stops within seconds.
16. A supporting guardian acknowledges: "<name> is on it" everywhere, the
    primary's alarm keeps ringing.
17. The wearer resolves from the Incident view: the alarm stops. A
    supporting guardian has no Resolved in its menu.
17a. The wearer cancels on the band (two taps within 2 s; the Mock
    Sender's band button or the firmware): within seconds the alarm stops on
    every primary's phone and the notification turns calm; the check-in
    notification follows. A cancel tapped while the panic is still being
    sent: the panic's notification arrives calm and never rings.
18. Nobody acts: the sound stops at 5 minutes, the notification stays; the
    whole alarm ends at 30 minutes.
19. Alarm volume at zero: note whether anything sounds (expected: no sound,
    vibration only). Do Not Disturb on: note what happens.
20. Debug Test alarm: 5 s of sound and vibration, then nothing left.

## 10. Known limitations

- **An alert reaches only a guardian whose alert service is running.**
  There is no push (§1): the switch must be on, the phone must allow the
  notifications, and the watch must still be alive (§6). After a reboot
  nothing rings until GuardBand is opened. A guardian who never turned the
  switch on gets no alarm at all. Setup offers it (§11) and a promotion to
  primary guardian asks once more (§12), and a primary guardian who says
  "Not now" keeps a reminder on Track until it is fixed (§13), but nothing
  makes the alerts mandatory: a guardian can still stay silent. A
  supporting guardian gets no reminder (decision B1). The reminder sees only
  the switch and the phone's permission: a phone that kills the watch in
  the background (§6) still reads as fine.
- **Deferred: the wearer cannot see whether a guardian will be alerted**
  (Batch C, deferred 2026-12-11 by decision). The design held for later:
  the guardian's app writes `circleAlertsReady/{band}/{guardianUid} = true |
  false` only when it changes, readable by the Circle's owner and that
  guardian only, writable by that guardian while a guardian member,
  deletable by the owner, and deleted in the same write as a leave, a
  removal, a re-pairing that ends the Circle and Delete account's band step
  (the `circlePhones` pattern). It needs the rules published, emulator
  cases, and a Privacy Notice change with `CONSENT_VERSION` 1.8, since it
  tells one person something about another's phone. It can only ever mean
  "off": it is as old as the guardian's last open, and it cannot see a phone
  that stops the watch in the background. No timestamp, which would show
  when the guardian last opened GuardBand.
- **The band's cancel is a check-in** (2026-12-17, decided over a cancel
  field). The band's cancel (two taps during a panic) sends a CHECKIN, and
  any CHECKIN after a panic stops its alarm (§9). It needed no rules,
  schema or notice change, but it cannot tell a cancel from a forced one,
  and it takes an older band's or Mock Sender build's double-press check-in
  during a panic for a cancel too. A payload of its own (a field naming the
  cancelled panic, SCHEMA.md 1.1, the rules' payload check) stays possible
  if the team wants a plain check-in back during a panic. The Track and
  incident screens are unchanged: Track already drops the red ring on a
  later check-in, and panic auto-navigation (§14) still counts a cancelled
  panic as unanswered.
- **The alarm volume is the phone's own.** The app plays on the alarm stream
  and never raises a volume, so a phone with its alarm volume at zero is
  expected to play no sound (the vibration still comes from the
  notification). Not checked on a device yet (§9, check 19).
- **No full-screen alarm and no Do Not Disturb override.** Both need a
  permission (`USE_FULL_SCREEN_INTENT`, notification policy access) beyond
  the approved seven. Do Not Disturb may hide the notification; whether the
  alarm-stream sound still plays depends on the phone's Do Not Disturb
  "alarms" setting.
- **Below Android 8 (API 26)** there are no channels: the alarm plays its
  sound but does not vibrate, which would need `VIBRATE`.
- **The 5-minute sound cap and the 30-minute end are timed in the app**, on
  a 10 s ticker with no wake lock, so on a sleeping phone they may come
  late. An Acknowledge or a Resolved from another phone arrives through the
  database listener instead, as soon as the connection delivers it (§6);
  an Acknowledge on this phone stops it at once.
- **Lock-screen actions** are drawn by the phone: some skins may not show
  Acknowledge on a redacted lock-screen notification. Tapping it then opens
  Track on that band after unlocking, which also stops the alarm.

## 11. Offered during setup (2026-12-11)

**Why.** On a two-phone test the guardian, set primary, heard nothing: its
switch had never been turned on, and the phone blocked GuardBand's
notifications. Nothing told it that the alarm depends on a switch in
Settings. So setup asks at the two moments a band becomes the account's to
hear from (`ui/onboarding/`, `AlertOffer`):

- **After a join**, in every mode (setup's join step, Track's or the Safety
  tab's Join, a `/join` link): "Turn on alert notifications?", naming the
  wearer, and saying that a primary guardian's phone also rings for a panic.
- **After a wearer pairs a band in setup** (the gate mode only; the Device
  tab's Pair a band asks nothing): the same, for the wearer's own band.

It is not shown when the switch is already on and the phone allows the
notifications. **Turn on** sets the switch at once, then starts the watch,
or asks for `POST_NOTIFICATIONS` (API 33+), or, when the phone blocks the
app and no prompt can show, a second dialog offers **Open settings** (the
app's notification page). **Not now** changes nothing. The next step waits
for the answer, so "You're all set", the invite step or the return to the
tabs comes after it. A refused permission leaves the switch on, so Settings
→ Alert notifications shows it blocked and the watch starts by itself once
the phone allows it (the Home gate's `AlertWatch.startIfEnabled`).

**The invite carries it too.** The shared invite text ends with "When
GuardBand asks, turn on alert notifications, so your phone tells you if I
need help." The invite code on setup's invite step and on the Safety tab
carries a line saying guardians get alerts only with alert notifications
on.

**Tests:** `OnboardingViewModelTest` (the offer's twelve cases: when it
shows, Turn on, the permission's answers, Blocked, a stale dismissal, the
modes), and the share text in `JoinLinkViewModelTest`.

**Device checks** (add to §7's table when run):

21. A fresh guardian with notifications never allowed joins: the offer
    names the wearer; Turn on shows the system prompt; Allow lands on
    "You're all set" with the watch's ongoing notification showing.
22. The same, Don't allow: "Notifications are off", Open settings opens
    GuardBand's notification page; once allowed, opening the app starts the
    watch.
23. A wearer pairing in setup: the offer before the invite step. Pair a
    band from the Device tab: no offer.
24. The switch already on: a join shows no offer.

## 12. Offered on a promotion to primary guardian (Batch A, 2026-12-11)

**Why.** Setup's offer comes once, at the join, when nobody is primary
yet. The wearer makes a guardian primary later, from the Safety tab, and
that is when the guardian's phone is meant to ring for a panic. So the
guardian's app asks again then, once.

**How it knows.** No new node and no push: the account's Circles, with
`primaryGuardians`, are already read live while the app is open
(`observeMyCircles`). The Home host (`HomeViewModel.watchCircles`)
listens too, from the moment its gate opens, so a promotion made while the
app is open shows at once, and one made while it was closed shows on the
next open. `PrimaryPromotions` (pure) says which Circles the account is newly
primary in. `PrimaryPromptStore` (SharedPreferences `primary_prompts`, per
account, Circle ids only, never Firebase) keeps the Circles this phone has
seen it primary in. **It is stored whether or not anything shows**, and a
Circle drops out of it when the account stops being primary there (steps
down, is made supporting, leaves, is removed). So: one ask per promotion,
none on every launch, none months later when alerts are turned off, and a
new ask after a later promotion.

**What shows.** Only while alert notifications are off or the phone blocks
them: "You're a primary guardian. Ana made you a primary guardian. Your
phone will ring if they press panic. Turn on alert notifications?", with
Turn on and Not now. Several promotions at once name the first; none
stacks over a dialog already up. A supporting guardian is never asked this
(setup's softer wording is theirs).

**One implementation.** `AlertOfferFlow` (the buttons, the waiting step,
the asked-before mark), `AlertOfferDialog` (the dialog) and `AlertOffer`
are shared by onboarding and the Home host; each Activity registers its own
permission request, as Android requires.

**Hard block (decision A1).** `AlertPermission.of` decides where the phone
stands: allowed; askable; or **blocked**, where only the settings help:
Android 12 and below (no runtime prompt), the permission granted but the
app's notifications switched off, or a hard block, which is **asked before
(`AlertNotificationPrefs.permissionRequested`, set when either screen
launches the request), not granted, and Android's rationale flag false**.
A blocked phone's offer says so and its button is Open settings from the
start, with no dead "Turn on" tap. The switch is set on either way.

**Tests:** `PrimaryPromotionsTest`, `AlertPermissionTest`,
`AlertOfferFlowTest`, `HomeViewModelPrimaryPromptTest`, and the
asked-before mark in `AlertNotificationsViewModelTest`.

**Device checks** (add to §7's table when run):

25. Guardian phone open on Track, alerts off: the wearer makes it primary;
    the dialog names the wearer within seconds. Not now; reopen the app:
    no dialog.
26. Guardian phone closed: made primary, then opened: the dialog shows once.
27. Made supporting, then primary again: asked again.
28. Alerts on and allowed when promoted: no dialog.
29. Notifications refused twice in Android's prompt, then promoted: the
    dialog's button is Open settings and opens GuardBand's notification page.

## 13. The reminder on Track (Batch B, 2026-12-11)

**Why.** The dialog is asked once per promotion (§12), because a dialog
repeated on every launch trains people to dismiss it. A primary guardian
who said Not now still needs to know the phone will not ring, so the
repeated surface is a quiet card, never a dialog.

**Who and when (decision B1: primary guardians only).** `AlertReminder.of`
(pure): the account is primary in at least one Circle it does not own,
**and** the switch is off or the phone does not allow the notifications. A
supporting guardian never sees it. It shows on every Track view, not only
the guarded band's, since it is about this phone. It has **no dismiss
button**: it goes only when alerts are on and allowed, or the account is no
longer primary.

**What it says.** "Alerts are off. You won't be notified if Ana needs
help." Primary for several wearers: "...if someone you look out for needs
help." Its button reads Turn on, or Open settings while the phone blocks
the app (§12's hard block). Wording `DESIGN: Jul`.

**Where its state lives.** `HomeViewModel.alertReminder`, kept by the same
Circles listener as §12's promotions (no second listen), from the open
gate on. **Re-checked on resume:** `HomeActivity.onResume`, and the answer
to the system prompt, report `AlertWatch.permissionState` through
`HomeViewModel.onNotificationsChecked`, because the phone's settings
change while the app is away. Every answer to the offer re-checks it too.

**One tap, the offer's flow.** `onAlertReminderClicked` calls
`AlertOfferFlow.fix`, Turn on with no dialog: the switch on, then the
watch (allowed), the system prompt (askable), or the phone's settings
(blocked). It does nothing while the promotion dialog is up. A refused
prompt leaves the card; no dialog follows it.

**Its slot.** The card sits where Track's emergency-contact prompt does
(`card_track_alert_reminder`, under the top bar). A wearer who is also a
primary guardian and has no contacts sees the reminder first; the contact
prompt returns once the reminder goes.

**Tests:** `AlertReminderTest` (the rule) and
`HomeViewModelAlertReminderTest` (who sees it, the re-check on resume,
the tap's three outcomes, and Not now on the promotion followed by Track:
the reminder, and no dialog then or on the next open).

**Device checks** (add to §7's table when run):

30. Promoted with alerts off, Not now: Track shows the card naming the
    wearer; no dialog on reopening.
31. Tap Turn on with notifications allowed: the card goes and the watch's
    notification appears.
32. Tap Turn on, refuse Android's prompt: the card stays; refuse again:
    its button reads Open settings.
33. Open settings, allow notifications, come back: the card is gone on
    return, with no restart.
34. With alerts on, block GuardBand's notifications in the phone's
    settings and come back: the card returns, button Open settings.
35. The wearer makes the guardian supporting: the card goes.
36. A wearer with no contacts who is primary for someone else: the alert
    card in the contact prompt's place; once alerts are on, the contact
    prompt is back.

## 14. Panic auto-navigation (2026-12-12, `feature/panic-autonav`)

**Why.** A guardian on the Safety or Device tab, or on Track with another
band selected, heard the alarm but the screen stayed where it was: only
the alert watch knew a panic had arrived, and it has no way to the screen.

**What happens.** While the app is open, a new panic on a band the account
**guards** takes it to **Track on that band**, red, from whichever screen of
the Home host is showing. Primary and supporting guardians alike; the alarm
is unchanged (primary only). The account's own band never moves its own
phone: a wearer's screen stays put, as before. A tapped panic notification
(guarded band, alarm or ordinary) lands in the same place, from a cold
start, a warm start or the foreground (§2, "Tap").

**How.** `HomeViewModel`, from the open gate on, reads each guarded band's
newest panic (`AlertRepository.observeLatestPanic`:
`orderByChild("type").equalTo("PANIC").limitToLast(1)`, on the `type`
index of database-rules.md §16, so **no rules change**). Check-ins, low
battery, tracking updates and status changes are not in that query and can
never move the screen. It does not need the alert watch: it works with the
switch off, while the app is open. `PanicAutoNav` (pure) decides:

- **The first read** after a listener starts (opening the app, a Circle
  joined) jumps only for a panic under **5 minutes** old: opening the app
  from the launcher during a live panic goes to it; an older one never does.
- **A newer panic** jumps, unless it is over 30 minutes old (the alarm's
  own end). A band whose history restarted reads like a first read.
- **Answered panics never jump:** one read of the panic's acknowledgements
  and statuses first (3 s budget). If it cannot be read, a live arrival
  still jumps (a panic comes first) and a first-read one does not.
- **Once per panic** (band + `sequenceId`): a panic jumped to, tapped in a
  notification or opened in the Incident view on this phone never jumps
  again, across rotation, a restarted listener and process death
  (`PanicNavStore`, SharedPreferences `panic_nav`, per account: band ids and
  panic numbers only, the newest 20). A guardian who navigates away after
  the jump is not pulled back.

The jump writes the Circle and the band into `CircleSelectionStore` and
`BandSelectionStore`, the stores the Safety tab's View Map writes: Track's
one selection follows and its red state with it (no second selection
state). It closes Track's switcher and sends `HomeEvent.ShowPanicOnTrack`.
**It does not stop the alarm**: being moved to Track is not answering the
panic. Tapping the notification does stop it, as opening the incident did.

**Where the guardian is when it arrives.**

- **A tab, Settings, Notifications, Alert history, an Incident view:** Track
  is shown (an Incident view is removed, as on any other switch). Already on
  Track: nothing is re-shown, only the band changes if it must.
- **A dialog** (a contact, the phone number, the display name, a member, the
  alert offer): Track is switched in underneath and the dialog stays, with
  what was typed. Closing it shows the red Track.
- **A screen over the host** (Account information, Delete account included;
  Alert notifications, Display, About, Changelog; onboarding's pair or join
  step; the phone's contact picker), **or the app in the background:** not
  interrupted. The host reports `onStart`/`onStop` (`onHostStarted`,
  `onHostStopped`); a jump decided while it is hidden waits, and when the
  host is back it is made only if the panic is still unanswered, under 30
  minutes old and not opened since. The alarm or notification still says
  so at once, and tapping it brings the host forward (closing what is above
  it, as every notification tap does).
- **Sign-up, consent, the verification gate, onboarding at setup:** the Home
  host does not exist yet; nothing jumps, and a tap meets the gate and is
  dropped as before.

**Back.** Track is a tab, and Back on a tab leaves the app, as everywhere in
the host (there is no back stack by design). Back never returns to the
panic, and the panic never returns by itself (once per panic).

**Known limitations.**

- **No queue: a later panic wins.** A second wearer's panic moves the
  guardian to that band, off the first one, even while the first is still
  unanswered. The first keeps its alarm or notification, and Track shows
  it red again once its band is picked in the switcher.
- **Only while the app is open.** With the app closed, a guardian is told
  only through the alert watch (§10's first point), and a tap on that
  notification is the way to Track.
- **Notifications posted by a build before this one** still carry the old
  `INCIDENT` target, which this build does not know: tapping one opens the
  app with no target. They go with the next alert.
- **After process death** a jump that was waiting behind another screen is
  lost (it was already counted as handled).

**Tests:** `PanicAutoNavTest` (every rule), `PanicNavStoreTest`
(Robolectric: per account, survives a new store, newest 20),
`HomeViewModelPanicNavTest` (the jump and the stores, once per panic,
check-ins and low battery, first read old and fresh, acknowledged or
resolved, an unreadable answer, process death, opened on this phone, the
own band, a later panic winning, a second panic on one band, stale, a band
left, the switcher, hidden and back, a waiting jump answered or gone stale,
before the gate, the tap's path from a cold start and while a jump waits),
the tap's cases in `HomeViewModelTest`, and `AlertNotifierTest` (a guarded
panic and an alarm open Track on their band and panic; the own band's panic
and other types still open Alert history).

**Device checks** (two phones: A wears the band with the Mock Sender, B
guards it; add to §7's table when run):

37. B on the Safety tab, panic from A: B jumps to Track, red, on A's band.
38. B on the Device tab: the same.
39. B on Track with another Circle selected: Track switches to A's band, red.
40. B already on Track on A's band: no flicker, no second jump.
41. B in the background (Home pressed), watch on: the notification's tap
    opens Track on A's band, red. Reopening from the launcher instead also
    lands there (the waiting jump).
42. B swiped from recents, watch on: the same tap, from a cold start.
43. During the panic, A taps twice (the cancel, which sends a check-in),
    and a guardian resolves: no jump on B for either.
44. After the jump, B goes to the Safety tab: not pulled back for that
    panic; a new panic from A jumps again.
45. B rotated during the panic (and the theme changed, which recreates the
    screen): no second jump.
46. B primary: jumps and rings. B supporting: jumps, no alarm.
47. B force-stopped, then opened from the launcher within 5 minutes of an
    unanswered panic: lands on Track on A's band. After 5 minutes, or once
    acknowledged: opens where it always does.
48. B typing in the contact editor when the panic comes: the dialog stays
    with what was typed; Track is red behind it.
49. A's own phone: its own panic never moves its screen.

## 15. Panic alarm sound (2026-12-12, `feature/alarm-sound`)

**What.** Settings → Alert notifications has a **Panic alarm sound**
section: which sound a primary guardian's panic alarm (§9) loops on this
phone. The phone's alarm sound, the sound the alarm always played, is first
and the default, so nothing changes for anyone who never opens it. Only the
looping alarm changes: the supporting guardian's ordinary panic
notification, every notification channel and the 5-minute cap are untouched.

**Who sees it: everyone,** switch on or off. The screen has no role logic,
and anyone can be made a primary guardian at any time. The help line says
when it plays: "Plays when you're a primary guardian and a band you guard
sends a panic."

**Stored on the phone only.** `AlarmSoundPrefs`, SharedPreferences
`alarm_sound`, key `choice`, value the sound's stable key
(`phone_default`, `siren`, `pulse`, `two_tone`, `chime`, `buzzer`), never a
resource id, which changes between builds. Per phone, not per account, like
the theme, so it survives a sign-out. Never in Firebase: no node, no rules
change, and nothing about a person, so no notice change.

**Never silent because of it.** Nothing saved, an unknown key (a renamed
or removed sound) or a value of the wrong type reads as the default
(`AlarmSound.fromKey`). The real alarm reads the choice each time it starts,
so a new choice applies to the **next** alarm and never to one already
ringing. Whatever is chosen, `AlarmSoundCandidates` puts the phone's alarm
sound, ringtone and notification sound behind it, the chain the alarm used
before, so a bundled tone that fails to load still rings.

**The preview.** A row tap selects the sound, saves it and plays it; the
play/stop button plays it without changing the choice, or stops it. The
same `AlarmPlayer`, in preview mode, plays it: the same stream
(`USAGE_ALARM`), attributes, looping and fallback, so it sounds the way a
real panic will. It is ViewModel state
(`AlertNotificationsUiState.previewing`) that the screen's player follows,
never an event, so a hidden screen can never start one later. It stops:

| When | How |
|---|---|
| after 4 s (`PREVIEW_MS`) | the ViewModel's timer clears the state |
| another sound is tapped | the new one replaces it, with its own 4 s |
| the screen leaves the foreground (another screen, Home, a rotation, a theme change) | `onStop` stops the player at once and clears the state; `onDestroy` releases it |
| a real alarm starts | `AlarmPlayback` (one per process) stops every preview **before** the alarm starts, with or without the screen; the ViewModel also clears the state and disables the play buttons ("An alarm is ringing. Previews are paused.") |
| other audio takes focus (a call) | the preview gives up when it loses audio focus |

No preview starts while a real alarm sounds (refused by the ViewModel and
by the player), and a preview never stops or changes a real alarm: it is
its own `MediaPlayer` and gives up only its own focus. A sound can still be
chosen while an alarm rings; it applies to the next one.

**The Mock Sender's Test alarm** (§9) plays the chosen sound and blocks
previews while it plays, like a real alarm. Expected, and useful for QA.

**The tones.** Generated by `tools/alarm-sounds/generate.py`: synthesised
from sine waves with the Python standard library, no samples, no downloads,
no third-party audio. **Own work, dedicated to the public domain (CC0
1.0).** 16-bit mono PCM WAV at 22,050 Hz in `app/src/main/res/raw/`, 290 KB
in all. Each file is one loop: tone segments hold whole cycles and start at
zero, with no leading silence; any silence is part of the pattern.

| Label | File | Sound | Loop | Gap between loops |
|---|---|---|---|---|
| Siren | `alarm_siren.wav` | smooth rise and fall, 600 to 1400 Hz | 1.6 s, 68 KB | none (phase-continuous) |
| Pulse | `alarm_pulse.wav` | four 100 ms beeps at 1 kHz, 80 ms apart | 1.2 s, 51 KB | **480 ms pause**, deliberate |
| Two-tone | `alarm_two_tone.wav` | high-low, 880 / 660 Hz, 250 ms each, twice | 1.0 s, 43 KB | none |
| Chime | `alarm_chime.wav` | C6, E6, G6 struck 300 ms apart, bell decay | 1.8 s, 77 KB | **soft decay tail**, heard as a short gap |
| Buzzer | `alarm_buzzer.wav` | 440 Hz with odd harmonics, 400 ms on, 200 ms off | 1.2 s, 51 KB | **200 ms pause** after each buzz, deliberate |

**Retuning loudness** is a one-line edit at the top of the script:
`TARGET_PEAK_DBFS` (every tone, now -3.0) or one entry of `TONE_GAIN_DB`
(one tone, in dB), then `python tools/alarm-sounds/generate.py` and commit
the regenerated WAVs with the script. The output is deterministic.

**Known limits.**
- **The Stop button can stay up to 4 s after a call.** When other audio
  takes focus (a phone call, another app's alarm) the preview stops at once,
  but the screen is not told, so its button reads "Stop" until the 4 s
  timer clears it. Silence is never at risk; only the icon lags.
- **WAV loops** may leave a very short gap at the loop point on some
  phones (`MediaPlayer`'s looping). Acceptable for an alarm; OGG would loop
  more tightly but needs an encoder the project does not have.
- **Loudness** of the generated tones against each phone's own alarm sound
  is only judged by ear (checklist below).
- **The alarm stream follows the alarm volume,** not the media or ring
  volume: a phone on silent or vibrate still plays it (alarms are allowed),
  and an alarm volume of zero silences both the real alarm and the preview.
  The app never changes a volume (§9).

**Device checks** (add to §7's table when run):

50. Settings → Alert notifications: the Panic alarm sound section is there
    with the help line, "Phone's alarm sound" checked, whether the switch
    is on or off; the same on a wearer's and a guardian's account.
51. Preview each sound with its play button: it plays, stops by itself
    after about 4 s, and the choice does not move. Tap another mid-preview:
    the first stops, the second plays cleanly. Tap Stop: silence at once.
52. Compare each tone's loudness with the phone's own alarm sound (the
    first row) at the same alarm volume; note any that need
    `TONE_GAIN_DB`.
53. Pulse, buzzer and chime have gaps between loops: expected (pulse 480 ms,
    buzzer 200 ms, chime's decay tail). Siren and two-tone loop with no gap.
54. Tap a row: it is checked, saved and played. Leave the screen mid-preview
    (Back), press Home mid-preview, rotate mid-preview, turn the screen off
    mid-preview: silence at once each time, and nothing plays on return.
55. Pick Chime, force-stop the app, reopen the screen: Chime is still
    checked.
56. Fresh install (or Clear storage): "Phone's alarm sound" checked, and a
    panic plays the phone's own alarm sound.
57. Primary guardian's phone, watch on, Buzzer chosen: a panic from the
    Mock Sender loops the buzzer; Acknowledge stops it. The sound still
    stops at 5 minutes when nobody acts.
58. Start a preview, then trigger a real panic (or the Mock Sender's Test
    alarm): the preview stops, the alarm plays the chosen sound, the play
    buttons are greyed with "An alarm is ringing. Previews are paused.",
    and tapping them does nothing. Once it stops, previews work again.
59. Change the choice while an alarm rings: the ringing alarm keeps its
    sound; the next one uses the new sound.
60. Mock Sender → Test alarm: it plays the chosen sound (expected), and
    previews are blocked for its 5 s.
61. Alarm volume at zero: neither the real alarm nor the preview makes a
    sound (expected; the vibration still comes with a real alarm). Phone
    on silent or vibrate with the alarm volume up: note that both still
    play on the alarm stream. Media volume at zero: no effect on either.
62. A supporting guardian on the same panic: the ordinary silent panic
    notification, unchanged, whatever sound that phone has chosen.
63. During a preview, take a phone call (or start another app's audio):
    the preview stops; the Stop icon may stay up to 4 s (known limit).
