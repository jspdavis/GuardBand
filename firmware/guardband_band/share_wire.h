// The band's live incident page writes (docs/web-share.md §4 to §6): the
// three bodies and when each is due. Plain C++ with no Arduino header, so
// firmware/tests/share_wire_test.cpp checks it on a laptop with g++.
//
// The bodies match the Mock Sender's ShareWire.kt byte for byte (its tests,
// ShareWireTest.kt, hold the same strings), and RTDBS-RULES.md (shares/$token)
// checks them. Every time is the server's: {".sv":"timestamp"}.
//
// Nothing here prints anything. The share token is a credential: the sketch
// never prints it either.

#pragma once

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <math.h>

namespace share {

const int TRAIL_SLOTS = 60;            // the trail ring: slot = sequenceId % 60
const size_t TOKEN_LENGTH = 22;        // 16 bytes, base64url, no padding
const size_t NAME_MAX_UNITS = 40;      // the rules' limit, in UTF-16 units
const size_t NAME_BUFFER = 4 * NAME_MAX_UNITS + 1;  // 40 characters of up to 4 UTF-8 bytes
const size_t BODY_BUFFER = 1024;       // the largest body is ~400 bytes; a name escaped as \u00XX grows

// The end PATCH, when it fails: tried again after 5 s, 15 s, then every
// 60 s, for up to 5 minutes from the first try (docs/web-share.md §6).
const uint32_t END_RETRY_FIRST_MS = 5000;
const uint32_t END_RETRY_SECOND_MS = 15000;
const uint32_t END_RETRY_LATER_MS = 60000;
const uint32_t END_RETRY_FOR_MS = 5UL * 60UL * 1000UL;

#define SHARE_TS "{\".sv\":\"timestamp\"}"

inline int slot(unsigned long sequenceId) { return (int)(sequenceId % TRAIL_SLOTS); }

inline int clampBattery(int percent) { return percent < 0 ? 0 : (percent > 100 ? 100 : percent); }

// A share token as the app makes it: 22 characters of [A-Za-z0-9_-].
inline bool validToken(const char* token) {
  if (token == nullptr || strlen(token) != TOKEN_LENGTH) return false;
  for (size_t i = 0; i < TOKEN_LENGTH; i++) {
    char c = token[i];
    bool ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
    if (!ok) return false;
  }
  return true;
}

// Where a body's position came from. has = false: no fix, so no position field.
struct Position {
  bool has;
  double lat, lng;
  float accuracyMeters;  // left out when negative or not a number
};

// Appends to a buffer, remembering whether everything fitted.
struct Writer {
  char* out;
  size_t size;
  size_t used;
  bool ok;

  Writer(char* buffer, size_t bufferSize) : out(buffer), size(bufferSize), used(0), ok(bufferSize > 0) {
    if (ok) out[0] = 0;
  }

  void add(const char* text) {
    if (!ok) return;
    size_t length = strlen(text);
    if (used + length >= size) {
      ok = false;
      return;
    }
    memcpy(out + used, text, length + 1);
    used += length;
  }

  void addf(const char* format, double a) {
    char tmp[40];
    snprintf(tmp, sizeof(tmp), format, a);
    add(tmp);
  }

  void addf(const char* format, double a, double b) {
    char tmp[80];
    snprintf(tmp, sizeof(tmp), format, a, b);
    add(tmp);
  }

  void addInt(const char* format, long value) {
    char tmp[40];
    snprintf(tmp, sizeof(tmp), format, value);
    add(tmp);
  }

  // A JSON string literal: quotes and backslashes escaped, control characters
  // as \u00XX, every other byte (UTF-8 included) as it is. ShareWire.quote.
  void addQuoted(const char* text) {
    add("\"");
    for (const char* p = text; ok && *p; p++) {
      unsigned char c = (unsigned char)*p;
      char tmp[8];
      if (c == '"') add("\\\"");
      else if (c == '\\') add("\\\\");
      else if (c < 0x20) {
        snprintf(tmp, sizeof(tmp), "\\u%04x", c);
        add(tmp);
      } else {
        tmp[0] = (char)c;
        tmp[1] = 0;
        add(tmp);
      }
    }
    add("\"");
  }

  // -1 when the buffer was too small.
  int result() const { return ok ? (int)used : -1; }
};

// Six decimals (about 0.1 m), always with a dot: printf on the ESP32 and on
// a laptop in the "C" locale never uses a comma.
inline void addPoint(Writer& w, const Position& p) {
  w.addf("{\"lat\":%.6f,\"lng\":%.6f,\"t\":" SHARE_TS "}", p.lat, p.lng);
}

inline void addPosition(Writer& w, const Position& p) {
  w.addf("\"lat\":%.6f,\"lng\":%.6f", p.lat, p.lng);
  if (!isnan(p.accuracyMeters) && p.accuracyMeters >= 0) w.addf(",\"accuracyMeters\":%.1f", p.accuracyMeters);
  w.add(",\"locatedAt\":" SHARE_TS);
}

// §5.1, the panic: the whole node, for a PUT. [name] empty or null: no name
// field (the page says "a GuardBand wearer"). No fix: no position, no trail.
inline int startBody(char* out, size_t size, const char* name, const Position& p, int battery, unsigned long sequenceId) {
  Writer w(out, size);
  w.add("{\"schemaVersion\":\"1.0\",\"status\":\"ACTIVE\"");
  if (name != nullptr && name[0]) {
    w.add(",\"name\":");
    w.addQuoted(name);
  }
  w.add(",\"startedAt\":" SHARE_TS ",\"updatedAt\":" SHARE_TS);
  if (p.has) {
    w.add(",");
    addPosition(w, p);
  }
  w.addInt(",\"battery\":%ld", clampBattery(battery));
  w.addInt(",\"sequenceId\":%ld", (long)sequenceId);
  if (p.has) {
    w.addInt(",\"trail\":{\"%ld\":", slot(sequenceId));
    addPoint(w, p);
    w.add("}");
  }
  w.add("}");
  return w.result();
}

// §5.2, one tracking update: a multi-path PATCH. No fix: only updatedAt,
// battery and sequenceId, so the last position stays and the page ages it.
inline int updateBody(char* out, size_t size, const Position& p, int battery, unsigned long sequenceId) {
  Writer w(out, size);
  w.add("{\"updatedAt\":" SHARE_TS);
  if (p.has) {
    w.add(",");
    addPosition(w, p);
    w.addInt(",\"trail/%ld\":", slot(sequenceId));
    addPoint(w, p);
  }
  w.addInt(",\"battery\":%ld", clampBattery(battery));
  w.addInt(",\"sequenceId\":%ld", (long)sequenceId);
  w.add("}");
  return w.result();
}

// §5.3, the end: a PATCH. ENDED, and every position field deleted.
inline int endBody(char* out, size_t size) {
  Writer w(out, size);
  w.add("{\"status\":\"ENDED\",\"endedAt\":" SHARE_TS ",\"updatedAt\":" SHARE_TS ","
        "\"lat\":null,\"lng\":null,\"accuracyMeters\":null,\"locatedAt\":null,\"trail\":null}");
  return w.result();
}

// Appends the code point [cp] to [out] as UTF-8. False when it does not fit.
inline bool putUtf8(char* out, size_t size, size_t& used, uint32_t cp) {
  char bytes[4];
  size_t n;
  if (cp < 0x80) { bytes[0] = (char)cp; n = 1; }
  else if (cp < 0x800) { bytes[0] = (char)(0xC0 | (cp >> 6)); bytes[1] = (char)(0x80 | (cp & 0x3F)); n = 2; }
  else if (cp < 0x10000) {
    bytes[0] = (char)(0xE0 | (cp >> 12)); bytes[1] = (char)(0x80 | ((cp >> 6) & 0x3F));
    bytes[2] = (char)(0x80 | (cp & 0x3F)); n = 3;
  } else {
    bytes[0] = (char)(0xF0 | (cp >> 18)); bytes[1] = (char)(0x80 | ((cp >> 12) & 0x3F));
    bytes[2] = (char)(0x80 | ((cp >> 6) & 0x3F)); bytes[3] = (char)(0x80 | (cp & 0x3F)); n = 4;
  }
  if (used + n >= size) return false;
  memcpy(out + used, bytes, n);
  used += n;
  out[used] = 0;
  return true;
}

inline int hexValue(char c) {
  if (c >= '0' && c <= '9') return c - '0';
  if (c >= 'a' && c <= 'f') return c - 'a' + 10;
  if (c >= 'A' && c <= 'F') return c - 'A' + 10;
  return -1;
}

inline long hex4(const char* p) {
  long v = 0;
  for (int i = 0; i < 4; i++) {
    int h = hexValue(p[i]);
    if (h < 0) return -1;
    v = v * 16 + h;
  }
  return v;
}

// A REST reply that is one JSON string ("Ana", with escapes), decoded into
// [out]. False for null, a number, an object, or anything malformed.
inline bool decodeJsonString(const char* reply, char* out, size_t size) {
  if (size == 0) return false;
  out[0] = 0;
  const char* p = reply;
  while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') p++;
  if (*p != '"') return false;
  p++;
  size_t used = 0;
  while (*p && *p != '"') {
    uint32_t cp;
    if (*p == '\\') {
      p++;
      switch (*p) {
        case '"': cp = '"'; break;
        case '\\': cp = '\\'; break;
        case '/': cp = '/'; break;
        case 'b': cp = '\b'; break;
        case 'f': cp = '\f'; break;
        case 'n': cp = '\n'; break;
        case 'r': cp = '\r'; break;
        case 't': cp = '\t'; break;
        case 'u': {
          long hi = hex4(p + 1);
          if (hi < 0) return false;
          p += 4;
          if (hi >= 0xD800 && hi <= 0xDBFF && p[1] == '\\' && p[2] == 'u') {
            long lo = hex4(p + 3);
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
              cp = 0x10000 + ((uint32_t)(hi - 0xD800) << 10) + (uint32_t)(lo - 0xDC00);
              p += 6;
              break;
            }
          }
          if (hi >= 0xD800 && hi <= 0xDFFF) return false;  // half of a pair
          cp = (uint32_t)hi;
          break;
        }
        default: return false;
      }
      p++;
      if (!putUtf8(out, size, used, cp)) return false;
    } else {
      if (used + 1 >= size) return false;
      out[used++] = *p++;
      out[used] = 0;
    }
  }
  return *p == '"';
}

// The page's name from the band copy's wearerName: its first word, at most
// NAME_MAX_UNITS UTF-16 units, never half a character (BandContactsCopy.
// wearerFirstName, which the app already applied; this is a second guard).
// Empty when there is none.
inline void firstName(const char* in, char* out, size_t size) {
  if (size == 0) return;
  out[0] = 0;
  if (in == nullptr) return;
  const unsigned char* p = (const unsigned char*)in;
  while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n' || *p == '\f' || *p == '\v') p++;
  size_t used = 0, units = 0;
  while (*p && !(*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n' || *p == '\f' || *p == '\v')) {
    size_t n = (*p < 0x80) ? 1 : (*p >= 0xF0) ? 4 : (*p >= 0xE0) ? 3 : (*p >= 0xC0) ? 2 : 1;
    size_t cost = n == 4 ? 2 : 1;  // a character beyond the BMP is two UTF-16 units
    if (units + cost > NAME_MAX_UNITS || used + n >= size) break;
    size_t i = 0;
    for (; i < n && p[i]; i++) out[used + i] = (char)p[i];
    if (i < n) break;  // cut off in the middle of a character
    used += n;
    units += cost;
    p += n;
  }
  out[used] = 0;
}

// =====================================================================
// When each write is due
// =====================================================================

// Off: no incident on the page. Starting: a panic landed, its start PUT has
// not (each tracking update tries it again). Live: the start landed; each
// tracking update PATCHes. Ending: the end PATCH has not landed yet.
enum class State : uint8_t { Off, Starting, Live, Ending };

enum class Write : uint8_t { None, Start, Update, End };

inline const char* stateName(State state) {
  switch (state) {
    case State::Starting: return "starting";
    case State::Live: return "live";
    case State::Ending: return "ending";
    default: return "off";
  }
}

inline const char* writeName(Write write) {
  switch (write) {
    case Write::Start: return "start";
    case Write::Update: return "update";
    case Write::End: return "end";
    default: return "none";
  }
}

class Session {
 public:
  State state() const { return state_; }

  // A panic has landed: the start PUT is due now. It replaces whatever was
  // there, an end still being retried included (the PUT overwrites the node).
  void panicLanded() {
    state_ = State::Starting;
    updated_ = false;
    gaveUp_ = false;
  }

  // What the tracking update taken at [atMillis] writes. While the start has
  // not landed, the update is sent as a start. Otherwise at most one update
  // every [intervalMs], measured between the updates' own capture times (the
  // first one after a start always goes).
  Write forTracking(uint32_t atMillis, uint32_t intervalMs) const {
    if (state_ == State::Starting) return Write::Start;
    if (state_ != State::Live) return Write::None;
    if (updated_ && atMillis - lastUpdateAt_ < intervalMs) return Write::None;
    return Write::Update;
  }

  void startResult(bool landed) {
    if (state_ == State::Starting || state_ == State::Live) state_ = landed ? State::Live : State::Starting;
  }

  // An update is dropped when it fails; either way the next one is measured from it.
  void updateTried(uint32_t atMillis) {
    updated_ = true;
    lastUpdateAt_ = atMillis;
  }

  // The incident is over (a cancel, or tracking's 30 minutes). True when
  // there is a page to end; the end PATCH is then due at once.
  bool endRequested(uint32_t now) {
    if (state_ == State::Off) return false;
    state_ = State::Ending;
    endSince_ = now;
    nextEndAt_ = now;
    endTries_ = 0;
    gaveUp_ = false;
    return true;
  }

  bool endDue(uint32_t now) const { return state_ == State::Ending && (int32_t)(now - nextEndAt_) >= 0; }

  // After an end PATCH: landed, or the next try in 5 s, 15 s, then every
  // 60 s, until END_RETRY_FOR_MS since the first; then it gives up (the
  // server's 2 h expiry still hides the page).
  void endResult(bool landed, uint32_t now) {
    if (state_ != State::Ending) return;
    if (landed) {
      state_ = State::Off;
      return;
    }
    uint32_t wait = endTries_ == 0 ? END_RETRY_FIRST_MS : (endTries_ == 1 ? END_RETRY_SECOND_MS : END_RETRY_LATER_MS);
    endTries_++;
    if ((now + wait) - endSince_ > END_RETRY_FOR_MS) {
      state_ = State::Off;
      gaveUp_ = true;
      return;
    }
    nextEndAt_ = now + wait;
  }

  // The token is gone (§2): nothing more can be written.
  void tokenGone() { state_ = State::Off; }

  uint32_t nextEndAt() const { return nextEndAt_; }
  int endTries() const { return endTries_; }
  bool gaveUp() const { return gaveUp_; }

 private:
  State state_ = State::Off;
  bool updated_ = false;
  uint32_t lastUpdateAt_ = 0;
  uint32_t endSince_ = 0;
  uint32_t nextEndAt_ = 0;
  int endTries_ = 0;
  bool gaveUp_ = false;
};

}  // namespace share
