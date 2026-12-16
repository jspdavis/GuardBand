// GuardBand band firmware: the prototype on an ESP32 with one LED, one button,
// a NEO-6M GPS and a 128x64 OLED, writing alerts straight to Firebase
// Realtime Database over Wi-Fi as its own band, which an account pairs by
// scanning the QR code on the OLED.
//
// It behaves like the app's debug Mock Sender (BandButtonDecoder.kt and
// AlertSender.kt), which is the reference for every timing and rule here:
//   - hold 1.5 s                -> PANIC, fired while still held; then tracking
//   - two presses within 2 s    -> CHECKIN
//   - during a panic, hold 5 s  -> cancel: tracking stops and a CHECKIN is sent
//   - one press alone           -> nothing
//   - once the panic has landed, a TRACKING_UPDATE every 5 s for 30 min
//   - battery at or below 20%   -> LOW_BATTERY, once, until it goes back above 20%
// A check-in does not cancel a panic, because a double-press can be forced.
//
// Payloads follow SCHEMA.md v1.0. Each alert is one PUT to
// /devices/{band id}/history/{sequenceId}, then one to /devices/{band id}/latest.
//
// Band identity (docs/device-pairing.md §2): with FIREBASE_API_KEY in
// secrets.h, the band signs up once as a Firebase anonymous user, keeps that
// identity in flash across reboots, and every write carries its sign-in
// (?auth=). The user's uid is the band's own id, and only this band may write
// there. Every HTTPS call checks the server's certificate against Google's
// roots (gts_roots.h).
//
// Pairing (docs/device-pairing.md §11): while no account owns the band, the
// OLED shows a QR code of "GB:<band id>". The wearer scans it in the app
// (Device > Pair a band, or onboarding's pair step). The band reads its own
// devices/{id}/ownerUid every 15 s: the rules let it read that only while it
// is empty, so "Permission denied" means an account has paired it.
//
// The live incident page (docs/web-share.md): while a panic runs, the band
// also writes shares/{token}, which anyone holding the wearer's link
// (/live#<token>) watches with no app. The token is the app's, read from
// devices/{id}/shareToken with the band's own sign-in and kept in flash; it is
// never printed. A landed panic PUTs the page, each tracking update PATCHes it,
// and a cancel or tracking's end PATCHes it ENDED with no position left. The
// alert always goes first; the page is best effort (share_wire.h).
//
// Wiring (the circuit of 2026-12-16):
//   button  GPIO14 to GND (internal pull-up)    LED  GPIO25 through a resistor to GND
//   NEO-6M  TX -> GPIO32, RX <- GPIO33, 9600    OLED SSD1306 SDA GPIO21, SCL GPIO22, 0x3C
//   Air780E TX/RX on GPIO27/26, not powered and not used: both pins stay inputs
//
// The LED: steady while the button is held and for 3 s after a panic; two
// short blinks for a check-in; a slow blink while tracking; a fast blink after
// a failed send. The OLED says the rest in words.
//
// Libraries (Arduino Library Manager): Adafruit SSD1306, Adafruit GFX Library,
// TinyGPSPlus. The QR code comes with the esp32 core (Espressif's qrcode).
//
// The laptop can still stand in for the GPS (indoors the NEO-6M rarely gets a
// fix) and for the battery, over Serial (115200 baud, one command per line):
//   GPS,10.3157,123.8854[,8.5]   a laptop fix (accuracy in metres, default 10)
//   NOFIX                        forget the laptop fix
//   BATT,85                      battery percent
//   STATUS                       what the band has right now, its band id and pairing
//   PAIR                         the band id and whether an account has paired it
//   LIVE                         the live incident page: link held, session state, last write
//   RESETID                      forget the band identity; a new one (a new band) is made
//
// See the "Band firmware (prototype)" section of the root README.md for setup and how to check an alert end to end.

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <TinyGPSPlus.h>
#include <qrcode.h>
#include <atomic>
#include <sys/time.h>
#include <time.h>

#include "gts_roots.h"
#include "share_wire.h"

#if __has_include("secrets.h")
#include "secrets.h"
#else
#error "Copy secrets.example.h to secrets.h and put your Wi-Fi name and password in it."
#endif

#ifndef FIREBASE_API_KEY
#error "secrets.h needs #define FIREBASE_API_KEY (see secrets.example.h): the band cannot write anywhere without it."
#endif

// ---------- Firebase ----------
// The database the app reads (firebase_url in app/google-services.json).
const char* DB_URL = "https://guardband-aae65-default-rtdb.asia-southeast1.firebasedatabase.app";

// ---------- Band identity ----------
const char* API_KEY = FIREBASE_API_KEY;
// Where the identity is kept in flash (NVS); survives reboots and re-flashing.
const char* IDENTITY_NAMESPACE = "gb_identity";
// Sign in again this long before the 1 h ID token runs out.
const uint32_t TOKEN_MARGIN_MS = 5UL * 60UL * 1000UL;
// After a failed sign-in, wait this long before the next try.
const uint32_t SIGN_IN_BACKOFF_MS = 60UL * 1000UL;

// ---------- Pairing ----------
// What the QR code holds: this prefix, then the band id. The app's scanner
// (BandIdInput.fromScan) takes only a code that starts with it.
const char* QR_PREFIX = "GB:";
// How often an unpaired band asks whether an account has paired it.
const uint32_t PAIR_CHECK_MS = 15000;
// "GB:" and a 28-character uid fit version 2 (25 modules); 3 (29) leaves room.
// Either drawn at 2 px a module fits the OLED's 64 rows.
const int MAX_QR_VERSION = 3;
const int QR_MAX_SIZE = 29;

// ---------- Pins ----------
const int PIN_BUTTON = 14, PIN_LED = 25;
const int PIN_GPS_RX = 32, PIN_GPS_TX = 33;  // the ESP32's side: GPS TX -> 32, GPS RX <- 33
const int PIN_SDA = 21, PIN_SCL = 22;
const uint8_t OLED_ADDRESS = 0x3C;
// The Air780E's UART. It is not powered, so these stay high-impedance inputs:
// driving a pin of an unpowered module can feed it through its protection diodes.
const int PIN_MODEM_TX = 27, PIN_MODEM_RX = 26;

// ---------- Button: BandButtonDecoder's timings ----------
const uint32_t PANIC_HOLD_MS = 1500;
const uint32_t CANCEL_HOLD_MS = 5000;
const uint32_t DOUBLE_PRESS_MS = 2000;
const uint32_t DEBOUNCE_MS = 30;

// ---------- Tracking: the Mock Sender's ----------
// Every 5 s rather than FR-09's 60 s, so a demo shows a path within a minute.
const uint32_t TRACKING_INTERVAL_MS = 5000;
const uint32_t TRACKING_DURATION_MS = 30UL * 60UL * 1000UL;  // FR-09

// ---------- Live incident page (docs/web-share.md) ----------
// The least time between two writes of a tracking update to the page: one
// PATCH per tracking update at the demo's 5 s pace. The real FR-09 pace is
// 60 s. Raising this alone thins the page's updates (one per interval) while
// devices/ keeps every tracking update; the start and the end are never held back.
const uint32_t SHARE_WRITE_INTERVAL_MS = 5000;
// Where the share link and the wearer's first name are kept in flash.
const char* SHARE_NAMESPACE = "gb_share";

// ---------- Battery ----------
const int LOW_BATTERY_PERCENT = 20;  // FR-11

// ---------- GPS (NEO-6M) ----------
const uint32_t GPS_BAUD = 9600;
const uint32_t GPS_FIX_MAX_AGE_MS = 5000;  // an older position is not a fix any more
// Accuracy is estimated as HDOP times the receiver's typical error, never
// below GPS_MIN_ACCURACY_M; DEFAULT_ACCURACY_M when there is no HDOP.
const float GPS_UERE_M = 5.0;
const float GPS_MIN_ACCURACY_M = 5.0;
// No byte from the GPS by now: say so, it is probably the wiring.
const uint32_t GPS_NO_DATA_MS = 5000;

// ---------- Position without a fix ----------
// true: like the Mock Sender, an alert with no fix (from the NEO-6M or the
// laptop) gets a random point near Cebu City and tracking walks a ~165 m
// loop, so a desk demo still shows something on the map. false: the location
// is left out of the payload. Turn it off once the band is used outdoors.
const bool SIMULATE_WITHOUT_FIX = true;
const double CEBU_LAT = 10.3157, CEBU_LNG = 123.8854;
const int LOOP_STEPS = 24;
const double LOOP_RADIUS_DEG = 0.0015;
const float LOOP_ACCURACY_M = 10.0;
const float DEFAULT_ACCURACY_M = 10.0;

// ---------- LED ----------
const uint32_t PANIC_LED_MS = 3000;
const uint32_t CHECKIN_BLINK_MS = 150;   // on, off, on, off: two short blinks
const uint32_t TRACKING_BLINK_MS = 500;  // slow
const uint32_t FAILED_BLINK_MS = 100;    // fast, so it never reads as tracking

// ---------- OLED ----------
const uint32_t OLED_REDRAW_MS = 1000;

// ---------- Sending ----------
const uint32_t RETRY_MS = 5000;
const int MAX_ATTEMPTS = 5;  // then the alert is dropped and the LED keeps blinking fast
const uint32_t WIFI_WAIT_MS = 5000;
const uint16_t HTTP_TIMEOUT_MS = 10000;
const int QUEUE_LENGTH = 16;

// ---------- Serial ----------
const uint32_t SERIAL_IDLE_MS = 200;

// Every type sits above the first function: the Arduino IDE inserts its own
// function prototypes there, and a prototype naming a type declared later
// does not compile.
enum class AlertType : uint8_t { Panic, CheckIn, LowBattery, TrackingUpdate };

enum class SendResult { Sent, HistoryOnly, NotSent };

// Where an alert's position came from. None: the payload carries no location.
enum class PositionSource : uint8_t { None, Gps, Laptop, Simulated };

// Whether an account owns this band. Unknown until the band has asked.
enum class PairState : uint8_t { Unknown, Unpaired, Paired };

// What the sender does with a queue item: send the alert, or end the live
// page (queued by a cancel ahead of its check-in, and by tracking's end).
enum class Job : uint8_t { SendAlert, EndShare };

// One alert, captured the moment it happens. Its position and battery are the
// ones at that moment, and atMillis becomes its timestamp when it is sent, so
// a retried panic keeps the time it was pressed.
struct Alert {
  Job job;  // SendAlert unless made by endShareJob()
  AlertType type;
  uint32_t atMillis;
  PositionSource source;
  double lat, lng;
  float accuracyMeters;
  int batteryPercent;
};

// ---------- Shared between loop() and the sender task ----------
// The HTTPS calls take a second or more each, so they run in their own task;
// loop() keeps reading the button, the GPS and drawing the OLED meanwhile.
QueueHandle_t alertQueue;
std::atomic<bool> panicLanded{false};   // set by the sender when a PANIC's history row lands
std::atomic<bool> panicGaveUp{false};   // set when a PANIC failed MAX_ATTEMPTS times
std::atomic<bool> sendFailing{false};   // set on a failed send, cleared on the next good one
std::atomic<int> trackingQueued{0};     // TRACKING_UPDATEs waiting, so they never pile up
std::atomic<bool> resetIdentityRequested{false};  // RESETID, done by the sender before its next call
std::atomic<bool> pairCheckRequested{false};      // PAIR: ask now rather than at the next 15 s
std::atomic<PairState> pairState{PairState::Unknown};
// The last alert the sender tried: its type (-1: none yet) and whether it got through.
std::atomic<int> lastSendType{-1};
std::atomic<bool> lastSendOk{false};
std::atomic<uint32_t> sendCount{0};     // bumped on every result, so the OLED redraws
// The band id for STATUS and the OLED: written by the sender, then bandIdKnown is set.
char shownBandId[64] = "";
std::atomic<bool> bandIdKnown{false};
// The live page, as the sender last left it, for the OLED and LIVE. Never the token or the name.
std::atomic<share::State> shareShownState{share::State::Off};
std::atomic<bool> shareTokenHeld{false};
std::atomic<bool> shareNameHeld{false};
std::atomic<int> shareLastWrite{(int)share::Write::None};
std::atomic<int> shareLastCode{0};
std::atomic<bool> shareLastOk{false};
std::atomic<uint32_t> shareLastAt{0};       // millis() of the last write tried
std::atomic<uint32_t> shareOkCount{0}, shareFailCount{0};
std::atomic<uint32_t> shareNextEndAt{0};    // while ending: the next try
std::atomic<uint32_t> shareChanges{0};      // bumped on every change, so the OLED redraws

// ---------- loop() only ----------
TinyGPSPlus gps;
HardwareSerial gpsSerial(1);

bool laptopFix = false;  // a GPS, line from the laptop
double fixLat = 0, fixLng = 0;
float fixAccuracy = DEFAULT_ACCURACY_M;
int batteryPercent = 100;
bool lowBatteryArmed = true;

bool panicPending = false;  // a panic was pressed and has not landed yet
bool tracking = false;
uint32_t trackingStartedAt = 0, nextTrackingAt = 0;
int trackingStep = 0;

bool lastReading = false, pressed = false;
uint32_t lastChangeAt = 0;
uint32_t downAt = 0;
bool panicAtDown = false;  // whether this press could be a cancel
bool holdFired = false;    // this hold already fired, so its release does nothing
bool waitingSecond = false;
uint32_t firstPressAt = 0;

bool panicLedOn = false, checkInBlinking = false;
uint32_t panicLedSince = 0, checkInBlinkSince = 0;

Adafruit_SSD1306 oled(128, 64, &Wire, -1);
bool oledReady = false;
bool oledDirty = true;
uint32_t lastDrawAt = 0;
uint32_t drawnSendCount = 0;
uint32_t drawnShareChanges = 0;

// The QR code of the band id, made once per id (onQrEncoded fills it).
uint32_t qrRows[QR_MAX_SIZE];  // bit x of row y: module (x, y) is dark
int qrSize = 0;                // 0: none
char qrFor[64] = "";           // the band id it encodes

char lineBuf[64];
int lineLen = 0;

// ---------- Sender task only ----------
unsigned long nextSequenceId = 0;  // 0 until seeded from the server
String seededFor;                  // the band id nextSequenceId belongs to
uint32_t nextPairCheckAt = 0;

// The band identity (set in setup() before the sender starts, then the
// sender's alone). Tokens are never printed: they let anyone write as the band.
String bandUid;         // the anonymous user's uid: this band's own id
String refreshToken;    // long-lived; kept in flash
String idToken;         // valid for an hour; kept in memory only
uint32_t idTokenExpiresAt = 0;
bool identityTried = false;  // the sender has tried to sign in at least once
uint32_t nextSignInAt = 0;   // no sign-in before this (after a failure)

// The live page (set in setup() from flash before the sender starts, then
// the sender's alone). The token is a credential: never printed.
String shareToken;                   // "" when the band has none
char shareName[share::NAME_BUFFER];  // the wearer's first name; "" for none
share::Session shareSession;
bool shareInputsWanted = false;      // read the token and the name once the band is known paired
// The one buffer for a share body, off the sender task's stack (the TLS
// handshake that follows each write needs that room).
char shareBody[share::BODY_BUFFER];

// =====================================================================
// Position (loop)
// =====================================================================

const char* typeName(AlertType type) {
  switch (type) {
    case AlertType::Panic: return "PANIC";
    case AlertType::CheckIn: return "CHECKIN";
    case AlertType::LowBattery: return "LOW_BATTERY";
    default: return "TRACKING_UPDATE";
  }
}

// The OLED's 21 columns have no room for the wire names.
const char* shortTypeName(int type) {
  switch (type) {
    case (int)AlertType::Panic: return "Panic";
    case (int)AlertType::CheckIn: return "Check-in";
    case (int)AlertType::LowBattery: return "Low batt";
    default: return "Tracking";
  }
}

void feedGps() {
  while (gpsSerial.available()) gps.encode(gpsSerial.read());
}

// The NEO-6M has a position, and it is fresh.
bool gpsHasFix() {
  return gps.location.isValid() && gps.location.age() < GPS_FIX_MAX_AGE_MS;
}

int gpsSatellites() {
  return gps.satellites.isValid() ? (int)gps.satellites.value() : 0;
}

bool gpsSilent() {
  return gps.charsProcessed() == 0 && millis() > GPS_NO_DATA_MS;
}

float gpsAccuracy() {
  if (!gps.hdop.isValid() || gps.hdop.hdop() <= 0) return DEFAULT_ACCURACY_M;
  return max((float)(gps.hdop.hdop() * GPS_UERE_M), GPS_MIN_ACCURACY_M);
}

double randomBetween(double lo, double hi) {
  return lo + (hi - lo) * (random(0, 1000001) / 1000000.0);
}

// The NEO-6M first, then the laptop, then (if allowed) a made-up point.
Alert makeAlert(AlertType type) {
  Alert alert{};
  alert.type = type;
  alert.atMillis = millis();
  alert.batteryPercent = batteryPercent;
  if (gpsHasFix()) {
    alert.source = PositionSource::Gps;
    alert.lat = gps.location.lat();
    alert.lng = gps.location.lng();
    alert.accuracyMeters = gpsAccuracy();
  } else if (laptopFix) {
    alert.source = PositionSource::Laptop;
    alert.lat = fixLat;
    alert.lng = fixLng;
    alert.accuracyMeters = fixAccuracy;
  } else if (SIMULATE_WITHOUT_FIX) {
    alert.source = PositionSource::Simulated;
    if (type == AlertType::TrackingUpdate) {
      double angle = 2 * PI * (trackingStep % LOOP_STEPS) / LOOP_STEPS;
      alert.lat = CEBU_LAT + LOOP_RADIUS_DEG * sin(angle);
      // Longitude degrees shrink with latitude; dividing by cos(lat) keeps the loop round.
      alert.lng = CEBU_LNG + LOOP_RADIUS_DEG * cos(angle) / cos(radians(CEBU_LAT));
      alert.accuracyMeters = LOOP_ACCURACY_M;
    } else {
      alert.lat = CEBU_LAT + randomBetween(-0.01, 0.01);
      alert.lng = CEBU_LNG + randomBetween(-0.01, 0.01);
      alert.accuracyMeters = randomBetween(5.0, 15.0);
    }
  } else {
    alert.source = PositionSource::None;
  }
  return alert;
}

bool enqueue(const Alert& alert) {
  if (xQueueSend(alertQueue, &alert, 0) != pdTRUE) {
    if (alert.job == Job::EndShare) Serial.println("Queue full: the live page's end dropped (it expires on its own)");
    else Serial.printf("Queue full: %s dropped\n", typeName(alert.type));
    return false;
  }
  return true;
}

// Ends the live page, in the queue's order: after the panic and the tracking
// updates already waiting, before anything queued after it. The sender does
// nothing with it when no page was started.
void endShare() {
  Alert job{};
  job.job = Job::EndShare;
  job.atMillis = millis();
  enqueue(job);
}

// =====================================================================
// Gestures (loop)
// =====================================================================

bool panicActive() { return panicPending || tracking; }

void onPanic(uint32_t now) {
  Serial.println("PANIC");
  panicLedOn = true;
  panicLedSince = now;
  panicPending = true;
  oledDirty = true;
  enqueue(makeAlert(AlertType::Panic));
}

void onCheckIn(uint32_t now) {
  Serial.println("CHECKIN");
  checkInBlinking = true;
  checkInBlinkSince = now;
  oledDirty = true;
  enqueue(makeAlert(AlertType::CheckIn));
}

void onCancelPanic(uint32_t now) {
  Serial.println("Panic cancelled: tracking stopped, ending the live page, sending a check-in");
  panicPending = false;
  tracking = false;
  endShare();  // before the check-in (docs/web-share.md §6)
  onCheckIn(now);
}

// BandButtonDecoder, on a polled, debounced pin instead of touch events.
void readButton(uint32_t now) {
  bool reading = digitalRead(PIN_BUTTON) == LOW;
  if (reading != lastReading) {
    lastReading = reading;
    lastChangeAt = now;
  }

  if (now - lastChangeAt > DEBOUNCE_MS && reading != pressed) {
    pressed = reading;
    if (pressed) {
      downAt = now;
      panicAtDown = panicActive();
      holdFired = false;
    } else if (!holdFired) {
      if (now - downAt >= PANIC_HOLD_MS) {
        // Only reachable during a panic: otherwise the hold would have fired.
        waitingSecond = false;
        Serial.println("Cancel needs a 5 s hold");
      } else if (waitingSecond && now - firstPressAt <= DOUBLE_PRESS_MS) {
        waitingSecond = false;
        onCheckIn(now);
      } else {
        waitingSecond = true;
        firstPressAt = now;
      }
    }
  }

  uint32_t holdNeeded = panicAtDown ? CANCEL_HOLD_MS : PANIC_HOLD_MS;
  if (pressed && !holdFired && now - downAt >= holdNeeded) {
    holdFired = true;
    waitingSecond = false;
    if (panicAtDown) onCancelPanic(now);
    else onPanic(now);
  }

  if (waitingSecond && !pressed && now - firstPressAt > DOUBLE_PRESS_MS) {
    waitingSecond = false;
    Serial.println("Single press: nothing sent");
  }
}

// =====================================================================
// Tracking and battery (loop)
// =====================================================================

void startTracking(uint32_t now) {
  panicPending = false;
  tracking = true;
  trackingStartedAt = now;
  nextTrackingAt = now;  // the first position goes straight after the panic
  trackingStep = 0;
  oledDirty = true;
  Serial.println("Tracking: every 5 s for 30 min");
}

void updateTracking(uint32_t now) {
  if (!tracking) return;
  if (now - trackingStartedAt >= TRACKING_DURATION_MS) {
    tracking = false;
    oledDirty = true;
    Serial.println("Tracking finished (30 min): ending the live page");
    endShare();
    return;
  }
  if ((int32_t)(now - nextTrackingAt) < 0) return;
  nextTrackingAt = now + TRACKING_INTERVAL_MS;

  if (trackingQueued > 0) {
    Serial.println("Tracking update skipped: the last one has not gone yet");
    return;
  }
  Alert alert = makeAlert(AlertType::TrackingUpdate);
  trackingStep++;
  trackingQueued++;
  if (!enqueue(alert)) trackingQueued--;
}

void setBattery(int percent) {
  batteryPercent = constrain(percent, 0, 100);
  oledDirty = true;
  Serial.printf("Battery %d%%\n", batteryPercent);
  if (batteryPercent > LOW_BATTERY_PERCENT) {
    lowBatteryArmed = true;
  } else if (lowBatteryArmed) {
    lowBatteryArmed = false;
    Serial.println("LOW_BATTERY");
    enqueue(makeAlert(AlertType::LowBattery));
  }
}

// =====================================================================
// Serial commands from the laptop (loop)
// =====================================================================

const char* pairStateName(PairState state) {
  switch (state) {
    case PairState::Paired: return "paired to an account";
    case PairState::Unpaired: return "NOT paired: no account sees its alerts yet";
    default: return "not known yet (asked once Wi-Fi, the clock and the sign-in are ready)";
  }
}

// What STATUS says about the position; never the coordinates themselves.
void printPositionStatus() {
  if (gpsHasFix()) {
    Serial.printf("GPS fix (%d satellites, about %.0f m)", gpsSatellites(), gpsAccuracy());
  } else {
    if (gpsSilent()) Serial.print("NEO-6M silent (check its TX -> GPIO32 and power)");
    else Serial.printf("NEO-6M no fix (%d satellites)", gpsSatellites());
    if (laptopFix) Serial.print(", using the laptop fix");
    else Serial.print(SIMULATE_WITHOUT_FIX ? ", positions simulated" : ", location left out");
  }
}

void printStatus() {
  Serial.printf("Wi-Fi %s, clock %s, ", wifiStatusName(WiFi.status()),
    time(nullptr) > 1700000000 ? "synced" : "not synced");
  printPositionStatus();
  Serial.printf(", battery %d%%, %s%s\n",
    batteryPercent,
    tracking ? "tracking" : (panicPending ? "panic waiting to send" : "idle"),
    sendFailing ? ", last send FAILED" : "");
  if (!identityEnabled()) {
    Serial.println("Band identity: off: FIREBASE_API_KEY in secrets.h is still the placeholder, so nothing can be sent");
    return;
  }
  Serial.printf("Band id: %s\n", bandIdKnown ? shownBandId : "none yet (made once Wi-Fi and the clock are ready)");
  Serial.printf("Pairing: %s\n", pairStateName(pairState));
  Serial.printf("Live page: %s, share link %s (LIVE for more)\n", share::stateName(shareShownState),
    shareTokenHeld ? "held" : "none");
}

// LIVE: the live incident page, for the bench. Never the token, the name or a position.
void printLive() {
  uint32_t now = millis();
  share::State state = shareShownState;
  const char* meaning;
  switch (state) {
    case share::State::Starting: meaning = "a panic landed; the page's start has not, so the next update tries it again"; break;
    case share::State::Live: meaning = "the page shows the panic; each tracking update moves it"; break;
    case share::State::Ending: meaning = "the panic is over; the page's end has not landed yet and is being retried"; break;
    default: meaning = "no incident on the page"; break;
  }
  Serial.printf("Live page: %s: %s\n", share::stateName(state), meaning);
  Serial.printf("Share link: %s\n", shareTokenHeld
    ? "held (in flash; never printed)"
    : "none: no live page. The app makes one once the band is paired (Safety > Contacts > Live tracking link); "
      "the band reads it at the next panic");
  Serial.printf("Wearer name: %s\n", shareNameHeld ? "held" : "none: the page says \"a GuardBand wearer\"");
  Serial.printf("Pace: one write per tracking update, at most one every %lu s (FR-09's real pace is 60 s)\n",
    (unsigned long)(SHARE_WRITE_INTERVAL_MS / 1000));
  int last = shareLastWrite;
  if (last == (int)share::Write::None) {
    Serial.println("Last write: none since boot");
  } else {
    Serial.printf("Last write: %s, %s (HTTP %d), %lu s ago\n", share::writeName((share::Write)last),
      shareLastOk ? "landed" : "FAILED", (int)shareLastCode, (unsigned long)((now - shareLastAt) / 1000));
  }
  Serial.printf("Writes since boot: %lu landed, %lu failed\n", (unsigned long)shareOkCount, (unsigned long)shareFailCount);
  if (state == share::State::Ending) {
    int32_t wait = (int32_t)(shareNextEndAt - now);
    if (wait > 0) Serial.printf("Next try of the end: in %ld s\n", (long)(wait / 1000));
    else Serial.println("Next try of the end: now");
  }
  if (WiFi.status() != WL_CONNECTED) Serial.println("Wi-Fi is down: writes wait for it; the page turns amber after 3 min");
}

void printPair() {
  if (!identityEnabled() || !bandIdKnown) {
    Serial.println("No band id yet: it is made once Wi-Fi and the clock are ready. Try again in a moment.");
    return;
  }
  Serial.printf("Band id: %s\nPairing: %s\n", shownBandId, pairStateName(pairState));
  if (pairState == PairState::Paired) {
    Serial.println("An account owns this band. To pair it to another, send RESETID: that makes a new band.");
  } else {
    Serial.println("In the app: Device > Pair a band (or setup's pair step) > Scan the band's QR code, "
      "and point it at the OLED. Or type the band id above.");
    pairCheckRequested = true;
  }
}

void handleLine(char* line) {
  if (strncasecmp(line, "GPS,", 4) == 0) {
    double lat, lng;
    float accuracy = DEFAULT_ACCURACY_M;
    int read = sscanf(line + 4, "%lf,%lf,%f", &lat, &lng, &accuracy);
    if (read < 2 || lat < -90 || lat > 90 || lng < -180 || lng > 180 || accuracy <= 0) {
      Serial.println("Usage: GPS,lat,lng[,accuracyMeters]");
      return;
    }
    fixLat = lat;
    fixLng = lng;
    fixAccuracy = accuracy;
    laptopFix = true;
    oledDirty = true;
    // The coordinates are not echoed back: STATUS says whether there is a fix.
    Serial.printf("Laptop fix set (%.1f m); a NEO-6M fix still comes first\n", fixAccuracy);
  } else if (strcasecmp(line, "NOFIX") == 0) {
    laptopFix = false;
    oledDirty = true;
    Serial.println(SIMULATE_WITHOUT_FIX
      ? "Laptop fix forgotten: without a NEO-6M fix, positions are simulated"
      : "Laptop fix forgotten: without a NEO-6M fix, the location is left out");
  } else if (strncasecmp(line, "BATT,", 5) == 0) {
    setBattery(atoi(line + 5));
  } else if (strcasecmp(line, "STATUS") == 0) {
    printStatus();
  } else if (strcasecmp(line, "PAIR") == 0) {
    printPair();
  } else if (strcasecmp(line, "LIVE") == 0) {
    printLive();
  } else if (strcasecmp(line, "RESETID") == 0) {
    if (!identityEnabled()) {
      Serial.println("Band identity is off (FIREBASE_API_KEY in secrets.h is the placeholder)");
      return;
    }
    resetIdentityRequested = true;
    Serial.println("The band identity will be forgotten and a new one made: this is a new band now, to pair again");
  } else {
    Serial.println("Commands: GPS,lat,lng[,acc]  NOFIX  BATT,n  STATUS  PAIR  LIVE  RESETID");
  }
}

void runLine() {
  lineBuf[lineLen] = 0;
  handleLine(lineBuf);
  lineLen = 0;
}

// A command ends at a newline, or after SERIAL_IDLE_MS of silence, so it also
// works with the Serial Monitor set to "No Line Ending" (which otherwise
// leaves the command waiting forever).
void readSerial(uint32_t now) {
  static uint32_t lastCharAt = 0;
  while (Serial.available()) {
    char c = Serial.read();
    lastCharAt = now;
    if (c == '\n' || c == '\r') {
      if (lineLen > 0) runLine();
    } else if (lineLen < (int)sizeof(lineBuf) - 1) {
      lineBuf[lineLen++] = c;
    }
  }
  if (lineLen > 0 && now - lastCharAt > SERIAL_IDLE_MS) runLine();
}

// =====================================================================
// The LED (loop)
// =====================================================================

// One LED for what three used to say, most urgent first: held or panic
// (steady), check-in (two short blinks), a failed send (fast), tracking (slow).
void renderLed(uint32_t now) {
  if (panicLedOn && now - panicLedSince >= PANIC_LED_MS) panicLedOn = false;
  if (checkInBlinking && now - checkInBlinkSince >= 4 * CHECKIN_BLINK_MS) checkInBlinking = false;

  bool on;
  if (pressed || panicLedOn) {
    on = true;
  } else if (checkInBlinking) {
    on = ((now - checkInBlinkSince) / CHECKIN_BLINK_MS) % 2 == 0;
  } else if (sendFailing) {
    on = (now / FAILED_BLINK_MS) % 2 == 0;
  } else if (tracking) {
    on = (now / TRACKING_BLINK_MS) % 2 == 0;
  } else {
    on = false;
  }
  digitalWrite(PIN_LED, on ? HIGH : LOW);
}

// =====================================================================
// The OLED (loop)
// =====================================================================

// Called by esp_qrcode_generate once the code is made; copies its modules.
void onQrEncoded(esp_qrcode_handle_t code) {
  int size = esp_qrcode_get_size(code);
  if (size > QR_MAX_SIZE) {
    qrSize = 0;
    return;
  }
  for (int y = 0; y < size; y++) {
    uint32_t row = 0;
    for (int x = 0; x < size; x++) {
      if (esp_qrcode_get_module(code, x, y)) row |= (1UL << x);
    }
    qrRows[y] = row;
  }
  qrSize = size;
}

// The QR code of "GB:<bandId>", made once per band id. False if it could not be made.
bool prepareQr(const char* bandId) {
  if (strcmp(qrFor, bandId) == 0) return qrSize > 0;
  strlcpy(qrFor, bandId, sizeof(qrFor));
  qrSize = 0;
  char text[80];
  snprintf(text, sizeof(text), "%s%s", QR_PREFIX, bandId);
  esp_qrcode_config_t config;
  config.display_func = onQrEncoded;
  config.max_qrcode_version = MAX_QR_VERSION;
  config.qrcode_ecc_level = ESP_QRCODE_ECC_LOW;  // a screen does not get scratched
  if (esp_qrcode_generate(&config, text) != ESP_OK || qrSize == 0) {
    Serial.println("OLED: the band id does not fit a QR code; type it in the app instead (PAIR prints it)");
    return false;
  }
  return true;
}

// Dark modules on a lit square: scanners expect a dark code on a light ground,
// with a quiet zone around it.
void drawQr() {
  const int box = 64;
  int scale = box / (qrSize + 2);
  if (scale < 1) scale = 1;
  int offset = (box - qrSize * scale) / 2;
  oled.fillRect(0, 0, box, box, SSD1306_WHITE);
  for (int y = 0; y < qrSize; y++) {
    for (int x = 0; x < qrSize; x++) {
      if (qrRows[y] & (1UL << x)) {
        oled.fillRect(offset + x * scale, offset + y * scale, scale, scale, SSD1306_BLACK);
      }
    }
  }
}

// The last characters of the band id, so the screen can be matched to the app.
const char* bandIdTail() {
  size_t length = strlen(shownBandId);
  return length > 6 ? shownBandId + length - 6 : shownBandId;
}

void drawUnpaired() {
  drawQr();
  oled.setCursor(68, 0);
  oled.print("NOT PAIRED");
  oled.setCursor(68, 16);
  oled.print("Scan this");
  oled.setCursor(68, 25);
  oled.print("in the");
  oled.setCursor(68, 34);
  oled.print("GuardBand");
  oled.setCursor(68, 43);
  oled.print("app");
  oled.setCursor(68, 56);
  if (WiFi.status() != WL_CONNECTED) oled.print("No Wi-Fi");
  else oled.printf("..%s", bandIdTail());
}

// Whether the live page is being sent, at the right of the "4G" line (which
// leaves 8 columns free): LIVE (lit) while it is and the last write landed,
// "LIVE !" after a dropped update, "LIVE.." while the start has not landed,
// "ENDING" while the end is retried, "NO LINK" during a panic with no share
// link. Nothing at all when there is no incident.
void drawLiveIndicator() {
  const int x = 80, y = 27;
  share::State state = shareShownState;
  const char* label = nullptr;
  bool lit = false;
  if (state == share::State::Live) {
    lit = shareLastOk;
    label = lit ? "LIVE" : "LIVE !";
  } else if (state == share::State::Starting) {
    label = "LIVE..";
  } else if (state == share::State::Ending) {
    label = "ENDING";
  } else if ((tracking || panicPending) && !shareTokenHeld) {
    label = "NO LINK";
  }
  if (label == nullptr) return;
  if (lit) {
    oled.fillRect(x - 2, y - 1, (int)strlen(label) * 6 + 3, 9, SSD1306_WHITE);
    oled.setTextColor(SSD1306_BLACK);
  }
  oled.setCursor(x, y);
  oled.print(label);
  oled.setTextColor(SSD1306_WHITE);
}

void drawStatus(uint32_t now) {
  oled.setCursor(0, 0);
  oled.print("GuardBand ");
  if (!identityEnabled()) oled.print("NO API KEY");
  else if (!bandIdKnown) oled.print("SIGNING IN");
  else if (pairState == PairState::Paired) oled.print("PAIRED");
  else if (pairState == PairState::Unpaired) oled.print("NO QR");
  else oled.print("CHECKING");

  oled.setCursor(0, 9);
  if (WiFi.status() == WL_CONNECTED) oled.printf("Wi-Fi OK %d dBm", (int)WiFi.RSSI());
  else oled.print("Wi-Fi: down");

  oled.setCursor(0, 18);
  if (gpsHasFix()) oled.printf("GPS: fix, %d sats", gpsSatellites());
  else if (laptopFix) oled.print("GPS: laptop fix");
  else if (gpsSilent()) oled.print("GPS: no data/wiring?");
  else oled.printf("GPS: %d sats, no fix", gpsSatellites());

  oled.setCursor(0, 27);
  oled.print("4G: not used");
  drawLiveIndicator();

  oled.setCursor(0, 36);
  if (tracking) {
    uint32_t left = TRACKING_DURATION_MS - (now - trackingStartedAt);
    oled.printf("TRACKING %lum left", (unsigned long)((left + 59999UL) / 60000UL));
  } else if (panicPending) {
    oled.print("PANIC: sending");
  } else {
    oled.print("Idle");
  }

  oled.setCursor(0, 45);
  int type = lastSendType;
  if (type < 0) oled.print("Last: nothing yet");
  else oled.printf("Last: %s %s", shortTypeName(type), lastSendOk ? "sent" : "FAILED");

  oled.setCursor(0, 56);
  oled.printf("Batt %d%%", batteryPercent);
  if (bandIdKnown) {
    oled.setCursor(74, 56);
    oled.printf("..%s", bandIdTail());
  }
}

void updateOled(uint32_t now) {
  if (!oledReady) return;
  uint32_t sends = sendCount;
  if (sends != drawnSendCount) {
    drawnSendCount = sends;
    oledDirty = true;
  }
  uint32_t shareSeen = shareChanges;
  if (shareSeen != drawnShareChanges) {
    drawnShareChanges = shareSeen;
    oledDirty = true;
  }
  if (!oledDirty && now - lastDrawAt < OLED_REDRAW_MS) return;
  oledDirty = false;
  lastDrawAt = now;

  oled.clearDisplay();
  oled.setTextSize(1);
  oled.setTextColor(SSD1306_WHITE);
  oled.setTextWrap(false);
  bool showQr = identityEnabled() && bandIdKnown && pairState == PairState::Unpaired && prepareQr(shownBandId);
  if (showQr) drawUnpaired();
  else drawStatus(now);
  oled.display();
}

// Before loop() runs: one line on what the band is doing.
void showBootMessage(const char* message) {
  if (!oledReady) return;
  oled.clearDisplay();
  oled.setTextSize(1);
  oled.setTextColor(SSD1306_WHITE);
  oled.setCursor(0, 0);
  oled.println("GuardBand");
  oled.setCursor(0, 16);
  oled.println(message);
  oled.display();
}

// =====================================================================
// Wi-Fi diagnostics
// =====================================================================

const char* wifiStatusName(wl_status_t status) {
  switch (status) {
    case WL_CONNECTED: return "connected";
    case WL_NO_SSID_AVAIL: return "network not found";
    case WL_CONNECT_FAILED: return "connection failed";
    case WL_CONNECTION_LOST: return "connection lost";
    case WL_DISCONNECTED: return "disconnected";
    case WL_IDLE_STATUS: return "idle";
    default: return "unknown";
  }
}

// The reasons the ESP32 gives most often for refusing or dropping a
// connection, with what usually causes each.
const char* disconnectHint(uint8_t reason) {
  switch (reason) {
    case 2: case 15: case 202: case 204: return "usually a wrong password";
    case 201: return "network not found: wrong name, out of range, or 5 GHz only";
    case 200: return "router stopped answering: weak signal?";
    case 203: case 205: return "router refused the board: MAC filter or too many devices?";
    case 210: case 211: return "router security not supported (WPA3-only?): try WPA2";
    case 8: return "the board disconnected itself";
    default: return "see esp_wifi_types.h for the code";
  }
}

void onWifiEvent(WiFiEvent_t event, WiFiEventInfo_t info) {
  switch (event) {
    case ARDUINO_EVENT_WIFI_STA_GOT_IP:
      Serial.printf("Wi-Fi: connected to \"%s\", IP %s, signal %d dBm\n",
        WiFi.SSID().c_str(), WiFi.localIP().toString().c_str(), (int)WiFi.RSSI());
      break;
    case ARDUINO_EVENT_WIFI_STA_DISCONNECTED: {
      // The ESP32 retries every second or so with the same reason: say it
      // once, then again only when it changes or 30 s have passed.
      static uint8_t lastReason = 0;
      static uint32_t lastAt = 0;
      uint8_t reason = info.wifi_sta_disconnected.reason;
      if (reason != lastReason || millis() - lastAt > 30000) {
        Serial.printf("Wi-Fi: not connected, reason %u (%s)\n", reason, disconnectHint(reason));
        lastReason = reason;
        lastAt = millis();
      }
      break;
    }
    default:
      break;
  }
}

// Run when the first connection fails: is the network visible at all?
void reportWifiScan() {
  Serial.println("Wi-Fi: scanning for networks the board can see...");
  WiFi.disconnect();  // a scan cannot run while a connection attempt is in progress
  int found = WiFi.scanNetworks();
  if (found <= 0) {
    Serial.println("Wi-Fi: no networks found at all (antenna, or the board is too far away?)");
  } else {
    bool seen = false;
    for (int i = 0; i < found; i++) {
      if (WiFi.SSID(i) == WIFI_SSID) {
        seen = true;
        Serial.printf("Wi-Fi: \"%s\" is visible, channel %d, signal %d dBm",
          WIFI_SSID, (int)WiFi.channel(i), (int)WiFi.RSSI(i));
        Serial.println(WiFi.RSSI(i) < -80 ? " (weak: move closer)" : "");
      }
    }
    if (!seen) {
      Serial.printf("Wi-Fi: \"%s\" is NOT among the %d networks visible. It may be 5 GHz only, "
        "or the name in secrets.h differs (capitals and spaces count). Visible:\n", WIFI_SSID, found);
      for (int i = 0; i < found && i < 10; i++) {
        Serial.printf("  \"%s\" (%d dBm)\n", WiFi.SSID(i).c_str(), (int)WiFi.RSSI(i));
      }
    }
  }
  WiFi.scanDelete();
  WiFi.begin(WIFI_SSID, WIFI_PASS);  // keep trying in the background
}

// =====================================================================
// Sending (sender task)
// =====================================================================

bool ensureWifi() {
  if (WiFi.status() == WL_CONNECTED) return true;
  Serial.printf("Wi-Fi: down before sending (%s), reconnecting...\n", wifiStatusName(WiFi.status()));
  WiFi.reconnect();
  uint32_t start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < WIFI_WAIT_MS) {
    vTaskDelay(pdMS_TO_TICKS(100));
  }
  return WiFi.status() == WL_CONNECTED;
}

// Without NTP the clock reads 1970, and the app would show the alert as
// decades old, so nothing is sent until it has synced.
bool clockSynced() { return time(nullptr) > 1700000000; }

// ISO 8601 UTC with milliseconds, like the Mock Sender: 2026-10-28T08:15:30.123Z
void formatTimestamp(uint32_t atMillis, char* out, size_t size) {
  struct timeval tv;
  gettimeofday(&tv, nullptr);
  int64_t nowMs = (int64_t)tv.tv_sec * 1000 + tv.tv_usec / 1000;
  int64_t atMs = nowMs - (int64_t)(uint32_t)(millis() - atMillis);
  time_t seconds = atMs / 1000;
  struct tm t;
  gmtime_r(&seconds, &t);
  char base[24];
  strftime(base, sizeof(base), "%Y-%m-%dT%H:%M:%S", &t);
  snprintf(out, size, "%s.%03dZ", base, (int)(atMs % 1000));
}

String buildPayload(const Alert& alert, unsigned long sequenceId, const String& deviceId) {
  char timestamp[32];
  formatTimestamp(alert.atMillis, timestamp, sizeof(timestamp));

  char location[100] = "";
  if (alert.source != PositionSource::None) {
    snprintf(location, sizeof(location),
      "\"location\":{\"lat\":%.6f,\"lng\":%.6f,\"accuracyMeters\":%.1f},",
      alert.lat, alert.lng, alert.accuracyMeters);
  }

  char buf[400];
  snprintf(buf, sizeof(buf),
    "{\"schemaVersion\":\"1.0\",\"deviceId\":\"%s\",\"type\":\"%s\","
    "\"timestamp\":\"%s\",%s"
    "\"battery\":{\"percent\":%d,\"isCharging\":false},\"sequenceId\":%lu}",
    deviceId.c_str(), typeName(alert.type), timestamp, location, alert.batteryPercent, sequenceId);
  return String(buf);
}

// Every HTTPS call checks the server against Google's root certificates
// (gts_roots.h). The check reads the clock, which is why nothing is sent, and
// no sign-in tried, before NTP has synced.
void beginHttp(HTTPClient& http, WiFiClientSecure& client, const String& url) {
  client.setCACert(GTS_ROOTS);
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.begin(client, url);
}

bool isSuccess(int code) { return code >= 200 && code < 300; }

// The URL's query: [first] and the band's sign-in, if any, joined with &.
String query(const String& first, const String& authParam) {
  String joined = first;
  if (authParam.length() > 0) {
    if (joined.length() > 0) joined += "&";
    joined += authParam;
  }
  return joined.length() > 0 ? String("?") + joined : String("");
}

// A PUT or PATCH of [body] to [path].json. Returns the HTTP code (negative
// when the request never got an answer); a failure's reply goes to [reply].
// Prints [label], never the URL: the URL carries the band's sign-in, and a
// share's path carries its token.
int writeJson(const char* method, const String& path, const String& body, const String& authParam,
              const char* label, String* reply) {
  WiFiClientSecure client;
  HTTPClient http;
  beginHttp(http, client, String(DB_URL) + path + ".json" + query("", authParam));
  http.addHeader("Content-Type", "application/json");
  int code = http.sendRequest(method, body);
  if (isSuccess(code)) {
    Serial.printf("%s %s -> %d\n", method, label, code);
  } else if (code > 0) {
    String text = http.getString();
    Serial.printf("%s %s -> %d %s\n", method, label, code, text.c_str());
    if (reply) *reply = text;
  } else {
    Serial.printf("%s %s failed: %s\n", method, label, http.errorToString(code).c_str());
  }
  http.end();
  return code;
}

int putJson(const String& path, const String& body, const String& authParam) {
  return writeJson("PUT", path, body, authParam, path.c_str(), nullptr);
}

// A GET of [path].json; the reply's body goes to [reply]. Returns the HTTP
// code (negative when the request never got an answer).
int getJson(const String& path, const String& firstQuery, const String& authParam, String& reply) {
  WiFiClientSecure client;
  HTTPClient http;
  beginHttp(http, client, String(DB_URL) + path + ".json" + query(firstQuery, authParam));
  int code = http.GET();
  reply = code > 0 ? http.getString() : http.errorToString(code);
  http.end();
  return code;
}

// The highest integer key under history, 0 when there is none, -1 when the
// read failed. Seeding from the server rather than from 1 is what stops the
// band from overwriting rows an earlier run wrote.
// shallow=true returns the keys alone, as {"1":true,"2":true}, so every quoted
// string in the body is a key; a key that is not a plain number is skipped,
// as the Mock Sender skips it.
long readHighestHistoryKey(const String& deviceId, const String& authParam) {
  String body;
  int code = getJson(String("/devices/") + deviceId + "/history", "shallow=true", authParam, body);
  if (code != 200) {
    Serial.printf("Reading history keys failed: %d\n", code);
    return -1;
  }

  long highest = 0;
  int from = 0;
  for (;;) {
    int open = body.indexOf('"', from);
    if (open < 0) break;
    int close = body.indexOf('"', open + 1);
    if (close < 0) break;
    int length = close - open - 1;
    bool numeric = length > 0 && length <= 9;
    for (int i = open + 1; numeric && i < close; i++) numeric = isDigit(body[i]);
    if (numeric) {
      long key = body.substring(open + 1, close).toInt();
      if (key > highest) highest = key;
    }
    from = close + 1;
  }
  return highest;
}

// =====================================================================
// Band identity (sender task; loadIdentity() runs in setup() first)
// =====================================================================

bool identityEnabled() {
  return strlen(API_KEY) > 0 && strcmp(API_KEY, "YOUR_FIREBASE_WEB_API_KEY") != 0;
}

// The value of "key":"..." in a JSON reply, or "" when it is not there. The
// Auth replies are flat, and ids, tokens and error codes hold no quotes or
// escapes, so this is enough without a JSON library. String values only.
String jsonString(const String& body, const char* key) {
  String needle = String("\"") + key + "\"";
  int at = body.indexOf(needle);
  if (at < 0) return "";
  int colon = body.indexOf(':', at + needle.length());
  if (colon < 0) return "";
  int open = body.indexOf('"', colon + 1);
  if (open < 0) return "";
  int close = body.indexOf('"', open + 1);
  if (close < 0) return "";
  return body.substring(open + 1, close);
}

// STATUS and the OLED read the band id from loop(), so they get a copy of their own.
void showBandId() {
  bandIdKnown = false;
  strlcpy(shownBandId, bandUid.c_str(), sizeof(shownBandId));
  bandIdKnown = bandUid.length() > 0;
}

void loadIdentity() {
  Preferences prefs;
  prefs.begin(IDENTITY_NAMESPACE, false);  // read-write: a read-only open fails when it does not exist yet
  bandUid = prefs.getString("uid", "");
  refreshToken = prefs.getString("refresh", "");
  prefs.end();
  showBandId();
}

void saveIdentity() {
  Preferences prefs;
  prefs.begin(IDENTITY_NAMESPACE, false);
  prefs.putString("uid", bandUid);
  prefs.putString("refresh", refreshToken);
  prefs.end();
}

void forgetIdentity() {
  Preferences prefs;
  prefs.begin(IDENTITY_NAMESPACE, false);
  prefs.clear();
  prefs.end();
  bandUid = "";
  refreshToken = "";
  idToken = "";
  idTokenExpiresAt = 0;
  nextSignInAt = 0;
  pairState = PairState::Unknown;  // a new band is nobody's
  nextPairCheckAt = 0;
  forgetShare();                   // the old band's share link is not this one's
  showBandId();
  Serial.println("Band identity forgotten: a new one is made now, or once Wi-Fi is back");
}

// POSTs to the Auth REST API; the reply's body (or the error) goes to reply.
int postAuth(const String& url, const String& body, const char* contentType, String& reply) {
  WiFiClientSecure client;
  HTTPClient http;
  beginHttp(http, client, url);
  http.addHeader("Content-Type", contentType);
  int code = http.POST(body);
  reply = code > 0 ? http.getString() : http.errorToString(code);
  http.end();
  return code;
}

// Prints the reason Firebase gave (an error code, never a token) and, for
// the two failures with a known cause, what to do about it.
void reportAuthFailure(const char* what, int code, const String& reply) {
  String reason = code > 0 ? jsonString(reply, "message") : reply;
  Serial.printf("%s failed: %d %s\n", what, code, reason.c_str());
  if (reason.startsWith("OPERATION_NOT_ALLOWED") || reason.startsWith("ADMIN_ONLY_OPERATION")) {
    Serial.println("  Anonymous sign-in is off for the project: Firebase Console > Authentication > "
      "Sign-in method > Anonymous.");
  } else if (reason.startsWith("TOKEN_EXPIRED") || reason.startsWith("USER_NOT_FOUND") ||
             reason.startsWith("USER_DISABLED") || reason.startsWith("INVALID_REFRESH_TOKEN")) {
    Serial.println("  This band's identity no longer works. Send RESETID to make a new one (a new band).");
  }
}

void setIdToken(const String& token, const String& expiresIn) {
  long seconds = expiresIn.toInt();
  if (seconds <= 0) seconds = 3600;
  idToken = token;
  idTokenExpiresAt = millis() + (uint32_t)seconds * 1000UL;
}

// First boot: a new anonymous user, whose uid becomes the band's own id.
bool signUp() {
  String reply;
  int code = postAuth(String("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=") + API_KEY,
    "{\"returnSecureToken\":true}", "application/json", reply);
  if (code != 200) {
    reportAuthFailure("Creating the band identity", code, reply);
    return false;
  }
  String uid = jsonString(reply, "localId");
  String token = jsonString(reply, "idToken");
  String refresh = jsonString(reply, "refreshToken");
  if (uid.length() == 0 || token.length() == 0 || refresh.length() == 0) {
    Serial.println("Creating the band identity: the reply was not what Firebase sends");
    return false;
  }
  bandUid = uid;
  refreshToken = refresh;
  setIdToken(token, jsonString(reply, "expiresIn"));
  saveIdentity();
  showBandId();
  Serial.printf("Band identity created. Band id: %s\n", bandUid.c_str());
  return true;
}

// Every later boot, and every hour: a fresh ID token from the refresh token.
bool refreshIdToken() {
  String reply;
  int code = postAuth(String("https://securetoken.googleapis.com/v1/token?key=") + API_KEY,
    String("grant_type=refresh_token&refresh_token=") + refreshToken,
    "application/x-www-form-urlencoded", reply);
  if (code != 200) {
    reportAuthFailure("Signing the band in", code, reply);
    return false;
  }
  String token = jsonString(reply, "id_token");
  if (token.length() == 0) {
    Serial.println("Signing the band in: the reply was not what Firebase sends");
    return false;
  }
  setIdToken(token, jsonString(reply, "expires_in"));
  String refresh = jsonString(reply, "refresh_token");
  if (refresh.length() > 0 && refresh != refreshToken) {
    refreshToken = refresh;
    saveIdentity();
  }
  return true;
}

bool idTokenFresh() {
  return idToken.length() > 0 && (int32_t)(idTokenExpiresAt - millis()) > (int32_t)TOKEN_MARGIN_MS;
}

// A signed-in ID token for the next call, signing up or in as needed.
// Needs Wi-Fi and a synced clock. A failure is not retried for
// SIGN_IN_BACKOFF_MS.
bool ensureIdToken() {
  if (!identityEnabled()) return false;
  if (resetIdentityRequested.exchange(false)) forgetIdentity();
  identityTried = true;
  if (idTokenFresh()) return true;
  if ((int32_t)(nextSignInAt - millis()) > 0) return false;

  bool ok = (bandUid.length() == 0 || refreshToken.length() == 0) ? signUp() : refreshIdToken();
  if (!ok) {
    idToken = "";
    nextSignInAt = millis() + SIGN_IN_BACKOFF_MS;
  }
  return ok;
}

// =====================================================================
// Pairing (sender task)
// =====================================================================

// Asks whether an account owns this band. devices/{id}/ownerUid is readable
// only while it is empty or by its owner, and the owner is never the band
// itself, so: null = nobody yet; "Permission denied" = an account has paired
// it. Needs a fresh ID token. A pairing is never undone, so once Paired the
// band stops asking (RESETID makes a new, unpaired band).
void checkPairing() {
  String reply;
  int code = getJson(String("/devices/") + bandUid + "/ownerUid", "", String("auth=") + idToken, reply);
  reply.trim();
  PairState found;
  if (code == 200 && reply == "null") {
    found = PairState::Unpaired;
  } else if (code == 200 || (code == 401 && reply.indexOf("Permission denied") >= 0)) {
    found = PairState::Paired;
  } else {
    if (code == 401) idToken = "";  // the token, not the rule: sign in afresh next time
    Serial.printf("Pairing: could not ask (%d); trying again in %lu s\n", code,
      (unsigned long)(PAIR_CHECK_MS / 1000));
    return;
  }
  if (found == pairState) return;
  pairState = found;
  if (found == PairState::Paired) {
    shareInputsWanted = true;  // the app makes the share link after pairing: read it while idle
    Serial.println("Pairing: an account has paired this band. Its alerts now reach that account.");
  } else {
    Serial.printf("Pairing: not paired yet. Band id: %s. In the app: Device > Pair a band > "
      "Scan the band's QR code, or type the id.\n", bandUid.c_str());
  }
}

// =====================================================================
// Sending one alert (sender task)
// =====================================================================

const char* positionName(PositionSource source) {
  switch (source) {
    case PositionSource::Gps: return "GPS fix";
    case PositionSource::Laptop: return "laptop fix";
    case PositionSource::Simulated: return "SIMULATED position: no GPS fix";
    default: return "no location";
  }
}

// History first, then latest, as the Mock Sender does: the app's alert
// screens read history, so an alert that got that far is still seen, and
// only latest (the map) is left stale. The id is used up the moment its
// history row lands, so a retry can never overwrite a good row.
//
// The band writes only to its own id, which needs its sign-in: the rules let
// nobody else write there. An alert sent before the band is paired is kept,
// and its owner sees it once an account pairs the band.
SendResult sendAlert(const Alert& alert, unsigned long& sentSequenceId) {
  const char* type = typeName(alert.type);
  if (!identityEnabled()) {
    Serial.printf("%s: FIREBASE_API_KEY in secrets.h is the placeholder, so the band cannot sign in or send\n", type);
    return SendResult::NotSent;
  }
  if (!ensureWifi()) {
    Serial.printf("%s: no Wi-Fi\n", type);
    return SendResult::NotSent;
  }
  if (!clockSynced()) {
    Serial.printf("%s: clock not synced yet\n", type);
    return SendResult::NotSent;
  }
  if (!ensureIdToken()) {
    Serial.printf("%s: the band is not signed in, so it cannot write\n", type);
    return SendResult::NotSent;
  }
  String deviceId = bandUid;
  String authParam = String("auth=") + idToken;

  // Each band id has its own history, so a new id (RESETID) reads its keys afresh.
  if (seededFor != deviceId) {
    nextSequenceId = 0;
    seededFor = deviceId;
  }
  if (nextSequenceId == 0) {
    long highest = readHighestHistoryKey(deviceId, authParam);
    if (highest < 0) return SendResult::NotSent;
    nextSequenceId = highest + 1;
  }

  unsigned long sequenceId = nextSequenceId;
  String payload = buildPayload(alert, sequenceId, deviceId);
  String base = String("/devices/") + deviceId;

  int historyCode = putJson(base + "/history/" + sequenceId, payload, authParam);
  if (!isSuccess(historyCode)) {
    if (historyCode == 401) idToken = "";  // sign in afresh before the retry
    nextSequenceId = 0;  // read the keys again: an earlier run may have taken this id
    return SendResult::NotSent;
  }
  nextSequenceId = sequenceId + 1;
  sentSequenceId = sequenceId;

  int latestCode = putJson(base + "/latest", payload, authParam);
  if (latestCode == 401) idToken = "";
  bool latestOk = isSuccess(latestCode);
  Serial.printf("%s sent as #%lu (%s)%s%s\n", type, sequenceId, positionName(alert.source),
    latestOk ? "" : ", latest not updated",
    pairState == PairState::Unpaired ? ". The band is NOT paired: no account sees it until one pairs the band" : "");
  return latestOk ? SendResult::Sent : SendResult::HistoryOnly;
}

// =====================================================================
// The live incident page (sender task; loadShare() runs in setup() first)
// =====================================================================

// The loop()'s copy: the OLED and LIVE read these, never the token or the name.
void publishShare() {
  shareShownState = shareSession.state();
  shareTokenHeld = shareToken.length() > 0;
  shareNameHeld = shareName[0] != 0;
  shareNextEndAt = shareSession.nextEndAt();
  shareChanges++;
}

void loadShare() {
  Preferences prefs;
  prefs.begin(SHARE_NAMESPACE, false);
  String token = prefs.getString("token", "");
  String name = prefs.getString("name", "");
  prefs.end();
  shareToken = share::validToken(token.c_str()) ? token : String("");
  share::firstName(name.c_str(), shareName, sizeof(shareName));
  publishShare();
}

void saveShare() {
  Preferences prefs;
  prefs.begin(SHARE_NAMESPACE, false);
  prefs.putString("token", shareToken);
  prefs.putString("name", shareName);
  prefs.end();
  publishShare();
}

// RESETID: a new band has no link and no wearer yet.
void forgetShare() {
  Preferences prefs;
  prefs.begin(SHARE_NAMESPACE, false);
  prefs.clear();
  prefs.end();
  shareToken = "";
  shareName[0] = 0;
  shareSession.tokenGone();
  shareInputsWanted = false;
  publishShare();
}

// The token is gone (docs/web-share.md §2): the account was deleted or the
// band re-paired, or the server refused it twice. It is read again at the next panic.
void forgetShareToken(const char* why) {
  shareToken = "";
  shareSession.tokenGone();
  saveShare();
  Serial.printf("Live page: share link forgotten (%s); the band reads it again at the next panic\n", why);
}

// devices/{id}/shareToken, with the band's own sign-in. A failed read keeps
// the link in flash; null means there is none (any old one is forgotten).
// False when the read failed.
bool readShareToken() {
  String reply;
  int code = getJson(String("/devices/") + bandUid + "/shareToken", "", String("auth=") + idToken, reply);
  reply.trim();
  if (code != 200) {
    if (code == 401) idToken = "";  // sign in afresh next time
    Serial.printf("Live page: could not read the share link (%d); %s\n", code,
      shareToken.length() > 0 ? "using the one in flash" : "none in flash either");
    return false;
  }
  if (reply == "null") {
    if (shareToken.length() > 0) forgetShareToken("the server has none any more");
    return true;
  }
  char token[share::TOKEN_LENGTH + 8];
  if (!share::decodeJsonString(reply.c_str(), token, sizeof(token)) || !share::validToken(token)) {
    Serial.println("Live page: the share link on the server is not one the band can use; ignored");
    return false;
  }
  if (shareToken != token) {
    shareToken = token;
    saveShare();
    Serial.println("Live page: share link received (kept in flash, never printed)");
  }
  return true;
}

// devices/{id}/contacts/wearerName: the first name the page shows. A failed
// read keeps the one in flash; null clears it (the page says "a GuardBand wearer").
void readWearerName() {
  String reply;
  int code = getJson(String("/devices/") + bandUid + "/contacts/wearerName", "", String("auth=") + idToken, reply);
  reply.trim();
  if (code != 200) {
    if (code == 401) idToken = "";
    Serial.printf("Live page: could not read the wearer's name (%d); %s\n", code,
      shareName[0] ? "using the one in flash" : "the page will say \"a GuardBand wearer\"");
    return;
  }
  static char decoded[share::NAME_BUFFER * 2];  // off the stack (sender task only)
  char name[share::NAME_BUFFER];
  name[0] = 0;
  if (reply != "null" && share::decodeJsonString(reply.c_str(), decoded, sizeof(decoded))) {
    share::firstName(decoded, name, sizeof(name));
  }
  if (strcmp(name, shareName) != 0) {
    strlcpy(shareName, name, sizeof(shareName));
    saveShare();
  }
}

// Wi-Fi, a synced clock and a signed-in band, as every write needs.
bool shareReady() {
  return identityEnabled() && ensureWifi() && clockSynced() && ensureIdToken();
}

void recordShareWrite(share::Write write, int code) {
  bool ok = isSuccess(code);
  shareLastWrite = (int)write;
  shareLastCode = code;
  shareLastOk = ok;
  shareLastAt = millis();
  if (ok) shareOkCount++;
  else shareFailCount++;
}

// One write to shares/{token}. A 401 refreshes the sign-in and tries once
// more; a second 401 forgets the token (docs/web-share.md §6). Returns the
// HTTP code. The path is never printed: it holds the token.
int shareWrite(const char* method, const char* body, share::Write write) {
  if (shareToken.length() == 0) return 0;
  String path = String("/shares/") + shareToken;
  int code = writeJson(method, path, body, String("auth=") + idToken, "shares/<token>", nullptr);
  if (code == 401) {
    idToken = "";
    if (ensureIdToken()) code = writeJson(method, path, body, String("auth=") + idToken, "shares/<token>", nullptr);
    if (code == 401) {
      recordShareWrite(write, code);
      forgetShareToken("the server refused it twice");
      return code;
    }
  }
  recordShareWrite(write, code);
  return code;
}

share::Position sharePosition(const Alert& alert) {
  share::Position p;
  p.has = alert.source != PositionSource::None;
  p.lat = alert.lat;
  p.lng = alert.lng;
  p.accuracyMeters = alert.accuracyMeters;
  return p;
}

// §5.1: the whole node, from this alert (the panic, or a tracking update
// standing in for a start that has not landed).
void shareStart(const Alert& alert, unsigned long sequenceId) {
  char* body = shareBody;
  if (share::startBody(body, share::BODY_BUFFER, shareName, sharePosition(alert), alert.batteryPercent, sequenceId) < 0) {
    Serial.println("Live page: the start did not fit its buffer; not sent");
    shareSession.startResult(false);
  } else {
    int code = shareWrite("PUT", body, share::Write::Start);
    shareSession.startResult(isSuccess(code));
    Serial.println(isSuccess(code) ? "Live page: started; the link shows the panic"
                                   : "Live page: start not sent; the next tracking update tries it again");
  }
  publishShare();
}

// A panic's history row has landed: read the link (and the name, if none
// yet), then start the page. The alert went first; this never delays it.
void shareOnPanic(const Alert& alert, unsigned long sequenceId) {
  shareSession.panicLanded();
  ensureIdToken();  // the alert's own write may have just cleared an expired one
  if (readShareToken() && shareName[0] == 0) readWearerName();
  if (shareToken.length() == 0) {
    shareSession.tokenGone();
    publishShare();
    Serial.println("Live page: this band has no share link, so no live page for this panic "
      "(the app makes one after pairing: open it once on the wearer's phone)");
    return;
  }
  shareStart(alert, sequenceId);
}

// A tracking update's history row has landed: §5.2, or a start not yet landed.
void shareOnTracking(const Alert& alert, unsigned long sequenceId) {
  share::Write write = shareSession.forTracking(alert.atMillis, SHARE_WRITE_INTERVAL_MS);
  if (write == share::Write::Start) {
    shareStart(alert, sequenceId);
  } else if (write == share::Write::Update) {
    char* body = shareBody;
    shareSession.updateTried(alert.atMillis);
    if (share::updateBody(body, share::BODY_BUFFER, sharePosition(alert), alert.batteryPercent, sequenceId) >= 0) {
      int code = shareWrite("PATCH", body, share::Write::Update);
      if (!isSuccess(code)) Serial.println("Live page: update dropped; the next one replaces it");
    }
    publishShare();
  }
}

// The queue's end job (a cancel, or tracking's end): due at once.
void shareOnEnd() {
  if (shareSession.endRequested(millis())) {
    publishShare();
    maintainShare();
  }
}

// An end that has not landed is retried at 5 s, 15 s, then every 60 s, for
// up to 5 minutes (share::Session). Runs between queue items and while idle,
// so a retry never holds back an alert.
void maintainShare() {
  if (!shareSession.endDue(millis())) return;
  bool landed = false;
  if (shareToken.length() == 0) {
    shareSession.tokenGone();
    publishShare();
    return;
  }
  if (shareReady()) {
    char* body = shareBody;
    share::endBody(body, share::BODY_BUFFER);
    landed = isSuccess(shareWrite("PATCH", body, share::Write::End));
  } else {
    recordShareWrite(share::Write::End, -1);
  }
  if (shareSession.state() == share::State::Off) {  // the token went on a second 401
    publishShare();
    return;
  }
  shareSession.endResult(landed, millis());
  if (landed) {
    Serial.println("Live page: ended; the link says the incident is over and shows no location");
  } else if (shareSession.gaveUp()) {
    Serial.println("Live page: the end never landed in 5 minutes; given up (the link stops working "
      "2 h after the last update)");
  } else {
    Serial.printf("Live page: end not sent; trying again in %lu s\n",
      (unsigned long)((shareSession.nextEndAt() - millis()) / 1000));
  }
  publishShare();
}

// While idle and paired: read the share link and the wearer's name once, so
// a panic with no Wi-Fi for the read still has them from flash.
void maintainShareInputs() {
  if (!shareInputsWanted || pairState != PairState::Paired) return;
  if (!idTokenFresh()) return;
  if (readShareToken()) {
    readWearerName();
    shareInputsWanted = false;
  }
}

// While idle: sign in once Wi-Fi and the clock are ready, so the band id is
// known (and on the OLED) before the first alert; carry out a RESETID; and
// while unpaired, ask every PAIR_CHECK_MS whether an account has paired it;
// once paired, read the live page's link and the wearer's name.
void maintainIdentity() {
  if (!identityEnabled()) return;
  if (WiFi.status() != WL_CONNECTED || !clockSynced()) return;
  bool needSignIn = !identityTried || resetIdentityRequested;
  bool needPairCheck = pairState != PairState::Paired &&
    (pairCheckRequested || (int32_t)(millis() - nextPairCheckAt) >= 0);
  bool needShareInputs = shareInputsWanted && pairState == PairState::Paired;
  if (!needSignIn && !needPairCheck && !needShareInputs) return;
  if (!ensureIdToken()) return;
  if (pairState != PairState::Paired && (pairCheckRequested.exchange(false) ||
      (int32_t)(millis() - nextPairCheckAt) >= 0)) {
    nextPairCheckAt = millis() + PAIR_CHECK_MS;
    checkPairing();
  }
  maintainShareInputs();
}

void recordResult(const Alert& alert, SendResult result) {
  lastSendType = (int)alert.type;
  lastSendOk = result != SendResult::NotSent;
  sendCount++;
}

// One alert at a time, in order. A panic, check-in or low-battery alert is
// tried up to MAX_ATTEMPTS times, 5 s apart, then dropped; a tracking update
// is tried once, because the next one, 5 s later, replaces it. Once a panic
// or a tracking update has landed, the live page follows it; a check-in or a
// low-battery alert never touches the page (docs/web-share.md §6).
void senderTask(void*) {
  Alert alert;
  for (;;) {
    if (xQueueReceive(alertQueue, &alert, pdMS_TO_TICKS(1000)) != pdTRUE) {
      maintainIdentity();
      maintainShare();
      continue;
    }
    if (alert.job == Job::EndShare) {
      shareOnEnd();
      continue;
    }
    if (alert.type == AlertType::TrackingUpdate) trackingQueued--;

    bool landed = false;
    unsigned long sequenceId = 0;
    for (int attempt = 1;; attempt++) {
      SendResult result = sendAlert(alert, sequenceId);
      recordResult(alert, result);
      landed = result != SendResult::NotSent;
      if (landed && alert.type == AlertType::Panic) panicLanded = true;
      if (result == SendResult::Sent) {
        sendFailing = false;
        break;
      }
      sendFailing = true;
      if (result == SendResult::HistoryOnly) break;
      if (alert.type == AlertType::TrackingUpdate) {
        Serial.println("TRACKING_UPDATE not sent; the next one replaces it");
        break;
      }
      if (attempt >= MAX_ATTEMPTS) {
        Serial.printf("%s dropped after %d failed attempts\n", typeName(alert.type), attempt);
        if (alert.type == AlertType::Panic) panicGaveUp = true;
        break;
      }
      Serial.printf("%s not sent (attempt %d of %d); retrying in %lu s\n", typeName(alert.type),
        attempt, MAX_ATTEMPTS, (unsigned long)(RETRY_MS / 1000));
      vTaskDelay(pdMS_TO_TICKS(RETRY_MS));
    }

    if (landed && alert.type == AlertType::Panic) shareOnPanic(alert, sequenceId);
    else if (landed && alert.type == AlertType::TrackingUpdate) shareOnTracking(alert, sequenceId);
    maintainShare();
  }
}

// =====================================================================

void setup() {
  Serial.begin(115200);
  delay(1500);

  pinMode(PIN_LED, OUTPUT);
  digitalWrite(PIN_LED, LOW);
  pinMode(PIN_BUTTON, INPUT_PULLUP);
  // The Air780E is left in the circuit unpowered: never drive its UART pins.
  pinMode(PIN_MODEM_TX, INPUT);
  pinMode(PIN_MODEM_RX, INPUT);

  Wire.begin(PIN_SDA, PIN_SCL);
  Wire.setClock(400000);  // a full redraw then takes ~25 ms instead of ~100 ms
  oledReady = oled.begin(SSD1306_SWITCHCAPVCC, OLED_ADDRESS);
  if (!oledReady) {
    Serial.println("OLED: not found at 0x3C. Check SDA -> GPIO21, SCL -> GPIO22 and its power. "
      "The band works without it, but cannot show its pairing QR code: PAIR prints the band id.");
  }

  // A bigger buffer than the default 256 bytes, so the NMEA sentences that
  // arrive while setup() waits for Wi-Fi are not cut off.
  gpsSerial.setRxBufferSize(1024);
  gpsSerial.begin(GPS_BAUD, SERIAL_8N1, PIN_GPS_RX, PIN_GPS_TX);

  if (strcmp(WIFI_SSID, "YOUR_WIFI_NAME") == 0) {
    Serial.println("Wi-Fi: secrets.h still has the placeholder name. Put your network in secrets.h, "
      "not secrets.example.h.");
  }
  showBootMessage("Connecting to Wi-Fi");
  Serial.printf("Wi-Fi: connecting to \"%s\"...\n", WIFI_SSID);
  WiFi.onEvent(onWifiEvent);
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  uint32_t start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < 15000) {
    delay(500);
  }
  if (WiFi.status() == WL_CONNECTED) {
    digitalWrite(PIN_LED, HIGH);
    delay(300);
    digitalWrite(PIN_LED, LOW);
  } else {
    showBootMessage("No Wi-Fi yet");
    Serial.printf("Wi-Fi: NOT connected after 15 s (status: %s). Retried before each send.\n",
      wifiStatusName(WiFi.status()));
    reportWifiScan();
  }

  configTime(0, 0, "pool.ntp.org", "time.google.com");  // UTC

  // Before the sender starts: from here on the identity is the sender's.
  if (identityEnabled()) {
    loadIdentity();
    loadShare();
  }

  alertQueue = xQueueCreate(QUEUE_LENGTH, sizeof(Alert));
  // Core 0, beside the Wi-Fi stack; loop() runs on core 1. TLS wants a big stack.
  xTaskCreatePinnedToCore(senderTask, "sender", 16384, nullptr, 1, nullptr, 0);

  Serial.println("GuardBand ready. Commands: GPS,lat,lng[,acc]  NOFIX  BATT,n  STATUS  PAIR  LIVE  RESETID");
  if (!identityEnabled()) {
    Serial.println("Band identity: off. FIREBASE_API_KEY in secrets.h is still the placeholder, so nothing "
      "can be sent: put in current_key from app/google-services.json.");
  } else if (bandUid.length() > 0) {
    Serial.printf("Band id: %s (signs in once Wi-Fi and the clock are ready, then checks its pairing)\n",
      bandUid.c_str());
  } else {
    Serial.println("Band id: none yet; the band signs up once Wi-Fi and the clock are ready");
  }
  Serial.println(SIMULATE_WITHOUT_FIX
    ? "Without a NEO-6M or laptop fix, positions are simulated near Cebu City"
    : "Without a NEO-6M or laptop fix, alerts carry no location");
}

void loop() {
  uint32_t now = millis();
  feedGps();
  readSerial(now);
  readButton(now);
  if (panicLanded.exchange(false) && panicPending) startTracking(now);
  // A dropped panic must not leave the button in cancel mode: the next
  // 1.5 s hold sends a new panic.
  if (panicGaveUp.exchange(false)) {
    panicPending = false;
    oledDirty = true;
  }
  updateTracking(now);
  renderLed(now);
  updateOled(now);
  delay(5);
}
