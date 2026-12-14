"""Render the one-shot finisher with Python, NumPy, SciPy and FFmpeg.

Run this before cleaning build/sfx. It uses the local raw MP3 takes from
that folder. All times are relative to pressing the finisher button.
"""

from functools import lru_cache
from pathlib import Path
import subprocess

import numpy as np
from scipy import signal
from scipy.io import wavfile

ROOT = Path(__file__).resolve().parents[2]
TAKES = ROOT / "build/sfx"
PREVIEW = ROOT / "art/audio/Finish.wav"
RESOURCE = ROOT / "src/client/resources/assets/sekiromc/sounds/finish.ogg"
RATE = 44100
RNG = np.random.default_rng(1804)


def band(x, low, high):
    return signal.sosfilt(signal.butter(2, [low, high], fs=RATE,
                                      btype="bandpass", output="sos"), x)


@lru_cache(None)
def source(name):
    raw = subprocess.check_output([
        "ffmpeg", "-v", "error", "-i", str(TAKES / (name + ".mp3")),
        "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-"
    ])
    return np.frombuffer(raw, dtype="<f4")


def clock(seconds):
    return np.arange(round(seconds * RATE)) / RATE


mix = np.zeros(round(32 / 20 * RATE))


def layer(at, x, level, fade=.0008, release=.04):
    t = np.arange(len(x)) / RATE
    envelope = np.clip(t / fade, 0, 1) * np.clip((t[-1] - t) / release, 0, 1)
    shaped = x * np.sin(envelope * np.pi / 2) ** 2
    # Match the strongest 25 ms across source recordings, including reversed takes.
    energy = np.convolve(shaped**2, np.ones(1102) / 1102, "valid")
    start = round(at * RATE)
    mix[start:start+len(x)] += level * shaped / np.sqrt(energy.max())


def take(name, at, level, speed, length, low=80, high=12000, reverse=False):
    y = signal.resample_poly(source(name), 100, round(speed * 100))
    y = band(y, low, high)
    onset = max(0, np.argmax(abs(y) > .07 * abs(y).max()) - 66)
    x = y[onset:onset+round(RATE * length)]
    if reverse:
        layer(at, x[::-1], level, .065, .006)
    else:
        layer(at, x, level, release=min(length / 3, .11))


def thud(at, level, root, decay):
    t = clock(4 * decay)
    # A quick downward pitch bend, with overtones audible on small speakers.
    phase = 2 * np.pi * (root * t + 3.6 * (1 - np.exp(-t / .022)))
    drum = np.sin(phase) + .41 * np.sin(phase * 1.98) + .19 * np.sin(phase * 3.14)
    grain = band(RNG.normal(size=len(t)), 95, 440) * np.exp(-t / .065)
    layer(at, (drum + 2 * grain) * np.exp(-t / decay), level, fade=.002)


def rush(at, level, duration, low, high):
    t = clock(duration)
    hiss = band(RNG.normal(size=len(t)), low, high)
    layer(at, hiss * np.sin(np.pi * t / duration) ** 3, level)


def impact_tail():
    # Keep the first impact full, then clear room for the short second push.
    rng = np.random.default_rng(19)
    strike = mix[round(.40 * RATE):round(.58 * RATE)]
    t = clock(.46)
    noise = rng.normal(size=len(t))
    impulse = (band(noise, 100, 720) + .48 * band(noise, 720, 2900)
               * np.exp(-t / .12)) * np.exp(-t / .17)
    spread = signal.fftconvolve(strike * np.hanning(len(strike)), impulse)
    layer(.421, spread[:len(t)], .055, .046, .16)


def push():
    # Tick 13. Slide through the ringing steel after the hammer transient.
    # A short rising scrape, with roughness from a shared friction envelope.
    t = clock(.108)
    steel = band(source("forge0"), 1000, 6400)
    head = (.049 + .81 * t + .59 * t**2) * RATE
    scrape = np.interp(head, np.arange(len(steel)), steel)
    rng = np.random.default_rng(13)
    hiss = band(rng.normal(size=len(t)), 1350, 6700)
    pressure = band(rng.normal(size=len(t)), 65, 170)
    pressure = 1 + .26 * np.tanh(pressure / np.std(pressure))
    layer(.645, pressure * scrape, .048, .011, .052)
    layer(.645, pressure * hiss, .053, .011, .065)
    take("swing2", .64, .045, .86, .096, 155, 980)


# Click / tick 0. Short low impact with a darker metallic resonance.
thud(0, .26, 54, .12)
take("block1", 0, .17, .89, .35, 90, 2300)
take("block3", 0, .11, .47, .30, 240, 3600)
take("forge1", .002, .066, .31, .39, 330, 3400)
take("block0", .206, .056, .72, .19, 270, 2100, reverse=True)
rush(.218, .052, .226, 220, 1650)

# Contact / tick 8. Let the bright attack cut through the second low impact.
take("swing2", .377, .09, .69, .16, 120, 4300)
thud(.40, .31, 61, .114)
take("block2", .40, .18, .87, .35)
take("forge3", .40, .18, .60, .58, 310)
take("deflect2", .401, .11, .71, .46, 1450)
take("forge0", .407, .07, .41, .47, 360, 3500)

impact_tail()
push()

# Separation / tick 19. A compact kick, then a short, receding metallic scrape.
take("swing3", .927, .096, .64, .19, 90, 3000)
thud(.95, .21, 50, .089)
take("block1", .951, .115, 1.22, .24, 130, 2200)
take("forge0", .942, .053, .63, .12, 540, 6200, reverse=True)
rush(.955, .060, .20, 1000, 6900)
take("deflect1", 1.054, .064, .55, .39, 950, 7200)
take("forge3", 1.059, .049, .55, .49, 360, 6000)

# Early reflections, kept mono for Minecraft's positional audio.
dry = mix.copy()
room = band(dry, 175, 4100)
for delay, gain in [(.023, .128), (.041, -.091), (.067, .054), (.099, .038)]:
    samples = round(delay * RATE)
    mix[samples:] += room[:-samples] * gain
mix = np.tanh(1.65 * band(mix, 31, 15900))
mix[-4410:] *= np.cos(np.linspace(0, np.pi / 2, 4410)) ** 2
mix *= 10 ** (-3 / 20) / abs(mix).max()

PREVIEW.parent.mkdir(parents=True, exist_ok=True)
RESOURCE.parent.mkdir(parents=True, exist_ok=True)
wavfile.write(PREVIEW, RATE, np.round(32767 * mix).astype("<i2"))
subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(PREVIEW),
                "-c:a", "libvorbis", "-q:a", "7", str(RESOURCE)], check=True)
