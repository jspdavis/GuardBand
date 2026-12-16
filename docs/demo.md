# GuardBand Presentation & Demo Setup Guide

Complete setup, hardware verification, and presentation runbook for the GuardBand ESP32 prototype band, laptop GPS fallback, Android companion app, and live tracking page.

> **Related docs:** [`../README.md`](../README.md#band-firmware-prototype) (firmware overview) · [`device-pairing.md`](device-pairing.md) §11 (QR pairing) · [`web-share.md`](web-share.md) §15 (live tracking page) · [`mock-sender-and-receiver.md`](mock-sender-and-receiver.md) (no-hardware fallback)

---

## 1. Before Presentation Day (Prep at Home)

Do all flashing, credential setup, and pairing ahead of time so nothing needs code changes at the venue.

### 1.1 Firebase Console prerequisites

- **Anonymous sign-in must be ON** (Firebase Console → *Authentication → Sign-in method → Anonymous*). The band signs in as an anonymous user to get its own band ID and write alerts under `devices/{bandId}`.
- **Do not turn on automatic clean-up** of anonymous accounts in Identity Platform, or Firebase can delete the band's identity after 30 days.
- **Debug SHA-1 registered** in Firebase Console (*Project settings → Your Android app → Add fingerprint*) for every developer machine building the debug APK, otherwise Google Sign-In fails with *"Google sign-in isn't set up for this build of the app"*.

### 1.2 Android app build & phones

1. Ensure `app/google-services.json` is intact (points to `guardband-aae65`; never overwrite it from another branch).
2. Ensure `local.properties` (gitignored) contains your MapTiler key:
   ```properties
   MAPTILER_API_KEY=your_key_here
   ```
   Without it, Track displays *"Map unavailable"*. Sync Gradle, build, and install the debug APK (`./gradlew installDebug` or `gradlew.bat installDebug` on Windows) on both the **wearer phone** and **guardian phone(s)**.
3. Sign in with Google on each phone and complete onboarding / consent (`CONSENT_VERSION` 1.9).
4. **Notification & alarm setup (if demonstrating guardian alerts/alarm):**
   - On guardian phone(s), enable **Settings → Alert notifications** and grant notification permission.
   - Make sure the guardian is set as a **primary guardian** (Safety → Circles) if demonstrating the panic alarm sound.
   - Note that the wearer's own panic notification channel is **silent by design** (one short vibration, no heads-up pop-up) so it stays discreet. Mention this during the demo so it is not mistaken for a bug.
5. **Emergency contacts & Live tracking link:**
   - On the wearer's phone, add emergency contacts in **Safety → Contacts** (up to 3).
   - Open **Safety → Contacts → Live tracking link** so the app generates `devices/{bandId}/shareToken`, then copy/send the link to the second phone or laptop browser you will use to show the web view (never expose the raw URL on the projector; see [§7](#7-keep-off-the-projector)).

### 1.3 Network choice (use a phone hotspot)

- **Always use a dedicated 2.4 GHz mobile hotspot** for the ESP32 band. Campus/venue Wi-Fi often uses captive portals (sign-in web pages) or 5 GHz-only bands, neither of which the ESP32 can connect through.
- **Band:** **2.4 GHz only** (ESP32 does not support 5 GHz). On iPhone, enable **Maximize Compatibility** in Personal Hotspot settings.
- Keep **mobile data on** on the Android phones as a backup.

---

## 2. Setting Up the `.ino` File & Wi-Fi Credentials

### 2.1 Arduino IDE & required libraries

1. Install **Arduino IDE 2**.
2. Install the **esp32 by Espressif Systems** boards package via Boards Manager (written for **3.3.12**).
3. Install these libraries via **Library Manager**:
   - **Adafruit SSD1306**
   - **Adafruit GFX Library**
   - **TinyGPSPlus**
   *(QR code generation uses Espressif's built-in `qrcode` component from the `esp32` boards package—no extra QR library is needed.)*

### 2.2 Configuring Wi-Fi and Firebase API key (`secrets.h`)

**Do not put credentials inside `guardband_band.ino` or `secrets.example.h`.**

1. Copy [`../firmware/guardband_band/secrets.example.h`](../firmware/guardband_band/secrets.example.h) to `firmware/guardband_band/secrets.h` (same folder; `secrets.h` is `.gitignore`d).
2. Edit `firmware/guardband_band/secrets.h`:
   ```cpp
   #pragma once

   const char* WIFI_SSID = "YOUR_HOTSPOT_NAME";     // must be 2.4 GHz, exact case/spaces
   const char* WIFI_PASS = "YOUR_HOTSPOT_PASSWORD";

   #define FIREBASE_API_KEY "YOUR_CURRENT_KEY_FROM_GOOGLE_SERVICES_JSON"
   ```
3. Get `FIREBASE_API_KEY` from [`../app/google-services.json`](../app/google-services.json) under `client[0].api_key[0].current_key`. Without a valid key, the sketch either fails to compile or stays in `Band identity: off` and sends nothing.

### 2.3 Key constants in `guardband_band.ino`

Open [`../firmware/guardband_band/guardband_band.ino`](../firmware/guardband_band/guardband_band.ino) in Arduino IDE (keep the folder and `.ino` filename identical). Before flashing, verify these defaults:

| Constant | Default | Purpose during demo |
|---|---|---|
| `SIMULATE_WITHOUT_FIX` | `true` | If neither NEO-6M nor laptop GPS has a fix, sends a random point near Cebu City (and walks a ~165 m loop during tracking) so the map still displays something. Set to `false` to omit location when there is no real fix. |
| `TRACKING_INTERVAL_MS` | `5000` | Sends `TRACKING_UPDATE` every **5 s** (accelerated demo pace; FR-09 real pace is 60 s) so a trail appears within a minute. |
| `SHARE_WRITE_INTERVAL_MS` | `5000` | Updates `shares/{token}` on every tracking update at the 5 s demo pace. |
| `PANIC_HOLD_MS` | `1500` | Hold button 1.5 s to trigger `PANIC`. |
| `CANCEL_HOLD_MS` | `5000` | Hold button 5 s during a panic to cancel tracking and send a `CHECKIN`. |
| `DOUBLE_PRESS_MS` | `2000` | Two presses within 2 s sends `CHECKIN`. |
| `LOW_BATTERY_PERCENT` | `20` | Sends `LOW_BATTERY` once when battery drops to ≤ 20%. |

### 2.4 Flashing & verifying Wi-Fi

1. In Arduino IDE: **File → Open → `firmware/guardband_band/guardband_band.ino`**.
2. Select board **ESP32 Dev Module** (or your specific ESP32 board) and select the USB COM port.
3. Click **Upload**.
4. Open **Serial Monitor** at **115200 baud** (any line ending works; commands without a newline execute after 0.2 s).
5. Verify boot output:
   - **Good:** `Wi-Fi: connected to "<SSID>", IP ..., signal -55 dBm` (below `-80 dBm` is weak; move hotspot closer) and the LED flashes once briefly.
   - **Common Wi-Fi errors:**
     - `secrets.h still has the placeholder name` → you edited `secrets.example.h` instead of `secrets.h`.
     - `reason 2 / 15 / 202 / 204` → wrong Wi-Fi password.
     - `reason 201` → network not found (5 GHz-only hotspot, out of range, or SSID typo/case mismatch). After 15 s the board runs a Wi-Fi scan and prints visible 2.4 GHz networks.

### 2.5 Hardware pin reference (for quick wiring checks)

| Component | ESP32 Pin(s) | Notes |
|---|---|---|
| Tactile button | `GPIO14` to `GND` | Internal pull-up; pressed = `LOW` |
| Status LED | `GPIO25` (+ resistor) to `GND` | Single LED encodes all states |
| NEO-6M GPS | `TX → GPIO32`, `RX ← GPIO33` | 9600 baud on UART1 |
| SSD1306 OLED | `SDA → GPIO21`, `SCL → GPIO22` | I2C address `0x3C` (128×64) |
| Air780E 4G LTE | `GPIO27` / `GPIO26`, `GND` | **Unpowered & unused** in Wi-Fi prototype; pins kept as high-Z inputs |

---

## 3. Checking & Resetting the Band ID (`RESETID`)

Each ESP32 signs up once as a Firebase anonymous user and stores its `uid` (the band ID) and `refreshToken` in ESP32 NVS flash (`gb_identity`). **Rebooting or re-flashing keeps the same band ID.**

Because `devices/{bandId}/ownerUid` is write-once in Firebase Security Rules, **the first account to pair a band owns it permanently**.

### 3.1 Check whether the band is already paired

- Look at the **OLED**:
  - Shows a **QR code** + `NOT PAIRED` + `..XXXXXX` (last 6 chars of band ID) → **unpaired** and ready to scan.
  - Shows the status screen starting with `GuardBand PAIRED` → **already owned** by an account.
- Or send `STATUS` or `PAIR` in the Serial Monitor (115200 baud):
  - `PAIR` prints `Band id: <id>` and `Pairing: paired to an account` or `NOT paired: no account sees its alerts yet`.

### 3.2 When and how to reset the Band ID

Only reset the ID if the band is currently paired to a different/old test account (or its auth token was revoked/`USER_NOT_FOUND`), and you need to pair it fresh to your demo account:

1. In the Serial Monitor (or inside the `laptop-gps.ps1` terminal), type:
   ```text
   RESETID
   ```
   *(Make sure **No Line Ending**, **Newline**, or **Both NL & CR** is fine—the firmware processes commands on newline or after 200 ms of idle.)*
2. Expected Serial output:
   - `The band identity will be forgotten and a new one made: this is a new band now, to pair again`
   - `Band identity forgotten: a new one is made now, or once Wi-Fi is back`
   - Followed shortly by `Band identity created. Band id: <new_id>`
   - `RESETID` also clears the cached live-share token/name (`gb_share`).
3. The OLED switches back to **NOT PAIRED** with the new QR code (`GB:<new_band_id>`).
4. **Pair to the demo wearer account:**
   - In the app (wearer account): go to **Device → Pair a band** (or the onboarding pair step) → **Scan the band's QR code** and point the phone camera at the OLED (or type the band ID printed by `PAIR`).
   - Within 15 seconds (or immediately if you send `PAIR`), the OLED switches to `GuardBand PAIRED`.
   - Open **Safety → Contacts → Live tracking link** on the wearer's phone so the share token is created for this new band ID, then verify with `LIVE` on Serial (`Share link: held`).

> **Important:** Once paired to the demo account before the presentation, **do not send `RESETID` again**, or you will sever the band from the demo Circle and live link.

---

## 4. Testing NEO-6M GPS vs. Laptop GPS Fallback

The firmware selects coordinates in strict priority order for every alert:
1. **NEO-6M GPS fix** (if valid and `< 5 s` old) → logged as `(GPS fix)`
2. **Laptop Windows Location** (via `GPS,lat,lng,accuracy` over Serial) → logged as `(laptop fix)`
3. **Simulated Cebu City fallback** (if `SIMULATE_WITHOUT_FIX = true`) → logged as `(SIMULATED position: no GPS fix)`

### 4.1 Test if the NEO-6M GPS is working

Plug the ESP32 into your laptop, open Serial Monitor at **115200 baud**, wait ~5 seconds after boot, and send:

```text
STATUS
```

Check both the Serial output and **line 3 of the OLED**:

| Serial `STATUS` output | OLED line 3 | Meaning & what to do |
|---|---|---|
| `GPS fix (N sats, about X m)` | `GPS: fix, N sats` | **NEO-6M is working and has a fix.** No laptop GPS needed (even if `laptop-gps.ps1` runs, NEO-6M wins). |
| `NEO-6M no fix (0 sats)` (or `N sats`) | `GPS: N sats, no fix` | **NEO-6M is wired and talking**, but has no satellite lock (normal indoors). Use the **laptop GPS script** below. |
| `NEO-6M silent (check its TX -> GPIO32 and power)` | `GPS: no data/wiring?` | **Zero NMEA bytes received** after 5 s. Check jumper wires (`NEO-6M TX → ESP32 GPIO32`, `RX ← GPIO33`, `VCC`, `GND`). If hardware wiring cannot be fixed before presenting, use the **laptop GPS script** so location still reflects the venue. |

You can also double-press the band button to send a test `CHECKIN` and check the Serial line:
- `CHECKIN sent as #N (GPS fix)` → real GPS used.
- `CHECKIN sent as #N (laptop fix)` → Windows laptop location used.
- `CHECKIN sent as #N (SIMULATED position: no GPS fix)` → neither fix was active.

### 4.2 Setting up the PowerShell command for Laptop GPS fallback

Indoors (lecture rooms / defense halls), the NEO-6M rarely gets a satellite lock. [`../firmware/tools/laptop-gps.ps1`](../firmware/tools/laptop-gps.ps1) feeds your laptop's Windows Location to the ESP32 every 5 seconds **and acts as your Serial Monitor** at the same time.

#### Prerequisites on Windows
1. **Close the Arduino Serial Monitor** (and any other serial terminal). Only one program can open the ESP32 COM port at a time.
2. Turn on Windows Location:
   - **Settings → Privacy & security → Location** → turn **Location services** **On**.
   - Turn **Let desktop apps access your location** **On** (required for `System.Device.Location`).
3. Use **Windows PowerShell 5.1 (`powershell.exe`)**, **not** PowerShell 7 (`pwsh`). The .NET `System.Device.Location` assembly is Windows PowerShell / .NET Framework only.

#### Run the command (from the repository root)

If the ESP32 is the only COM port connected:
```powershell
powershell -ExecutionPolicy Bypass -File firmware\tools\laptop-gps.ps1
```

If multiple COM ports exist (check Device Manager → *Ports (COM & LPT)* for `Silicon Labs CP210x` or similar):
```powershell
powershell -ExecutionPolicy Bypass -File firmware\tools\laptop-gps.ps1 -Port COM9
```
*(Optional: add `-IntervalSeconds 10` to change the send interval; default is `5` s.)*

#### What you should see
```text
[laptop-gps] Connected to COM9 at 115200 baud. Type a command for the board and press Enter; Ctrl+C quits.
[laptop-gps] Windows location: Ready
Laptop fix set (135.0 m); a NEO-6M fix still comes first
[laptop-gps] Sending this laptop's position every 5 s (accuracy 135 m)
```
- Opening the port keeps DTR and RTS low, so **it will not reboot the ESP32**.
- Because you missed boot messages if you started the script after plugging in, type `STATUS` and press `Enter` inside the PowerShell window to confirm:
  `Wi-Fi connected, clock synced, NEO-6M ..., using the laptop fix, battery 100%, idle`
- **All Serial commands work directly inside this PowerShell window** (`STATUS`, `PAIR`, `LIVE`, `BATT,15`, `NOFIX`, `RESETID`).
- **Indoors accuracy tip:** Windows Wi-Fi geolocation can sometimes land 100–300 m off. Test where the pin drops on the app's Track map before the demo. If you want an exact custom venue pin instead of Windows Location, press `Ctrl+C` to stop the script and type `GPS,<lat>,<lng>,10` directly in Serial Monitor (while the script is running, it overwrites manual `GPS,` lines every 5 s).

---

## 5. Quick Reference: Gestures, LED, OLED & Serial Commands

### 5.1 Button gestures

| Action | Behavior |
|---|---|
| **Double-press** (two presses within 2 s) | Sends `CHECKIN` |
| **Hold 1.5 s** | Fires `PANIC` immediately at 1.5 s (without waiting for release), starts `TRACKING_UPDATE` every 5 s for 30 min, and starts the live tracking page |
| **Hold 5 s during a panic** | Cancels tracking, marks the live page `Incident ended`, and sends a `CHECKIN` |
| **Single press** | Nothing sent (`Single press: nothing sent`) |

### 5.2 LED meanings (GPIO25)

| LED pattern | Meaning |
|---|---|
| **1 short flash at boot** | Wi-Fi connected |
| **Steady ON** | Button held down, or for 3 s after a `PANIC` |
| **2 short blinks** | `CHECKIN` triggered |
| **Slow blink** (0.5 s) | Active `PANIC` tracking in progress |
| **Fast blink** (0.1 s) | Send failed (retries up to 5 times, 5 s apart; clears on next successful send) |

### 5.3 OLED indicators (Live page status on `4G: not used` line)

| Indicator | Meaning |
|---|---|
| `LIVE` (inverted highlight) | Live tracking page active and last write succeeded |
| `LIVE..` | Panic landed; initial `PUT` to live page still pending |
| `LIVE !` | A tracking update to the live page failed (next one replaces it) |
| `ENDING` | Panic cancelled / finished; retrying end `PATCH` |
| `NO LINK` | Panic triggered, but band has no `shareToken` cached |

### 5.4 Serial commands (115200 baud)

| Command | Effect |
|---|---|
| `STATUS` | Wi-Fi, NTP clock, GPS/laptop/simulated source, battery, idle/tracking, band ID, pairing, live link summary |
| `PAIR` | Prints band ID and pairing state; triggers an immediate pairing check if unpaired |
| `LIVE` | Prints live page state (`off` / `starting` / `live` / `ending`), whether link & wearer name are held, last HTTP code |
| `BATT,<0-100>` | Sets simulated battery % (≤ 20 triggers `LOW_BATTERY` once; set > 20 e.g. `BATT,80` to re-arm) |
| `GPS,<lat>,<lng>[,acc]` | Sets manual laptop fix (metres accuracy default `10`) |
| `NOFIX` | Clears laptop fix (falls back to NEO-6M or simulated Cebu loop) |
| `RESETID` | Wipes NVS band identity & share link and generates a brand-new band ID (requires re-pairing) |

---

## 6. Presentation Day Checklist & Live Run Order

### 6.1 Venue setup (15 minutes before presenting)

- [ ] **Turn on the 2.4 GHz mobile hotspot** (same SSID/password as `secrets.h`).
- [ ] **Disable laptop sleep** (plugged into charger so USB power and `laptop-gps.ps1` stay alive).
- [ ] **Pack a spare USB data cable** (verify it transfers data—charge-only cables fail to open a COM port).
- [ ] **Plug in the ESP32** and confirm LED flashes once and OLED reads `GuardBand PAIRED` and `Wi-Fi OK`.
- [ ] **Verify Windows Location is ON** and close Arduino Serial Monitor.
- [ ] **Start the laptop GPS script** in Windows PowerShell (`powershell.exe`):
  ```powershell
  powershell -ExecutionPolicy Bypass -File firmware\tools\laptop-gps.ps1
  ```
- [ ] Type `STATUS` and confirm: `Wi-Fi connected, clock synced`, `GPS fix` or `using the laptop fix`, `paired to an account`, `share link held`.
- [ ] Type `LIVE` and confirm `Share link: held`, `Wearer name: held`, `Live page: off`.
- [ ] **Dry run:** double-press the band button once and confirm the app's Track signal updates to `"Check-in · now"` and the pin lands in the right area.
- [ ] **Backup ready:** second phone with Debug **Settings → Mock Sender** signed in, plus a pre-recorded screen recording of a full run in case venue cellular data drops.

### 6.2 Live demo sequence (run in this exact order)

1. **Discreet Check-in (`CHECKIN`):**
   - Double-press the band button.
   - Show the 2 short LED blinks, Serial `CHECKIN sent as #N (...)`, and Track updating to `"Check-in · now"`.
2. **Panic + Real-time Tracking + Live Web Link (`PANIC` → `TRACKING_UPDATE`):**
   - Hold the button for **1.5 s** until the LED lights steady.
   - Show the panic card appearing on Track (and guardian notification/alarm if demonstrating on a second phone).
   - Point out the slow-blinking LED and OLED countdown (`TRACKING 30m left`) + inverted `LIVE` badge.
   - Open the panic's **Incident view** in the app (and open the **Live tracking page** on a second phone or browser off the projector) to show updates arriving every 5 s.
3. **Cancel Panic:**
   - Hold the button for **5 s** while tracking is active.
   - Confirm tracking stops, LED turns off, the live web page switches to **"Incident ended"** with no map/location, and a `CHECKIN` lands. *(Always do this before moving on so the band does not keep sending every 5 s for 30 minutes.)*
4. **Low Battery Alert (`LOW_BATTERY`):**
   - In the PowerShell/Serial terminal, enter `BATT,15`.
   - Show the orange low-battery alert in the app.
   - Enter `BATT,80` afterwards to re-arm the threshold.
5. *(Optional)* **Offline resilience / Retry:**
   - Turn off the hotspot, double-press the button → show fast LED blinking while retrying (up to 5 attempts, 5 s apart). Turn the hotspot back on within ~50 s to show recovery.
6. *(Optional)* **QR Pairing walkthrough:**
   - Explain (or demonstrate on a second unpaired band) **Device → Pair a band → Scan the band's QR code** against the OLED `GB:<bandId>` code.

---

## 7. Keep Off the Projector

- **The `secrets.h` tab in Arduino IDE:** Arduino IDE opens every file in `firmware/guardband_band/` as a tab—do not click `secrets.h` while sharing your screen, as it displays your Wi-Fi password and API key.
- **The live tracking link URL:** The `#<token>` fragment is the bearer credential for the live page for as long as the band is paired. Show the rendered web page, not the address bar or copied URL.
- **Raw `devices/` nodes in Firebase Console** (if you prefer not to broadcast exact coordinates).
