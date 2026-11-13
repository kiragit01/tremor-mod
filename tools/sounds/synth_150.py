"""The drafts of 1.5.0's sounds (the wasteland, the oil, the depth): three different ideas per sound, _a/_b/_c.

The owner's drafts were made with this script (docs/sounds_draft/1.5.0/_gen, kept here with the mod's other sound
tools; only where it reads and writes was changed). tools/sounds/synth_trial.py builds the trial's sounds on its
recipes and helpers and adds the ones the drafts did not have.

Synthesised only, on the building blocks of tools/sounds/synth.py (imported, not changed). Loops are built periodic
(every part circular: whole-cycle tones, periodic noise and modulation, circular grains and reverb), so they repeat
without a seam; the script checks every loop's join and every one-shot's start/end, on the WAV and on the decoded Ogg.

usage: python tools/sounds/synth_150.py [name ...]      (ffmpeg on the PATH)
Writes <name>_<v>.wav/.ogg and _preview_<name>.mp3 into tools/sounds/drafts_150 (a scratch folder).
"""
import os
import subprocess
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'drafts_150')
sys.path.insert(0, HERE)
from synth import (SR, samples, spectrum_filter, filt, noise, smooth, env, swell, grains, osc, thump, cave,  # noqa
                   presence, finish, write_wav)


# ---- helpers ------------------------------------------------------------------------------------------------------

def nrm(x):
    return x / (np.std(x) + 1e-12)


def rms_db(x):
    return 20 * np.log10(np.sqrt(np.mean(x ** 2)) + 1e-12)


def cyc(f, n):
    """The nearest frequency that makes whole cycles in n samples (a loop of tones)."""
    return max(1, round(f * n / SR)) * SR / n


def pcos(n, cycles, phase=0.0):
    """Periodic slow modulation: whole cycles over the loop."""
    return np.sin(2 * np.pi * cycles * np.arange(n) / n + phase)


def plfo(n, rate, rng):
    return smooth(n, rate, rng, periodic=True)


def posc(freq, phase0=0.0, saw=False):
    """Oscillator over a frequency curve, stretched a hair so the loop holds whole cycles (no step at the join)."""
    total = np.sum(freq) / SR
    phase = phase0 + 2 * np.pi * np.cumsum(freq * (max(1, round(total)) / total)) / SR
    return 2 * ((phase / (2 * np.pi)) % 1) - 1 if saw else np.sin(phase)


def place(out, x, at, circular=True):
    idx = at + np.arange(len(x))
    if circular:
        np.add.at(out, idx % len(out), x)
    else:
        keep = (idx >= 0) & (idx < len(out))
        out[idx[keep]] += x[keep]


def curve(kt, kv, n, smooth_s=0.4):
    """A smooth control curve through key points (seconds, values)."""
    t = np.arange(n) / SR
    c = np.interp(t, kt, kv)
    w = max(3, samples(smooth_s))
    win = np.hanning(w)
    win /= win.sum()
    return np.convolve(np.pad(c, (w, w), mode='edge'), win, mode='same')[w:w + n]


def vfilt(x, fc, width=0.35, lo=None, hi=None):
    """A band-pass whose centre follows the curve fc (a bank of fixed bands crossfaded): a moving resonance."""
    lo = lo or np.min(fc) / 1.5
    hi = hi or np.max(fc) * 1.5
    centres = np.geomspace(lo, hi, 12)
    out = np.zeros(len(x))
    wsum = np.zeros(len(x))
    for c in centres:
        w = np.exp(-(np.log(fc / c) / 0.25) ** 2)
        out += w * filt(x, lo=c / (1 + width), hi=c * (1 + width), order=2, pad=0.2)
        wsum += w
    return out / (wsum + 1e-9)


def bubble(f0, dur, rise=1.6, decay=None):
    """A bubble in something thick: a sine rising as it comes free, dying fast."""
    m = samples(dur)
    t = np.arange(m) / SR
    f = f0 * (1 + (rise - 1) * t / dur)
    return osc(f) * env(m, 0.003, decay or dur / 3)


def creak(seconds, f_res, rate0, rate1, rng):
    """Stick-slip creak: a train of tiny jolts (its rate sliding) ringing a body at f_res: timber, hull, sinew."""
    n = samples(seconds)
    x = np.zeros(n)
    t = 0.0
    while t < seconds:
        i = samples(t)
        if i < n:
            x[i] += rng.uniform(0.4, 1.0)
        r = rate0 + (rate1 - rate0) * t / seconds
        t += rng.uniform(0.6, 1.4) / r
    m = samples(0.04)
    tt = np.arange(m) / SR
    res = np.sin(2 * np.pi * f_res * tt) * np.exp(-tt / 0.008) + 0.4 * np.sin(2 * np.pi * f_res * 2.31 * tt) * np.exp(
        -tt / 0.004)
    return np.convolve(x, res)[:n] * swell(n, 0.25 * seconds, 0.45 * seconds)


def block_hit(rng, glass=0.1):
    """One block of 'every block ever swallowed' knocking: stone, wood, glass or dirt."""
    k = rng.random()
    if k < 0.4:  # stone: a dry noisy click
        m = samples(rng.uniform(0.006, 0.02))
        b = rng.normal(size=m) * np.exp(-np.arange(m) / (m / 5))
        fc = rng.uniform(900, 3200)
        b = filt(b, lo=fc / 1.6, hi=fc * 1.6, pad=0.02)
    elif k < 0.65:  # wood: a hollow knock
        m = samples(0.09)
        t = np.arange(m) / SR
        f = rng.uniform(260, 700)
        d = rng.uniform(0.012, 0.03)
        b = (np.sin(2 * np.pi * f * t) + 0.4 * np.sin(2 * np.pi * f * 2.4 * t)) * np.exp(-t / d)
        b[:samples(0.002)] += rng.normal(size=samples(0.002)) * 0.5
    elif k < 0.65 + glass:  # glass: a small tink, kept quiet
        m = samples(0.15)
        t = np.arange(m) / SR
        f = rng.uniform(2200, 4200)
        b = (np.sin(2 * np.pi * f * t) + 0.6 * np.sin(2 * np.pi * f * 2.32 * t)) * np.exp(-t / 0.03) * 0.4
    else:  # dirt, sand, gravel: a soft dull thud
        m = samples(rng.uniform(0.03, 0.07))
        b = rng.normal(size=m) * np.exp(-np.arange(m) / (m / 4))
        b = filt(b, lo=60, hi=400, pad=0.05)
    return b / (np.max(np.abs(b)) + 1e-12) * rng.uniform(0.2, 1.0)


def tick(rng):
    """A tiny tick of a block turning into another: a pitched ping a few ms long on a click."""
    f = rng.choice([rng.uniform(900, 1500), rng.uniform(2000, 3300), rng.uniform(4000, 6500)])
    m = samples(0.03)
    t = np.arange(m) / SR
    b = np.sin(2 * np.pi * f * t + rng.uniform(0, 6.3)) * np.exp(-t / rng.uniform(0.002, 0.009))
    c = samples(0.0008)
    b[:c] += rng.normal(size=c) * 0.6
    return b * rng.uniform(0.15, 1.0) ** 1.5


def psaw_voice(fcurve, formants, cutoff, rng):
    """A periodic rough voice (as synth.growl, but whole cycles so it can sit in a loop)."""
    saw = posc(fcurve, saw=True) + 0.6 * posc(fcurve * 0.5, saw=True)
    v = spectrum_filter(saw, lo=25, hi=cutoff, order=2)
    for p in formants:
        v = v + 0.6 * spectrum_filter(saw, peak=p, lo=p[0] / 2, hi=p[0] * 2, order=1)
    return np.tanh(1.5 * v / (np.max(np.abs(v)) + 1e-12))


def voice_add(f, formants, n_harm, tilt=1.0, phase_rng=None, loop=False):
    """An additive voice on the pitch curve f: each harmonic weighted by formants [(centre curve, width, gain)]."""
    x = np.zeros(len(f))
    for h in range(1, n_harm + 1):
        fh = f * h
        g = sum(a / (1 + ((fh - fc) / bw) ** 2) for fc, bw, a in formants) / h ** tilt
        ph = phase_rng.uniform(0, 6.3) if phase_rng is not None else 0.0
        x += g * (posc(fh, ph) if loop else osc(fh, ph))
    return x


def level(x, peak_db, target_rms_db, loop=False, fade=0.03, drive=0.0):
    """synth.finish (DC, end fades/trim for one-shots), then scaled to the target RMS unless the peak ceiling comes
    first; drive: soft saturation first (tames lone spikes so the body can be as loud as the mod's)."""
    if drive:
        x = np.tanh(drive * x / (np.max(np.abs(x)) + 1e-12))
    x = finish(x, peak_db=0.0, fade=fade, loop=loop)
    g = min(10 ** (target_rms_db / 20) / (np.sqrt(np.mean(x ** 2)) + 1e-12), 10 ** (peak_db / 20) / np.max(np.abs(x)))
    return x * g


# ---- A. the wasteland -------------------------------------------------------------------------------------------

def plain_calm_a(rng):
    """Air: a soft breath of wind over open ground, rising and settling very slowly."""
    n = samples(24)
    air = spectrum_filter(noise(n, -3, rng), lo=120, hi=1400, order=2)
    br = (0.75 + 0.25 * plfo(n, 0.12, rng)) * (1 + 0.15 * pcos(n, 2, 0.4))
    low = spectrum_filter(noise(n, -6, rng), lo=30, hi=120, order=2)
    return level(nrm(air) * br + nrm(low) * 0.25, -10, -28, loop=True)


def plain_calm_b(rng):
    """Grass: a fine high hush of countless blades, slow gusts passing through it, a little body under."""
    n = samples(24)
    gust = 0.5 + 0.5 * plfo(n, 0.07, rng)
    gust = 0.25 + 0.75 * gust ** 2
    hush = spectrum_filter(noise(n, -2, rng), lo=1500, hi=7000, order=2)
    blades = grains(n, 350, (0.003, 0.012), (2500, 8000), (0.1, 0.5), rng, width=0.4, circular=True)
    body = spectrum_filter(noise(n, -3, rng), lo=200, hi=900, order=2)
    x = nrm(hush) * gust * 0.55 + nrm(blades) * gust ** 1.5 * 0.2 + nrm(body) * (0.3 + 0.7 * gust) * 0.5
    return level(x, -10, -28, loop=True)


def plain_calm_c(rng):
    """The sky: very faint air with a soft warm chord hanging in it (G, D, G, B, each a slow beating pair)."""
    n = samples(24)
    air = spectrum_filter(noise(n, -4, rng), lo=80, hi=900, order=2)
    air *= 0.8 + 0.2 * plfo(n, 0.1, rng)
    t = np.arange(n)
    pad = np.zeros(n)
    for f, a in ((196.0, 1.0), (293.7, 0.7), (392.0, 0.45), (493.9, 0.3)):
        k = round(f * n / SR)
        tone = np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + np.sin(2 * np.pi * (k + 1) * t / n + rng.uniform(0, 6.3))
        pad += a * tone * (0.6 + 0.4 * plfo(n, 0.08, rng))
    x = nrm(air) * 0.8 + nrm(pad) * 0.35
    return level(cave(x, rt=2.5, wet=0.3, lp=3000, circular=True, rng=rng), -10, -28, loop=True)


def wave_far_a(rng):
    """A sub swell: the deepest rumble of the ground, slowly breathing, a faint grain of harmonics to carry it."""
    n = samples(10)
    body = spectrum_filter(noise(n, -6, rng), lo=16, hi=70, order=3)
    sub = posc(np.full(n, 29.0) * (1 + 0.1 * plfo(n, 0.4, rng))) * 0.6
    x = (nrm(body) + sub) * (1 + 0.35 * pcos(n, 1, 0.3) + 0.2 * plfo(n, 0.6, rng))
    return level(presence(x, 0.4, circular=True), -4, -15, loop=True)


def wave_far_b(rng):
    """A rolling shudder: endless deep thuds blurring into each other (something huge rolling), the ground buzzing
    under them."""
    n = samples(10)
    x = np.zeros(n)
    t = 0.0
    while t < 10:
        th = thump(1.2, rng.uniform(45, 60), rng.uniform(26, 32), rng.uniform(0.2, 0.4), rng, click=0.05)
        place(x, th * rng.uniform(0.4, 1.0), samples(t))
        t += rng.uniform(0.25, 0.6)
    x = spectrum_filter(x, hi=120, order=2)
    buzz = spectrum_filter(noise(n, -6, rng), lo=25, hi=90, order=3) * (1 + 0.5 * pcos(n, 70))
    y = nrm(x) + nrm(buzz) * 0.6
    y = cave(y, rt=2.5, wet=0.4, lp=400, circular=True, rng=rng)
    return level(presence(y, 0.5, circular=True), -4, -15, loop=True)


def wave_far_c(rng):
    """A far storm: a dark roar with the clatter of the blocks already in it, worn down by distance and echo."""
    n = samples(10)
    roar = spectrum_filter(noise(n, -6, rng), lo=40, hi=350, order=2)
    roar *= 1 + 0.3 * pcos(n, 2, 1.0) + 0.2 * plfo(n, 0.8, rng)
    sub = spectrum_filter(noise(n, -6, rng), lo=18, hi=60, order=3)
    clatter = grains(n, 120, (0.008, 0.04), (200, 2000), (0.1, 1.0), rng, width=0.6, circular=True)
    clatter = spectrum_filter(clatter, hi=800, order=3)
    x = nrm(roar) * 0.8 + nrm(sub) * 0.7 + nrm(clatter) * 0.18
    x = cave(x, rt=3.0, wet=0.5, lp=600, circular=True, rng=rng)
    return level(presence(x, 0.4, circular=True), -4, -15, loop=True)


def wave_near_a(rng):
    """An avalanche: a broad rolling roar, a dense rain of rubble, big lumps thudding in it."""
    n = samples(8)
    roar = spectrum_filter(noise(n, -4.5, rng), lo=30, hi=1800, order=2)
    roll = 1 + 0.3 * plfo(n, 1.2, rng) + 0.2 * pcos(n, 5)
    low = spectrum_filter(noise(n, -6, rng), lo=20, hi=90, order=3)
    clatter = grains(n, 260, (0.006, 0.04), (180, 3500), (0.1, 1.0), rng, width=0.6, circular=True)
    big = grains(n, 6, (0.08, 0.2), (60, 200), (0.5, 1.0), rng, width=0.8, circular=True)
    x = nrm(roar) * roll * 0.8 + nrm(low) * 0.7 + nrm(clatter) * 0.35 + nrm(big) * 0.3
    x = np.tanh(1.4 * x / np.max(np.abs(x)))
    x = cave(x, rt=1.5, wet=0.3, circular=True, rng=rng)
    return level(presence(x, 0.4, circular=True), -3, -13, loop=True)


def wave_near_b(rng):
    """Every block: under a lower roar, a torrent of separate knocks of every material at once (stone clicks, hollow
    wood, a glint of glass, dull dirt), changing all the time."""
    n = samples(8)
    roar = spectrum_filter(noise(n, -6, rng), lo=25, hi=700, order=2)
    roar *= 1 + 0.25 * plfo(n, 1.0, rng)
    hits = np.zeros(n)
    for _ in range(int(8 * 170)):
        place(hits, block_hit(rng), int(rng.integers(n)))
    hits = spectrum_filter(hits, hi=6000, order=2)
    x = nrm(roar) * 0.9 + nrm(hits) * 0.45
    x = cave(x, rt=1.2, wet=0.25, lp=3500, circular=True, rng=rng)
    return level(presence(x, 0.3, circular=True), -3, -13, loop=True)


def wave_near_c(rng):
    """Breaking surf with a voice: the roar comes in crests like a wave that keeps breaking, clatter thickest on each
    crest, a deep strained growl of the thing inside it."""
    n = samples(8)
    crest = (0.5 + 0.5 * pcos(n, 5, -np.pi / 2)) ** 2
    dark = spectrum_filter(noise(n, -6, rng), lo=22, hi=250, order=2)
    bright = spectrum_filter(noise(n, -3, rng), lo=250, hi=2500, order=2)
    clatter = grains(n, 300, (0.006, 0.035), (200, 3000), (0.1, 1.0), rng, width=0.6, circular=True,
                     density_env=0.15 + 0.85 * crest)
    f = np.full(n, cyc(38, n)) * (1 + 0.08 * plfo(n, 0.8, rng))
    growl = psaw_voice(f, ((200, 4, 3.0), (480, 5, 2.0)), 400, rng) * (0.5 + 0.5 * crest)
    x = nrm(dark) * (0.7 + 0.3 * crest) + nrm(bright) * (0.15 + 0.6 * crest) + nrm(clatter) * 0.3 + growl * 0.35
    x = np.tanh(1.3 * x / np.max(np.abs(x)))
    x = cave(x, rt=1.6, wet=0.3, circular=True, rng=rng)
    return level(presence(x, 0.3, circular=True), -3, -13, loop=True)


def chaos_floor_a(rng):
    """Crackle: a dry, uneven crackling, like embers or static, swelling and thinning in bursts."""
    n = samples(6)
    dens = (0.5 + 0.5 * plfo(n, 2.0, rng)) ** 2 * 0.85 + 0.15
    fine = grains(n, 700, (0.001, 0.004), (1500, 8000), (0.05, 1.0), rng, width=0.5, circular=True, density_env=dens)
    pops = grains(n, 25, (0.004, 0.01), (600, 3000), (0.3, 1.0), rng, width=0.6, circular=True, density_env=dens)
    return level(fine + pops * 0.8, -4, -20, loop=True, drive=3)


def chaos_floor_b(rng):
    """Ticks: separate tiny pitched ticks of blocks flipping, fast and uneven, coming in clusters."""
    n = samples(6)
    x = np.zeros(n)
    rate = 0.5 + 0.5 * plfo(n, 1.5, rng)
    t = 0.0
    while t < 6:
        place(x, tick(rng), samples(t))
        t += rng.exponential(1 / (8 + 45 * rate[min(n - 1, samples(t))] ** 2))
    return level(cave(x, rt=0.4, wet=0.12, lp=8000, circular=True, rng=rng), -4, -20, loop=True, drive=4)


def chaos_floor_c(rng):
    """Gravel shifting: lower crunching grit and small lumps moving under the feet, a faint murmur of the ground."""
    n = samples(6)
    dens = 0.2 + 0.8 * (0.5 + 0.5 * plfo(n, 1.8, rng)) ** 1.5
    grit = grains(n, 260, (0.004, 0.02), (250, 2200), (0.1, 1.0), rng, width=0.7, circular=True, density_env=dens)
    lumps = grains(n, 9, (0.02, 0.06), (80, 300), (0.4, 1.0), rng, width=0.8, circular=True, density_env=dens)
    murmur = spectrum_filter(noise(n, -6, rng), lo=30, hi=100, order=3)
    x = spectrum_filter(nrm(grit) + nrm(lumps) * 0.5, hi=4000, order=2) + nrm(murmur) * 0.25
    return level(cave(x, rt=0.6, wet=0.2, lp=3000, circular=True, rng=rng), -4, -20, loop=True)


def oil_step_a(rng):
    """Squelch: thick mud-like noise whose resonance sinks as the foot presses in, a sucking pop as it comes free."""
    n = samples(0.6)
    t = np.arange(n) / SR
    f0 = rng.uniform(420, 560)
    fc = f0 * (0.35 + 0.65 * np.exp(-t / 0.12))
    x = vfilt(noise(n, -3, rng), fc, width=0.3) * env(n, 0.008, 0.11)
    x = nrm(x)
    at = samples(rng.uniform(0.16, 0.24))
    b = bubble(rng.uniform(140, 190), rng.uniform(0.04, 0.06), rise=2.2) * rng.uniform(0.6, 1.0)
    place(x, b * 2.5, at, circular=False)
    return level(cave(filt(x, hi=1800), rt=0.4, wet=0.12, rng=rng), -3, -19, fade=0.004)


def oil_step_b(rng):
    """Gloop: a slap of something very thick and two or three slow low bubbles coming off it: heavy, viscous."""
    n = samples(0.7)
    slap = filt(rng.normal(size=n), lo=50, hi=420) * env(n, 0.002, 0.025)
    x = nrm(slap) * 0.8
    at = 0.0
    for i in range(int(rng.integers(2, 4))):
        at += rng.uniform(0.02, 0.1) if i else rng.uniform(0.0, 0.03)
        b = bubble(rng.uniform(80, 160), rng.uniform(0.08, 0.14), rise=rng.uniform(1.4, 1.9))
        place(x, b * rng.uniform(0.6, 1.0) * (0.75 ** i) * 2.5, samples(at), circular=False)
    return level(cave(filt(x, hi=1200), rt=0.4, wet=0.12, lp=1200, rng=rng), -3, -19, fade=0.004, drive=2)


def oil_step_c(rng):
    """Wading: no sharp foot, a slow slosh of the oil pushed aside and a smaller backwash after it."""
    n = samples(0.75)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for at, a, dur in ((0.0, 1.0, 0.45), (rng.uniform(0.16, 0.24), 0.45, 0.35)):
        m = samples(dur)
        tt = np.arange(m) / SR
        fc = rng.uniform(300, 380) * (1 - 0.5 * tt / dur)
        s = vfilt(noise(m, -4.5, rng), fc, width=0.45) * swell(m, 0.05, dur * 0.7)
        place(x, nrm(s) * a, samples(at), circular=False)
    x += nrm(filt(noise(n, -6, rng), lo=40, hi=160)) * 0.25 * swell(n, 0.05, 0.5)
    return level(cave(x, rt=0.4, wet=0.12, lp=1500, rng=rng), -3, -19, fade=0.004)


def oil_plunge_a(rng):
    """A gulp: a deep heavy thud, a dull slap, one great low bubble swallowing, a smaller one, the oil settling."""
    n = samples(2.0)
    x = np.zeros(n)
    place(x, thump(1.5, 80, 30, 0.35, rng, click=0.2), 0, circular=False)
    slap = filt(rng.normal(size=n), lo=60, hi=500) * env(n, 0.003, 0.08)
    x += nrm(slap) * 0.25
    place(x, bubble(70, 0.3, rise=2.0, decay=0.15) * 0.8, samples(0.12), circular=False)
    place(x, bubble(115, 0.15, rise=1.8) * 0.35, samples(0.42), circular=False)
    settle = filt(noise(n, -6, rng), lo=30, hi=200) * swell(n, 0.1, 1.4)
    x += nrm(settle) * 0.12
    return level(presence(cave(filt(x, hi=1200), rt=1.0, wet=0.25, lp=900, rng=rng), 0.4), -1.5, -16, fade=0.003, drive=2.5)


def oil_plunge_b(rng):
    """Going under: a dull slap that closes at once (the highs cut off as the head goes in), a deep boom, the
    pressure of the oil over you, a few bubbles running away upward."""
    n = samples(2.5)
    t = np.arange(n) / SR
    src = noise(n, -3, rng)
    above = filt(src, lo=80, hi=1500) * env(n, 0.002, 0.06)
    under = filt(src, lo=35, hi=280) * swell(n, 0.12, 1.6)
    x = nrm(above) * 0.6 + nrm(under) * 0.35
    place(x, thump(2.0, 55, 25, 0.5, rng, click=0.0) * 1.2, samples(0.03), circular=False)
    x += osc(35 + 4 * np.exp(-t / 0.5)) * swell(n, 0.3, 1.8) * 0.25
    for _ in range(4):
        b = bubble(rng.uniform(220, 380), rng.uniform(0.04, 0.07), rise=1.8)
        place(x, filt(b, hi=700) * rng.uniform(0.1, 0.25), samples(rng.uniform(0.35, 1.2)), circular=False)
    return level(presence(cave(x, rt=1.2, wet=0.3, lp=700, rng=rng), 0.4), -1.5, -16, fade=0.003, drive=2.5)


def oil_plunge_c(rng):
    """Glug: a low thick slap, then big slow bubbles coming up one after another, each lower and quieter, the oil
    closing over with a soft suck."""
    n = samples(2.8)
    slap = filt(rng.normal(size=n), lo=50, hi=700) * env(n, 0.002, 0.05)
    x = nrm(slap) * 0.5
    place(x, thump(1.0, 70, 35, 0.2, rng, click=0.1) * 0.7, 0, circular=False)
    at = 0.12
    for i in range(5):
        b = bubble(rng.uniform(95, 115) * 0.88 ** i, rng.uniform(0.12, 0.18), rise=1.7)
        place(x, b * 0.9 * 0.78 ** i, samples(at), circular=False)
        at += rng.uniform(0.22, 0.42)
    m = samples(0.5)
    suck = filt(noise(m, -3, rng), lo=150, hi=420) * swell(m, 0.3, 0.2)
    place(x, nrm(suck) * 0.12, samples(min(at, 2.2)), circular=False)
    return level(presence(cave(filt(x, hi=1000), rt=0.9, wet=0.22, lp=900, rng=rng), 0.4), -1.5, -16, fade=0.003, drive=2.5)


def oil_sink_a(rng):
    """Pressure closing in: the sound of the oil darkening from a murmur to a deep weight, a sub pressing on the ears,
    then gone."""
    n = samples(5.2)
    t = np.arange(n) / SR
    k = np.clip(t / 4.0, 0, 1)
    src = noise(n, -6, rng)
    bright = filt(src, lo=100, hi=900)
    dark = filt(src, lo=25, hi=150)
    x = nrm(bright) * (1 - k) ** 1.5 * 0.6 + nrm(dark) * (0.3 + 0.7 * k)
    x += osc(32 - 8 * k) * np.clip(t / 2.0, 0, 1) * 0.5
    x *= swell(n, 0.06, 4.3) ** 1.2
    return level(presence(x, 0.4), -1.5, -18, fade=0.003)


def oil_sink_b(rng):
    """A heartbeat in the oil: your own heart, slowing, more muffled and fainter with every beat, under a dull
    pressure, until nothing."""
    n = samples(5.2)
    t = np.arange(n) / SR
    bed = filt(noise(n, -6, rng), lo=25, hi=220) * swell(n, 0.05, 4.0)
    x = nrm(bed) * 0.2
    at, gap, i = 0.0, 0.85, 0
    while at < 4.6:
        cut = 500 * 0.72 ** i
        a = 0.85 ** i
        lub = filt(thump(0.6, 62, 38, 0.14, rng, click=0.25), hi=cut) * a
        dub = filt(thump(0.6, 70, 44, 0.11, rng, click=0.2), hi=cut) * a * 0.7
        place(x, lub, samples(at), circular=False)
        place(x, dub, samples(at + 0.27), circular=False)
        at += gap
        gap *= 1.18
        i += 1
    x *= np.clip((5.2 - t) / 1.5, 0, 1) ** 1.5
    return level(presence(cave(x, rt=1.0, wet=0.25, lp=600, rng=rng), 0.8), -1.5, -18, fade=0.003)


def oil_sink_c(rng):
    """The last bubbles: a stream of small bubbles leaving you, thinning out and dulling as they go up and away, the
    oil groaning deep underneath."""
    n = samples(5.2)
    t = np.arange(n) / SR
    x = np.zeros(n)
    at = 0.0
    while at < 4.2:
        k = at / 4.2
        b = bubble(rng.uniform(300, 900) * (1 - 0.4 * k), rng.uniform(0.02, 0.045), rise=1.9)
        b = filt(b, hi=2500 * (1 - 0.8 * k) + 200, pad=0.05)
        place(x, b * rng.uniform(0.3, 1.0) * (1 - k) ** 1.3, samples(at), circular=False)
        at += rng.exponential(0.04 + 0.35 * k ** 2)
    f = curve([0, 2.5, 5.2], [32, 27, 22], n)
    groan = osc(f, shape='saw') + 0.5 * osc(f * 0.5, shape='saw')
    groan = filt(groan, lo=20, hi=180) * swell(n, 1.2, 3.0)
    low = filt(noise(n, -6, rng), lo=25, hi=150) * swell(n, 0.2, 4.2)
    x = x * 0.6 + nrm(groan) * 0.18 + nrm(low) * 0.2
    x *= np.clip((5.2 - t) / 1.2, 0, 1)
    return level(presence(cave(x, rt=1.4, wet=0.3, lp=1500, rng=rng), 0.4), -1.5, -18, fade=0.003)


def abyss_light_a(rng):
    """A pure tone: a soft sine (D) with a faint octave and twelfth, each a beating pair, a slow sway of pitch."""
    n = samples(12)
    f0 = cyc(293.66, n)
    vib = 1 + 0.002 * pcos(n, 3)
    x = np.zeros(n)
    for h, a in ((1, 1.0), (2, 0.18), (3, 0.06)):
        x += a * (posc(f0 * h * vib, rng.uniform(0, 6.3)) + posc((f0 * h + SR / n) * vib, rng.uniform(0, 6.3)))
    x *= 1 + 0.12 * pcos(n, 2, 0.7)
    air = spectrum_filter(noise(n, -3, rng), lo=300, hi=2000, order=2)
    x = nrm(x) + nrm(air) * 0.03
    return level(cave(x, rt=2.5, wet=0.35, lp=4000, circular=True, rng=rng), -8, -22, loop=True)


def abyss_light_b(rng):
    """Almost a voice: a soft humming 'oo' slowly opening to 'oh' and closing, a gentle singer's vibrato, a second
    voice a fifth below, a breath of air."""
    n = samples(12)
    m = 0.5 - 0.5 * pcos(n, 1, np.pi / 2)  # oo -> oh -> oo over the loop
    forms = [(300 + 270 * m, 60, 1.0), (870 - 30 * m, 90, 0.35), (2240 + 170 * m, 140, 0.12)]
    vd = 0.0035 * (0.6 + 0.4 * pcos(n, 2))
    f1 = cyc(220, n) * (1 + vd * pcos(n, 54))
    f2 = cyc(146.8, n) * (1 + vd * pcos(n, 50, 1.0))
    v = voice_add(f1, forms, 18, phase_rng=rng, loop=True) + 0.4 * voice_add(f2, forms, 26, phase_rng=rng, loop=True)
    breath = spectrum_filter(noise(n, -3, rng), lo=250, hi=3000, peak=(450, 2, 3.0), order=2)
    x = nrm(v) + nrm(breath) * 0.04
    x *= 1 + 0.1 * pcos(n, 2, 0.3)
    return level(cave(x, rt=2.8, wet=0.4, lp=4500, circular=True, rng=rng), -8, -22, loop=True)


def abyss_light_c(rng):
    """A singing glass: the sustained, slowly shimmering partials of a rubbed crystal bowl (as the mod's amethyst,
    but held, never struck), each partial waxing and waning on its own."""
    n = samples(12)
    f0 = cyc(261.6, n)
    t = np.arange(n)
    x = np.zeros(n)
    for ratio, a in ((1.0, 1.0), (2.76, 0.4), (5.40, 0.15), (8.93, 0.05)):
        k = round(f0 * ratio * n / SR)
        beat = 2 + int(ratio)
        pair = np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + np.sin(
            2 * np.pi * (k + beat) * t / n + rng.uniform(0, 6.3))
        x += a * pair * (0.65 + 0.35 * plfo(n, 0.15, rng))
    return level(cave(x, rt=3.0, wet=0.35, lp=6000, circular=True, rng=rng), -8, -22, loop=True)


# ---- B. the depth -----------------------------------------------------------------------------------------------

def depth_bed_a(rng):
    """A drone: dark beating low tones over a sub, slow pressure swells, two far groans lost in the water."""
    n = samples(24)
    t = np.arange(n)
    tones = np.zeros(n)
    for f, a in ((36.7, 1.0), (43.65, 0.6), (55.0, 0.45), (73.4, 0.2)):
        k = round(f * n / SR)
        tones += a * (np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + np.sin(
            2 * np.pi * (k + 2) * t / n + rng.uniform(0, 6.3)))
    body = spectrum_filter(noise(n, -6, rng), lo=18, hi=100, order=3)
    x = (nrm(tones) * 0.6 + nrm(body) * 0.6) * (1 + 0.3 * pcos(n, 3) + 0.15 * plfo(n, 0.3, rng))
    groans = np.zeros(n)
    for at in (rng.uniform(2, 5), rng.uniform(13, 17)):
        f = curve([0, 1.5, 4.0], [rng.uniform(30, 36), rng.uniform(38, 44), rng.uniform(24, 28)], samples(4.0))
        g = osc(f, shape='saw') + 0.6 * osc(f * 0.5, shape='saw')
        g = filt(g, lo=20, hi=300, peak=(160, 3, 3.0)) * swell(len(g), 1.2, 2.0)
        place(groans, g, samples(at))
    x = x + nrm(groans) * 0.35
    x = cave(x, rt=4.0, wet=0.5, lp=500, circular=True, rng=rng)
    return level(presence(x, 0.35, circular=True), -5, -16, loop=True)


def depth_bed_b(rng):
    """The water itself: a moving underwater murmur, its resonance drifting, slow surges, far stick-slip creaks of
    something enormous, no tone."""
    n = samples(24)
    src = noise(n, -4, rng)
    x = np.zeros(n)
    for fc in (110, 200, 360):
        band = spectrum_filter(src, lo=fc / 1.6, hi=fc * 1.6, peak=(fc, 2, 2.0), order=2)
        x += nrm(band) * (0.5 + 0.5 * plfo(n, 0.12, rng)) ** 2
    x *= 1 + 0.3 * plfo(n, 0.15, rng)
    sub = spectrum_filter(noise(n, -6, rng), lo=16, hi=60, order=3)
    creaks = np.zeros(n)
    for _ in range(3):
        c = creak(rng.uniform(1.5, 2.5), rng.uniform(220, 480), rng.uniform(25, 40), rng.uniform(8, 15), rng)
        place(creaks, c * rng.uniform(0.6, 1.0), int(rng.integers(n)))
    creaks = spectrum_filter(creaks, hi=900, order=2)
    x = nrm(x) * 0.5 + nrm(sub) * 0.8 + nrm(creaks) * 0.18
    x = cave(x, rt=4.0, wet=0.5, lp=700, circular=True, rng=rng)
    return level(presence(x, 0.3, circular=True), -5, -16, loop=True)


def depth_bed_c(rng):
    """Throb and far calls: a slow throb of pressure (a huge slow pulse), and two far, long, gliding calls of
    something out there, deep in echo."""
    n = samples(24)
    sub = spectrum_filter(noise(n, -6, rng), lo=18, hi=70, order=3)
    throb = (0.5 + 0.5 * pcos(n, 3, -np.pi / 2)) ** 2
    hum = posc(np.full(n, 31.0) * (1 + 0.04 * plfo(n, 0.2, rng)))
    x = (nrm(sub) * 0.7 + hum * 0.5) * (0.45 + 0.55 * throb)
    calls = np.zeros(n)
    for at in (rng.uniform(1, 4), rng.uniform(12, 16)):
        m = samples(rng.uniform(3.0, 4.0))
        tt = np.arange(m) / SR * 4.0 / (m / SR)
        f = curve([0, 1.2, 2.6, 4.0], [rng.uniform(85, 95), rng.uniform(130, 150), rng.uniform(105, 115),
                                       rng.uniform(70, 80)], m)
        call = (osc(f) + 0.35 * osc(2 * f, 0.5) + 0.12 * osc(3 * f, 1.0)) * swell(m, 1.0, 1.5)
        call *= 1 + 0.2 * np.sin(2 * np.pi * 3.5 * tt)
        place(calls, call, samples(at))
    calls = spectrum_filter(calls, hi=400, order=2)
    x = x + nrm(calls) * 0.2
    x = cave(x, rt=5.0, wet=0.55, lp=600, circular=True, rng=rng)
    return level(presence(x, 0.35, circular=True), -5, -16, loop=True)


def leviathan_moan_a(rng):
    """The wrong whale: a slow whale-like moan through a moving mouth (formants opening and closing), a second voice
    a semitone off joining it and grinding against it."""
    n = samples(6.5)
    f = curve([0, 1.8, 4.0, 6.5], [40, 58, 44, 33], n, 0.6)
    open_ = curve([0, 2.0, 4.5, 6.5], [200, 480, 260, 180], n, 0.8)
    forms = [(open_, 60, 1.0), (open_ * 2.4, 120, 0.4)]
    v1 = voice_add(f, forms, 30, tilt=0.6, phase_rng=rng)
    v2 = voice_add(f * 1.06, forms, 30, tilt=0.6, phase_rng=rng) * np.clip((np.arange(n) / SR - 1.5) / 3.0, 0, 1)
    breath = filt(noise(n, -3, rng), lo=80, hi=600) * 0.05
    x = (nrm(v1) + nrm(v2) * 0.7 + nrm(breath) * 0.08) * swell(n, 0.25, 2.5)
    return level(presence(cave(x, rt=2.4, wet=0.45, lp=1200, rng=rng), 0.4), -1, -14, fade=0.003)


def leviathan_moan_b(rng):
    """The beast: a very low rough moan with vocal fry (a jittering saw and its sub-octave, ragged by a fast
    flutter), rising and sinking, a deep sub under it."""
    n = samples(6.5)
    t = np.arange(n) / SR
    f = curve([0, 2.0, 4.5, 6.5], [27, 36, 31, 22], n, 0.6) * (1 + 0.06 * smooth(n, 5, rng))
    saw = osc(f, shape='saw') + 0.7 * osc(f * 0.5, shape='saw')
    v = filt(saw, lo=20, hi=500, order=2)
    for p in ((180, 4, 3.0), (420, 5, 2.0)):
        v = v + 0.6 * filt(saw, peak=p, lo=p[0] / 2, hi=p[0] * 2, order=1)
    v = np.tanh(1.6 * v / np.max(np.abs(v))) * (1 + 0.35 * np.sin(2 * np.pi * 11 * t + 2 * smooth(n, 2, rng)))
    sub = osc(f * 0.5) * 0.6
    x = (v + sub) * swell(n, 0.25, 2.6)
    return level(presence(cave(filt(x, hi=900), rt=2.4, wet=0.45, lp=1000, rng=rng), 0.5), -1, -14, fade=0.003)


def leviathan_moan_c(rng):
    """Stretched: a moan whose overtones are a little too far apart (not a living throat), slowly beating, falling
    into a groan at the end, a thin far squeal of the same call high above it."""
    n = samples(6.5)
    t = np.arange(n) / SR
    f = curve([0, 2.2, 4.8, 6.5], [42, 55, 46, 30], n, 0.6)
    x = np.zeros(n)
    for ratio, a in ((1.0, 1.0), (2.13, 0.6), (3.31, 0.4), (4.58, 0.25), (5.9, 0.15), (7.3, 0.08)):
        x += a * (osc(f * ratio, rng.uniform(0, 6.3)) + 0.7 * osc(f * ratio * 1.004, rng.uniform(0, 6.3)))
    x *= 1 + 0.2 * np.sin(2 * np.pi * 0.7 * t)
    squeal = osc(f * 16.3) * swell(n, 2.0, 2.5) * 0.04
    x = (nrm(x) + nrm(squeal) * 0.06) * swell(n, 0.25, 2.4)
    return level(presence(cave(x, rt=2.4, wet=0.45, lp=1500, rng=rng), 0.35), -1, -14, fade=0.003)


def leviathan_pass_a(rng):
    """Rush and creaks: a vast rush of water rising, brightest as it is nearest, falling away, the body creaking like
    a hull as it goes."""
    n = samples(11.5)
    t = np.arange(n) / SR
    bell = 0.1 + 0.9 * np.sin(np.pi * np.clip(t / 11.5, 0, 1)) ** 2
    src = noise(n, -4, rng)
    low = filt(src, lo=30, hi=250)
    mid = filt(src, lo=150, hi=900)
    x = nrm(low) * bell + nrm(mid) * bell ** 2.5 * 0.6
    x += osc(24 + 3 * smooth(n, 0.5, rng)) * bell * 0.5
    for _ in range(6):
        c = creak(rng.uniform(0.8, 1.8), rng.uniform(200, 600), rng.uniform(20, 45), rng.uniform(6, 14), rng)
        place(x, filt(c, hi=1500) * rng.uniform(0.15, 0.35) * 1.5, samples(rng.uniform(2.5, 8.5)), circular=False)
    x *= 1 + 0.2 * smooth(n, 0.6, rng)
    return level(presence(cave(x, rt=2.5, wet=0.4, lp=1500, rng=rng), 0.4), -1, -15, fade=0.003)


def leviathan_pass_b(rng):
    """Plates: the body goes by in slow ridges (plate after plate, scale after scale), each ridge a surge of water
    with a scrape and a dull knock, the whole rising and falling away."""
    n = samples(11.5)
    t = np.arange(n) / SR
    bell = 0.1 + 0.9 * np.sin(np.pi * np.clip(t / 11.5, 0, 1)) ** 2
    rate = 0.75 * (1 + 0.15 * smooth(n, 0.3, rng))
    ridge = (0.5 + 0.5 * np.sin(2 * np.pi * np.cumsum(rate) / SR)) ** 3
    src = noise(n, -4, rng)
    rush = filt(src, lo=40, hi=500)
    x = nrm(rush) * bell * (0.45 + 0.55 * ridge)
    scrape = grains(n, 160, (0.006, 0.03), (400, 2500), (0.1, 1.0), rng, width=0.6, density_env=ridge * bell)
    x += filt(scrape, hi=2000) * 0.4 / (np.std(scrape) + 1e-12) * 0.25
    peaks = np.nonzero((ridge[1:-1] > ridge[:-2]) & (ridge[1:-1] >= ridge[2:]) & (ridge[1:-1] > 0.9))[0]
    for p in peaks:
        place(x, thump(0.8, 60, 32, 0.2, rng, click=0.1) * bell[p] * 0.8, p, circular=False)
    x += osc(np.full(n, 26.0)) * bell * 0.35
    return level(presence(cave(x, rt=2.5, wet=0.4, lp=1500, rng=rng), 0.4), -1, -15, fade=0.003)


def leviathan_pass_c(rng):
    """Displacement: mostly a pressure wave (the water shoved aside, felt in the chest), muffled, two deep groans of
    the body in it, and a trail of turbulence and bubbles left behind as it goes."""
    n = samples(11.5)
    t = np.arange(n) / SR
    bell = 0.1 + 0.9 * np.sin(np.pi * np.clip(t / 10.0, 0, 1)) ** 2
    sub = filt(noise(n, -6, rng), lo=18, hi=80, order=3)
    x = (nrm(sub) + osc(np.full(n, 21.0) + 2 * smooth(n, 0.4, rng)) * 0.8) * bell
    x += nrm(filt(noise(n, -5, rng), lo=60, hi=300)) * bell ** 2 * 0.4
    for at in (rng.uniform(2.5, 3.5), rng.uniform(5.5, 6.5)):
        m = samples(2.5)
        f = curve([0, 1.0, 2.5], [rng.uniform(28, 32), rng.uniform(36, 40), rng.uniform(22, 26)], m)
        g = osc(f, shape='saw') + 0.5 * osc(f * 0.5, shape='saw')
        place(x, filt(g, lo=20, hi=250) * swell(m, 0.8, 1.2) * 0.35, samples(at), circular=False)
    trail = np.clip((t - 6.5) / 1.5, 0, 1) * np.clip((11.5 - t) / 3.0, 0, 1)
    turb = filt(noise(n, -3, rng), lo=200, hi=900) * (0.6 + 0.4 * smooth(n, 6, rng)) * trail
    x += nrm(turb) * 0.15
    at = 7.0
    while at < 10.5:
        b = filt(bubble(rng.uniform(200, 500), rng.uniform(0.03, 0.06), rise=1.8), hi=1200)
        place(x, b * rng.uniform(0.1, 0.3) * trail[samples(at)], samples(at), circular=False)
        at += rng.exponential(0.12)
    return level(presence(cave(x, rt=2.5, wet=0.4, lp=1200, rng=rng), 0.5), -1, -15, fade=0.003)


def _short_tail(x, total=0.95, tail=0.45):
    """Cut a one-shot to {@code total} seconds, fading its last {@code tail} seconds (the sting stays under a
    second)."""
    m = samples(total)
    x = np.concatenate([x, np.zeros(max(0, m - len(x)))])[:m]
    t = np.arange(m) / SR
    return x * np.clip((total - t) / tail, 0, 1) ** 2


def eye_open_a(rng):
    """Wet peel: a sharp click, the sticky crackle of a huge lid peeling apart, a squelch, a deep boom under it."""
    n = samples(0.95)
    t = np.arange(n) / SR
    click = filt(rng.normal(size=n), lo=2000, hi=8000) * env(n, 0.0003, 0.0015)
    peel = grains(n, 1100, (0.001, 0.004), (1500, 6000), (0.1, 1.0), rng, width=0.5, density_env=np.exp(-t / 0.05))
    squelch = filt(noise(n, -3, rng), lo=300, hi=1500, peak=(700, 3, 4.0)) * env(n, 0.002, 0.05)
    boom = thump(0.95, 70, 32, 0.25, rng, click=0.3)
    x = nrm(click) * 0.2 + peel * 0.4 + nrm(squelch) * 0.35 + boom[:n] * 0.9
    x = cave(x, rt=0.6, wet=0.2, lp=4000, rng=rng)
    return level(_short_tail(x), -2.5, -18, fade=0.001, drive=3)


def eye_open_b(rng):
    """A stinger: a hard dissonant stab (three clashing tones, a bright edge of noise), wet, dropping into a sub
    fall: the horror-film flinch."""
    n = samples(0.95)
    t = np.arange(n) / SR
    stab = np.zeros(n)
    for f, a in ((740, 1.0), (784, 0.9), (1108, 0.6), (370, 0.5)):
        stab += a * (osc(np.full(n, f), rng.uniform(0, 6.3), shape='saw'))
    stab = filt(stab, hi=4000) * env(n, 0.002, 0.12)
    edge = filt(rng.normal(size=n), lo=2500, hi=9000) * env(n, 0.0005, 0.03)
    wet = filt(noise(n, -3, rng), lo=250, hi=1200, peak=(500, 3, 4.0)) * env(n, 0.003, 0.06)
    drop = osc(28 + 40 * np.exp(-t / 0.12)) * env(n, 0.003, 0.3)
    x = nrm(stab) * 0.5 + nrm(edge) * 0.25 + nrm(wet) * 0.25 + drop * 0.9
    x = cave(x, rt=0.8, wet=0.25, lp=5000, rng=rng)
    return level(_short_tail(x), -2.5, -18, fade=0.001, drive=3)


def eye_open_c(rng):
    """Suction pop: a fast wet upward sweep (something tight and slick parting), a pop, a couple of wet clicks, then
    a low thud."""
    n = samples(0.95)
    t = np.arange(n) / SR
    m = samples(0.06)
    tt = np.arange(m) / SR
    f = 250 * (1400 / 250) ** (tt / 0.06)
    sweep = osc(f) * (1 + 0.6 * filt(rng.normal(size=m), hi=600, pad=0.05) / 0.1) * np.clip(tt / 0.004, 0, 1) * np.exp(-tt / 0.03)
    x = np.zeros(n)
    place(x, nrm(sweep) * 0.5, 0, circular=False)
    pop = filt(rng.normal(size=n), lo=800, hi=5000) * env(n, 0.0005, 0.004)
    place(x, nrm(pop)[:n - m] * 0.4, m, circular=False)
    for _ in range(3):
        place(x, bubble(rng.uniform(600, 1100), 0.025, rise=1.6) * rng.uniform(0.1, 0.25),
              samples(rng.uniform(0.07, 0.2)), circular=False)
    thud = thump(0.9, 60, 30, 0.22, rng, click=0.15)
    place(x, thud * 0.9, samples(0.04), circular=False)
    x = cave(x, rt=0.6, wet=0.2, lp=3500, rng=rng)
    return level(_short_tail(x), -2.5, -18, fade=0.001, drive=3)


def belly_keep_a(rng):
    """Earth gulp and a hum: a deep thud of the ground taking it, soil crumbling in, a low swallow sinking (its
    resonance falling), then a short low hum of the ground left ringing, as the tremor's own."""
    n = samples(1.9)
    t = np.arange(n) / SR
    x = np.zeros(n)
    place(x, thump(1.2, 62, 26, 0.3, rng, click=0.4), 0, circular=False)
    soil = filt(grains(n, 90, (0.006, 0.03), (200, 1400), (0.1, 1.0), rng, width=0.6,
                       density_env=np.exp(-t / 0.25)), hi=2200)
    x += soil / (np.std(soil[:samples(0.4)]) + 1e-12) * 0.08
    fc = 320 * (0.25 + 0.75 * np.exp(-np.clip(t - 0.1, 0, None) / 0.18))
    swallow = vfilt(noise(n, -4, rng), fc, width=0.35) * swell(n, 0.12, 1.4) * np.clip((0.9 - t) / 0.5, 0, 1)
    x += nrm(swallow) * 0.3
    k = np.clip((t - 0.55) / 0.15, 0, 1) * np.exp(-np.clip(t - 0.7, 0, None) / 0.35)
    hum = (osc(np.full(n, 55.0)) + 0.5 * osc(np.full(n, 82.4), 0.8) + 0.25 * osc(np.full(n, 110.6), 1.7)) * k
    x += hum * (1 + 0.3 * np.sin(2 * np.pi * 4.5 * t)) * 0.35
    x = cave(x, rt=1.4, wet=0.3, lp=1500, rng=rng)
    return level(_short_tail(presence(x, 0.5), 1.9, 0.6), -1, -16, fade=0.002)


def belly_keep_b(rng):
    """The ground closing like jaws: a short grinding rush of rock coming together, a dull heavy clunk as it shuts,
    then a hollow low ring, as if the thing were kept in a stone vessel."""
    n = samples(1.9)
    t = np.arange(n) / SR
    close = (0.3 + 0.7 * np.clip(t / 0.3, 0, 1) ** 2) * (t < 0.32)
    grind = grains(n, 700, (0.002, 0.008), (300, 2500), (0.2, 1.0), rng, width=0.6, density_env=close)
    x = filt(grind, hi=2500) * 0.35
    x += nrm(filt(noise(n, -6, rng), lo=30, hi=200)) * close * 0.3
    i = samples(0.3)
    place(x, thump(1.4, 75, 30, 0.25, rng, click=0.8) * 1.1, i, circular=False)
    m = n - i
    tt = np.arange(m) / SR
    ring = np.zeros(m)
    for ratio, a, d in ((1.0, 1.0, 0.5), (2.29, 0.45, 0.3), (3.87, 0.2, 0.18)):
        f = 92 * ratio
        ring += a * (np.sin(2 * np.pi * f * tt) + np.sin(2 * np.pi * f * 1.01 * tt)) * np.exp(-tt / d)
    place(x, filt(ring, hi=700) * 0.22 * np.clip(tt / 0.02, 0, 1), i, circular=False)
    x = cave(x, rt=1.2, wet=0.3, lp=1800, rng=rng)
    return level(_short_tail(presence(x, 0.5), 1.9, 0.6), -1, -16, fade=0.002)


def belly_keep_c(rng):
    """A swallow going down: a throaty low gulp, a second deeper one further below (it is carried down), and a
    strange after-tone: a breath of the depth drawn in, rising, cut off (as if it keeps it, alive)."""
    n = samples(1.9)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for at, f0, a, cut in ((0.0, 70, 1.0, 900), (0.32, 48, 0.75, 400)):
        m = samples(0.5)
        tt = np.arange(m) / SR
        f = f0 * (1.4 - 0.5 * np.clip(tt / 0.25, 0, 1))
        g = (osc(f, shape='saw') + 0.6 * osc(f * 0.5, shape='saw'))
        g = filt(g, lo=25, hi=cut, peak=(f0 * 3, 3, 3.0)) * env(m, 0.01, 0.12)
        g += nrm(filt(rng.normal(size=m), lo=60, hi=cut)) * env(m, 0.002, 0.03) * 0.5
        place(x, g * a / (np.max(np.abs(g)) + 1e-12), samples(at), circular=False)
    k = np.clip((t - 0.75) / 0.7, 0, 1) ** 2 * (t < 1.5)
    breath = vfilt(noise(n, -3, rng), 150 + 350 * np.clip((t - 0.75) / 0.75, 0, 1), width=0.4)
    x += nrm(breath) * k * 0.2 * np.clip((1.5 - t) / 0.03, 0, 1)
    x += osc(np.full(n, 41.0)) * k * 0.2
    x = cave(x, rt=1.2, wet=0.3, lp=1500, rng=rng)
    return level(_short_tail(presence(x, 0.5), 1.9, 0.4), -1, -16, fade=0.002)


#: name -> (variants, loop?, takes per variant)
ITEMS = {
    'plain_calm': (True, 1), 'wave_far': (True, 1), 'wave_near': (True, 1), 'chaos_floor': (True, 1),
    'oil_step': (False, 4), 'oil_plunge': (False, 1), 'oil_sink': (False, 1), 'abyss_light': (True, 1),
    'depth_bed': (True, 1), 'leviathan_moan': (False, 1), 'leviathan_pass': (False, 1), 'eye_open': (False, 1),
    'belly_keep': (False, 1),
}


# ---- output and checks ------------------------------------------------------------------------------------------

def decode(path):
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-f', 'f32le', '-ac', '1', '-ar', str(SR), '-'],
                         capture_output=True, check=True).stdout
    return np.frombuffer(raw, dtype='<f4').astype(float)


def seam(x):
    """How the end joins the start when looped. click: the loudest >2 kHz content within 3 ms of the join against the
    99.9th percentile elsewhere (a step rings there; ~1 or below = nothing stands out). step: the jump across the join
    against the 99.9th percentile of ordinary sample-to-sample steps. lvl: last 0.25 s against first 0.25 s (dB)."""
    hp = spectrum_filter(x, lo=2000, order=4)  # circular: exactly what a loop plays
    w = samples(0.003)
    at_join = np.max(np.abs(np.concatenate([hp[-w:], hp[:w]])))
    click = at_join / (np.percentile(np.abs(hp[w:-w]), 99.9) + 1e-12)
    step = abs(x[0] - x[-1]) / (np.percentile(np.abs(np.diff(x)), 99.9) + 1e-12)
    q = samples(0.25)
    return click, step, rms_db(x[-q:]) - rms_db(x[:q]), 20 * np.log10(at_join + 1e-12)


def edges(x):
    """One-shot: ms until the sound reaches -40 dB and -20 dB of its peak; level of the last 20 ms (dBFS)."""
    pk = np.max(np.abs(x))
    on40 = np.argmax(np.abs(x) > pk * 0.01) / SR * 1000
    on20 = np.argmax(np.abs(x) > pk * 0.1) / SR * 1000
    return on40, on20, 20 * np.log10(np.max(np.abs(x[-samples(0.02):])) + 1e-12)


def write(name, x, q=4):
    wav = os.path.join(OUT, name + '.wav')
    ogg = os.path.join(OUT, name + '.ogg')
    write_wav(wav, x)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-c:a', 'libvorbis', '-q:a', str(q), '-ac', '1', ogg],
                   check=True)
    return ogg


def preview(item, clips, loop):
    gap = np.zeros(samples(0.5))
    parts = []
    for v in clips:
        for i, c in enumerate(v):
            parts += [c, c] if loop else [c]
            parts.append(np.zeros(samples(0.3)) if i < len(v) - 1 else gap)
    wav = os.path.join(OUT, f'_preview_{item}.tmp.wav')
    write_wav(wav, np.concatenate(parts))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-c:a', 'libmp3lame', '-q:a', '2',
                    os.path.join(OUT, f'_preview_{item}.mp3')], check=True)
    os.remove(wav)


def main():
    os.makedirs(OUT, exist_ok=True)
    names = sys.argv[1:] or list(ITEMS)
    ok = True
    for item in names:
        loop, takes = ITEMS[item]
        clips = []
        for vi, v in enumerate('abc'):
            fn = globals()[f'{item}_{v}']
            takes_out = []
            for k in range(takes):
                rng = np.random.default_rng(1500 + 37 * list(ITEMS).index(item) + 7 * vi + 1000 * k)
                x = fn(rng)
                name = f'{item}_{v}{k + 1}' if takes > 1 else f'{item}_{v}'
                ogg = write(name, x, 6 if item == 'abyss_light' else 4)  # pure tones: q4 left a hair of a step at the join
                d = decode(ogg)
                kb = os.path.getsize(ogg) / 1024
                pk = 20 * np.log10(np.max(np.abs(d)))
                line = f'{name:18s} {len(d) / SR:6.2f}s peak {pk:5.1f} rms {rms_db(d):6.1f} {kb:5.0f}KB'
                problems = []
                if pk > -0.3:
                    problems.append('near clipping')
                if kb >= 400:
                    problems.append('too big')
                if loop:
                    cw, sw, lw, _ = seam(x)
                    co, so, _, ao = seam(d)
                    line += (f' | join wav click {cw:4.2f} step {sw:4.2f} lvl {lw:+4.1f} dB | ogg click {co:4.2f}'
                             f' ({ao:5.1f} dBFS) step {so:4.2f} len {"=" if len(d) == len(x) else len(d) - len(x)}')
                    if cw > 1.5 or sw > 1.0:
                        problems.append('seam')
                else:
                    on40, on20, tail = edges(d)
                    line += f' | onset -40dB {on40:4.1f} ms, -20dB {on20:5.1f} ms, last 20 ms {tail:6.1f} dBFS'
                    if on40 > 50 or tail > -50:  # a slow swell (the moans) still counts as starting at once
                        problems.append('edges')
                print(line + (f'  <-- {", ".join(problems)}' if problems else ''))
                ok &= not problems
                takes_out.append(d)
            clips.append(takes_out)
        preview(item, clips, loop)
    print('all checks passed' if ok else 'SOME CHECKS FAILED')


if __name__ == '__main__':
    main()
