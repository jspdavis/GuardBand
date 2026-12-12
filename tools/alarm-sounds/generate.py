"""
Generates GuardBand's bundled panic alarm tones into app/src/main/res/raw/.

Own work, synthesised here from sine waves: no samples, no downloads, no
third-party audio. Dedicated to the public domain (CC0 1.0). Standard library
only, and deterministic: the same constants always give the same bytes.

    python tools/alarm-sounds/generate.py

Commit the regenerated WAVs together with any change to this file.

Format: 16-bit mono PCM WAV at SAMPLE_RATE. Every file is one loop of its
pattern (AlarmPlayer loops it): each tone segment holds whole cycles, so it
starts and ends at a zero crossing, and there is no leading or trailing
silence except the deliberate pauses of `pulse` and `buzzer` and the decay
tail of `chime` (docs/notifications.md, "Panic alarm sound").

To retune loudness, change TARGET_PEAK_DBFS (all tones) or one entry of
TONE_GAIN_DB (a single tone), then re-run.
"""

import math
import struct
import wave
from pathlib import Path

# --- Loudness: the one-line edits -------------------------------------------

# Peak level of every tone before its own gain, in dBFS (0 = full scale).
TARGET_PEAK_DBFS = -3.0

# Per-tone adjustment on top of TARGET_PEAK_DBFS, in dB. Negative is quieter.
# The final peak is clamped to 0 dBFS.
TONE_GAIN_DB = {
    "siren": 0.0,
    "pulse": 0.0,
    "two_tone": 0.0,
    "chime": 0.0,
    "buzzer": 0.0,
}

# --- Format --------------------------------------------------------------------

SAMPLE_RATE = 22050

# Fade in and out of a beep that borders on silence, in milliseconds.
EDGE_FADE_MS = 5

OUT_DIR = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "res" / "raw"


def samples(ms):
    return int(round(SAMPLE_RATE * ms / 1000.0))


def whole_cycle_freq(freq, n):
    """The nearest frequency that fits a whole number of cycles in n samples."""
    cycles = max(1, round(freq * n / SAMPLE_RATE))
    return cycles * SAMPLE_RATE / n


def tone(freq, n, partials=((1, 1.0),)):
    """n samples of freq (adjusted to whole cycles) with optional harmonics."""
    f = whole_cycle_freq(freq, n)
    return [
        sum(amp * math.sin(2 * math.pi * f * k * i / SAMPLE_RATE) for k, amp in partials)
        for i in range(n)
    ]


def silence(n):
    return [0.0] * n


def edge_fade(signal):
    """A short linear fade in and out, for a beep followed by silence."""
    n = min(samples(EDGE_FADE_MS), len(signal) // 2)
    out = list(signal)
    for i in range(n):
        g = i / n
        out[i] *= g
        out[-1 - i] *= g
    return out


# --- The tones -----------------------------------------------------------------

def siren():
    """1.6 s: a smooth rise and fall between 600 and 1400 Hz. No pause."""
    n = samples(1600)
    freqs = [1000 - 400 * math.cos(2 * math.pi * i / n) for i in range(n)]
    # Scale so the whole sweep is a whole number of cycles: phase-continuous
    # across the loop point.
    total = sum(freqs) / SAMPLE_RATE
    scale = round(total) / total
    out, phase = [], 0.0
    for f in freqs:
        out.append(math.sin(phase))
        phase += 2 * math.pi * f * scale / SAMPLE_RATE
    return out


def pulse():
    """1.2 s: four 100 ms beeps at 1 kHz, 80 ms apart, then a 480 ms pause."""
    out = []
    for _ in range(4):
        out += edge_fade(tone(1000, samples(100)))
        out += silence(samples(80))
    out += silence(samples(1200) - len(out))
    return out


def two_tone():
    """1.0 s: high-low, 880 then 660 Hz, 250 ms each, twice. No pause."""
    out = []
    for _ in range(2):
        out += tone(880, samples(250))
        out += tone(660, samples(250))
    return out


def chime():
    """1.8 s: C6, E6, G6 struck 300 ms apart, each decaying like a bell.

    Not a pause, but the last note's tail is soft by the loop point, which
    reads as a short gap before the next strike.
    """
    n = samples(1800)
    out = [0.0] * n
    notes = (1046.5, 1318.5, 1568.0)
    partials = ((1, 1.0), (2, 0.4), (3, 0.15))
    attack = samples(3)
    decay_s = 0.5
    for index, freq in enumerate(notes):
        start = samples(300 * index)
        for i in range(n - start):
            t = i / SAMPLE_RATE
            env = math.exp(-t / decay_s) * min(1.0, i / attack)
            out[start + i] += env * sum(
                amp * math.sin(2 * math.pi * freq * k * t) for k, amp in partials
            )
    # The tail is quiet but not zero: end on zero so the loop does not click.
    fade = samples(10)
    for i in range(fade):
        out[n - 1 - i] *= i / fade
    return out


def buzzer():
    """1.2 s: a harsh 440 Hz (odd harmonics) on 400 ms, off 200 ms, twice."""
    partials = ((1, 1.0), (3, 1 / 3), (5, 1 / 5), (7, 1 / 7))
    out = []
    for _ in range(2):
        out += edge_fade(tone(440, samples(400), partials))
        out += silence(samples(200))
    return out


TONES = {
    "siren": siren,
    "pulse": pulse,
    "two_tone": two_tone,
    "chime": chime,
    "buzzer": buzzer,
}


def write(name, signal):
    peak_db = min(0.0, TARGET_PEAK_DBFS + TONE_GAIN_DB[name])
    target = 10 ** (peak_db / 20)
    peak = max(abs(s) for s in signal) or 1.0
    gain = target / peak
    frames = b"".join(
        struct.pack("<h", max(-32767, min(32767, int(round(s * gain * 32767)))))
        for s in signal
    )
    path = OUT_DIR / f"alarm_{name}.wav"
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SAMPLE_RATE)
        w.writeframes(frames)
    print(f"{path.name}: {len(signal) / SAMPLE_RATE:.2f} s, peak {peak_db:.1f} dBFS, "
          f"{path.stat().st_size // 1024} KB")


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for name, build in TONES.items():
        write(name, build())


if __name__ == "__main__":
    main()
