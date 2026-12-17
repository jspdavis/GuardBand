package com.example.guardband.ui.changelog

/**
 * One milestone in the app's progress: a day on which work landed on
 * `mvvm-main`.
 *
 * @param date    ISO `yyyy-MM-dd`, the day the work landed. Parsed only for
 *   display and for `ChangelogTest`'s
 *   ordering check.
 * @param title   What the milestone was, in a few words.
 * @param changes One line per change, written for the team and the
 *   instructor rather than for an end user.
 * @param commit  The short hash of the last commit of the milestone on
 *   `mvvm-main`, so a line can be traced back with `git show`.
 */
data class ChangelogEntry(
    val date: String,
    val title: String,
    val changes: List<String>,
    val commit: String
)

/**
 * The app's progress log, newest first, shown by [ChangelogActivity].
 *
 * Built from the `mvvm-main` history, grouped by the day work landed. The
 * app has no release versions yet (`versionName` is still 1.0), so a date is
 * the honest label.
 *
 * **Kept in Kotlin rather than `strings.xml`** because it is a document that
 * grows with the code, not screen copy: one entry per milestone, appended in
 * the same commit as the work it describes, and checked by `ChangelogTest`.
 * When something merges into `mvvm-main`, add or extend the entry for that
 * day at the top.
 */
object Changelog {

    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            date = "2026-12-17",
            title = "Pair the band by its QR code, a live tracking link fed by the band, and a cancel that stops the alarm",
            changes = listOf(
                "Pairing a band: scan the QR code on the band's screen (the app asks for the camera the first time), or type the band id as before.",
                "The band itself now feeds the wearer's live tracking link during a panic, so emergency contacts can watch it with no app.",
                "The wearer cancels a panic by tapping the band's button twice within 2 seconds, instead of holding it for 5 seconds. Holding it during a panic does nothing. The Mock Sender's band button works the same way.",
                "A cancel now stops the panic alarm on the primary guardians' phones within seconds, and the notification turns calm. The check-in it sends follows as usual.",
                "The bench band has no GPS or 4G module for now: the laptop gives it its position, otherwise a simulated one near Cebu City."
            ),
            commit = "11dd5c2"
        ),
        ChangelogEntry(
            date = "2026-12-16",
            title = "Swipe between tabs, a band you can tap and flick, and clearer empty screens",
            changes = listOf(
                "Swipe in from the left or right edge of the screen to move between Track, Safety and Device. The tabs slide along under your finger. Tapping the bar works as before.",
                "On the Device tab, tap the band to make it larger in the middle of the screen; tap again, or press Back, to put it back. Double-tap to zoom in or out. Let go of the band while turning it and it keeps turning a little before it stops.",
                "Track's band switcher drops in smoothly, and the screen behind it now darkens instead of turning pale, in light and dark mode alike.",
                "The \"Have a GuardBand?\" step in setup shows the same black band as the Device tab.",
                "Account information says when it could not refresh your account and offers Try again, the Changelog has an empty state, and tapping the bar or moving between Notifications pages fades smoothly (by Ishi)."
            ),
            commit = "a719d6e"
        ),
        ChangelogEntry(
            date = "2026-12-15",
            title = "The band in 3D, the Stitch designs for Settings and Notifications, and screens that fit large text",
            changes = listOf(
                "The Device tab shows the band as a 3D model (by Jehan): drag sideways to turn it, pinch to zoom. It returns to its starting view each time you come back to the tab, and the page still scrolls when you drag up or down on it.",
                "Settings, About, Account information, Alert notifications, Display and the Changelog follow the Stitch designs (by Ishi). The Changelog is a timeline with the newest day marked Latest.",
                "Notifications opens on two rows, Inbox and Alerts. Alerts is the list you had, with its All, Panic, Check-in and Low battery filters. Inbox is for messages from the GuardBand team; none have been sent yet. Back returns from either to the two rows.",
                "With a large font size on a small phone, the consent screen now scrolls instead of hiding its checkbox, so you can always agree. The email screens and the editing dialogs scroll the same way.",
                "Settings rows and the other rows that had shrunk are back to the size used across the app."
            ),
            commit = "5e8beb2"
        ),
        ChangelogEntry(
            date = "2026-12-12",
            title = "The Stitch designs for sign-up, Track, Safety and Device, Track's sheet per band, display names, panics that open Track, a choice of alarm sound, and a live tracking page",
            changes = listOf(
                "Sign-up follows the Stitch designs: mobile numbers lead with the Philippine flag, the invite code is typed into eight boxes, and consent fits on one screen. The keyboard now covers these screens instead of pushing them around.",
                "Track follows the Stitch designs: a fade at the top, the band pill, round controls, a restyled sheet and alert rows, and a red look while a panic is unanswered. The signal card is one short line that fades after 12 seconds, and Track's text is 10% smaller.",
                "The Safety tab follows the Stitch designs. Circles has a Members list (you first, then each guardian with a Primary or Guardian badge) and an Invite card. Contacts are cards of their own. Holding a guardian or a contact opens its dialog (make primary or remove; edit or delete), and removing or deleting still asks once more.",
                "Watching shows a card for each Circle you guard: the wearer's photo, a dot that is green while the band is reporting, where it last was and how long ago, and its battery. View Map opens Track on that band. The band is read only while Watching is on screen.",
                "On your own band, Track's sheet keeps the Circle's members and the recent alerts, and a green plus above the layers button opens Safety → Circles to invite a guardian. No code is made until you tap Create invite.",
                "On a band you guard, the sheet shows the wearer's card: name, battery, where the band last was and when, \"Reporting\" or \"Last seen\" (never \"Online\"), and the last check-in's time. View alerts opens that band's Alert history, and See members shows the Circle's members.",
                "Switching bands collapses the sheet, and collapsed it never shows part of the card's buttons, even for a band that has sent nothing yet.",
                "The Safety tab's empty states have their pictures: one for a phone with no band paired, one for Watching with no Circle guarded.",
                "Dialogs are plain white, or the dark screens' near-black in dark mode, instead of Material's purple-tinted grey.",
                "A display name: a short name your Circle sees instead of your full name. It starts as your first name; change it on the Device tab, where it replaces the emergency contacts count. Clear it to go back to your first name.",
                "Other people now show by their display name everywhere: the Safety tab, Track, alert notifications and \"is on it\". Your full name is shown only to you, and the band's text message still uses your first name.",
                "The Device tab follows the Stitch designs: the band's picture, a band card with a Paired chip, \"Reporting\" or \"Not reporting\" with the battery, and Switch to a new band. The band id, last alert, last position and \"How the band works\" are gone from it.",
                "The display name and phone number editors are Stitch dialogs. To remove your phone number, clear the field and tap Save.",
                "Setup's band picture and the Device tab share one transparent picture that looks right in dark mode.",
                "On Track, the sheet's Manage and See all and the alert rows' text are 5% larger, and the band switcher's dim now covers the bottom bar too. Tapping there closes it.",
                "When a band you guard sends a panic while the app is open, the app goes straight to Track on that band, red, from any tab or screen. It happens once per panic: go elsewhere afterwards and it does not pull you back. Check-ins, low battery, your own band's panic and a panic already acknowledged or resolved never move the screen.",
                "Opening the app within 5 minutes of a panic nobody has answered also goes to it. If you are typing in a dialog, it stays open with what you typed and Track is behind it. On another screen such as Account information, the move waits until you come back.",
                "Tapping a panic notification for a band you guard, the alarm included, opens Track on that band instead of the incident; it still stops the alarm, and Track incident is one tap away. If a second wearer's panic comes in, the app moves to that one.",
                "Settings → Alert notifications has a Panic alarm sound: the sound your phone loops when you're a primary guardian and a band you guard sends a panic. The phone's own alarm sound stays the default; Siren, Pulse, Two-tone, Chime and Buzzer are the others.",
                "Tap a sound to choose it and hear it, or its play button to hear it without choosing. A preview plays on the alarm stream, as the real alarm will, for 4 seconds, and stops when you leave the screen. A real panic alarm stops it, and no preview plays while one rings. If a chosen sound ever fails to play, the alarm uses the phone's own sound, so it is never silent.",
                "Add from your Circle, on the Safety tab's Contacts, is a Stitch dialog: pick several guardians at once, each shown with their photo and number. Someone already in your contacts is greyed out and says Added. Add saves them straight away, up to the three the band texts; hold a contact afterwards to edit it.",
                "A live tracking page for your emergency contacts, who have no app: during a panic your band publishes where you are, and anyone with your band's link can watch it on guardband-aae65.web.app/live, with no sign-in. It shows your first name, a red PANIC ACTIVE, the position and recent path on a map, the battery and the times.",
                "The page shows no location outside an incident: it says the incident ended once the band cancels or its 30 minutes of tracking are over, goes amber after 3 minutes without an update, fades the position after 30, and stops showing anything 2 hours after the last update. The link is unguessable and never sent to the server.",
                "Safety → Contacts has a Live tracking link card for the wearer, with Share and Copy. The band's panic text now carries the link as well as the Maps link. Guardians follow the incident in the app and see no card.",
                "The Privacy Notice is at 1.9 and says who can see the page. Everyone agrees to it once more the next time they open the app."
            ),
            commit = "85d0ffd"
        ),
        ChangelogEntry(
            date = "2026-12-11",
            title = "The new look from the Stitch designs, a clearer Safety tab, the band always on the map, and alert notifications offered",
            changes = listOf(
                "The app uses the Inter font and the Stitch colours throughout. Splash, Login, the consent screen and setup are rebuilt from the Stitch mockups, and setup ends on a \"You're all set\" screen.",
                "A new Welcome screen shows once, the first time the app is opened after installing it.",
                "Signing up is always light, whatever the phone's dark mode or the Display setting: Splash, Welcome, Login, consent and setup. Everything after it follows the theme.",
                "The contact editor has First and Last name fields, still saved as one name, and contact rows show initials, a spaced-out number and a menu with Edit and Delete.",
                "The Safety tab shows one section at a time, picked from three pills: Circles (who watches over you and the invite), Contacts (who the band texts) and Watching (the Circles you guard).",
                "The bell's notifications can be filtered: All, Panic, Check-in or Low battery.",
                "The Device tab offers Pair a band only when no band is paired, inside the band card where \"Coming soon\" used to be.",
                "Track's empty map no longer says \"No active alert\", and the member strip no longer shows a status dot beside each person.",
                "Single Circle (10 Dec) and this design work are merged into mvvm-main.",
                "Alerts are read by type, so a long tracking session no longer pushes a panic off Track and Alert history. This needs the new type index in the database rules, which is published.",
                "Track always shows the band's face at its last known position, however old: red while a panic is unanswered, amber with a check badge once a guardian acknowledges it, grey with \"Last seen\" after 30 minutes of quiet. A band that never sent a location shows \"No location yet\".",
                "The signal card says \"Panic acknowledged\" or \"Panic resolved\", shows the battery reading on a low-battery alert, and warns \"Battery low\" under a check-in or an open panic. A low-battery alert no longer ends a panic on Track.",
                "Privacy Notice 1.7 says the last known position now stays on the map. Existing accounts are not asked to agree again.",
                "Setup offers alert notifications after joining a Circle, and after a wearer pairs a band. The invite text and the invite cards tell guardians to turn them on.",
                "A guardian made a primary guardian is asked once to turn on alert notifications, naming the wearer. If the phone blocks GuardBand's notifications, the button opens the phone's settings.",
                "A primary guardian whose alert notifications are off sees a reminder on Track until they are turned on."
            ),
            commit = "2aee0aa"
        ),
        ChangelogEntry(
            date = "2026-12-10",
            title = "Privacy Notice 1.6 and the panic SMS left to the band",
            changes = listOf(
                "Privacy Notice 1.6 (written, not yet published): the band keeps a copy of up to three emergency contacts and the wearer's first name, contacts are a name and a number, and Pick from contacts copies only the one you tap. Everyone is asked to agree again once.",
                "The consent screen says GuardBand does not read your phone's contact list.",
                "The unused phone-side panic SMS code is gone: the band sends the text, never the phone.",
                "The database rules for the band's copy of the contacts are published.",
                "One Circle per band: pairing makes it, named after the wearer, and the Safety tab manages it (guardians, invites made only on a tap, Leave). New Circle, rename, Manage Circle and Delete Circle are gone.",
                "A wearer can choose up to three primary guardians. Both roles can add a phone number, which a guardian shares with the wearer only.",
                "A primary guardian's phone rings for a panic on a band they guard, on the alarm sound, until someone acknowledges it, the incident is opened or resolved, or 30 minutes pass. Acknowledge works from the notification without unlocking the phone, and the screens say who is on it.",
                "The single-Circle database rules are published. This work was on feature/single-circle and was merged into mvvm-main on 2026-12-11."
            ),
            commit = "95be1ed"
        ),
        ChangelogEntry(
            date = "2026-12-09",
            title = "Safety tab: three contacts, the band's copy, the simulated SMS",
            changes = listOf(
                "The Safety tab holds up to three emergency contacts. Add one with Pick from contacts (the phone's own picker; GuardBand never reads the contact list) or by typing the number.",
                "Search, the relationship field, the Emergency star and the Assigned guardian card are gone.",
                "Every change also updates the band's own copy of the contacts, which it texts on a panic. A contact the band will not text, such as a number from abroad, says why.",
                "Pairing a band copies the contacts onto it; pairing another clears the old band's copy, and Delete account wipes it.",
                "Debug only: the Mock Sender reads its band's copy and shows the panic text it would send each contact. Nothing is sent."
            ),
            commit = "d314895"
        ),
        ChangelogEntry(
            date = "2026-12-07",
            title = "Fixes from the two-phone test: Circles, invites and the map",
            changes = listOf(
                "A guardian removed from a Circle stops seeing its band straight away: its alerts, pins, panic and map go, and a new invite code no longer brings them back.",
                "Invite codes read XXXX-XXXX everywhere, in the share message too, and the join field adds the hyphen as you type. Any case, with or without the hyphen, is accepted.",
                "The Circle's owner can delete it from Manage Circle; guardians leave. A wearer can make another Circle from Track (New Circle), and several Circles can share one band.",
                "A Circle is never made for you. Pairing a band from the Device tab goes back to the tabs, and the Circle step during setup is optional (Skip for now). A wearer makes one from Track's switcher (New Circle).",
                "The Track map is always shown. The band, its pins and its position appear only during a panic or a tracking session; otherwise the map is empty, with \"No active alert\".",
                "\"You\" is now \"My band\".",
                "Track's status card is gone. The card above the alerts shows what the band last sent: a check-in, a panic or low battery, and how long ago. Tap it to see where on the map; after a panic, the band's picture there offers View incident.",
                "A check-in now shows on the map by itself, at the place it was sent, for 30 minutes, or until a newer alert, another band or another tab. Low battery still shows only when tapped.",
                "Only a Circle's owner sees its invite code, shares it or makes a new one. Guardians see the members and Leave Circle.",
                "Deleting a Circle asks twice: the warning that everyone loses access, then a last dialog that names the Circle and says it can't be undone.",
                "An invite code or link for a Circle you are already in no longer offers Join: the code says \"You're already in this Circle\", and the link opens that Circle on Track.",
                "A guardian who leaves a Circle can join again with the same code while it is still valid. Being removed by the owner cancels the code, and the owner can cancel one at any time with Regenerate.",
                "Manage Circle now explains why the owner has no Leave: the Circle shares their band, so it can't be handed to someone else, and deleting it ends it for everyone. The first delete dialog says the same.",
                "Circles and roles are merged into mvvm-main, and their database rules are published."
            ),
            commit = "98453e9"
        ),
        ChangelogEntry(
            date = "2026-12-06",
            title = "Circles and roles: wearers and guardians",
            changes = listOf(
                "A Circle now belongs to one wearer and their band. The wearer pairs a band and creates the Circle; everyone else joins as a guardian with an 8-character invite code (XXXX-XXXX, valid 24 hours) or an invite link.",
                "After the first sign-in and consent, a new account chooses a role: \"I wear a GuardBand\" (pair a band, create a Circle, share its code) or \"I look out for someone\" (join a Circle).",
                "Emergency contacts are no longer a sign-up step. A wearer can add them in an optional last setup step, right after sharing the invite (Skip for now or Continue, no minimum), or any time on the Safety tab. A wearer with none sees a prompt on Track that can be dismissed.",
                "Track shows one band at a time, picked from the pill at the top: You, then each Circle you guard. A status card leads (panic, reporting, quiet, never reported), and the map appears only during a panic or a tracking session.",
                "Alert notifications follow every band you guard. A guarded band's alert names its Circle, never a person or a place, and tapping one opens Alert history on that band.",
                "Panic status chips are stored per band and can be changed only by the wearer and their guardians. Clear history is gone.",
                "Delete account also removes your Circles, your place in other Circles, and your band's alerts and location history.",
                "Accounts that agreed to an older Privacy Notice are asked to agree to version 1.5, which covers Circles, roles and the stored photo link.",
                "The old watcher connections, the unused Connect dialog and the old sign-up screens were removed.",
                "This work was on the feature/circles-roles branch; it was merged into mvvm-main, with its database rules published, on 2026-12-07."
            ),
            commit = "655bebc"
        ),
        ChangelogEntry(
            date = "2026-12-05",
            title = "Google-only sign-in, a simpler Track selector, the Safety tab and tighter sharing rules",
            changes = listOf(
                "Sign-in is Google only. The login screen shows the GuardBand picture on a green panel, with one Sign in with Google button below it.",
                "Email sign-up, Forgot Password and Change Password are gone. An email-and-password account made before today can still open a reset or verification link from its email, and Delete account still asks for its password.",
                "The selector at the top of Track shows only the Circle or person you are viewing, lines up with the gear and bell, and opens as a drop-down.",
                "In the selector, My Band is now called You.",
                "The map button that fit every Circle member on screen is gone.",
                "The Contacts tab is now called Safety, with a shield icon.",
                "Database rules were tightened for Circles and connected accounts: joining a Circle or watching someone needs a real invite code, and watchers can no longer read emergency contacts. These rules are not published yet.",
                "Once they are published, entering someone's code needs this version of the app."
            ),
            commit = "d297a04"
        ),
        ChangelogEntry(
            date = "2026-12-03",
            title = "Circles: watch a group on one map",
            changes = listOf(
                "Create a Circle, or join one with a 6-character invite code. Track can switch between a Circle and your own band.",
                "In a Circle, the map shows a marker for each member with a button to fit everyone on screen, and the bottom sheet has Members and Alerts tabs.",
                "Circle management: rename the Circle, copy, share or regenerate its code, remove a member, or leave.",
                "Profile pictures now show for the people you monitor.",
                "Still being finished: the database rules and the Privacy Notice for Circles, and removing Circle data when an account is deleted."
            ),
            commit = "74bf7dc"
        ),
        ChangelogEntry(
            date = "2026-11-28",
            title = "The Mock Sender moves inside the app",
            changes = listOf(
                "On a debug build, the Mock Sender is a screen of the app: Track, the gear, Settings, then Mock Sender at the foot of the list, with a back arrow that returns to Settings.",
                "Its separate launcher icon is gone, so the phone that plays the band signs in like any other. That means a verified email address and a recorded consent on that phone before it can send a panic, where the icon needed neither.",
                "A release build has no trace of any of it: no row, no screen and no way in."
            ),
            commit = "0f0f810"
        ),
        ChangelogEntry(
            date = "2026-11-24",
            title = "Band claiming lands, Google sign-in says what went wrong, and the map gets faster",
            changes = listOf(
                "Continue with Google no longer claims the phone has no Google account when the real cause is something else. An unregistered signing certificate and a provider that has paused prompts now read as themselves, and only the genuinely account-less case asks you to add an account.",
                "A debug build logs which of the three it was, under tag GoogleIdTokenProvider, so a developer on a new machine can see that their debug SHA-1 is missing instead of guessing. The log carries no account, email or provider text, and a release build logs nothing.",
                "Claiming your own band and connecting to a Google account were confirmed working on a device, and this branch - the demo band fix, Privacy Notice 1.4 and the sign-in fix - merged into the main development branch.",
                "The map keeps its place. Leaving Track for another tab and coming back no longer reloads it, and changing the app's theme no longer throws the map back to the default city view before jumping to the band - it reopens where you left it, at the zoom you left it.",
                "The map only redraws what changed. A new alert now moves one pin instead of rebuilding all ten, so nothing flickers; the band's marker stops re-animating every half minute while the band stands still; and an update from the band that repeats what the app already knows is ignored instead of redrawing the screen.",
                "A long panic route draws faster. The trail of tracking points is thinned to the points that give it its shape, at a tolerance smaller than the band's own GPS error, so the route a guardian reads is the same one.",
                "The map takes far less of the phone. Stored map tiles were allowed up to 600 MB and are now a share of the free space, between 16 and 64 MB; phones with little memory keep fewer tiles in memory; and a tile that comes back damaged or is not really a map tile is refused instead of being drawn and kept."
            ),
            commit = "c4e798a"
        ),
        ChangelogEntry(
            date = "2026-11-18",
            title = "Privacy Notice 1.4: your band and the people you connect with",
            changes = listOf(
                "The Privacy Notice now covers claiming your own band, invite codes and watchers, what a watcher can see, panic statuses, and what Delete account leaves behind. New consents are recorded against 1.4.",
                "The Mock Sender can copy its band id, to paste into My band."
            ),
            commit = "aed0d22"
        ),
        ChangelogEntry(
            date = "2026-11-11",
            title = "The demo band is back; claim your own band by its id",
            changes = listOf(
                "Every screen shows the shared demo band again for an account that has not claimed a band of its own. Since 10 November they had been showing an empty band.",
                "Device tab, Pair a band, My band: type the id your band shows (the Mock Sender's screen, or STATUS on the band's Serial Monitor) and it becomes the band your account wears, on Track, the Device tab and in notifications.",
                "A friend you watch who has not set up a band yet is listed in the switcher as having no band, instead of showing an empty map.",
                "Docs brought up to date with the 5 and 10 November work, with the next steps in the handoff. The IDE's device-picker file is no longer kept in the repository."
            ),
            commit = "a915d56"
        ),
        ChangelogEntry(
            date = "2026-11-10",
            title = "Connect with other accounts by invite code; a wearer switcher on Track; incident status",
            changes = listOf(
                "Device tab, Pair a band now opens Connect: a wearer can share a 6-character invite code, valid for an hour, and a friend who enters it starts watching that wearer.",
                "Track has a switcher at the top showing whose band is on the map (My Band or a connected wearer) and whether they are Safe, in a Panic Alert, or Offline. Tapping it switches wearer or connects a new one.",
                "Panics show a status chip, Active, Acknowledged or Resolved. In Alert history and the Incident view, tapping it changes the status for everyone watching.",
                "Still being finished: the app now looks for each account's own band rather than the shared demo band, and no band writes there yet, so the screens can show no data. The database rules and the Privacy Notice for connected accounts are also still to be settled."
            ),
            commit = "5f0b254"
        ),
        ChangelogEntry(
            date = "2026-11-05",
            title = "Alert history by date, without the 50-alert limit",
            changes = listOf(
                "Alert history and the notifications inbox group alerts under Today, Yesterday, and then each date, instead of one Older heading.",
                "Alert history no longer stops at 50 alerts, and the inbox shows the band's whole history.",
                "Alert history has a Clear history button with a confirmation. The database keeps the band's history append-only, so for now it is refused."
            ),
            commit = "653f29f"
        ),
        ChangelogEntry(
            date = "2026-11-04",
            title = "Bands sign in as themselves; the database only lets a band write its own alerts",
            changes = listOf(
                "The band prototype and the Mock Sender each sign in to Firebase as their own band, with a band id of their own that they keep across restarts. Every alert they send carries that sign-in. This is the second step of pairing a band to an account.",
                "The database rules now let a band write alerts only under its own band id, so nobody else can send fake alerts in its name. The shared demo band, guardband-001, stays open until bands can be paired, so the demo works exactly as before.",
                "The Mock Sender shows its band id, can switch to sending under that id instead of the shared demo band, and can start over as a new band. Its status line says whether each alert was sent signed in.",
                "The band prototype now checks that it is really talking to Google's servers before it sends anything, using Google's root certificates.",
                "Nothing changes in the app itself: it still shows the shared demo band."
            ),
            commit = "e0c3e55"
        ),
        ChangelogEntry(
            date = "2026-11-02",
            title = "One set of tabs for everyone again; new Track and Contacts icons; groundwork for pairing bands to accounts",
            changes = listOf(
                "Guardian and wearer roles, tried on 1 November, were taken out again: anyone can wear a band and watch others at the same time, so everyone gets the same three tabs, sign-up has no role step, and no account is locked out of the app. Who watches whom will come from pairing bands to accounts.",
                "The Contacts tab opens with your assigned guardian: the first contact you starred, with a Call button that opens the dialer.",
                "The test panic button and the Acknowledge and Resolve options on alerts are gone for now. Texting emergency contacts from the phone waits until bands can be paired, so no build sends an SMS.",
                "New icons on the bottom bar: a location pin for Track and a pair of people for Contacts.",
                "Groundwork for pairing: the app now reads which band to show from one place, ready for accounts with their own bands and friends' bands. Nothing on screen changed.",
                "Housekeeping: a stray copy of the project that had been committed by mistake was removed from the repository."
            ),
            commit = "875255a"
        ),
        ChangelogEntry(
            date = "2026-10-28",
            title = "The first band prototype sends real alerts; a place for the band on the Device tab; tidier Device tab; filter chips in GuardBand colours",
            changes = listOf(
                "The first band prototype works: an ESP32 board with one button and three lights sends real panics, check-ins, low-battery alerts and location updates to the app over Wi-Fi, with the same button gestures as the Mock Sender. Red lights for a panic and blinks fast if a send fails, yellow blinks while it is sending its position after a panic, and green lights for a check-in. Until the band has its own GPS, the laptop it is plugged into supplies its position.",
                "The Device tab has room for a picture of the band at the top, which you will be able to drag to turn it round. For now it shows a simple drawing of the band that stays still; the turning version arrives once the band's 3D renders are ready.",
                "The Device tab's text is a size smaller, so more of it fits on screen.",
                "Your picture on the Device tab stays perfectly round, including after switching between light and dark mode.",
                "The relationship filters on the Contacts tab are GuardBand green when selected (white in dark mode) instead of a default purple.",
                "The Device information row is gone from Settings; open the Device tab from the bar at the bottom.",
                "The Notifications header no longer shows the GuardBand logo.",
                "917 unit tests pass."
            ),
            commit = "d2553f4"
        ),
        ChangelogEntry(
            date = "2026-10-27",
            title = "The Device tab; the Incident view; the Mock Sender plays the band; map layers; the re-centre button; alert pins on the map; a check-in card; Change password moves into Account information; contacts tap to edit, hold to delete",
            changes = listOf(
                "The Profile tab is now the Device tab. It shows your band: whether it is reporting right now or when it was last seen, its battery (orange at 20% or below), its last alert with the time and place, and the place it was last at (or \"On the move\" while it is sending its position after a panic). Below that: how you sign in, whether your email is verified, and how many emergency contacts you have and how many are starred (tap to open Contacts). Your picture, name and email sit at the top, with your initials if there is no photo. \"Pair a band\" is there, marked Coming soon, and a short card explains the band's button. Settings' Device information row opens this tab instead of saying Coming soon.",
                "New Incident view: tap a panic in the recent-alerts sheet or in Alert history, tap a panic's pin on the map, or tap your band's marker and choose \"View incident\". It shows the panic on a map with the path the band reported afterwards, and when it happened, where, the battery, and how many location updates have come in since (or that none has yet). Back returns to where you opened it.",
                "A panic's pin is never replaced by a later check-in or low-battery alert from the same spot.",
                "The Mock Sender (the test app that stands in for the band) now works like the band: one button, where holding it for 1.5 seconds sends a panic and starts sending the band's position every 5 seconds for 30 minutes, a double-press sends a check-in, and during a panic holding it for 5 seconds cancels the panic and sends a check-in. A battery slider sets the battery level, and dropping it to 20% sends a low-battery alert.",
                "Track's map shows where recent alerts happened: a small pin for each of the latest ten panics, check-ins and low-battery alerts, in the same colours and symbols as the alert list. Alerts sent from the same spot share one pin, the newest. Tap a pin to see what it was and when (\"Panic, 5 min ago\"); tap anywhere else to close it. Your band's own marker always stays on top.",
                "Track's layers button opens a picker with five maps: Auto (streets, dark in dark mode), Street (always light), Satellite, Outdoor (terrain and trails) and Topo (contour lines and hill shading). The map reopens on the one last picked.",
                "Track's check-in pill became a card: a \"Last check-in\" heading over \"5 min ago\", beside a coloured symbol (a green tick once a check-in has arrived, a warning when check-ins cannot be read).",
                "Alert rows, Alert history's latest card and the recent-alerts sheet were restyled: rounder cards, a slightly larger type badge and a bolder sheet header.",
                "Tapping a contact anywhere on its card opens the editor; the separate pencil button is gone. The add and edit dialogs, in Contacts and in sign-up, share one layout with its own title and Cancel and Save buttons.",
                "The round button on Track is now a target. A tap brings the map back to the band's last known position, zooming back in if you had zoomed far out. It no longer opens Google Maps.",
                "Privacy Notice version 1.3 drops the Google Maps row, since the app no longer hands anything to Google Maps. New consents are recorded against 1.3.",
                "Change password moved from Settings into Account information. A Google account sees \"Managed by Google\" there instead, since its password is Google's.",
                "Settings rows run edge to edge, and Account Information and Device Information are title-cased.",
                "Holding a contact asks to delete it. The contact editor, the Notifications header (now with the logo) and the splash logo were tidied.",
                "Signing out clears the cached Google photo, so the next account never sees the last one's picture.",
                "The MapTiler logo sits straight on the map, with no white box behind it: white lettering on the dark map and Satellite, dark lettering on the light map.",
                "Alert notifications show the GuardBand logo in the status bar instead of a bell, as a one-colour outline (Android draws that icon in a single colour).",
                "Housekeeping: lint passes again (a mock sender string), and Visual Studio's workspace files are no longer in the repo. 880 unit tests pass."
            ),
            commit = "376c406"
        ),
        ChangelogEntry(
            date = "2026-10-26",
            title = "The Privacy Notice and delete-account page published as final; the unit tests finish again",
            changes = listOf(
                "The Privacy Notice (version 1.2) and the delete-account page are live without their DRAFT banners. They now name MapTiler, Google's place names and the Google profile picture, the alert notifications, email verification and the Emergency mark, and give the new Delete account path through Account information.",
                "New sign-ups and consents are recorded against notice version 1.2. Accounts that agreed to an earlier version keep it and are not asked again.",
                "Password-reset and verification links open the app on four developers' builds, up from one.",
                "One sign-up test still counted up to the old contact limit. With the limit removed it never finished, which locked the build folder; it now checks that there is no limit. 727 unit tests pass.",
                "The layout for a map-type picker was added, ready for the layers button (wired up the next day)."
            ),
            commit = "64e666f"
        ),
        ChangelogEntry(
            date = "2026-10-25",
            title = "Dark-mode buttons",
            changes = listOf(
                "The round top buttons on Track, Contacts and Profile are dark green with white icons, instead of white with green icons."
            ),
            commit = "f6774e7"
        ),
        ChangelogEntry(
            date = "2026-10-24",
            title = "Contacts and Settings fixes",
            changes = listOf(
                "The Contacts list scrolls properly, and the filter chips' layout was fixed.",
                "Every Settings row can be tapped anywhere along its width, not just on its label.",
                "The top-bar buttons look right in dark mode."
            ),
            commit = "6370441"
        ),
        ChangelogEntry(
            date = "2026-10-23",
            title = "Contacts redesigned",
            changes = listOf(
                "Contacts has a search box and filter chips by relationship (Emergency, Family, Parent, Sibling and so on).",
                "A star marks a contact as Emergency: it moves to the top of the list and gets a badge. It does not change who the band texts.",
                "There is no upper limit on contacts any more; at least one is still required."
            ),
            commit = "a10fdbd"
        ),
        ChangelogEntry(
            date = "2026-10-22",
            title = "Change password",
            changes = listOf(
                "A Change password screen, opened from Settings: the new password, checked against the same rules as sign-up, then the current one to confirm it is you."
            ),
            commit = "7a0b26d"
        ),
        ChangelogEntry(
            date = "2026-10-21",
            title = "A real Notifications inbox; double-press check-in on the mock sender",
            changes = listOf(
                "The Notifications screen (the bell) lists the band's alerts, newest first under day headings, with place names and \"5 min ago\" times, instead of the sample message. Tracking updates are left out.",
                "The mock sender has a Double-press Check-in button: two taps within 2 seconds send a check-in, as the band's double-press will (FR-10). A single tap times out and says so."
            ),
            commit = "3fb02d0"
        ),
        ChangelogEntry(
            date = "2026-10-20",
            title = "A sample notification in the inbox; place names on alerts; matching top buttons; alert rows redesigned; Settings reorganised; dark mode",
            changes = listOf(
                "For testing, the Notifications screen (the bell) shows one sample message, \"Welcome to GuardBand\", instead of \"No notifications yet.\" It is fixed text, not real data.",
                "Alerts say where they happened as a place (street, barangay, city) instead of latitude and longitude, on Track's panel, Alert history and its latest card. The coordinates show only while the name loads or if none can be found.",
                "Contacts and Profile have the same smaller settings and notifications buttons as Track, in the same place, so they no longer jump when you switch tabs.",
                "Alert rows are redesigned: the type's symbol on a pale circle of its colour, a pale red card for a panic, the place with a pin, and the battery with its own symbol (orange at 20%, a bolt while charging).",
                "Track's panel and the latest card say \"5 min ago\"; Alert history groups its rows under Today, Yesterday or a date. The times move on by themselves.",
                "Account information and Changelog have the white background the other screens already had.",
                "Alert notifications has its own screen, opened from its Settings row; the watch's notification opens it too.",
                "The Privacy Notice moved into a new About screen, with the app's version. Display (for dark mode, to come) and Device information are placeholder rows.",
                "In Settings a chevron now means the row opens another screen of the app; a row that opens a web page has none.",
                "Dark mode: Settings → Display offers Use phone setting, Light or Dark. Every screen has a dark look (placeholder colours for Jul to tune), and the Track map switches to MapTiler's dark style.",
                "727 unit tests, up from 668."
            ),
            commit = "67988c4"
        ),
        ChangelogEntry(
            date = "2026-10-19",
            title = "Alerts move onto the Track tab; Track's controls tidied; MapTiler map tiles and logo; Settings tidied; alert notifications",
            changes = listOf(
                "The bottom bar has three icons: Track, Contacts and Profile. The Alert tab is gone.",
                "Track shows the newest three alerts in a panel over the bottom of the map, which can be collapsed.",
                "See all on that panel opens Alert history, the full list that used to be the Alert tab. Back returns to Track.",
                "The panel and Alert history share one alerts reader, so they always agree and the database is read once.",
                "The recent-alerts panel is a bottom sheet you drag up and down; collapsed it shows only its header.",
                "The white Navigate pill is gone. The round arrow button navigates on a tap and re-centres the map on a long-press.",
                "Track's top bar is Settings on the left and Notifications on the right, like the other tabs; its profile picture is gone.",
                "The Contacts tab's icon is a phone.",
                "The Track map's tiles come from MapTiler instead of OpenStreetMap's public servers. Each developer keeps the key in local.properties; without one the map says \"Map unavailable\" and loads nothing.",
                "The map shows its credits (© MapTiler © OpenStreetMap contributors, each a link), which shrink to an ⓘ button after 5 seconds or the first pan.",
                "The MapTiler logo, which MapTiler's free plan requires, sits bottom left of the map and links to maptiler.com. Unlike the credits it never shrinks away.",
                "The ⓘ button is a full 48dp touch target; the check-in pill above it moved up slightly to make room.",
                "On a narrow screen or with a large system font, the map credits move onto their own line above the MapTiler logo instead of running into it; the check-in pill only moves up if the credits need two lines.",
                "Settings has one privacy row, Privacy Notice; the \"Privacy & security\" placeholder, which only said \"Coming soon\", is gone.",
                "Settings, Contacts, Profile, Notifications and Alert history have a white background, and the Settings rows no longer sit in a raised card.",
                "Every screen with a top bar (Settings, Notifications, Alert history, Account information, Changelog) has a thin line under it.",
                "Database rules reviewed against every path the app uses (docs/database-rules.md). Proposed, not yet published: band history entries can be added but no longer overwritten or deleted. Whether to require sign-in to read the band's data is still to be decided.",
                "The band's marker on the Track map is a round picture with a white ring and a pointer: your Google photo, or your initials if you signed up with email. The tip of the pointer is the band's position.",
                "Alerts show a symbol in their colour instead of a dot: a red octagon for a panic, an orange warning triangle for low battery, a green tick for a check-in, and a grey question mark for a type the app does not know.",
                "Track's four round buttons are the same smaller size, and the notifications bell lines up with the map buttons below it.",
                "Settings has an Alert notifications switch, off by default. Turned on, the phone shows the band's panics, low-battery warnings and check-ins as notifications, even with the app closed and the phone locked. No server and nothing paid: the app keeps watching the database itself, with a small \"Watching your band\" notification while it does.",
                "The phone asks for the notification permission only when the switch is turned on. Panic notifications are silent (one short buzz), so the phone does not draw attention to the wearer; no notification shows a location or a name, and a lock screen set to hide sensitive content shows only \"New alert from your band\".",
                "Tapping an alert notification opens Alert history, after the usual sign-in checks.",
                "668 unit tests, up from 576 (the Track avatar's tests went with it)."
            ),
            commit = "eda6ae0"
        ),
        ChangelogEntry(
            date = "2026-10-15",
            title = "Avatar and profile fixes",
            changes = listOf(
                "The Profile tab shows the same Google photo as the Track avatar; both share one avatar binder in ui/avatar.",
                "The photo is clipped to a circle and no longer flashes as a square on a new Google account.",
                "The band status panel (Reporting, Last seen, battery) was removed from the Track screen; the Check-in pill is its one status line.",
                "576 unit tests, up from 572."
            ),
            commit = "0b8db04"
        ),
        ChangelogEntry(
            date = "2026-10-14",
            title = "Google photo, check-in status, account safety, consent gate",
            changes = listOf(
                "The Track avatar shows the Google profile photo, cropped to a circle; email accounts keep the default icon.",
                "Coil 2.7.0 added as the image loader, pinned to an exact version. No new permission in the release manifest.",
                "The photo URL is chosen by a pure AvatarPhoto helper: Google sign-in only, https only, resized for the avatar.",
                "Tapping the Track avatar opens the Profile tab.",
                "Top-bar Settings and Notifications buttons set to an explicit 40dp on every tab.",
                "This Changelog, under Settings.",
                "The Check-in pill shows the wearer's latest check-in (\"Last check-in: 5 minutes ago\") instead of a toast. It is read-only: check-ins come from the band.",
                "Delete account moved into a new Account information screen (Settings), in a danger zone at the bottom.",
                "A half-finished account deletion now resumes on the next sign-in instead of bringing the account back empty.",
                "Email verification: new email/password accounts get a verification email; Account information shows Verified or Not verified, with Resend.",
                "The app handles the verification link itself; password-reset links work exactly as before.",
                "Email/password accounts must verify their email before using the app: a Verify your email screen replaces the tabs until they do. Google accounts are not affected.",
                "Consent gate: an account with no consent record (made in the Firebase Console, or a Google account whose record went missing) is shown the consent step before the app. Decline signs out and changes nothing.",
                "The app now checks the account's record before showing the tabs; if it cannot (offline), it offers Try again instead of letting the account in.",
                "572 unit tests, up from 396."
            ),
            commit = "af8daab"
        ),
        ChangelogEntry(
            date = "2026-10-13",
            title = "Polish, app icon and contact limits",
            changes = listOf(
                "UI fixes after the redesign, and the GuardBand logo as the launcher icon.",
                "Emergency contacts: minimum 1, maximum 3, since these are the people the band texts first. Add contact became a + button.",
                "Button text in sentence case so TalkBack reads words, not capitals.",
                "Hard-coded greens replaced by colour tokens; two illustrations converted to WebP, about 5.5 MB smaller.",
                "Contact rows got a pencil icon for Edit; dead strings and an unreachable Google shortcut removed."
            ),
            commit = "7fdcb16"
        ),
        ChangelogEntry(
            date = "2026-10-12",
            title = "UI redesign and real GPS in the mock band",
            changes = listOf(
                "Screens restyled to the new design, with new Consent and Welcome pages.",
                "The debug-only mock sender reports the phone's own GPS fix, standing in for the band's GPS module. The release app still asks for no location permission."
            ),
            commit = "f34487b"
        ),
        ChangelogEntry(
            date = "2026-10-11",
            title = "Account deletion, in-app password reset and privacy",
            changes = listOf(
                "Delete account in Settings: re-authenticate, remove the profile and contacts, then delete the sign-in, with Retry if a step fails.",
                "Password reset now opens in the app through an App Link, with a live checklist of the password rules.",
                "Privacy Notice and delete-account pages published on Firebase Hosting and linked from sign-up and Settings; consent version 1.1.",
                "Firebase Analytics removed: nothing used it, and it collected an advertising ID.",
                "Database Security Rules deployed, and the Alert history read fixed.",
                "Map tiles fixed: OpenStreetMap had been blocking the app's user agent."
            ),
            commit = "35e8870"
        ),
        ChangelogEntry(
            date = "2026-10-07",
            title = "Live map and the mock band",
            changes = listOf(
                "Track tab shows the band's last known position on an OpenStreetMap map (osmdroid), with Reporting / Not reporting, last seen, battery and Navigate.",
                "The mock sender writes alerts straight to the database the way the band will, and gained a walk mode that moves the marker.",
                "Security Rules drafted in RTDBS-RULES.md."
            ),
            commit = "73993e6"
        ),
        ChangelogEntry(
            date = "2026-10-06",
            title = "Live alerts and the new sign-up",
            changes = listOf(
                "Alert tab reads the band's history live: panic, check-in and low battery are colour-coded; tracking updates are hidden.",
                "Sign-up rebuilt as Account, Name, Contacts, Consent. Nothing is written until Consent, and consent is recorded with a version and time.",
                "The self-reported location field was dropped: the band's GPS is the real location.",
                "Philippine mobile numbers validated strictly, so the band never texts a number that cannot ring."
            ),
            commit = "01ae33d"
        ),
        ChangelogEntry(
            date = "2026-10-05",
            title = "Google sign-in, contacts and profile on Firebase",
            changes = listOf(
                "Continue with Google, using Android's Credential Manager.",
                "Emergency contacts and the profile stored in Firebase Realtime Database, read live.",
                "Phone numbers stored in one format (E.164, e.g. +639171234567) whichever way they are typed.",
                "Sign-up's final write is a single atomic step, so it cannot half-succeed.",
                "59 unit tests."
            ),
            commit = "48a3b44"
        ),
        ChangelogEntry(
            date = "2026-10-04",
            title = "MVVM rebuild and Firebase sign-in",
            changes = listOf(
                "Architecture rebuilt as MVVM: ViewModels with StateFlow, repositories behind interfaces.",
                "Theme: Poppins and Material 3 styles across the sign-in screens.",
                "Home screen with four tabs (Track, Contacts, Alert, Profile) plus Settings and Notifications.",
                "Email and password sign-in on Firebase Authentication; the session survives restarts.",
                "Forgot password sends Firebase's reset email, without revealing which addresses have accounts.",
                "First unit test suite: 32 tests."
            ),
            commit = "5f589e6"
        ),
        ChangelogEntry(
            date = "2026-09-22",
            title = "First MVVM draft",
            changes = listOf(
                "ViewModels and UI states drafted for the main screens. It did not compile, and was rebuilt on 4 October."
            ),
            commit = "e9af6d8"
        ),
        ChangelogEntry(
            date = "2026-09-09",
            title = "MVP prototype",
            changes = listOf(
                "First working structure in the MVP pattern: login, sign-up and a dashboard on in-memory data.",
                "Mock sender prototype, to stand in for the band during demos.",
                "SCHEMA.md: the alert payload the band will send (version 1.0)."
            ),
            commit = "81a954a"
        ),
        ChangelogEntry(
            date = "2026-09-01",
            title = "Project created",
            changes = listOf(
                "Android project set up and connected to the guardband-aae65 Firebase project."
            ),
            commit = "d2bd504"
        )
    )
}
