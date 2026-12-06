# Alert notifications

The wearer's phone shows a system notification when the band raises an
alert, including while the app is in the background and the phone is
locked. Opt-in, from **Settings → Alert notifications**. Added 2026-10-19 on
`feature/alert-notifications`.

The code is `ui/notifications/` (`AlertWatchService`, `AlertWatch`,
`AlertNotifier`, `AlertNotificationDecider`, `AlertNotificationPrefs`), the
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
band"), and the band of each Circle it guards, worded with **the Circle's
name** ("Panic alert from Ana's Circle at …"), in the private text only. A
guardian's phone may want a louder panic channel than the wearer's; that
needs a new channel id, because channels belong to the user once created,
and is not done (`DESIGN: Jul`).

| Type | Channel | Importance | Title | Text (unlocked) |
|---|---|---|---|---|
| PANIC | `alert_panic` Panic alerts | default, **no sound**, one short vibration | Panic alert sent | Your band sent a panic alert at Oct 19, 9:05 PM. / Panic alert from Ana's Circle at Oct 19, 9:05 PM. |
| LOW_BATTERY | `alert_battery` Band battery | default, default sound | Band battery low | Your band is at 18%. Charge it soon. ("Your band's battery is low." without a percent.) / The band in Ana's Circle is at 18%. |
| CHECKIN | `alert_checkin` Check-ins | low, silent | Check-in received | Your check-in at Oct 19, 9:05 PM reached GuardBand. / Check-in from Ana's Circle at Oct 19, 9:05 PM. |
| unknown type | `alert_other` Other band alerts | default | New band alert | Your band sent an alert at Oct 19, 9:05 PM. Open GuardBand to see it. / New alert from Ana's Circle at … |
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
person's name (the user's, a contact's or a Circle member's), the profile
photo (no large icon), the device id or an email. A guarded band's Circle
name is the one name allowed, in the private text only. Each band's
notifications have their own tag (`AlertNotifier.alertTag`, a hash of the
id), so two bands at the same `sequenceId` do not replace each other. The claim "your contacts were texted" is not made either: the
app cannot know it until the firmware reports it.

**Lock screen.** Every alert is `VISIBILITY_PRIVATE` with a public version
reading "GuardBand / New band alert. Unlock to see it." (no Circle name), and all
of them share one status-bar icon (`ic_stat_alert`, the GuardBand mark as a
one-colour silhouette since 2026-10-27; it was a plain bell), so the
status bar does not show a panic octagon either. The public version only
appears when the phone's lock screen is set to **hide sensitive content**; on
"show all content" Android shows the full text, which is why the full text
is kept free of anything sensitive.

**Tap.** Opens `HomeActivity` at Alert history **on the band that alerted**
(2026-12-06), and the watch's own notification opens the Alert notifications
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
  A tap opens Alert history on the band that alerted (§2, "Tap").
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
| `POST_NOTIFICATIONS` | runtime, API 33+ | Any notification on Android 13+. Asked for **when the user turns the switch on**, never at launch. A refusal leaves the switch off and offers "Open notification settings"; the app never asks in a loop. |
| `FOREGROUND_SERVICE` | install-time | The watch. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | install-time | The watch's type on API 34+. |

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
6. Tap a notification: Home → Alert history. Signed out: Login, not the app.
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

## 8. Tests

`AlertNotificationDeciderTest` (every rule in §3), `AlertNotifierTest`
(Robolectric: channels and their importance, the silent panic, content per
type, no coordinates, the private/public split, no large icon, the immutable
tap intent, summary and watch notifications, nothing posted while blocked),
`AlertWatchTest` (`shouldRun`), `AlertNotificationsViewModelTest` (the switch: off by
default, the prompt, a refusal, blocked in settings, off) and
`HomeViewModelTest` (a tapped target waits for the gate and is dropped by
every other outcome).

**Not covered by tests:** the service itself, `ServiceCompat.startForeground`,
the permission prompt and the system settings pages. They need a device.
