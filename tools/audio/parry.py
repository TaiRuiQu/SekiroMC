"""Render the deflect variations from the four original SFX v3 recordings.

Run with Python, NumPy, SciPy and FFmpeg. The comparison reels use the
decoded in-game audio so their level and decay match the shipped assets.
"""

from functools import lru_cache
from pathlib import Path
import subprocess

import numpy as np
from scipy import signal


ROOT = Path(__file__).resolve().parents[2]
TAKES = Path(__file__).parent / "parry-takes"
SOUNDS = ROOT / "src/client/resources/assets/sekiromc/sounds"
REELS = ROOT / "art/audio"
RATE = 44100
PITCH = 1.204  # Raise the metal by just over three semitones without speeding up the decay.


@lru_cache(None)
def read(path):
    data = subprocess.check_output([
        "ffmpeg", "-v", "error", "-i", str(path),
        "-f", "f32le", "-ar", str(RATE), "-ac", "1", "-"
    ])
    return np.frombuffer(data, dtype="<f4")


def write(path, audio, *options):
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", "1", "-i", "-", *options, str(path)
    ], input=np.asarray(audio, dtype="<f4").tobytes(), check=True)


# Inharmonic partials: relative frequency, gain, time of peak and decay in seconds.
MODES = {
    1: [(.782, .169, .098, .073), (1, .354, .206, .12), (1.082, .084, .247, .092),
        (1.174, .36, .119, .078), (1.32, .116, .142, .141), (1.564, .133, .364, .201),
        (2.143, .117, .082, .061)],
    2: [(.723, .238, .105, .061), (.859, .159, .117, .058), (1, .172, .101, .059),
        (1.134, .294, .234, .155), (1.398, .119, .11, .065), (1.551, .097, .134, .081),
        (2.124, .16, .087, .047)],
}


def resonance(t, index):
    """The strike arrives first. The steel opens up in pitch and rings out afterwards."""
    basis = (2517 if index == 1 else 2564) * PITCH
    ring = np.zeros_like(t)
    for i, (mult, amp, peak, decay) in enumerate(MODES[index]):
        glide = .035 if mult < 1.2 else .016
        shimmer = 3 * np.sin(2*np.pi*(4 + i*.24)*t + i) + .7 * np.sin(2*np.pi*19*t + i*2)
        freq = basis * mult * (1 - glide * np.exp(-t / .073)) + shimmer
        phase = np.cumsum(freq) * 2*np.pi / RATE
        rise = (1 - np.exp(-np.maximum(t - .014, 0) / (.41 * peak))) ** 1.3
        fall = np.exp(-np.maximum(t - peak, 0) / decay)
        pair = np.sin(phase + 2*i) + .23 * np.sin(phase + 2*np.pi*(6 + i*.66)*t + .73*i)
        ring += pair * rise * fall * amp
    return ring


def band(x, low, high):
    sos = signal.butter(3, (low, high), btype="bandpass", fs=RATE, output="sos")
    y = signal.sosfilt(sos, x)
    return y / np.std(y[:round(.042 * RATE)])


def parry(index):
    duration = .88
    t = np.arange(round(duration * RATE)) / RATE
    rng = np.random.default_rng(472 + index)

    def cut(n, offset, pitch):
        start = round(offset * RATE)
        take = read(TAKES / f"steel{n}.mp3")[start:]
        return signal.resample_poly(take, 1000, round(1000 * pitch))[:len(t)]

    def env(*points):
        return np.interp(t, *zip(*points))

    # A brief impact followed by the high scrape. The lower layer dies away first.
    source = cut(3, .202, PITCH) if index == 1 else cut(4, .097, PITCH)
    snap = cut(2, .0295, 1.005 if index == 1 else 1.041)
    body = .45 if index == 1 else .29
    impact = body * band(source, 150, 1500) * env(
        (0,.64), (.01,1.39), (.035,.69), (.078,.30), (.128,.09), (.167,0))
    impact += .32 * band(source, 1400, 5700) * env(
        (0,.72), (.01,1), (.057,.56), (.096,.30), (.145,.23), (.27,.06), (.47,0))
    impact += .60 * band(snap, 1700, 7000) * env(
        (0,.8), (.008,1), (.026,.75), (.061,.44), (.105,.28), (.152,.1), (.23,0))
    impact += .534 * band(snap, 6400, 15000) * env(
        (0,.33), (.02,.75), (.055,.98), (.101,1.18), (.14,.5), (.22,.1), (.385,0))
    impact += .255 * band(source, 6000, 14000) * env(
        (0,.3), (.056,1), (.1,.94), (.18,.25), (.28,0))
    attack = 2380 if index == 1 else 2310
    click = np.sin(2*np.pi*(attack*t + 1.15*(1 - np.exp(-t*48))))
    impact += .94 * click * (1 - np.exp(-t*560)) * np.exp(-t*53)
    impact += band(cut(1, .035, 1.12), 3000, 5700) * env(
        (0,.08), (.014,.37), (.039,.23), (.103,.09), (.177,0))

    # Short diffuse reflections add depth without moving the cue to either ear.
    ring = resonance(t, index)
    k = np.arange(round(.32 * RATE)) / RATE
    ir = rng.normal(size=len(k)) * np.exp(-k / .077)
    ir[:round(RATE * .011)] = 0
    ir /= np.linalg.norm(ir)
    mix = impact + .85 * ring
    reflections = .36 if index == 1 else .28
    mix += reflections * signal.fftconvolve(impact + .9 * ring, ir)[:len(t)]
    mix *= np.minimum(t / .00048, 1) * np.minimum(1, (duration - t) / .16) ** 2
    # Keep the first 16 ms clear of the preceding cue, then bring up the ringing steel.
    mix *= min(.25 / np.std(mix[:RATE // 10]), .89 / np.max(abs(mix)))
    mix *= env((0, .90), (.016, .90), (.032, 1.05))
    write(SOUNDS / f"deflect{index}.ogg", mix, "-c:a", "libvorbis", "-q:a", "8")


def reel(name, keys):
    clips = [np.pad(read(SOUNDS / (key + ".ogg")), (0, round(.24 * RATE)))
             for key in keys]
    write(REELS / name, np.concatenate(clips), "-ar", "24000", "-c:a", "pcm_s16le")


def sparring_reel():
    """Preview one diagonal and one sweep at the game's cue levels and 20 TPS."""
    tracks = []
    for i, speed in enumerate((84, 110), 1):
        swing = signal.resample_poly(read(SOUNDS / f"swing{i}.ogg"), 100, speed)
        parry = read(SOUNDS / f"deflect{i}.ogg")
        audio = np.pad(parry, (round(.1 * RATE), round(.25 * RATE)))
        audio[:len(swing)] += .6 * swing
        assert np.max(np.abs(audio)) < 1
        tracks.append(audio)
    write(REELS / "ParryCombat.wav", np.concatenate(tracks), "-c:a", "pcm_s16le")


if __name__ == "__main__":
    REELS.mkdir(parents=True, exist_ok=True)
    parry(1)
    parry(2)
    reel("Parry.wav", ["deflect1", "deflect2"])
    sparring_reel()
    reel("Clashes.wav", ["block1", "deflect1", "block2", "deflect2"])
