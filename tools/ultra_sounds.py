"""Synthesises Ultrahand's sounds (all original: sines, noise and envelopes, nothing sampled); the helpers are ride_sounds.py's.

What each moment is made of follows spectrograms of the reference: a low swell as the hand lights up, a wide rush of air over a low
flutter for the grab, a quiet hum while something is held, a wet blip when the glue reaches, a crackle and a small chord when it sticks.
    python tools/ultra_sounds.py <out dir>      (writes .wav files; encode them to .ogg with ffmpeg)
"""
import sys
import numpy as np
from scipy.io import wavfile
from ride_sounds import SR, t_of, band, low, env, flutter_band, chime, noise, sweep_noise, norm


def start():
    t = t_of(0.95)
    swell = flutter_band(t, 230, 640, 44, seed=51) * np.sin(np.pi * np.clip(t / 0.75, 0, 1)) ** 1.2
    thump = np.sin(2 * np.pi * np.cumsum(95 * np.exp(-t / 0.1) + 60) / SR) * env(t, 0.01, 0.14)
    air = sweep_noise(t, 500, 3200, 0.0, 0.35) * env(t, 0.08, 0.13) * 0.35
    return norm(2.2 * swell + 0.45 * thump + air + 0.18 * chime(t, [784, 1175, 1568], 0.05, 0.12, (0.15, 0.3), 52), 0.7)


def grab():
    t = t_of(1.15)
    rush = sweep_noise(t, 6500, 900, 0.05, 0.4) * env(t, 0.05, 0.2) * 0.9
    snap = band(noise(len(t)), 1200, 9000) * env(t, 0.002, 0.02) * 0.5
    ring = flutter_band(t, 240, 760, 48, seed=61) * env(t, 0.07, 0.3)
    return norm(rush + snap + 2.6 * ring + 0.22 * chime(t, [660, 990, 1320, 1980], 0.18, 0.2, (0.2, 0.35), 62), 0.8)


def hold():
    """Two seconds that loop: every part has a whole number of turns in it."""
    t = t_of(2.0)
    r = np.random.default_rng(71)
    out = np.zeros_like(t)
    for _ in range(40):
        f, am = round(r.uniform(220, 700) * 2) / 2, round(r.uniform(3, 11) * 2) / 2
        out += np.sin(2 * np.pi * f * t + r.uniform(0, 6.3)) * (0.55 + 0.45 * np.sin(2 * np.pi * am * t + r.uniform(0, 6.3))) * r.uniform(0.4, 1)
    return out / np.max(np.abs(out)) * 0.5


def glue():
    t = t_of(0.28)
    f = 420 + 900 * np.clip(t / 0.09, 0, 1) ** 1.5
    drop = np.sin(2 * np.pi * np.cumsum(f) / SR) * env(t, 0.004, 0.045)
    wet = band(noise(len(t)), 900, 3600) * env(t, 0.006, 0.03) * 0.35
    return norm(drop + wet, 0.6)


def stick():
    t = t_of(1.3)
    r = np.random.default_rng(81)
    crack = np.zeros_like(t)
    for _ in range(26):
        s = r.uniform(0, 0.32)
        crack += band(noise(len(t)), 1500, 10000, 2) * env(t, 0.001, r.uniform(0.004, 0.014), s) * r.uniform(0.3, 1)
    knock = np.sin(2 * np.pi * np.cumsum(150 * np.exp(-t / 0.05) + 90) / SR) * env(t, 0.002, 0.07)
    return norm(0.4 * crack + 0.8 * knock + 0.75 * chime(t, [1047, 1319, 1568, 2093], 0.06, 0.16, (0.3, 0.5), 82), 0.75)


def drop():
    t = t_of(0.6)
    fall = flutter_band(t, 200, 520, 36, seed=91) * env(t, 0.02, 0.16)
    return norm(2 * fall + sweep_noise(t, 2600, 350, 0.0, 0.3) * env(t, 0.02, 0.12) * 0.5, 0.55)


if __name__ == "__main__":
    for make in (start, grab, hold, glue, stick, drop):
        wavfile.write(f"{sys.argv[1]}/{make.__name__}.wav", SR, (make() * 32767).astype(np.int16))
