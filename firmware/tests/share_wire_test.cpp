// Host test for firmware/guardband_band/share_wire.h: the live page's bodies
// and when each is due. Runs on a laptop, no board:
//
//   g++ -std=c++17 -Wall -Wextra -I firmware/guardband_band -o share_wire_test firmware/tests/share_wire_test.cpp
//   ./share_wire_test
//
// The expected bodies are ShareWireTest.kt's (the Mock Sender's reference),
// so the band and the Mock Sender write the same bytes.
//
//   ./share_wire_test --bodies > bodies.json
//
// prints the bodies the firmware sends as JSON, for tools/web-share/firmware-bodies.mjs,
// which writes them through the real rules in the Database Emulator.

#include "share_wire.h"

#include <stdio.h>
#include <string.h>
#include <string>

using namespace share;

static int failures = 0, passed = 0;

static void check(bool ok, const char* what) {
  if (ok) {
    passed++;
  } else {
    failures++;
    printf("FAIL: %s\n", what);
  }
}

static void checkEq(const std::string& actual, const std::string& expected, const char* what) {
  if (actual == expected) {
    passed++;
  } else {
    failures++;
    printf("FAIL: %s\n  expected: %s\n  actual:   %s\n", what, expected.c_str(), actual.c_str());
  }
}

static const std::string TS = "{\".sv\":\"timestamp\"}";

static Position at(double lat, double lng, float accuracy) { return Position{true, lat, lng, accuracy}; }
static Position noFix() { return Position{false, 0, 0, -1}; }

static std::string start(const char* name, const Position& p, int battery, unsigned long seq) {
  char buf[BODY_BUFFER];
  int n = startBody(buf, sizeof(buf), name, p, battery, seq);
  return n < 0 ? std::string("<too long>") : std::string(buf);
}

static std::string update(const Position& p, int battery, unsigned long seq) {
  char buf[BODY_BUFFER];
  int n = updateBody(buf, sizeof(buf), p, battery, seq);
  return n < 0 ? std::string("<too long>") : std::string(buf);
}

static std::string end() {
  char buf[BODY_BUFFER];
  return endBody(buf, sizeof(buf)) < 0 ? std::string("<too long>") : std::string(buf);
}

static std::string first(const char* in) {
  char out[NAME_BUFFER];
  firstName(in, out, sizeof(out));
  return out;
}

static bool contains(const std::string& s, const std::string& part) { return s.find(part) != std::string::npos; }

static void bodies() {
  checkEq(start("Ana", at(10.3157, 123.8854, 8.0f), 80, 61),
    "{\"schemaVersion\":\"1.0\",\"status\":\"ACTIVE\",\"name\":\"Ana\","
    "\"startedAt\":" + TS + ",\"updatedAt\":" + TS + ","
    "\"lat\":10.315700,\"lng\":123.885400,\"accuracyMeters\":8.0,\"locatedAt\":" + TS + ","
    "\"battery\":80,\"sequenceId\":61,\"trail\":{\"1\":{\"lat\":10.315700,\"lng\":123.885400,\"t\":" + TS + "}}}",
    "the panic writes the whole node (ShareWireTest)");

  check(!contains(start(nullptr, at(10, 123, 5), 50, 1), "\"name\""), "no name means no name field");
  check(!contains(start("", at(10, 123, 5), 50, 1), "\"name\""), "an empty name means no name field");
  check(!contains(start("Ana", at(10, 123, -1), 50, 1), "accuracyMeters"), "no accuracy means no accuracy field");

  checkEq(start("Ana", noFix(), 74, 41),
    "{\"schemaVersion\":\"1.0\",\"status\":\"ACTIVE\",\"name\":\"Ana\","
    "\"startedAt\":" + TS + ",\"updatedAt\":" + TS + ",\"battery\":74,\"sequenceId\":41}",
    "a panic with no fix has no position and no trail (§5.1)");

  checkEq(update(at(10.316, 123.886, 6.0f), 79, 62),
    "{\"updatedAt\":" + TS + ",\"lat\":10.316000,\"lng\":123.886000,\"accuracyMeters\":6.0,\"locatedAt\":" + TS + ","
    "\"trail/2\":{\"lat\":10.316000,\"lng\":123.886000,\"t\":" + TS + "},\"battery\":79,\"sequenceId\":62}",
    "a tracking update is a multi-path patch with its trail slot (ShareWireTest)");

  checkEq(update(noFix(), 78, 63), "{\"updatedAt\":" + TS + ",\"battery\":78,\"sequenceId\":63}",
    "an update with no fix moves only the battery and the sequence (ShareWireTest)");

  checkEq(end(),
    "{\"status\":\"ENDED\",\"endedAt\":" + TS + ",\"updatedAt\":" + TS + ","
    "\"lat\":null,\"lng\":null,\"accuracyMeters\":null,\"locatedAt\":null,\"trail\":null}",
    "the end removes every position field (ShareWireTest)");

  check(slot(0) == 0 && slot(59) == 59 && slot(60) == 0 && slot(121) == 1, "the trail is a ring of 60 slots");
  check(contains(update(noFix(), 140, 1), "\"battery\":100"), "battery capped at 100");
  check(contains(update(noFix(), -5, 1), "\"battery\":0"), "battery floored at 0");
  check(contains(update(at(10.5, 123.25, 4.5f), 50, 1), "\"lat\":10.500000,\"lng\":123.250000,\"accuracyMeters\":4.5"),
    "coordinates use a dot, six decimals");
  check(contains(update(at(-33.8688, -151.2093, 3), 50, 7), "\"lat\":-33.868800,\"lng\":-151.209300"),
    "negative coordinates");

  char tiny[20];
  check(startBody(tiny, sizeof(tiny), "Ana", at(10, 123, 5), 50, 1) == -1, "a body that does not fit is refused, not cut");
}

static void names() {
  char buf[BODY_BUFFER];
  startBody(buf, sizeof(buf), "A\"n\\a", noFix(), 50, 1);
  check(contains(buf, "\"name\":\"A\\\"n\\\\a\""), "a name is escaped as JSON (quotes, backslashes)");
  startBody(buf, sizeof(buf), "a\nb", noFix(), 50, 1);
  check(contains(buf, "\"name\":\"a\\u000ab\""), "a control character is \\u00XX");

  checkEq(first("Ana Maria"), "Ana", "the first word only");
  checkEq(first("  Ana  "), "Ana", "spaces trimmed");
  checkEq(first(""), "", "empty stays empty");
  checkEq(first("   "), "", "blank is no name");
  checkEq(first(std::string(45, 'a').c_str()), std::string(40, 'a'), "at most 40 characters");
  // 40 two-byte characters fit; the 41st is cut, never half of one.
  std::string jose;
  for (int i = 0; i < 41; i++) jose += "\xC3\xA9";  // é
  std::string forty;
  for (int i = 0; i < 40; i++) forty += "\xC3\xA9";
  checkEq(first(jose.c_str()), forty, "40 accented characters, whole");
  // A character beyond the BMP counts two units: 20 fit in 40.
  std::string emoji;
  for (int i = 0; i < 21; i++) emoji += "\xF0\x9F\x98\x80";
  std::string twenty;
  for (int i = 0; i < 20; i++) twenty += "\xF0\x9F\x98\x80";
  checkEq(first(emoji.c_str()), twenty, "emoji count two UTF-16 units");

  char out[NAME_BUFFER];
  check(decodeJsonString("\"Ana\"", out, sizeof(out)) && std::string(out) == "Ana", "a JSON string decodes");
  check(decodeJsonString(" \"A\\\"n\\\\a\\/\"\n", out, sizeof(out)) && std::string(out) == "A\"n\\a/", "escapes decode");
  check(decodeJsonString("\"Jos\\u00e9\"", out, sizeof(out)) && std::string(out) == "Jos\xC3\xA9", "\\u00e9 is UTF-8");
  check(decodeJsonString("\"\\ud83d\\ude00\"", out, sizeof(out)) && std::string(out) == "\xF0\x9F\x98\x80",
    "a surrogate pair is one character");
  check(decodeJsonString("\"Jos\xC3\xA9\"", out, sizeof(out)) && std::string(out) == "Jos\xC3\xA9", "raw UTF-8 passes");
  check(!decodeJsonString("null", out, sizeof(out)), "null is no string");
  check(!decodeJsonString("42", out, sizeof(out)), "a number is no string");
  check(!decodeJsonString("\"open", out, sizeof(out)), "an unterminated string is refused");
  check(!decodeJsonString("\"\\ud83d\"", out, sizeof(out)), "half a surrogate pair is refused");
  char small[4];
  check(!decodeJsonString("\"Anabel\"", small, sizeof(small)), "a string too long for the buffer is refused");
}

static void tokens() {
  check(validToken("AbCdEfGhIjKlMnOpQrSt_-"), "a 22-character base64url token");
  check(!validToken("AbCdEfGhIjKlMnOpQrSt_"), "21 characters");
  check(!validToken("AbCdEfGhIjKlMnOpQrSt_-x"), "23 characters");
  check(!validToken("AbCdEfGhIjKlMnOpQrSt+/"), "base64, not base64url");
  check(!validToken(""), "empty");
  check(!validToken(nullptr), "null");
}

static void session() {
  const uint32_t FIVE = 5000;
  Session s;
  check(s.state() == State::Off, "a new band has no page");
  check(s.forTracking(0, FIVE) == Write::None, "no tracking write without a panic");
  check(!s.endRequested(0), "nothing to end without a panic");

  s.panicLanded();
  check(s.state() == State::Starting, "a landed panic starts the page");
  s.startResult(false);
  check(s.forTracking(1000, FIVE) == Write::Start, "after a failed start, the next update is sent as a start");
  s.startResult(false);
  check(s.forTracking(6000, FIVE) == Write::Start, "and the one after, until one lands");
  s.startResult(true);
  check(s.state() == State::Live, "a landed start makes it live");

  check(s.forTracking(11000, FIVE) == Write::Update, "the first update after the start always goes");
  s.updateTried(11000);
  check(s.forTracking(16000, FIVE) == Write::Update, "at the 5 s demo pace every update goes");
  s.updateTried(16000);
  check(s.forTracking(21000, FIVE) == Write::Update, "a failed update is dropped, the next one still goes");
  s.updateTried(21000);
  check(s.forTracking(25000, FIVE) == Write::None, "never two updates within the interval");

  // FR-09's real pace: one share write a minute while tracking stays at 5 s.
  Session m;
  m.panicLanded();
  m.startResult(true);
  check(m.forTracking(0, 60000) == Write::Update, "60 s pace: the first update goes");
  m.updateTried(0);
  int sent = 0;
  for (uint32_t t = 5000; t <= 120000; t += 5000) {
    if (m.forTracking(t, 60000) == Write::Update) {
      sent++;
      m.updateTried(t);
    }
  }
  check(sent == 2, "60 s pace: one update a minute");

  // The end, landed first time.
  check(s.endRequested(30000), "a cancel ends a live page");
  check(s.state() == State::Ending && s.endDue(30000), "the end is due at once");
  check(s.forTracking(31000, FIVE) == Write::None, "no update after the end");
  s.endResult(true, 30500);
  check(s.state() == State::Off, "a landed end turns the page off");

  // The end, failing: 5 s, 15 s, then 60 s, for up to 5 minutes.
  Session e;
  e.panicLanded();
  e.startResult(true);
  e.endRequested(0);
  e.endResult(false, 0);
  check(e.nextEndAt() == 5000 && !e.endDue(4999) && e.endDue(5000), "first retry after 5 s");
  e.endResult(false, 5000);
  check(e.nextEndAt() == 20000, "second retry 15 s later");
  e.endResult(false, 20000);
  check(e.nextEndAt() == 80000, "then every 60 s");
  uint32_t now = 80000;
  int tries = 3;
  while (e.state() == State::Ending && tries < 100) {
    e.endResult(false, now);
    tries++;
    now = e.nextEndAt();
  }
  check(e.state() == State::Off && e.gaveUp(), "it gives up");
  check(tries == 7, "after 7 tries within 5 minutes (0, 5, 20, 80, 140, 200, 260 s)");

  // A cancel before the start landed still sends the end (the start may have
  // landed without the band hearing back; the end is harmless on an old node).
  Session c;
  c.panicLanded();
  c.startResult(false);
  check(c.endRequested(100) && c.state() == State::Ending, "a cancel while starting ends the page too");

  // A new panic during an end retry: the start replaces the node.
  Session r;
  r.panicLanded();
  r.startResult(true);
  r.endRequested(0);
  r.endResult(false, 0);
  r.panicLanded();
  check(r.state() == State::Starting && !r.endDue(10000), "a new panic replaces an end still being retried");

  // The token goes: nothing more is written.
  Session t;
  t.panicLanded();
  t.startResult(true);
  t.tokenGone();
  check(t.state() == State::Off && t.forTracking(0, FIVE) == Write::None, "a forgotten token stops the page");
}

// The firmware's own bodies, for tools/web-share/firmware-bodies.mjs.
static void printBodies() {
  struct Item { const char* label; const char* method; std::string body; };
  std::string longName;
  for (int i = 0; i < 40; i++) longName += "\xC3\xA9";
  Item items[] = {
    {"start", "PUT", start("Ana Maria", at(10.3157, 123.8854, 8.5f), 74, 41)},
    {"update", "PATCH", update(at(10.31612, 123.88591, 6.0f), 74, 42)},
    {"update without a fix", "PATCH", update(noFix(), 73, 43)},
    {"update at slot 59", "PATCH", update(at(10.3162, 123.8860, 5.0f), 73, 119)},
    {"end", "PATCH", end()},
    {"start without a fix or a name", "PUT", start(nullptr, noFix(), 100, 1)},
    {"update after a fixless start", "PATCH", update(at(10.3157, 123.8854, 12.0f), 99, 2)},
    {"end again", "PATCH", end()},
    {"start with a 40-character accented name", "PUT", start(first(longName.c_str()).c_str(), at(-33.8688, -151.2093, 3.0f), 0, 7)},
    {"start with quotes in the name", "PUT", start("A\"n\\a", at(10, 123, 5), 50, 8)},
    {"end of that", "PATCH", end()},
  };
  printf("[\n");
  size_t count = sizeof(items) / sizeof(items[0]);
  for (size_t i = 0; i < count; i++) {
    printf("  {\"label\":\"%s\",\"method\":\"%s\",\"body\":%s}%s\n", items[i].label, items[i].method,
      items[i].body.c_str(), i + 1 < count ? "," : "");
  }
  printf("]\n");
}

int main(int argc, char** argv) {
  if (argc > 1 && strcmp(argv[1], "--bodies") == 0) {
    printBodies();
    return 0;
  }
  bodies();
  names();
  tokens();
  session();
  printf("%d passed, %d failed\n", passed, failures);
  return failures == 0 ? 0 : 1;
}
