"""The trial's sounds (1.5.0: the shards' ritual, the wasteland, the Depth, its tunnels, the belly's ending, the lair).

Every cue of tremor.sound.TrialCue has its files here: <cue>_<variant>[take].ogg in assets/tremor/sounds/trial, and
its events "trial.<cue>.<variant>" in sounds.json. The cues the owner's drafts cover (synth_150.DRAFTS) are his
drafts' own files, copied byte for byte from --drafts when that folder is there, made again from the same recipes
and seeds when it is not. Everything else is synthesised below in the drafts' manner: no recordings, no samples,
loops built periodic so they repeat without a seam.

usage: python tools/sounds/synth_trial.py [--drafts DIR] [--previews DIR] [--table FILE] [--check] [name ...]
  --drafts DIR    the owner's drafts, read only (default docs/sounds_draft/1.5.0 of this checkout)
  --previews DIR  where _preview_<name>.mp3 of every cue made here go (the variants in a row, half a second apart;
                  loops twice, so the join is heard); default docs/review/media/sounds (never committed)
  --table FILE    the check's table (every file: length, peak, loudness, a loop's join, a one-shot's edges)
  --check         nothing is made: the files that are there are checked (the options first, then this, then names)
Names: the cues to build (default all). sounds.json's "trial." block is written anew every time. ffmpeg on the PATH.
"""
import os
import shutil
import subprocess
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import synth_150 as d  # noqa: E402  the drafts' recipes and helpers
from synth_150 import (nrm, rms_db, cyc, pcos, plfo, posc, place, curve, vfilt, bubble, creak, block_hit,  # noqa: E402
                       psaw_voice, level, _short_tail)
from synth import (SR, samples, spectrum_filter, filt, noise, smooth, env, swell, grains, osc, thump, growl,  # noqa: E402
                   cave, presence, write_wav)

OUT = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'tremor', 'sounds', 'trial')
JSON = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'tremor', 'sounds.json')

#: Every cue: name -> (variants, loop?, takes per variant). The same table as tremor.sound.TrialCue (its test
#: checks sounds.json against it). New cues go at the end: the seed of each comes from its place here.
CUES = {
    # the owner's drafts
    'plain_calm': ('abcdef', True, 1), 'wave_far': ('abc', True, 1), 'wave_near': ('abc', True, 1),
    'chaos_floor': ('abc', True, 1), 'oil_step': ('abcdef', False, 4), 'oil_plunge': ('abcdef', False, 1),
    'oil_sink': ('abc', False, 1), 'abyss_light': ('abc', True, 1), 'depth_bed': ('abc', True, 1),
    'leviathan_moan': ('abcd', False, 1), 'leviathan_pass': ('abc', False, 1), 'eye_open': ('abcdef', False, 1),
    'belly_keep': ('abc', False, 1),
    # the ritual
    'ritual_shard': ('a', False, 1), 'ritual_hush': ('adef', False, 1), 'ritual_call': ('a', False, 1),
    'ritual_join': ('a', False, 1), 'ritual_roar': ('a', False, 1), 'oil_grip': ('a', False, 1),
    # the wasteland
    'wave_take': ('adef', False, 1),
    # the player's own
    'lamp_take': ('a', False, 1), 'lamp_click': ('a', False, 1), 'uv_on': ('adef', False, 1), 'uv_beam': ('abdef', True, 1),
    'uv_dead': ('a', False, 1), 'uv_empty': ('a', False, 1), 'uv_full': ('a', False, 1), 'crank': ('adefghi', True, 1),
    'breath': ('a', False, 3), 'heart': ('a', False, 1),
    # the Depth's creature
    'leviathan_near': ('a', True, 1), 'shelter_eaten': ('a', False, 1), 'lunge_warn': ('a', False, 1),
    'maw_shut': ('a', False, 1),
    # the tunnels
    'wall_blow': ('ab', False, 1), 'hole_shut': ('a', False, 1), 'tunnel_bed': ('a', True, 1),
    'air_bed': ('a', True, 1), 'ink_creep': ('adef', True, 1), 'oil_near': ('abcdef', True, 1), 'oil_gulp': ('a', False, 3),
    'oil_sear': ('a', True, 1), 'oil_recoil': ('adefghjkl', False, 1), 'oil_pour': ('a', False, 1), 'bar_well': ('a', False, 1),
    'oil_take': ('a', False, 1), 'cave_collapse': ('a', False, 1),
    # the belly's ending, home, the lair
    'oil_rise': ('a', False, 1), 'oil_swallow': ('adef', False, 1), 'cache_open': ('a', False, 1),
    'light_enter': ('a', False, 1), 'oil_surface': ('adef', False, 1), 'stain_spread': ('adef', False, 1),
    'stain_recede': ('adef', False, 1), 'lair_breath': ('ab', True, 1), 'lair_grow': ('a', False, 1),
    # added later
    'chase_bed': ('a', True, 1), 'lamp_falter': ('a', True, 1), 'hunt_bed': ('a', True, 1), 'ear_ring': ('a', True, 1),
}
#: Variants that are no sound of their own but a mix of others: each playing, the game picks one of the listed
#: variants' files at random. The same table as TrialCue.MIXES. The oil's flinch alternates a, e and h, the three
#: the owner found nearest, without their slap (j, k, l; 2026-11-14).
MIX = {'oil_recoil': {'m': 'jkl'}}
DRAFTS = set(d.ITEMS)
#: Files that are another cue's file as it is (the owner's choice of a sound for another place).
SAME = {'chase_bed_a': 'plain_calm_c'}
#: Files made from the owner's tension drafts (--tension: the sound lab's loops, each previewed there played twice
#: through, faded in over its first 2 s and out over its last 3 s): one pass of the loop, its start taken from the
#: second pass and its end from the first, past both fades. Kept as they are when that folder is not there.
TENSION = {'hunt_bed_a': 'hunt_1'}
#: What a cue's entries in sounds.json lay on every playing of it. The oil bed's step is played by the game as a
#: block's step is, at 0.15 of its sound type's loudness and at that type's pitch (0.6, for the mud it otherwise is):
#: twice a block's step, a slosh being more than a footfall, and its own pitch back.
ENTRY = {'oil_step': ', "volume": 2.0, "pitch": 1.6667'}


# ---- helpers ------------------------------------------------------------------------------------------------------

def put(out, x, seconds):
    """A one-shot's part laid in at its second (what runs past the end is dropped)."""
    place(out, x, samples(seconds), circular=False)


def peak(x, to=1.0):
    return x * (to / (np.max(np.abs(x)) + 1e-12))


def pvfilt(x, fc, width=0.35):
    """synth_150.vfilt for a loop: the bands filtered circularly, so the moving resonance joins end to start."""
    centres = np.geomspace(np.min(fc) / 1.5, np.max(fc) * 1.5, 12)
    out = np.zeros(len(x))
    wsum = np.zeros(len(x))
    for c in centres:
        w = np.exp(-(np.log(fc / c) / 0.25) ** 2)
        out += w * spectrum_filter(x, lo=c / (1 + width), hi=c * (1 + width), order=2)
        wsum += w
    return out / (wsum + 1e-9)


def snaps(n, hits, rng, lo, hi):
    """Hard little cracks at (second, loudness): rock or teeth, by the band."""
    x = np.zeros(n)
    for at, a in hits:
        m = samples(rng.uniform(0.005, 0.014))
        put(x, rng.normal(size=m) * np.exp(-np.arange(m) / (m / 5)) * a, at)
    return filt(x, lo=lo, hi=hi)


def bell(n, f, decay, rng, ratios=((1.0, 1.0), (2.76, 0.5), (5.4, 0.25))):
    """A small struck piece of metal or glass: a few inharmonic partials dying fast, a tick of noise on its front."""
    t = np.arange(n) / SR
    x = sum(a * np.sin(2 * np.pi * f * r * t + rng.uniform(0, 6.3)) * np.exp(-t / (decay / r ** 0.5)) for r, a in ratios)
    c = samples(0.001)
    x[:c] += rng.normal(size=c) * 0.8
    return x


def click(n, rng, lo=1800, hi=7000, decay=0.004):
    return nrm(filt(rng.normal(size=n), lo=lo, hi=hi)) * env(n, 0.0003, decay)


def ends(x, tail):
    """A one-shot let go over its last {@code tail} seconds, to nothing a little before its end."""
    t = np.arange(len(x)) / SR
    return x * np.clip((len(x) / SR - 0.03 - t) / tail, 0, 1) ** 2


def gulp(n, f0, at, fall, rng, width=0.35):
    """A swallow: thick noise whose resonance sinks from f0 after {@code at} seconds over {@code fall}."""
    t = np.arange(n) / SR
    fc = f0 * (0.28 + 0.72 * np.exp(-np.clip(t - at, 0, None) / fall))
    return nrm(vfilt(noise(n, -4, rng), fc, width=width))


# ---- the ritual ---------------------------------------------------------------------------------------------------

def ritual_shard_a(rng):
    """A shard given to the ground is answered: two knocks from far below, the second deeper, and the ground left
    humming a moment (the crack of the taking itself is the mod's own, played with it)."""
    n = samples(2.2)
    t = np.arange(n) / SR
    x = np.zeros(n)
    put(x, thump(1.0, 58, 30, 0.22, rng, click=0.1), 0.12)
    put(x, thump(0.8, 50, 27, 0.17, rng, click=0.05) * 0.65, 0.44)
    x = filt(x, hi=260)
    x += osc(np.full(n, 41.0)) * swell(n, 0.6, 1.3) * 0.22 * (1 + 0.3 * np.sin(2 * np.pi * 3.7 * t))
    soil = filt(grains(n, 40, (0.006, 0.03), (200, 1200), (0.1, 0.8), rng, width=0.6, density_env=np.exp(-t / 0.3)), hi=1800)
    x += peak(soil, 0.06)
    return level(_short_tail(presence(cave(x, rt=1.6, wet=0.4, lp=700, rng=rng), 1.0), 2.2, 0.8), -2, -20, fade=0.004)


def ritual_hush_a(rng):
    """The stillness falls: the air drawn out of the place, its hiss sinking to nothing, a soft drop under it."""
    n = samples(2.4)
    t = np.arange(n) / SR
    air = vfilt(noise(n, -3, rng), curve([0, 0.5, 2.4], [900, 300, 90], n, 0.2), width=0.5) * swell(n, 0.35, 1.9) ** 1.5
    drop = osc(24 + 60 * np.exp(-t / 1.2)) * swell(n, 0.2, 2.0) * 0.5
    x = cave(nrm(air) * 0.5 + drop, rt=1.5, wet=0.3, lp=900, rng=rng)
    return level(_short_tail(presence(x, 0.5), 2.6, 0.8), -4, -22, fade=0.01)


def ritual_call_a(rng):
    """The multitude rises far round the player: many rumbles of the ground from every side, each at its own moment,
    far cracks among them, all of it worn by distance."""
    n = samples(6.0)
    x = np.zeros(n)
    for i in range(9):
        m = samples(rng.uniform(1.6, 2.6))
        body = nrm(filt(noise(m, -6, rng), lo=22, hi=rng.uniform(80, 130), order=3))
        r = (body + osc(np.full(m, rng.uniform(27, 38))) * 0.6) * swell(m, 0.5 if i else 0.15, m / SR * 0.6)
        put(x, r * rng.uniform(0.5, 1.0), rng.uniform(0, 3.6) if i else 0)
    x += snaps(n, [(rng.uniform(0.3, 4.5), rng.uniform(0.3, 0.8)) for _ in range(7)], rng, 500, 2500) * 2
    return level(presence(cave(x, rt=3.0, wet=0.55, lp=900, rng=rng), 0.6), -2, -17, fade=0.02)


def ritual_join_a(rng):
    """Two of them become one: rock grinding together, a heavy slam as they meet, and the one settling with a groan."""
    n = samples(2.4)
    t = np.arange(n) / SR
    rise = (0.15 + 0.85 * np.clip(t / 0.9, 0, 1) ** 2) * (t < 0.92)
    grind = filt(grains(n, 500, (0.003, 0.012), (250, 2200), (0.2, 1.0), rng, width=0.6, density_env=rise), hi=2400)
    x = peak(grind, 0.5) + nrm(filt(noise(n, -6, rng), lo=25, hi=150)) * rise * 0.3
    put(x, thump(1.4, 66, 24, 0.32, rng, click=0.9) * 1.3, 0.9)
    m = samples(1.4)
    put(x, growl(1.4, 44, 27, rng, jitter=0.05, cutoff=420) * swell(m, 0.15, 1.1) * 0.5, 0.95)
    return level(presence(cave(np.tanh(x), rt=1.8, wet=0.35, rng=rng), 0.5), -1.5, -15, fade=0.004)


def ritual_roar_a(rng):
    """The huge one that is left comes for its player: the rock's roar, deeper and longer than a tremor's own."""
    n = samples(4.0)
    voice = growl(4.0, 40, 27, rng, jitter=0.1, formants=((170, 4, 3.0), (430, 5, 2.0)), cutoff=520)
    body = nrm(filt(noise(n, -6, rng), lo=20, hi=110, order=3))
    grind = filt(grains(n, 90, (0.008, 0.05), (150, 1100), (0.1, 1.0), rng, width=0.7), hi=1800)
    x = (voice * 0.9 + body * 0.6 + peak(grind, 0.3)) * swell(n, 0.25, 2.2)
    return level(presence(cave(filt(x, hi=1000), rt=3.0, wet=0.5, lp=1300, rng=rng), 0.6), -1, -14, fade=0.01)


def oil_grip_a(rng):
    """The oil takes hold of the feet (the bog, a lair's deep): a thick suck closing, slow bubbles, a pull downward."""
    n = samples(1.5)
    t = np.arange(n) / SR
    x = gulp(n, 420, 0.0, 0.35, rng) * swell(n, 0.12, 1.1) * 0.7
    for at, f0 in ((0.25, 120), (0.62, 95), (0.95, 75)):
        put(x, bubble(f0 * rng.uniform(0.9, 1.1), 0.16, rise=1.6) * 1.6, at)
    x += osc(38 - 8 * t / 1.5) * swell(n, 0.3, 1.0) * 0.35
    return level(presence(cave(filt(x, hi=1300), rt=0.8, wet=0.2, lp=1000, rng=rng), 0.4), -2, -17, fade=0.004, drive=2)


# ---- the wasteland ------------------------------------------------------------------------------------------------

def wave_take_a(rng):
    """Caught by the wave: the wall of ground slams shut over the head and there is nothing after it. Short and dry
    (buried, no room to ring in), over before the dark is whole."""
    n = samples(0.6)
    t = np.arange(n) / SR
    burst = nrm(filt(rng.normal(size=n), lo=50, hi=1400)) * env(n, 0.001, 0.045)
    rub = filt(grains(n, 400, (0.004, 0.02), (150, 1500), (0.2, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.08)), hi=1800)
    x = np.tanh(1.4 * (thump(0.6, 78, 26, 0.16, rng, click=1.0)[:n] * 1.2 + burst * 0.5 + peak(rub, 0.5)))
    return level(_short_tail(presence(x, 0.5), 0.6, 0.35), -1, -13, fade=0.002)


# ---- the player's own ---------------------------------------------------------------------------------------------

def lamp_take_a(rng):
    """A lamp taken up: its handle's small clink, glass ticking against the frame."""
    n = samples(0.5)
    x = np.zeros(n)
    put(x, bell(n, rng.uniform(1900, 2300), 0.05, rng), 0.0)
    put(x, bell(n, rng.uniform(2900, 3400), 0.035, rng) * 0.6, 0.07)
    knock = nrm(filt(rng.normal(size=n), lo=200, hi=900)) * env(n, 0.001, 0.02) * 0.4
    return level(cave(filt(x, hi=7000) * 0.5 + knock, rt=0.3, wet=0.1, lp=5000, rng=rng), -6, -24, fade=0.002)


def lamp_click_a(rng):
    """A lamp's switch: a dry click, the small knock of its body, the second click of the contact."""
    n = samples(0.25)
    t = np.arange(n) / SR
    x = click(n, rng) * 0.6 + np.sin(2 * np.pi * 310 * t) * np.exp(-t / 0.012) * 0.5
    put(x, click(n, rng, 2500, 8000, 0.003) * 0.35, 0.018)
    x += np.sin(2 * np.pi * 4200 * t) * np.exp(-t / 0.03) * 0.05
    return level(x, -6, -26, fade=0.001)


def lamp_falter_a(rng):
    """Loop: the plain lamp faltering as the oil draws its light out, fighting to stay lit: the filament's buzz
    dropping out and catching again, sputters of crackle in ragged bursts, the contact's dry ticks between. The game
    sets its loudness by how much the beam is dimmed."""
    n = samples(3.0)
    t = np.arange(n)
    hum = np.zeros(n)
    for f, a in ((100, 1.0), (200, 0.55), (300, 0.3), (500, 0.12)):
        hum += a * np.sin(2 * np.pi * round(f * n / SR) * t / n + rng.uniform(0, 6.3))
    gate = np.clip(0.45 + 0.8 * plfo(n, 3.0, rng), 0, 1) ** 2
    x = np.zeros(n)
    at = rng.uniform(0, 0.1)
    while at < 2.95:
        for _ in range(int(rng.integers(3, 14))):
            m = samples(rng.uniform(0.002, 0.007))
            place(x, rng.normal(size=m) * np.exp(-np.arange(m) / (m / 4)) * rng.uniform(0.25, 1.0), samples(at))
            at += rng.uniform(0.004, 0.035)
        at += rng.uniform(0.06, 0.4)
    crackle = spectrum_filter(x, lo=1400, hi=7500, order=2)
    sputter = spectrum_filter(noise(n, 0, rng), lo=700, hi=3200, order=2) * np.clip(plfo(n, 7.0, rng), 0, 1) ** 3
    return level(nrm(hum) * gate * 0.3 + peak(crackle, 1.0) * 0.7 + nrm(sputter) * 0.25, -7, -27, loop=True)


def uv_on_a(rng):
    """The ultraviolet struck: a relay's clack and the tube's thin whine running up to its note."""
    n = samples(0.45)
    t = np.arange(n) / SR
    f = 500 + 1370 * (1 - np.exp(-t / 0.1))
    whine = (osc(f) + 0.4 * osc(2 * f, 0.4) + 0.2 * osc(3.01 * f, 1.0)) * np.clip(t / 0.05, 0, 1) * swell(n, 0.05, 0.15)
    hiss = nrm(filt(noise(n, 0, rng), lo=3000, hi=9000)) * swell(n, 0.1, 0.1) * 0.04
    x = click(n, rng, 900, 5000, 0.006) * 0.5 + whine * (1 + 0.3 * np.sin(2 * np.pi * 100 * t)) * 0.22 + hiss
    return level(ends(filt(x, hi=8000), 0.12), -6, -25, fade=0.002)


def uv_beam_a(rng):
    """Loop: the tube's note, thin and steady (three partials, each a beating pair), the mains' buzz on it, a little
    hiss. Kept faint: it is held for seconds at a time, again and again."""
    n = samples(4)
    t = np.arange(n)
    x = np.zeros(n)
    for f, a in ((1870, 1.0), (2805, 0.35), (3740, 0.15)):
        k = round(f * n / SR)
        x += a * (np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + 0.7 * np.sin(2 * np.pi * (k + 3) * t / n + rng.uniform(0, 6.3)))
    x *= 1 + 0.25 * pcos(n, 400)
    hiss = spectrum_filter(noise(n, 0, rng), lo=3500, hi=9000, order=2)
    return level(nrm(x) + nrm(hiss) * 0.15, -12, -32, loop=True)


def ear_ring_a(rng):
    """Loop: the ears ringing, a swimmer in the Depth sick with decompression: a thin high tone heard from inside the
    head, a second a hair off it beating slowly, a faint overtone, the whole wavering a little. The game sets its
    loudness by how sick."""
    n = samples(6)
    t = np.arange(n)
    x = np.zeros(n)
    for f, a in ((3950, 1.0), (5925, 0.12)):
        k = round(f * n / SR)
        x += a * (np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + 0.8 * np.sin(2 * np.pi * (k + 9) * t / n + rng.uniform(0, 6.3)))
    x *= 1 + 0.2 * pcos(n, 2)
    return level(nrm(x), -14, -30, loop=True)


def uv_beam_b(rng):
    """Loop: a ballast's hum instead of a whine (the mains' note and its odd harmonics, wavering a hair), a faint
    sizzle of the lit tube over it: softer on the ear when held long."""
    n = samples(4)
    t = np.arange(n)
    x = np.zeros(n)
    for h, a in ((1, 1.0), (2, 0.6), (3, 0.5), (5, 0.3), (7, 0.2), (9, 0.12)):
        x += a * np.sin(2 * np.pi * round(100 * h * n / SR) * t / n + rng.uniform(0, 6.3))
    x *= 1 + 0.1 * plfo(n, 3, rng)
    sizzle = spectrum_filter(noise(n, 0, rng), lo=2500, hi=8000, order=2) * (0.6 + 0.4 * plfo(n, 8, rng))
    return level(presence(nrm(x), 0.3, circular=True) + nrm(sizzle) * 0.25, -10, -28, loop=True)


def uv_dead_a(rng):
    """The charge gone: the tube's whine sags and sputters out, and the relay drops."""
    n = samples(0.7)
    t = np.arange(n) / SR
    f = 300 + 1570 * np.exp(-t / 0.16)
    sputter = np.clip(0.6 + 0.8 * smooth(n, 30, rng), 0, 1)
    x = (osc(f) + 0.4 * osc(2 * f, 0.5)) * np.exp(-t / 0.22) * sputter * 0.3
    put(x, click(n, rng, 1200, 6000, 0.005) * 0.4, 0.5)
    return level(ends(filt(x, hi=7000), 0.1), -6, -25, fade=0.002)


def uv_empty_a(rng):
    """The key pressed with nothing left: the switch closes on a dead tube, twice, dry."""
    n = samples(0.2)
    x = click(n, rng, 1500, 6000, 0.003) * 0.6
    put(x, click(n, rng, 1200, 5000, 0.003) * 0.45, 0.06)
    return level(x, -8, -28, fade=0.001)


def uv_full_a(rng):
    """Wound full: the crank's pawl ticks home and the lamp gives one small clear note."""
    n = samples(0.35)
    x = click(n, rng, 1500, 5000, 0.003) * 0.4
    put(x, bell(n, 3130, 0.07, rng, ratios=((1.0, 1.0), (2.0, 0.3))) * 0.5, 0.03)
    return level(filt(x, hi=8000), -8, -27, fade=0.002)


def crank_a(rng):
    """Loop: the lamp's generator wound by hand: the ratchet's ticks, a dozen a second, each a little unlike the
    last, and the dynamo's whir under them."""
    n = samples(2.0)
    x = np.zeros(n)
    for i in range(24):
        m = samples(0.02)
        tt = np.arange(m) / SR
        tk = np.sin(2 * np.pi * rng.uniform(1500, 2400) * tt) * np.exp(-tt / 0.003)
        tk[:samples(0.0008)] += rng.normal(size=samples(0.0008)) * 0.7
        place(x, tk * rng.uniform(0.5, 1.0), int(i * n / 24 + rng.integers(-60, 60)))
    whir = spectrum_filter(noise(n, -3, rng), lo=250, hi=1100, order=2) * (1 + 0.5 * pcos(n, 48))
    tone = np.sin(2 * np.pi * round(172 * n / SR) * np.arange(n) / n) * (1 + 0.3 * pcos(n, 24))
    return level(peak(x, 1.0) * 0.5 + nrm(whir) * 0.25 + tone * 0.15, -8, -25, loop=True)


def breath_a(rng):
    """The head out of the water into a pocket's air: one sharp breath drawn in (air through an open throat: noise
    through two moving formants), and a shorter one let out."""
    n = samples(1.1)
    k = rng.uniform(0.92, 1.08)
    src = noise(n, -1.5, rng)
    f1 = curve([0, 0.25, 0.6, 1.1], [450, 750, 650, 500], n, 0.1) * k
    f2 = curve([0, 0.25, 0.6, 1.1], [1300, 1750, 1500, 1200], n, 0.1) * k
    x = (nrm(vfilt(src, f1, width=0.3)) + nrm(vfilt(src, f2, width=0.25)) * 0.5
         + nrm(filt(src, lo=2500, hi=6000)) * 0.12) * env(n, 0.05, 0.16, hold=rng.uniform(0.14, 0.22))
    m = samples(0.45)
    put(x, nrm(vfilt(noise(m, -3, rng), np.full(m, 520.0 * k), width=0.4)) * swell(m, 0.08, 0.3) * 0.3, 0.62)
    return level(filt(x, lo=150, hi=6500), -6, -24, fade=0.004)


def heart_a(rng):
    """The air running out: the player's own heart, one beat, dull, as heard from inside."""
    n = samples(0.62)
    x = np.zeros(n)
    put(x, thump(0.4, 58, 36, 0.09, rng, click=0.15), 0.0)
    put(x, thump(0.34, 66, 42, 0.07, rng, click=0.1) * 0.7, 0.24)
    return level(_short_tail(presence(filt(x, hi=220), 1.2), 0.62, 0.2), -4, -20, fade=0.003)


# ---- the Depth's creature -----------------------------------------------------------------------------------------

def leviathan_near_a(rng):
    """Loop: the creature behind the swimmer, by how near it is: the water it pushes ahead of itself (pressure, a slow
    heave), its hide creaking like a hull, no voice."""
    n = samples(12)
    sub = spectrum_filter(noise(n, -6, rng), lo=16, hi=75, order=3)
    hum = posc(np.full(n, 27.0) * (1 + 0.05 * plfo(n, 0.3, rng)))
    x = (nrm(sub) * 0.8 + hum * 0.6) * (0.6 + 0.4 * (0.5 + 0.5 * pcos(n, 3, -np.pi / 2)) ** 2)
    rush = spectrum_filter(noise(n, -4, rng), lo=60, hi=420, order=2) * (0.5 + 0.5 * plfo(n, 0.4, rng)) ** 2
    creaks = np.zeros(n)
    for _ in range(4):
        c = creak(rng.uniform(1.2, 2.2), rng.uniform(160, 420), rng.uniform(18, 34), rng.uniform(6, 12), rng)
        place(creaks, c * rng.uniform(0.5, 1.0), int(rng.integers(n)))
    x = x + nrm(rush) * 0.3 + nrm(spectrum_filter(creaks, hi=1100, order=2)) * 0.14
    x = cave(x, rt=3.0, wet=0.4, lp=700, circular=True, rng=rng)
    return level(presence(x, 0.45, circular=True), -4, -15, loop=True)


def shelter_eaten_a(rng):
    """A shelter eaten: its stone crushed in the creature's mouth, heard through water: a crunch, a heavy blow, the
    air of its pocket bursting out in bubbles, a swallow going down."""
    n = samples(2.2)
    t = np.arange(n) / SR
    crunch = filt(grains(n, 900, (0.003, 0.014), (200, 2600), (0.2, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.28)), hi=2600)
    x = peak(crunch, 0.7)
    put(x, thump(1.5, 72, 26, 0.3, rng, click=0.8) * 1.2, 0.03)
    for _ in range(14):
        b = filt(bubble(rng.uniform(180, 600), rng.uniform(0.03, 0.07), rise=1.8), hi=1500)
        put(x, b * rng.uniform(0.1, 0.3), rng.uniform(0.3, 1.5))
    x += gulp(n, 300, 0.35, 0.25, rng) * swell(n, 0.4, 1.4) * np.clip((1.6 - t) / 0.6, 0, 1) * 0.3
    return level(presence(cave(filt(x, hi=2200), rt=2.0, wet=0.4, lp=1200, rng=rng), 0.5), -1, -15, fade=0.003, drive=2)


def lunge_warn_a(rng):
    """Out of bounds, it comes up from below: a rumble swelling from under the swimmer for four seconds, its note
    climbing, a strained groan growing in it, then the rush of the water it shoves ahead; gone as the maw arrives."""
    n = samples(5.2)
    t = np.arange(n) / SR
    k = np.clip(t / 4.6, 0, 1)
    # Never from nothing: the first of it is there at once (a floor), so the warning is the whole four seconds.
    sub = nrm(filt(noise(n, -6, rng), lo=16, hi=80, order=3)) * (0.12 + 0.88 * k ** 1.5)
    tone = osc(22 + 14 * k ** 2) * (0.1 + 0.9 * k ** 1.3) * 0.9
    f = curve([0, 2.0, 4.0, 5.2], [28, 34, 50, 44], n, 0.5) * (1 + 0.05 * smooth(n, 5, rng))
    saw = osc(f, shape='saw') + 0.6 * osc(f * 0.5, shape='saw')
    groan = np.tanh(1.5 * peak(filt(saw, lo=20, hi=420, peak=(170, 3, 3.0)))) * np.clip((t - 1.2) / 2.5, 0, 1) ** 1.5 * 0.5
    rush = nrm(filt(noise(n, -4, rng), lo=60, hi=700)) * np.clip((t - 2.6) / 2.2, 0, 1) ** 2 * 0.6
    x = (sub + tone + groan + rush) * np.clip((5.2 - t) / 0.45, 0, 1)
    return level(_short_tail(presence(cave(x, rt=2.0, wet=0.3, lp=900, rng=rng), 0.6), 5.6, 0.6), -1, -14, fade=0.01)


def maw_shut_a(rng):
    """The maw shuts behind the swallowed: the water sucked in past them for half a second, the jaws meeting (a blow,
    a crack, the teeth clattering shut), and then the inside of it: dull, close, a swallow going down."""
    n = samples(1.5)
    t = np.arange(n) / SR
    k = np.clip(t / 0.55, 0, 1)
    x = nrm(vfilt(noise(n, -3, rng), 200 + 900 * k ** 2, width=0.5)) * k ** 2 * (t < 0.56) * 0.45
    put(x, thump(0.9, 90, 24, 0.22, rng, click=1.0) * 1.5, 0.55)
    put(x, nrm(filt(rng.normal(size=samples(0.25)), lo=300, hi=5000)) * env(samples(0.25), 0.0005, 0.03) * 0.7, 0.55)
    x += snaps(n, [(0.55 + rng.uniform(-0.03, 0.09), rng.uniform(0.4, 1.0)) for _ in range(9)], rng, 700, 4000) * 2.0
    inside = np.clip((t - 0.6) / 0.05, 0, 1) * np.clip((1.45 - t) / 0.6, 0, 1)
    x += gulp(n, 260, 0.62, 0.2, rng) * inside * 0.35 + osc(34 - 8 * np.clip(t - 0.6, 0, 1)) * inside * 0.5
    return level(_short_tail(presence(x, 0.5), 1.5, 0.3), -1, -13, fade=0.002, drive=2.5)


# ---- the tunnels --------------------------------------------------------------------------------------------------

def _blow(n, rng, boom, cracks):
    """The body of the wall's blow: the boom, the burst of the rock and its cracks running off."""
    x = np.zeros(n)
    put(x, boom * 1.6, 0.01)
    x += nrm(filt(rng.normal(size=n), lo=40, hi=1600)) * env(n, 0.001, 0.09) * 0.8
    hits = [(0.01, 1.0)] + [(0.01 + rng.uniform(0.03, 0.5), rng.uniform(0.2, 0.6)) for _ in range(cracks)]
    return x + peak(snaps(n, hits, rng, 700, 5500), 1.2)


def wall_blow_a(rng):
    """The creature rams the wall behind the swimmer: one colossal blow, the rock cracking, a groan of the wall
    taking it, stones and grit coming off the roof for two seconds."""
    n = samples(2.8)
    t = np.arange(n) / SR
    x = _blow(n, rng, thump(2.2, 85, 22, 0.45, rng, click=1.0), 8)
    debris = filt(grains(n, 120, (0.006, 0.04), (180, 2200), (0.1, 1.0), rng, width=0.6,
                         density_env=np.clip(t / 0.1, 0, 1) * np.exp(-t / 0.7)), hi=2800)
    x += peak(debris, 0.5)
    put(x, growl(1.6, 52, 30, rng, jitter=0.05, cutoff=380) * swell(samples(1.6), 0.1, 1.3) * 0.4, 0.25)
    return level(presence(cave(np.tanh(1.2 * x), rt=2.2, wet=0.4, lp=1800, rng=rng), 0.5), -0.8, -12, fade=0.002)


def wall_blow_b(rng):
    """The same blow as a thing struck: the wall rings like a slab of stone (a low dull note, its partials apart),
    and the creature's head is heard drawing back off it; fewer stones."""
    n = samples(2.8)
    t = np.arange(n) / SR
    x = _blow(n, rng, thump(2.0, 95, 26, 0.35, rng, click=1.0), 5)
    ring = sum(a * (np.sin(2 * np.pi * 61 * r * t) + np.sin(2 * np.pi * 61 * r * 1.012 * t)) * np.exp(-t / dd)
               for r, a, dd in ((1.0, 1.0, 0.9), (2.32, 0.5, 0.5), (3.85, 0.25, 0.3), (5.6, 0.12, 0.2)))
    x += filt(ring, hi=600) * np.clip(t / 0.02, 0, 1) * 0.35
    scrape = nrm(vfilt(noise(n, -4, rng), curve([0, 0.5, 2.8], [500, 260, 110], n, 0.3), width=0.4))
    x += scrape * swell(n, 0.5, 1.8) * np.clip((t - 0.35) / 0.4, 0, 1) * 0.25
    debris = filt(grains(n, 50, (0.006, 0.04), (180, 2200), (0.1, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.5)), hi=2800)
    x += peak(debris, 0.3)
    return level(presence(cave(np.tanh(1.2 * x), rt=2.4, wet=0.45, lp=1600, rng=rng), 0.5), -0.8, -12, fade=0.002)


def hole_shut_a(rng):
    """The hole's mouth falls shut behind the swimmer: the wall's rock grinding into place, a block's dull stop, grit
    settling after it."""
    n = samples(1.0)
    t = np.arange(n) / SR
    slide = np.clip(t / 0.3, 0, 1) * (t < 0.32)
    x = peak(filt(grains(n, 700, (0.002, 0.008), (300, 2500), (0.2, 1.0), rng, width=0.6, density_env=slide), hi=2500), 0.5)
    put(x, thump(0.6, 80, 34, 0.12, rng, click=0.8), 0.3)
    grit = filt(grains(n, 60, (0.004, 0.02), (300, 1800), (0.1, 0.6), rng, width=0.6,
                       density_env=np.clip((t - 0.3) / 0.05, 0, 1) * np.exp(-np.clip(t - 0.3, 0, None) / 0.25)), hi=2400)
    x += peak(grit, 0.25)
    return level(presence(cave(x, rt=0.9, wet=0.3, lp=1800, rng=rng), 0.5), -2, -17, fade=0.003)


def tunnel_bed_a(rng):
    """Loop: water shut in rock: close and pressing, a narrow dull murmur whose colour drifts, a slow throb of
    pressure, now and then a tick of something small far along the tunnel."""
    n = samples(16)
    src = noise(n, -5, rng)
    x = np.zeros(n)
    for fc in (90, 150, 240):
        x += nrm(spectrum_filter(src, lo=fc / 1.4, hi=fc * 1.4, peak=(fc, 3, 2.5), order=2)) * (0.5 + 0.5 * plfo(n, 0.15, rng)) ** 2
    sub = spectrum_filter(noise(n, -6, rng), lo=18, hi=55, order=3) * (0.6 + 0.4 * (0.5 + 0.5 * pcos(n, 8, 0.3)) ** 2)
    ticks = grains(n, 1.2, (0.002, 0.006), (1500, 4000), (0.2, 1.0), rng, width=0.3, circular=True)
    x = nrm(x) * 0.5 + nrm(sub) * 0.8 + peak(ticks, 0.25)
    x = cave(x, rt=1.6, wet=0.45, lp=1200, circular=True, rng=rng)
    return level(presence(x, 0.3, circular=True), -5, -20, loop=True)


def air_bed_a(rng):
    """Loop: air under rock (a pocket, the lamp room, the cave): all but silent, the hollow of the place, water
    dripping somewhere, the water's edge lapping slow."""
    n = samples(12)
    tone = spectrum_filter(noise(n, -4, rng), lo=120, hi=600, order=2) * (0.7 + 0.3 * plfo(n, 0.2, rng))
    drips = np.zeros(n)
    for _ in range(9):
        m = samples(0.09)
        tt = np.arange(m) / SR
        dr = np.sin(2 * np.pi * rng.uniform(900, 2400) * (1 + 0.5 * np.exp(-tt / 0.01)) * tt) * np.exp(-tt / rng.uniform(0.012, 0.03))
        place(drips, dr * rng.uniform(0.3, 1.0), int(rng.integers(n)))
    laps = np.zeros(n)
    for _ in range(4):
        m = samples(rng.uniform(1.2, 2.0))
        lap = spectrum_filter(noise(m, -4, rng), lo=180, hi=700, order=2) * swell(m, m / SR * 0.4, m / SR * 0.5)
        place(laps, nrm(lap) * rng.uniform(0.5, 1.0), int(rng.integers(n)))
    x = nrm(tone) * 0.35 + drips * 0.6 + nrm(laps) * 0.3
    return level(cave(x, rt=1.8, wet=0.4, lp=4000, circular=True, rng=rng), -8, -28, loop=True)


def ink_creep_a(rng):
    """Loop: the ink going over rock: a fine wet crackle, crawling, thick with tiny bubbles, never even."""
    n = samples(6)
    dens = 0.25 + 0.75 * (0.5 + 0.5 * plfo(n, 1.2, rng)) ** 1.5
    fine = grains(n, 420, (0.002, 0.007), (500, 3200), (0.05, 1.0), rng, width=0.5, circular=True, density_env=dens)
    wet = np.zeros(n)
    for _ in range(26):
        b = bubble(rng.uniform(250, 700), rng.uniform(0.02, 0.05), rise=rng.uniform(1.3, 2.0))
        place(wet, b * rng.uniform(0.2, 0.8), int(rng.integers(n)))
    x = spectrum_filter(fine, hi=3500, order=2) + wet * 0.5
    return level(cave(x, rt=0.5, wet=0.2, lp=3000, circular=True, rng=rng), -6, -24, loop=True, drive=2)


def _oil_low(n, rng):
    return nrm(spectrum_filter(noise(n, -6, rng), lo=18, hi=60, order=3))


def oil_near_a(rng):
    """Loop: the oil creature coming, by how near it is: seething. Slow thick bubbles breaking in it one over
    another, the low flow of its body through the tunnel, a weight under both. No voice: it is not an animal."""
    n = samples(8)
    x = np.zeros(n)
    for _ in range(34):
        b = bubble(rng.uniform(55, 170), rng.uniform(0.14, 0.32), rise=rng.uniform(1.3, 1.8))
        place(x, b * rng.uniform(0.3, 1.0), int(rng.integers(n)))
    src = noise(n, -5, rng)
    flow = np.zeros(n)
    for fc in (70, 140, 260):
        flow += nrm(spectrum_filter(src, lo=fc / 1.5, hi=fc * 1.5, peak=(fc, 3, 2.5), order=2)) * (0.4 + 0.6 * plfo(n, 0.3, rng)) ** 2
    y = nrm(spectrum_filter(x, hi=900, order=2)) * 0.5 + nrm(flow) * 0.5 + _oil_low(n, rng) * 0.5
    y = cave(y, rt=0.9, wet=0.25, lp=1200, circular=True, rng=rng)
    return level(presence(y, 0.4, circular=True), -4, -17, loop=True)


def oil_near_b(rng):
    """Loop: the same as a thing that breathes: a slow wet breath in and out through something thick, three to the
    loop, small wet clicks where each turns, a low rough note under it that swells with the breath."""
    n = samples(8)
    breath = 0.5 - 0.5 * pcos(n, 3, np.pi / 2)
    moving = 0.25 + 0.75 * np.abs(pcos(n, 3)) ** 0.7
    air = nrm(pvfilt(noise(n, -4, rng), 180 + 340 * breath, width=0.4)) * moving
    clicks = grains(n, 30, (0.002, 0.006), (800, 2600), (0.2, 1.0), rng, width=0.4, circular=True,
                    density_env=(1 - np.abs(pcos(n, 3))) ** 3)
    low = psaw_voice(np.full(n, cyc(33, n)) * (1 + 0.04 * plfo(n, 0.5, rng)), ((150, 4, 3.0), (380, 5, 2.0)), 300, rng)
    y = air * 0.6 + peak(clicks, 0.25) + low * (0.4 + 0.6 * breath) * 0.3 + _oil_low(n, rng) * 0.4
    y = cave(y, rt=0.9, wet=0.25, lp=1500, circular=True, rng=rng)
    return level(presence(y, 0.4, circular=True), -4, -17, loop=True)


def oil_near_c(rng):
    """Loop: the same as a swarm: countless tiny wet ticks, as of things moving in it, thickening and thinning, over
    a low drone; nothing in it that is one creature."""
    n = samples(8)
    dens = 0.15 + 0.85 * (0.5 + 0.5 * plfo(n, 1.5, rng)) ** 2
    ticks = grains(n, 900, (0.001, 0.003), (1400, 5200), (0.05, 1.0), rng, width=0.4, circular=True, density_env=dens)
    wet = grains(n, 60, (0.004, 0.012), (300, 900), (0.2, 1.0), rng, width=0.5, circular=True, density_env=dens)
    drone = posc(np.full(n, 36.0) * (1 + 0.05 * plfo(n, 0.3, rng))) + _oil_low(n, rng) * 0.7
    y = nrm(spectrum_filter(ticks, hi=4500, order=2)) * 0.35 + nrm(wet) * 0.2 + drone * 0.5
    y = cave(y, rt=0.7, wet=0.2, lp=3000, circular=True, rng=rng)
    return level(presence(y, 0.4, circular=True), -4, -17, loop=True, drive=2)


def oil_gulp_a(rng):
    """One great slow bubble breaking in the oil creature, and a small one after: heard now and then from where it
    is, oftener the nearer."""
    n = samples(0.7)
    x = np.zeros(n)
    put(x, bubble(rng.uniform(60, 95), rng.uniform(0.22, 0.32), rise=rng.uniform(1.5, 2.0), decay=0.12), 0.0)
    put(x, bubble(rng.uniform(110, 170), 0.12, rise=1.7) * rng.uniform(0.3, 0.5), rng.uniform(0.28, 0.4))
    return level(presence(cave(filt(x, hi=900), rt=0.8, wet=0.25, lp=900, rng=rng), 0.5), -3, -19, fade=0.004, drive=2)


def oil_sear_a(rng):
    """Loop: the oil seared by the ultraviolet: a wet hiss fluttering fast, the crackle of its surface giving way, and
    thin in it something like a squeal, wavering: it is hurt."""
    n = samples(4)
    hiss = spectrum_filter(noise(n, 0, rng), lo=2200, hi=7500, order=2) * (0.55 + 0.45 * plfo(n, 14, rng))
    crack = grains(n, 300, (0.001, 0.004), (700, 3000), (0.1, 1.0), rng, width=0.5, circular=True)
    squeal = posc(cyc(2300, n) * (1 + 0.03 * plfo(n, 6, rng) + 0.02 * pcos(n, 9))) * (0.5 + 0.5 * plfo(n, 4, rng)) ** 2
    y = nrm(hiss) * 0.6 + nrm(crack) * 0.25 + squeal * 0.12
    return level(spectrum_filter(y, hi=8000, order=2), -6, -23, loop=True)


def oil_recoil_a(rng, slap=1.0):
    """The light finds the oil: it flinches. A burst of hiss, a wet slap as it pulls back, a squeal falling away."""
    n = samples(0.8)
    t = np.arange(n) / SR
    hiss = nrm(filt(noise(n, 0, rng), lo=1800, hi=7000)) * env(n, 0.004, 0.12)
    slap_ = nrm(filt(rng.normal(size=n), lo=120, hi=900)) * env(n, 0.002, 0.03)
    f = 1100 + 2100 * np.exp(-t / 0.18)
    squeal = osc(f * (1 + 0.04 * np.sin(2 * np.pi * 17 * t))) * env(n, 0.01, 0.2) * 0.25
    return level(cave(hiss * 0.6 + slap_ * 0.5 * slap + squeal, rt=0.6, wet=0.2, lp=5000, rng=rng), -3, -19, fade=0.002)


def oil_pour_a(rng):
    """The oil let loose into the hole after the swimmer: a heavy thick surge pouring in, great bubbles going with
    it, its note sinking as it fills the way."""
    n = samples(2.2)
    t = np.arange(n) / SR
    x = gulp(n, 380, 0.2, 0.7, rng, width=0.4) * swell(n, 0.25, 1.6) * 0.6
    x += nrm(filt(noise(n, -6, rng), lo=25, hi=140)) * swell(n, 0.3, 1.5) * 0.5
    for _ in range(7):
        put(x, bubble(rng.uniform(60, 150), rng.uniform(0.15, 0.3), rise=1.6) * rng.uniform(0.6, 1.4), rng.uniform(0.15, 1.5))
    return level(presence(cave(filt(x, hi=1100), rt=1.4, wet=0.3, lp=1000, rng=rng), 0.5), -2, -16, fade=0.004, drive=2)


def bar_well_a(rng):
    """An oil wells out of its side way to bar a crossing, somewhere ahead: thick glugs coming one on another, each
    lower and larger than the last, as the junction fills."""
    n = samples(1.9)
    x = nrm(filt(noise(n, -6, rng), lo=30, hi=200)) * swell(n, 0.5, 1.0) * 0.3
    at = 0.05
    for i in range(7):
        put(x, bubble(rng.uniform(150, 180) * 0.86 ** i, 0.14 + 0.02 * i, rise=1.7) * (0.5 + 0.1 * i), at)
        at += rng.uniform(0.16, 0.26)
    return level(presence(cave(filt(x, hi=1000), rt=1.6, wet=0.4, lp=900, rng=rng), 0.5), -2, -17, fade=0.004, drive=2)


def oil_take_a(rng):
    """The oil has the swimmer: it comes over them in one wet rush, slaps shut, and the world is cut off: a low
    swallow, pressure, nothing. Over within a second."""
    n = samples(1.1)
    t = np.arange(n) / SR
    k = np.clip(t / 0.16, 0, 1)
    x = nrm(vfilt(noise(n, -3, rng), 250 + 1300 * k, width=0.5)) * k ** 2 * (t < 0.17) * 0.5
    put(x, nrm(filt(rng.normal(size=samples(0.3)), lo=60, hi=700)) * env(samples(0.3), 0.002, 0.05) * 0.9, 0.16)
    put(x, thump(0.7, 70, 28, 0.2, rng, click=0.3), 0.16)
    inside = np.clip((t - 0.2) / 0.05, 0, 1) * np.clip((1.05 - t) / 0.5, 0, 1)
    x += gulp(n, 240, 0.22, 0.18, rng) * inside * 0.35 + osc(33 - 7 * np.clip(t - 0.2, 0, 1)) * inside * 0.45
    return level(_short_tail(presence(x, 0.5), 1.1, 0.3), -1.5, -14, fade=0.002, drive=2.5)


def cave_collapse_a(rng):
    """The cave's roof comes down: a crack, then the rumble of it swelling, rubble raining, great pieces landing at
    ragged moments, and the whole dying away as the dust settles (the pieces' own knocks are the game's)."""
    n = samples(6.8)
    t = np.arange(n) / SR
    body = curve([0, 0.4, 2.5, 4.4, 6.8], [0.25, 0.6, 1.0, 0.85, 0.0], n, 0.5)
    low = nrm(filt(noise(n, -6, rng), lo=18, hi=110, order=3)) * body
    roar = nrm(filt(noise(n, -4.5, rng), lo=60, hi=900)) * body ** 2 * 0.5
    rubble = filt(grains(n, 220, (0.006, 0.04), (180, 2600), (0.1, 1.0), rng, width=0.6, density_env=np.clip(body, 0, 1)), hi=3000)
    x = low + roar + peak(rubble, 0.45) + peak(snaps(n, [(0.02, 1.0), (0.09, 0.5), (0.21, 0.35)], rng, 700, 5000), 0.9)
    put(x, thump(1.4, 80, 26, 0.3, rng, click=0.8), 0.02)
    for _ in range(9):
        put(x, thump(1.0, rng.uniform(55, 80), rng.uniform(24, 32), rng.uniform(0.15, 0.3), rng, click=0.5) * rng.uniform(0.4, 0.9),
            rng.uniform(0.5, 4.6))
    return level(presence(cave(np.tanh(1.2 * x), rt=2.4, wet=0.4, lp=2200, rng=rng), 0.5), -0.8, -13, fade=0.01)


# ---- the belly's ending, home, the lair -------------------------------------------------------------------------

def oil_rise_a(rng):
    """Something comes up out of the oil (a creature of the belly, a lair's oil welling): the oil lifting and
    parting, slow, its note rising as it opens, a few drops falling back."""
    n = samples(1.8)
    t = np.arange(n) / SR
    fc = 130 + 330 * np.clip(t / 1.2, 0, 1) ** 1.5
    x = nrm(vfilt(noise(n, -4, rng), fc, width=0.4)) * swell(n, 0.5, 0.9) * 0.6
    for _ in range(5):
        put(x, bubble(rng.uniform(90, 220), rng.uniform(0.08, 0.16), rise=1.7) * rng.uniform(0.6, 1.2), rng.uniform(0.1, 1.0))
    for _ in range(6):
        put(x, bubble(rng.uniform(500, 1100), 0.03, rise=1.5) * rng.uniform(0.15, 0.4), rng.uniform(1.0, 1.7))
    return level(cave(filt(x, hi=1800), rt=0.8, wet=0.2, lp=1500, rng=rng), -3, -19, fade=0.004, drive=2)


def oil_swallow_a(rng):
    """The oil takes what was chosen, gently: it wells up round it and draws it down, slow glugs sinking, closing
    over with a soft suck."""
    n = samples(2.2)
    x = gulp(n, 340, 0.5, 0.6, rng, width=0.4) * swell(n, 0.5, 1.4) * 0.5
    at = 0.45
    for i in range(5):
        put(x, bubble(rng.uniform(120, 140) * 0.85 ** i, 0.16, rise=1.6) * 1.4 * 0.85 ** i, at)
        at += rng.uniform(0.24, 0.36)
    m = samples(0.5)
    put(x, nrm(filt(noise(m, -3, rng), lo=150, hi=420)) * swell(m, 0.3, 0.2) * 0.2, 1.65)
    return level(cave(filt(x, hi=1200), rt=0.9, wet=0.22, lp=900, rng=rng), -3, -19, fade=0.004, drive=2)


def cache_open_a(rng):
    """A rubble cache broken open: its stones crumbling apart, and what it held tumbling out: wood, metal, a little
    glass among the knocks."""
    n = samples(1.1)
    t = np.arange(n) / SR
    x = peak(filt(grains(n, 260, (0.004, 0.03), (200, 2400), (0.1, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.22)), hi=3000), 0.6)
    put(x, thump(0.5, 90, 45, 0.08, rng, click=0.8) * 0.6, 0.0)
    for _ in range(12):
        put(x, block_hit(rng, glass=0.15) * 0.5, rng.uniform(0.05, 0.6))
    return level(cave(x, rt=0.5, wet=0.15, lp=4000, rng=rng), -3, -18, fade=0.003)


def light_enter_a(rng):
    """Into the light: its tone blooms over the walker as the white of it closes round them (the light's own note, a
    fifth and an octave opening over it) and is let go again within a second, before the way home."""
    n = samples(1.0)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for f, a, late in ((293.66, 1.0, 0.0), (440.0, 0.6, 0.12), (587.33, 0.45, 0.24), (880.0, 0.2, 0.34)):
        tone = osc(np.full(n, f), rng.uniform(0, 6.3)) + osc(np.full(n, f * 1.003), rng.uniform(0, 6.3))
        x += a * tone * np.clip((t - late) / 0.2, 0, 1)
    air = nrm(filt(noise(n, -3, rng), lo=800, hi=5000)) * 0.03
    x = (nrm(x) + air) * np.clip(t / 0.02, 0, 1) * swell(n, 0.0001, 0.45) * (0.35 + 0.65 * np.clip(t / 0.5, 0, 1))
    return level(_short_tail(cave(x, rt=1.0, wet=0.3, lp=5000, rng=rng), 1.0, 0.3), -6, -20, fade=0.004)


def oil_surface_a(rng):
    """The head comes up out of the oil: it lets go with a thick peel, opening, and runs off in drops."""
    n = samples(1.3)
    t = np.arange(n) / SR
    fc = 150 * (1 + 4.5 * np.clip(t / 0.35, 0, 1) ** 2)
    x = nrm(vfilt(noise(n, -3, rng), fc, width=0.4)) * env(n, 0.03, 0.14, hold=0.12) * 0.6
    put(x, bubble(210, 0.07, rise=2.4) * 1.2, 0.3)
    for _ in range(9):
        put(x, bubble(rng.uniform(600, 1500), 0.025, rise=1.5) * rng.uniform(0.15, 0.4) * 0.8, rng.uniform(0.4, 1.2))
    return level(cave(filt(x, hi=3000), rt=0.5, wet=0.15, lp=3000, rng=rng), -4, -21, fade=0.004, drive=2)


def _stain(n, rng, dens, fc):
    """The oil moving over ground: the ink's fine wet crackle by its density curve, a thick flow whose note follows
    the curve fc."""
    fine = filt(grains(n, 420, (0.002, 0.007), (500, 3200), (0.05, 1.0), rng, width=0.5, density_env=dens), hi=3500)
    flow = nrm(vfilt(noise(n, -4, rng), fc, width=0.45)) * dens
    return peak(fine, 0.5) + flow * 0.3


def stain_spread_a(rng):
    """The oil spreads over the ground from a middle (the pool where one is taken, the stain at home): a wet
    crawling outward, thickest as it starts, thinning as its edge slows."""
    n = samples(3.2)
    t = np.arange(n) / SR
    dens = np.clip(t / 0.25, 0, 1) * np.exp(-t / 1.3) + 0.05 * (t < 2.8)
    x = _stain(n, rng, dens, curve([0, 1.0, 3.2], [260, 180, 140], n, 0.3))
    put(x, bubble(120, 0.18, rise=1.6) * 0.9, 0.05)
    return level(cave(x, rt=0.6, wet=0.2, lp=3000, rng=rng), -4, -22, fade=0.004, drive=2)


def stain_recede_a(rng):
    """The oil draws back into the ground: the same crawl run inward, gathering, its note rising as it closes, and
    a last soft suck where it goes."""
    n = samples(2.7)
    t = np.arange(n) / SR
    dens = 0.15 + 0.85 * np.clip(t / 2.2, 0, 1) ** 2 * (t < 2.25)
    x = _stain(n, rng, dens, curve([0, 1.5, 2.3, 2.7], [140, 200, 420, 300], n, 0.2))
    m = samples(0.45)
    put(x, nrm(filt(noise(m, -3, rng), lo=150, hi=500)) * swell(m, 0.3, 0.12) * 0.35, 2.05)
    put(x, bubble(95, 0.16, rise=1.5) * 0.9, 2.3)
    return level(cave(x, rt=0.6, wet=0.2, lp=3000, rng=rng), -4, -22, fade=0.004, drive=2)


def lair_breath_a(rng):
    """Loop: a lair, heard from its rim: air moving through wet ground, low, with no rhythm of its own (the game
    swells and sinks it with the stain's own breath), the oil ticking and settling in it."""
    n = samples(8)
    src = noise(n, -5, rng)
    x = np.zeros(n)
    for fc in (70, 120, 210, 340):
        x += nrm(spectrum_filter(src, lo=fc / 1.5, hi=fc * 1.5, peak=(fc, 2, 2.0), order=2)) * (0.5 + 0.5 * plfo(n, 0.25, rng)) ** 1.5
    wet = grains(n, 14, (0.004, 0.014), (300, 1400), (0.2, 1.0), rng, width=0.5, circular=True)
    y = nrm(x) * 0.6 + _oil_low(n, rng) * 0.6 + peak(wet, 0.25)
    y = cave(y, rt=1.2, wet=0.3, lp=1200, circular=True, rng=rng)
    return level(presence(y, 0.4, circular=True), -4, -17, loop=True)


def lair_breath_b(rng):
    """Loop: the same as something vast asleep under it: a very low rough note, held, hardly a voice, the oil's slow
    bubbles over it."""
    n = samples(8)
    f = np.full(n, cyc(27.5, n)) * (1 + 0.03 * plfo(n, 0.4, rng))
    voice = psaw_voice(f, ((140, 4, 3.0), (330, 5, 2.0)), 260, rng) * (0.7 + 0.3 * plfo(n, 0.3, rng))
    bubbles = np.zeros(n)
    for _ in range(12):
        place(bubbles, bubble(rng.uniform(60, 150), rng.uniform(0.14, 0.3), rise=1.6) * rng.uniform(0.3, 1.0), int(rng.integers(n)))
    y = voice * 0.6 + _oil_low(n, rng) * 0.6 + nrm(spectrum_filter(bubbles, hi=800, order=2)) * 0.3
    y = cave(y, rt=1.5, wet=0.35, lp=900, circular=True, rng=rng)
    return level(presence(y, 0.5, circular=True), -4, -17, loop=True)


def lair_grow_a(rng):
    """A lair grows a stage: the ground under it gives with a deep knock and groans as it sinks, and the oil is heard
    spreading wider."""
    n = samples(4.5)
    t = np.arange(n) / SR
    x = np.zeros(n)
    put(x, thump(1.6, 60, 23, 0.4, rng, click=0.5) * 1.2, 0.05)
    put(x, growl(3.2, 38, 24, rng, jitter=0.06, cutoff=380) * swell(samples(3.2), 0.6, 2.2) * 0.6, 0.3)
    x += nrm(filt(noise(n, -6, rng), lo=20, hi=100, order=3)) * swell(n, 0.4, 3.5) * 0.5
    dens = np.clip((t - 0.8) / 0.6, 0, 1) * np.exp(-np.clip(t - 1.4, 0, None) / 1.4)
    x += _stain(n, rng, dens, curve([0, 2.0, 4.5], [240, 170, 130], n, 0.4)) * 0.35
    return level(presence(cave(x, rt=2.2, wet=0.4, lp=1400, rng=rng), 0.6), -1.5, -16, fade=0.01)


# ---- the second round: the owner's marks of 2026-11-14 (new variants beside the old, to be compared) ------------

def mlp(x, fc, circular=False):
    """A low-pass whose corner follows the curve fc (a few fixed ones crossfaded): the world going dull as a head
    goes under, opening as it comes up."""
    centres = np.geomspace(np.min(fc) / 1.2, np.max(fc) * 1.2, 10)
    out = np.zeros(len(x))
    wsum = np.zeros(len(x))
    for c in centres:
        w = np.exp(-(np.log(fc / c) / 0.3) ** 2)
        out += w * (spectrum_filter(x, lo=25, hi=c, order=2) if circular else filt(x, lo=25, hi=c, order=2, pad=0.2))
        wsum += w
    return out / (wsum + 1e-9)


def stroke(m, f0, fall, rng, width=0.4, slope=-4):
    """Thick wet noise whose resonance moves from f0 by the share {@code fall} over its length (negative: rises)."""
    tt = np.arange(m) / SR
    return nrm(vfilt(noise(m, slope, rng), f0 * (1 - fall * tt / max(tt[-1], 1e-9)), width=width))


def plain_calm_d(rng):
    """Stillness: the faintest even air low over the plain, its colour changing slowly, no gust at all."""
    n = samples(24)
    air = spectrum_filter(noise(n, -4.5, rng), lo=60, hi=700, order=2)
    high = spectrum_filter(noise(n, -3, rng), lo=400, hi=1800, order=2)
    x = nrm(air) + nrm(high) * (0.12 + 0.05 * pcos(n, 1, rng.uniform(0, 6.3)))
    return level(x * (1 + 0.04 * plfo(n, 0.05, rng)), -14, -32, loop=True)


def plain_calm_e(rng):
    """Far hush: open air heard from very far, soft and level, the low room of the sky under it."""
    n = samples(24)
    hush = spectrum_filter(noise(n, -3, rng), lo=250, hi=2400, order=2)
    room = spectrum_filter(noise(n, -6, rng), lo=35, hi=160, order=3)
    x = cave(nrm(hush) * 0.5 + nrm(room) * 0.6, rt=3.0, wet=0.35, lp=1800, circular=True, rng=rng)
    return level(x * (1 + 0.05 * pcos(n, 2, rng.uniform(0, 6.3))), -14, -32, loop=True)


def plain_calm_f(rng):
    """Warm stillness: c's chord, an octave lower, softer and darker, hanging still in air that does not move."""
    n = samples(24)
    t = np.arange(n)
    pad = np.zeros(n)
    for f, a in ((98.0, 1.0), (146.8, 0.6), (196.0, 0.35), (293.7, 0.15)):
        k = round(f * n / SR)
        pad += a * (np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + np.sin(2 * np.pi * (k + 1) * t / n + rng.uniform(0, 6.3)))
    air = spectrum_filter(noise(n, -5, rng), lo=60, hi=500, order=2)
    x = spectrum_filter(nrm(pad) * 0.3 + nrm(air) * 0.7, hi=1500, order=2)
    return level(cave(x, rt=3.0, wet=0.35, lp=1500, circular=True, rng=rng), -14, -32, loop=True)


def eye_open_d(rng):
    """Under water: the pressure of something vast opening close by, a dull push through the water and a deep drop
    under it; muffled, no click anywhere."""
    n = samples(0.95)
    t = np.arange(n) / SR
    push = filt(noise(n, -4, rng), lo=40, hi=420) * swell(n, 0.04, 0.6)
    drop = osc(26 + 44 * np.exp(-t / 0.18)) * swell(n, 0.02, 0.7)
    skin = vfilt(noise(n, -3, rng), 420 * (0.4 + 0.6 * np.exp(-t / 0.15)), width=0.35) * env(n, 0.03, 0.12)
    x = nrm(push) * 0.45 + drop * 0.9 + nrm(skin) * 0.3
    return level(_short_tail(presence(cave(filt(x, hi=700), rt=1.0, wet=0.3, lp=500, rng=rng), 0.4)), -2.5, -18, fade=0.003, drive=2)


def eye_open_e(rng):
    """Under water: a huge lid sliding open, a slow muffled groan of skin over skin, the water shoved aside, a deep
    soft thud as it stops."""
    n = samples(0.95)
    x = np.zeros(n)
    put(x, peak(filt(creak(0.6, 160, 40, 18, rng), hi=600), 0.7), 0.0)
    x += nrm(filt(noise(n, -4, rng), lo=60, hi=350)) * swell(n, 0.1, 0.5) * 0.35
    put(x, thump(0.5, 52, 30, 0.2, rng, click=0.0) * 0.9, 0.42)
    return level(_short_tail(presence(cave(filt(x, hi=800), rt=0.9, wet=0.3, lp=500, rng=rng), 0.4)), -2.5, -18, fade=0.003, drive=2)


def eye_open_f(rng):
    """Under water: the opening lets go of the water held in it: a soft heavy rush, a few big slow bubbles rolling
    away, the pressure pulsing once."""
    n = samples(0.95)
    t = np.arange(n) / SR
    x = nrm(filt(noise(n, -3, rng), lo=90, hi=650)) * swell(n, 0.05, 0.55) * 0.5
    for i in range(4):
        put(x, filt(bubble(rng.uniform(70, 130), rng.uniform(0.12, 0.2), rise=1.5), hi=500) * rng.uniform(0.5, 0.9),
            0.06 + 0.12 * i + rng.uniform(0, 0.05))
    x += osc(30 + 14 * np.exp(-t / 0.3)) * swell(n, 0.06, 0.6) * 0.7
    return level(_short_tail(presence(cave(filt(x, hi=750), rt=1.0, wet=0.3, lp=550, rng=rng), 0.4)), -2.5, -18, fade=0.003, drive=2)


def oil_step_d(rng):
    """A boot in thick oil: pressed in slowly (the oil's note sinking as it gives), and pulled out with a sticky suck
    and a soft pop as it lets go. No slap."""
    n = samples(0.75)
    k = rng.uniform(0.85, 1.15)
    x = np.zeros(n)
    m = samples(0.3)
    put(x, stroke(m, 320 * k, 0.5, rng) * swell(m, 0.05, 0.18) * 0.8, 0.0)
    at = rng.uniform(0.3, 0.38)
    m = samples(0.2)
    put(x, stroke(m, 260 * k, -1.6, rng, width=0.3, slope=-3) * swell(m, 0.08, 0.06) * 0.6, at)
    put(x, bubble(rng.uniform(150, 200) * k, rng.uniform(0.04, 0.06), rise=1.8) * 1.4, at + 0.17)
    return level(_short_tail(cave(filt(x, hi=1600), rt=0.4, wet=0.12, lp=1400, rng=rng), 1.0, 0.3), -3, -19, fade=0.004)


def oil_step_e(rng):
    """A boot in tar: a dull heavy press, then the long sticky stretch as it is pulled free (the oil clinging and
    creaking low), a small slow bubble closing the hole."""
    n = samples(0.8)
    k = rng.uniform(0.85, 1.15)
    x = nrm(filt(noise(n, -5, rng), lo=50, hi=300 * k)) * env(n, 0.025, 0.09) * 0.7
    put(x, peak(filt(creak(0.32, 230 * k, 70, 25, rng), lo=80, hi=900), 0.6), rng.uniform(0.2, 0.28))
    put(x, bubble(rng.uniform(110, 150) * k, rng.uniform(0.07, 0.1), rise=1.5) * 1.1, rng.uniform(0.55, 0.62))
    return level(_short_tail(cave(filt(x, hi=1400), rt=0.4, wet=0.12, lp=1300, rng=rng), 1.0, 0.3), -3, -19, fade=0.004)


def oil_step_f(rng):
    """Deep oil: the foot sinks in slowly (a low squelch going down), the oil sucks at it as it lifts (a deep
    drawn-out pull), two slow bubbles where it was."""
    n = samples(0.85)
    t = np.arange(n) / SR
    k = rng.uniform(0.85, 1.15)
    sink = vfilt(noise(n, -4.5, rng), 220 * k * (0.5 + 0.5 * np.exp(-t / 0.15)), width=0.45)
    x = nrm(sink) * env(n, 0.04, 0.14, hold=0.06) * 0.8
    m = samples(0.28)
    put(x, stroke(m, 140 * k, -1.2, rng, width=0.35) * swell(m, 0.12, 0.08) * 0.55, rng.uniform(0.3, 0.36))
    for i in range(2):
        put(x, bubble(rng.uniform(90, 130) * k, rng.uniform(0.08, 0.12), rise=1.6) * (0.9 - 0.3 * i),
            0.62 + 0.09 * i + rng.uniform(0, 0.03))
    return level(_short_tail(cave(filt(x, hi=1200), rt=0.45, wet=0.14, lp=1100, rng=rng), 1.05, 0.3), -3, -19, fade=0.004)


def oil_plunge_d(rng):
    """The oil closing over the head: the air's sound shut off softly (its highs first), a slow thick close, one low
    gulp, the muffled hush the sinking goes on in. Nothing struck."""
    n = samples(1.2)
    t = np.arange(n) / SR
    air = mlp(noise(n, -2, rng), 2500 * np.exp(-t / 0.12) + 220)
    x = nrm(air) * swell(n, 0.04, 0.6) * 0.5 + nrm(filt(noise(n, -5, rng), lo=40, hi=260)) * swell(n, 0.12, 0.7) * 0.5
    put(x, filt(bubble(78, 0.22, rise=1.7, decay=0.1), hi=500) * 0.9, 0.18)
    return level(_short_tail(cave(x, rt=0.6, wet=0.22, lp=800, rng=rng), 1.2, 0.5), -4, -20, fade=0.004)


def oil_plunge_e(rng):
    """Muffled away: the world above going dull and far in a breath (a low-pass closing over it), the oil's pressure
    in the ears. Nothing struck."""
    n = samples(1.0)
    t = np.arange(n) / SR
    world = mlp(noise(n, -2.5, rng), 3000 * np.exp(-t / 0.18) + 150)
    x = nrm(world) * swell(n, 0.06, 0.55) * 0.6 + osc(32 + 6 * np.exp(-t / 0.4)) * swell(n, 0.15, 0.6) * 0.5
    return level(_short_tail(cave(x, rt=0.5, wet=0.2, lp=900, rng=rng), 1.0, 0.45), -4, -21, fade=0.004)


def oil_plunge_f(rng):
    """Swallowed: the oil takes the head in one slow thick gulp (its note sinking), two soft deep bubbles, the hush
    flowing on into the sinking."""
    n = samples(1.3)
    x = gulp(n, 300, 0.05, 0.25, rng, width=0.4) * swell(n, 0.08, 0.8) * 0.7
    put(x, filt(bubble(70, 0.25, rise=1.6, decay=0.12), hi=450) * 0.8, 0.25)
    put(x, filt(bubble(95, 0.16, rise=1.5), hi=450) * 0.45, 0.55)
    return level(_short_tail(cave(filt(x, hi=900), rt=0.6, wet=0.22, lp=700, rng=rng), 1.3, 0.5), -4, -20, fade=0.004)


def oil_surface_d(rng):
    """Out of the oil: it lets the head go slowly and thickly (a heavy peel, its note rising), one soft deep pop as
    the face clears, a few slow heavy drips."""
    n = samples(1.4)
    t = np.arange(n) / SR
    peel = vfilt(noise(n, -4, rng), 120 * (1 + 3.2 * np.clip(t / 0.45, 0, 1) ** 1.5), width=0.4)
    x = nrm(peel) * env(n, 0.06, 0.16, hold=0.18) * 0.6
    put(x, bubble(150, 0.1, rise=1.6), 0.42)
    for _ in range(5):
        put(x, bubble(rng.uniform(260, 520), rng.uniform(0.04, 0.07), rise=1.4) * rng.uniform(0.15, 0.35),
            rng.uniform(0.6, 1.25))
    return level(cave(filt(x, hi=1600), rt=0.5, wet=0.15, lp=1500, rng=rng), -4, -21, fade=0.004, drive=1.5)


def oil_surface_e(rng):
    """Up through it: the dull hush under the oil opening into the air above (a low-pass opening), the oil running
    off thick. No splash."""
    n = samples(1.3)
    t = np.arange(n) / SR
    x = nrm(mlp(noise(n, -2.5, rng), 250 + 1600 * np.clip(t / 0.5, 0, 1) ** 2)) * swell(n, 0.08, 0.7) * 0.5
    off = np.clip((t - 0.3) / 0.3, 0, 1) * np.exp(-np.clip(t - 0.6, 0, None) / 0.4)
    x += peak(filt(grains(n, 40, (0.02, 0.06), (180, 700), (0.2, 1.0), rng, width=0.5, density_env=off), hi=1000), 0.6)
    return level(_short_tail(cave(filt(x, hi=2000), rt=0.5, wet=0.15, lp=1800, rng=rng), 1.5, 0.5), -4, -21, fade=0.004, drive=1.5)


def oil_surface_f(rng):
    """Out of tar: a sticky stretch as the oil clings to the face (a low creak drawn out), a soft suck as it gives,
    drops falling back slowly."""
    n = samples(1.4)
    x = np.zeros(n)
    put(x, peak(filt(creak(0.45, 200, 50, 20, rng), lo=70, hi=900), 0.6), 0.0)
    m = samples(0.25)
    put(x, stroke(m, 180, -1.5, rng, width=0.35, slope=-3) * swell(m, 0.1, 0.08) * 0.5, 0.4)
    for _ in range(5):
        put(x, bubble(rng.uniform(240, 480), rng.uniform(0.04, 0.07), rise=1.4) * rng.uniform(0.15, 0.3),
            rng.uniform(0.7, 1.3))
    return level(cave(filt(x, hi=1500), rt=0.5, wet=0.15, lp=1400, rng=rng), -4, -21, fade=0.004, drive=1.5)


def wave_take_d(rng):
    """Caught by the wave, its front rounded: a's wall of ground shutting over the head with the blow's crack taken
    off (a soft rise, the burst kept low); still short and dry."""
    n = samples(0.65)
    t = np.arange(n) / SR
    burst = nrm(filt(rng.normal(size=n), lo=50, hi=700)) * env(n, 0.012, 0.05)
    rub = filt(grains(n, 400, (0.004, 0.02), (150, 1100), (0.2, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.08)), hi=1200)
    boom = thump(0.65, 72, 26, 0.17, rng, click=0.0)[:n] * np.clip(t / 0.012, 0, 1)
    x = np.tanh(1.2 * (boom * 1.2 + burst * 0.45 + peak(rub, 0.4)))
    return level(_short_tail(presence(x, 0.5), 0.65, 0.35), -1.5, -14, fade=0.004)


def wave_take_e(rng):
    """Caught by the wave: one round heavy whump of the ground closing (no crack: it rises over 15 ms), a dull
    rumble under it, the grit muffled; over before the dark is whole."""
    n = samples(0.7)
    t = np.arange(n) / SR
    whump = osc(30 + 50 * np.exp(-t / 0.06)) * np.clip(t / 0.015, 0, 1) * np.exp(-t / 0.18)
    rumble = nrm(filt(noise(n, -5, rng), lo=35, hi=320)) * env(n, 0.02, 0.12)
    grit = filt(grains(n, 260, (0.005, 0.02), (120, 800), (0.2, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.1)), hi=900)
    x = np.tanh(1.3 * (whump * 1.1 + rumble * 0.35 + peak(grit, 0.3)))
    return level(_short_tail(presence(x, 0.5), 0.7, 0.35), -1.5, -14, fade=0.004)


def wave_take_f(rng):
    """Caught by the wave: buried rather than struck: a soft heavy press of earth over the head, the pressure
    dropping deep, a muffled crunch."""
    n = samples(0.7)
    t = np.arange(n) / SR
    press = nrm(filt(noise(n, -4, rng), lo=40, hi=500)) * swell(n, 0.025, 0.5)
    drop = osc(24 + 46 * np.exp(-t / 0.1)) * swell(n, 0.02, 0.55)
    crunch = filt(grains(n, 300, (0.004, 0.018), (150, 900), (0.2, 1.0), rng, width=0.6, density_env=np.exp(-t / 0.12)), hi=1000)
    x = np.tanh(1.2 * (press * 0.4 + drop + peak(crunch, 0.35)))
    return level(_short_tail(presence(x, 0.5), 0.7, 0.35), -1.5, -14, fade=0.004)


def _pawl(rng, f, knock, decay=0.004):
    """One click of a ratchet's pawl: a small metal tick and the knock of the housing it is fixed in."""
    m = samples(0.05)
    tt = np.arange(m) / SR
    x = np.sin(2 * np.pi * f * tt + rng.uniform(0, 6.3)) * np.exp(-tt / decay)
    x += 0.5 * np.sin(2 * np.pi * f * 2.7 * tt) * np.exp(-tt / (decay / 2))
    c = samples(0.0008)
    x[:c] += rng.normal(size=c) * 0.6
    return x + knock * np.sin(2 * np.pi * rng.uniform(280, 420) * tt) * np.exp(-tt / 0.012)


def crank_d(rng):
    """Loop: a hand crank winding a spring: a turn every 1.2 s, five pawl clicks to it spaced as the arm pushes
    (closer in the middle of the stroke), each heavy and separate, a small creak of the handle as each turn begins,
    the faint strain of the spring under it. No whir."""
    n = samples(2.4)
    x = np.zeros(n)
    turn = n // 2
    for j in range(2):
        for i in range(5):
            u = (i + 0.5) / 5
            at = j * turn + int(turn * (u - 0.08 * np.sin(2 * np.pi * u)) + rng.integers(-150, 150))
            place(x, _pawl(rng, rng.uniform(1700, 2300), rng.uniform(0.5, 0.8)) * rng.uniform(0.7, 1.0), at)
        place(x, filt(creak(0.18, 600, 120, 60, rng), lo=300, hi=2000) * 0.25, j * turn)
    strain = spectrum_filter(noise(n, -4, rng), lo=120, hi=500, order=2) * (0.5 + 0.5 * pcos(n, 2, -np.pi / 2)) ** 2
    return level(peak(x, 1.0) * 0.8 + nrm(strain) * 0.06, -3, -24, loop=True)


def crank_e(rng):
    """Loop: winding a clockwork spring by hand: a slower turn (1.5 s), eight fine clicks to it whose note rises a
    little as the spring tightens within the turn, a small groan of the spring at the top of each turn."""
    n = samples(3.0)
    x = np.zeros(n)
    turn = n // 2
    for j in range(2):
        for i in range(8):
            u = (i + 0.5) / 8
            at = j * turn + int(turn * u + rng.integers(-120, 120))
            place(x, _pawl(rng, 1500 * (1 + 0.25 * u) * rng.uniform(0.97, 1.03), 0.7, decay=0.003) * (0.6 + 0.4 * u), at)
        g = samples(0.25)
        tt = np.arange(g) / SR
        place(x, np.sin(2 * np.pi * (180 + 40 * tt / 0.25) * tt) * swell(g, 0.08, 0.12) * 0.15, j * turn + int(turn * 0.85))
    return level(peak(x, 1.0), -3, -26, loop=True, drive=2)


def crank_f(rng):
    """Loop: a stiff dynamo turned by hand: three clunky clicks to a turn (a turn a second), each a deep knock with
    a short metal ring, the grip creaking under the hand, the effort in a low grind swelling with each push."""
    n = samples(2.0)
    x = np.zeros(n)
    turn = n // 2
    for j in range(2):
        for i in range(3):
            at = j * turn + int(turn * (i + 0.3) / 3 + rng.integers(-200, 200))
            place(x, _pawl(rng, rng.uniform(1100, 1400), 1.0, decay=0.006) * rng.uniform(0.8, 1.0), at)
        place(x, filt(creak(0.3, 450, 60, 30, rng), lo=200, hi=1500) * 0.3, j * turn + int(turn * 0.5))
    grind = spectrum_filter(noise(n, -5, rng), lo=60, hi=260, order=2) * (0.3 + 0.7 * (0.5 + 0.5 * pcos(n, 2, -np.pi / 2)))
    return level(peak(x, 1.0) * 0.8 + nrm(grind) * 0.12, -3, -24, loop=True)


def _buzz(n, f, rng, top=3500):
    """An electric buzz: the mains' note and its harmonics as a saw has them, band-limited (whole cycles over n, so
    it can sit in a loop)."""
    t = np.arange(n)
    x = np.zeros(n)
    for h in range(1, int(top / f)):
        x += np.sin(2 * np.pi * round(f * h * n / SR) * t / n + rng.uniform(0, 6.3)) / h
    return spectrum_filter(x, lo=150, hi=top, order=2)


def uv_on_d(rng):
    """The ultraviolet struck as an arc: the contact's click, the arc catching in a crackling burst and settling at
    once into its buzz."""
    n = samples(0.5)
    t = np.arange(n) / SR
    crackle = filt(grains(n, 600, (0.0005, 0.002), (2000, 7000), (0.1, 1.0), rng, width=0.5, density_env=np.exp(-t / 0.05)), hi=8000)
    x = click(n, rng, 900, 5000, 0.005) * 0.4 + peak(crackle, 0.5) + nrm(_buzz(n, 100, rng)) * np.clip((t - 0.02) / 0.03, 0, 1) * 0.12
    return level(ends(filt(x, hi=8000), 0.12), -6, -25, fade=0.002)


def uv_on_e(rng):
    """The ultraviolet struck as a gas tube: the starter's two small ticks, the tube catching in a flutter that
    steadies into its hum."""
    n = samples(0.6)
    t = np.arange(n) / SR
    x = click(n, rng, 1500, 6000, 0.003) * 0.4
    put(x, click(n, rng, 1500, 6000, 0.003) * 0.3, 0.09)
    flutter = 0.6 + 0.4 * np.sign(np.sin(2 * np.pi * 9 * t + 3 * smooth(n, 6, rng)))
    steady = np.clip((t - 0.35) / 0.15, 0, 1)
    x += nrm(_buzz(n, 100, rng, top=2400)) * np.clip((t - 0.16) / 0.04, 0, 1) * (flutter * (1 - steady) + steady) * 0.12
    return level(ends(filt(x, hi=7000), 0.12), -6, -25, fade=0.002)


def uv_on_f(rng):
    """The ultraviolet struck: a relay's soft clack, a high electric note running up, a short crackle as the lamp
    takes the charge."""
    n = samples(0.5)
    t = np.arange(n) / SR
    f = 1200 + 2000 * (1 - np.exp(-t / 0.08))
    tone = (osc(f) + 0.3 * osc(1.5 * f, 0.7)) * np.clip(t / 0.04, 0, 1) * (1 + 0.2 * np.sin(2 * np.pi * 100 * t))
    crackle = filt(grains(n, 300, (0.0005, 0.002), (2500, 7500), (0.1, 1.0), rng, width=0.5,
                          density_env=np.exp(-np.abs(t - 0.06) / 0.03)), hi=8000)
    x = click(n, rng, 800, 4000, 0.006) * 0.45 + tone * 0.15 + peak(crackle, 0.3)
    return level(ends(filt(x, hi=8000), 0.12), -6, -27, fade=0.002)


def uv_beam_d(rng):
    """Loop: the ultraviolet as an arc: a low electric buzz, rough and close (the mains' note and its harmonics),
    a sparse crackle of the arc in it. Quiet: held for seconds."""
    n = samples(4)
    buzz = nrm(_buzz(n, 100, rng, top=3000)) * (1 + 0.15 * plfo(n, 4, rng))
    crackle = grains(n, 40, (0.0005, 0.002), (2500, 7000), (0.1, 1.0), rng, width=0.5, circular=True)
    return level(buzz + peak(crackle, 2.0), -12, -31, loop=True)


def uv_beam_e(rng):
    """Loop: the ultraviolet as a gas tube: a soft hum in the middle of the ear with the tube's restless flutter in
    it (its brightness trembling unevenly), a faint hiss."""
    n = samples(4)
    t = np.arange(n)
    x = np.zeros(n)
    for f, a in ((600, 1.0), (1200, 0.5), (1800, 0.25), (2400, 0.12)):
        x += a * np.sin(2 * np.pi * round(f * n / SR) * t / n + rng.uniform(0, 6.3))
    flutter = 1 + 0.18 * plfo(n, 9, rng) + 0.08 * plfo(n, 23, rng)
    hiss = spectrum_filter(noise(n, 0, rng), lo=3000, hi=8000, order=2)
    return level(nrm(x * flutter) + nrm(hiss) * 0.12, -12, -32, loop=True)


def uv_beam_f(rng):
    """Loop: the ultraviolet as a high electric hum: a thin steady note high up (a fifth over it, faint), the mains
    in it as a fast beat, now and then a tiny crackle."""
    n = samples(4)
    t = np.arange(n)
    x = np.zeros(n)
    for f, a in ((3200, 1.0), (4800, 0.2)):
        k = round(f * n / SR)
        x += a * (np.sin(2 * np.pi * k * t / n + rng.uniform(0, 6.3)) + 0.5 * np.sin(2 * np.pi * (k + 2) * t / n + rng.uniform(0, 6.3)))
    x *= 1 + 0.2 * pcos(n, 400)
    crackle = grains(n, 12, (0.0005, 0.0015), (3000, 8000), (0.1, 1.0), rng, width=0.5, circular=True)
    return level(nrm(x) * 0.6 + peak(crackle, 1.5), -14, -34, loop=True)


def ink_creep_d(rng):
    """Loop: the ink going over rock as slime: a thick wet flow, its note wandering slowly, slow heavy bubbles in it.
    No crackle."""
    n = samples(6)
    flow = pvfilt(noise(n, -4, rng), 260 * (1 + 0.35 * plfo(n, 0.4, rng)), width=0.45) * (0.7 + 0.3 * plfo(n, 0.8, rng))
    wet = np.zeros(n)
    for _ in range(14):
        place(wet, bubble(rng.uniform(110, 260), rng.uniform(0.06, 0.12), rise=rng.uniform(1.3, 1.7)) * rng.uniform(0.3, 0.8),
              int(rng.integers(n)))
    x = spectrum_filter(nrm(flow) * 0.7 + nrm(spectrum_filter(wet, hi=900, order=2)) * 0.35, hi=1500, order=2)
    return level(cave(x, rt=0.5, wet=0.2, lp=1500, circular=True, rng=rng), -6, -25, loop=True)


def ink_creep_e(rng):
    """Loop: the ink smearing over rock: something wet and thick dragged along, slow squelches overlapping (a
    resonance swelling and sinking in each), never even."""
    n = samples(6)
    x = np.zeros(n)
    for _ in range(18):
        m = samples(rng.uniform(0.25, 0.6))
        place(x, stroke(m, rng.uniform(220, 480), 0.35, rng) * swell(m, m / SR * 0.4, m / SR * 0.5) * rng.uniform(0.3, 1.0),
              int(rng.integers(n)))
    y = spectrum_filter(x + nrm(spectrum_filter(noise(n, -6, rng), lo=40, hi=160, order=2)) * 0.3, hi=1400, order=2)
    return level(cave(y, rt=0.5, wet=0.2, lp=1400, circular=True, rng=rng), -6, -25, loop=True)


def ink_creep_f(rng):
    """Loop: the ink seeping: a deep soft gurgle (many slow low bubbles), a faint wet hush over it moving slowly."""
    n = samples(6)
    x = np.zeros(n)
    for _ in range(40):
        place(x, bubble(rng.uniform(60, 150), rng.uniform(0.08, 0.2), rise=rng.uniform(1.2, 1.6)) * rng.uniform(0.2, 0.7),
              int(rng.integers(n)))
    hush = spectrum_filter(noise(n, -3, rng), lo=350, hi=1200, order=2) * (0.5 + 0.5 * plfo(n, 0.3, rng)) ** 2
    y = nrm(spectrum_filter(x, hi=600, order=2)) * 0.8 + nrm(hush) * 0.2
    return level(cave(y, rt=0.6, wet=0.22, lp=1200, circular=True, rng=rng), -6, -25, loop=True)


def oil_near_d(rng):
    """Loop: the oil creature's voice as a drowned throat: a low rough voice gargling through the oil (broken up by
    it), its pitch wandering slowly: something that was alive once."""
    n = samples(8)
    voice = psaw_voice(np.full(n, cyc(46, n)) * (1 + 0.06 * plfo(n, 0.35, rng)), ((240, 4, 3.0), (520, 5, 2.0)), 700, rng)
    gargle = np.clip(0.5 + 0.9 * plfo(n, 7, rng), 0.05, 1.0)
    wet = np.zeros(n)
    for _ in range(40):
        place(wet, bubble(rng.uniform(70, 180), rng.uniform(0.06, 0.14), rise=1.6) * rng.uniform(0.3, 1.0), int(rng.integers(n)))
    y = voice * gargle * 0.5 + nrm(spectrum_filter(wet, hi=800, order=2)) * 0.35 + _oil_low(n, rng) * 0.4
    return level(presence(cave(y, rt=0.9, wet=0.3, lp=1100, circular=True, rng=rng), 0.4, circular=True), -4, -17, loop=True)


def oil_near_e(rng):
    """Loop: the oil creature as a deep hum of many: low tones close together beating against each other (no one
    throat), swelling and thinning, wet bursts surfacing in it now and then."""
    n = samples(8)
    t = np.arange(n)
    x = np.zeros(n)
    for f, a in ((55, 1.0), (58.3, 0.8), (82.4, 0.6), (87.3, 0.45), (110, 0.3)):
        x += a * np.sin(2 * np.pi * round(f * n / SR) * t / n + rng.uniform(0, 6.3)) * (0.6 + 0.4 * plfo(n, 0.2, rng))
    wet = grains(n, 25, (0.02, 0.06), (150, 600), (0.2, 1.0), rng, width=0.5, circular=True)
    y = nrm(x) * 0.6 + nrm(spectrum_filter(wet, hi=900, order=2)) * 0.25 + _oil_low(n, rng) * 0.4
    return level(presence(cave(y, rt=1.2, wet=0.35, lp=900, circular=True, rng=rng), 0.5, circular=True), -4, -17, loop=True)


def oil_near_f(rng):
    """Loop: the oil creature as hunger: a huge wet mouth working slowly, sucking in and letting go four times to the
    loop, deep, the oil slapping softly in it between."""
    n = samples(8)
    mouth = 0.5 - 0.5 * pcos(n, 4, np.pi / 2)
    suck = pvfilt(noise(n, -4, rng), 90 + 260 * mouth, width=0.4) * (0.2 + 0.8 * mouth ** 1.5)
    slaps = grains(n, 10, (0.02, 0.05), (120, 500), (0.3, 1.0), rng, width=0.5, circular=True, density_env=(1 - mouth) ** 2)
    y = nrm(suck) * 0.6 + peak(spectrum_filter(slaps, hi=800, order=2), 0.6) + _oil_low(n, rng) * 0.5
    return level(presence(cave(y, rt=1.0, wet=0.3, lp=1000, circular=True, rng=rng), 0.4, circular=True), -4, -17, loop=True)


def _ooze(n, rng, dens, fc):
    """The oil moving over ground, thick and wet and never crackling: a flow whose note follows fc, slow heavy
    bubbles breaking in it as often as the density curve says."""
    x = nrm(vfilt(noise(n, -4.5, rng), fc, width=0.45)) * dens * 0.6
    t = 0.0
    while t < n / SR:
        k = dens[min(n - 1, samples(t))]
        if rng.random() < k:
            put(x, filt(bubble(rng.uniform(80, 200), rng.uniform(0.07, 0.15), rise=rng.uniform(1.3, 1.7)), hi=700)
                * rng.uniform(0.3, 0.8) * k, t)
        t += rng.uniform(0.08, 0.2)
    return x


def stain_spread_d(rng):
    """The oil spreads over the ground from a middle, thick and slow: a wet flow swelling outward, its note sinking
    as the edge slows, slow bubbles breaking in it. No crackle."""
    n = samples(3.2)
    t = np.arange(n) / SR
    dens = np.clip(t / 0.3, 0, 1) * np.exp(-t / 1.4) + 0.04 * (t < 2.8)
    x = _ooze(n, rng, dens, curve([0, 1.0, 3.2], [300, 190, 130], n, 0.3))
    return level(cave(filt(x, hi=1400), rt=0.6, wet=0.2, lp=1300, rng=rng), -4, -22, fade=0.004, drive=1.5)


def stain_spread_e(rng):
    """The oil spreads: poured out slowly over the ground, glossy and heavy: soft wet smacks of its edge finding the
    ground (low, no tick in them) over a low flow."""
    n = samples(3.2)
    t = np.arange(n) / SR
    dens = np.clip(t / 0.25, 0, 1) * np.exp(-t / 1.2) + 0.05 * (t < 2.8)
    licks = filt(grains(n, 30, (0.03, 0.08), (140, 520), (0.2, 1.0), rng, width=0.5, density_env=dens), hi=800)
    x = peak(licks, 0.6) + nrm(filt(noise(n, -5, rng), lo=50, hi=300)) * dens * 0.4
    return level(cave(x, rt=0.6, wet=0.2, lp=1200, rng=rng), -4, -22, fade=0.004, drive=1.5)


def stain_spread_f(rng):
    """The oil spreads: welling up from below and oozing out: a deep gurgle rising at its middle, the flow running
    off it outward and slowing."""
    n = samples(3.2)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for i in range(7):
        put(x, filt(bubble(rng.uniform(60, 110), rng.uniform(0.14, 0.24), rise=1.5, decay=0.1), hi=500) * (0.9 - 0.1 * i),
            0.05 + i * rng.uniform(0.12, 0.2))
    dens = np.clip((t - 0.3) / 0.4, 0, 1) * np.exp(-np.clip(t - 0.7, 0, None) / 1.0)
    flow = nrm(vfilt(noise(n, -4.5, rng), curve([0, 1.2, 3.2], [220, 170, 120], n, 0.3), width=0.45)) * dens
    return level(cave(filt(peak(x, 0.8) + flow * 0.45, hi=1200), rt=0.7, wet=0.22, lp=1100, rng=rng), -4, -22, fade=0.004, drive=1.5)


def stain_recede_d(rng):
    """The oil draws back into the ground, thick and slow: the wet flow run inward, gathering, its note rising as it
    closes, a last soft deep suck where it goes. No crackle."""
    n = samples(2.7)
    t = np.arange(n) / SR
    dens = 0.12 + 0.88 * np.clip(t / 2.2, 0, 1) ** 2 * (t < 2.25)
    x = _ooze(n, rng, dens, curve([0, 1.5, 2.3, 2.7], [130, 190, 380, 280], n, 0.2))
    m = samples(0.45)
    put(x, nrm(filt(noise(m, -4, rng), lo=90, hi=360)) * swell(m, 0.3, 0.12) * 0.35, 2.05)
    put(x, filt(bubble(85, 0.18, rise=1.5), hi=500) * 0.9, 2.3)
    return level(cave(filt(x, hi=1400), rt=0.6, wet=0.2, lp=1300, rng=rng), -4, -22, fade=0.004, drive=1.5)


def stain_recede_e(rng):
    """The oil draws back: its glossy edge sliding in over the ground (soft wet licks, low), thickening at the middle
    and going down in a slow glug."""
    n = samples(2.7)
    t = np.arange(n) / SR
    dens = 0.1 + 0.9 * np.clip(t / 2.0, 0, 1) ** 1.5 * (t < 2.15)
    licks = filt(grains(n, 30, (0.03, 0.08), (140, 520), (0.2, 1.0), rng, width=0.5, density_env=dens), hi=800)
    x = peak(licks, 0.6) + nrm(filt(noise(n, -5, rng), lo=50, hi=300)) * dens * 0.35
    m = samples(0.5)
    put(x, gulp(m, 260, 0.05, 0.15, rng, width=0.4) * swell(m, 0.05, 0.3) * 0.5, 2.1)
    return level(cave(x, rt=0.6, wet=0.2, lp=1200, rng=rng), -4, -22, fade=0.004, drive=1.5)


def stain_recede_f(rng):
    """The oil draws back: drained from below: a deep slow drain gathering speed (its note sinking), bubbles coming
    up as it goes, closing with a soft plop."""
    n = samples(2.7)
    t = np.arange(n) / SR
    dens = np.clip(t / 1.8, 0, 1) * (t < 2.3)
    x = nrm(vfilt(noise(n, -4.5, rng), curve([0, 1.2, 2.3, 2.7], [300, 220, 130, 110], n, 0.2), width=0.45)) * dens * 0.5
    for _ in range(6):
        put(x, filt(bubble(rng.uniform(70, 140), rng.uniform(0.1, 0.18), rise=1.5), hi=600) * rng.uniform(0.3, 0.7),
            rng.uniform(0.6, 2.1))
    put(x, filt(bubble(75, 0.2, rise=1.4, decay=0.1), hi=450), 2.3)
    return level(cave(filt(x, hi=1200), rt=0.6, wet=0.2, lp=1100, rng=rng), -4, -22, fade=0.004, drive=1.5)


def oil_swallow_d(rng):
    """Heard from a few blocks off: the oil takes a creature down: two or three heavy sloshes as it sinks and
    struggles, a deep gulp as it goes under, the oil settling in slow bubbles. Far: more room, less low end."""
    n = samples(2.6)
    x = np.zeros(n)
    at = 0.0
    for i in range(3):
        m = samples(0.35)
        put(x, stroke(m, rng.uniform(260, 360), 0.4, rng, width=0.45) * swell(m, 0.04, 0.25) * (1 - 0.2 * i), at)
        at += rng.uniform(0.25, 0.38)
    m = samples(0.6)
    put(x, gulp(m, 300, 0.05, 0.2, rng, width=0.4) * swell(m, 0.04, 0.4) * 0.9, at + 0.05)
    for _ in range(4):
        put(x, bubble(rng.uniform(140, 260), rng.uniform(0.06, 0.1), rise=1.6) * rng.uniform(0.3, 0.6), rng.uniform(at + 0.6, 2.3))
    return level(cave(filt(x, lo=90, hi=1800), rt=1.2, wet=0.38, lp=1800, rng=rng), -3, -21, fade=0.004, drive=1.5)


def oil_swallow_e(rng):
    """Heard from a few blocks off: the oil takes it calmly and heavily: one long slow sinking (its note going down),
    the surface closing over it with a deep plop, bubbles coming up after from below."""
    n = samples(2.6)
    x = gulp(n, 330, 0.3, 0.7, rng, width=0.4) * swell(n, 0.25, 1.2) * 0.6
    put(x, bubble(95, 0.2, rise=1.5, decay=0.09) * 1.2, 1.15)
    for i in range(5):
        put(x, bubble(rng.uniform(160, 300), rng.uniform(0.05, 0.08), rise=1.6) * rng.uniform(0.2, 0.45), 1.4 + i * rng.uniform(0.12, 0.2))
    return level(cave(filt(x, lo=80, hi=1700), rt=1.2, wet=0.38, lp=1700, rng=rng), -3, -21, fade=0.004, drive=1.5)


def oil_swallow_f(rng):
    """Heard from a few blocks off: the oil snatches it: a sudden thick suck, one muffled thrash in it, then the
    still surface and a last bubble."""
    n = samples(2.2)
    t = np.arange(n) / SR
    m = samples(0.3)
    x = np.zeros(n)
    put(x, stroke(m, 200, -2.0, rng, width=0.35, slope=-3) * swell(m, 0.03, 0.1) * 0.8, 0.0)
    thrash = grains(n, 50, (0.02, 0.06), (180, 700), (0.3, 1.0), rng, width=0.5, density_env=np.exp(-np.abs(t - 0.5) / 0.12))
    x += peak(filt(thrash, hi=900), 0.7)
    put(x, bubble(120, 0.14, rise=1.5) * 0.7, 1.5)
    return level(cave(filt(x, lo=90, hi=1800), rt=1.2, wet=0.38, lp=1800, rng=rng), -3, -21, fade=0.004, drive=1.5)


def ritual_hush_d(rng):
    """The stillness falls: the air's sound cut away in a moment and the ears left faintly ringing in the silence,
    a low pressure under it."""
    n = samples(2.6)
    t = np.arange(n) / SR
    air = nrm(filt(noise(n, -3, rng), lo=150, hi=3000)) * np.exp(-t / 0.15) * np.clip(t / 0.03, 0, 1)
    ring = osc(np.full(n, rng.uniform(3600, 4400))) * swell(n, 0.25, 1.6) * 0.06
    press = osc(28 + 10 * np.exp(-t / 0.6)) * swell(n, 0.2, 1.8) * 0.4
    return level(_short_tail(air * 0.6 + ring + press, 2.6, 0.8), -4, -23, fade=0.01)


def ritual_hush_e(rng):
    """The stillness falls: the land drawing a breath in (a soft rush rising), stopping dead, one low soft blow of
    the ground in the silence after."""
    n = samples(2.4)
    t = np.arange(n) / SR
    rise = mlp(noise(n, -2, rng), 300 + 2500 * np.clip(t / 0.8, 0, 1) ** 2) * (0.08 + 0.92 * np.clip(t / 0.8, 0, 1) ** 2)
    x = nrm(rise) * np.clip((0.8 - t) / 0.02, 0, 1) * 0.5
    put(x, thump(1.4, 50, 26, 0.35, rng, click=0.0) * 0.8, 0.95)
    return level(_short_tail(cave(x, rt=1.5, wet=0.3, lp=900, rng=rng), 2.4, 0.8), -4, -22, fade=0.01)


def ritual_hush_f(rng):
    """The stillness falls: everything heard going dull and far (a low-pass closing over the air), until only one
    deep slow pulse of the ground is left."""
    n = samples(2.6)
    t = np.arange(n) / SR
    x = nrm(mlp(noise(n, -2.5, rng), 4000 * np.exp(-t / 0.4) + 120)) * swell(n, 0.05, 1.4) * 0.5
    put(x, thump(0.9, 48, 30, 0.2, rng, click=0.0) * 0.6, 1.5)
    return level(_short_tail(cave(x, rt=1.2, wet=0.3, lp=1200, rng=rng), 2.6, 0.7), -4, -22, fade=0.01)


def leviathan_moan_d(rng):
    """Between b and c: b's low rough voice with its fry, c's overtones stretched a little apart (not quite a
    throat), pitched between the two, falling into a groan at the end."""
    n = samples(6.5)
    t = np.arange(n) / SR
    f = curve([0, 2.1, 4.6, 6.5], [34, 45, 38, 26], n, 0.6) * (1 + 0.04 * smooth(n, 5, rng))
    stretched = sum(a * osc(f * r, rng.uniform(0, 6.3))
                    for r, a in ((1.0, 1.0), (2.07, 0.6), (3.2, 0.42), (4.4, 0.28), (5.7, 0.17), (7.0, 0.1)))
    saw = osc(f, shape='saw') + 0.7 * osc(f * 0.5, shape='saw')
    rough = filt(saw, lo=20, hi=450, order=2)
    for p in ((200, 4, 3.0), (440, 5, 2.0)):
        rough = rough + 0.6 * filt(saw, peak=p, lo=p[0] / 2, hi=p[0] * 2, order=1)
    v = nrm(stretched) * 0.6 + nrm(rough) * 0.5
    v = np.tanh(1.5 * v / np.max(np.abs(v))) * (1 + 0.22 * np.sin(2 * np.pi * 10 * t + 2 * smooth(n, 2, rng)))
    x = (v + osc(f * 0.5) * 0.5) * swell(n, 0.25, 2.5)
    return level(presence(cave(filt(x, hi=1100), rt=2.4, wet=0.45, lp=1200, rng=rng), 0.45), -1, -14, fade=0.003)


def oil_recoil_d(rng):
    """The light finds the oil: a wet snatch back (its note leaping up as it pulls away), a short sizzle where the
    light burnt it, a low wet thud as it lands back."""
    n = samples(0.8)
    m = samples(0.12)
    x = np.zeros(n)
    put(x, stroke(m, 220, -4.0, rng, width=0.3, slope=-3) * swell(m, 0.01, 0.04) * 0.7, 0.0)
    x += nrm(filt(noise(n, 0, rng), lo=2000, hi=6500)) * env(n, 0.005, 0.1) * (0.6 + 0.4 * smooth(n, 40, rng)) * 0.4
    m = samples(0.2)
    put(x, nrm(filt(rng.normal(size=m), lo=60, hi=400)) * env(m, 0.008, 0.04) * 0.5, 0.2)
    return level(cave(x, rt=0.6, wet=0.2, lp=5000, rng=rng), -3, -19, fade=0.002)


def oil_recoil_e(rng, slap=1.0):
    """The light finds the oil: it shrieks thinly as it shrinks (a squeal bending up and falling away), hissing, and
    slops back."""
    n = samples(0.9)
    t = np.arange(n) / SR
    f = 900 + 1500 * np.sin(np.pi * np.clip(t / 0.5, 0, 1)) ** 0.7
    x = osc(f * (1 + 0.05 * np.sin(2 * np.pi * 23 * t))) * env(n, 0.01, 0.25) * 0.3
    x += nrm(filt(noise(n, 0, rng), lo=2500, hi=7500)) * env(n, 0.003, 0.15) * 0.4
    m = samples(0.3)
    put(x, stroke(m, 300, 0.4, rng, width=0.45) * swell(m, 0.02, 0.2) * 0.45 * slap, 0.35)
    return level(cave(x, rt=0.6, wet=0.2, lp=5000, rng=rng), -3, -23, fade=0.002)


# ---- the third round: the owner's marks of the night of 2026-11-14 ------------------------------------------------
# The crank: d, e and f read as dripping drops: each click a bright tick whose ring sank at once into a low knock
# lasting three times longer (its centroid from 5 kHz to 600 Hz within 10 ms), one pure partial, spaced apart in
# silence. Here every click is steel struck by steel: many inharmonic modes, the low knock shorter than the ring, so
# that nothing in a click falls in pitch.

def _steel(rng, lo, hi, k=12, ring=(0.004, 0.012)):
    """A small steel part's modes, drawn once so that it rings alike at every strike: k of them between lo and hi
    Hz, the higher a little weaker and shorter."""
    f = np.sort(np.exp(rng.uniform(np.log(lo), np.log(hi), k)))
    return f, (f / lo) ** -0.5 * rng.uniform(0.4, 1.0, k), rng.uniform(*ring, k) * (lo / f) ** 0.3


def _strike(rng, part, pitch=1.0, bounce=0.35, knock=0.0, f_knock=1300, tick=0.5):
    """Steel struck by steel: a hard tick, the part's modes ringing after it, each with a partner a hair off (the
    two beat, as metal shimmers), the pawl bouncing once a moment later, and the case's short knock."""
    f, a, dec = part
    m = samples(6 * np.max(dec) + 0.004)
    tt = np.arange(m) / SR
    ir = np.zeros(m)
    for fi, ai, di in zip(f * pitch, a, dec):
        ir += ai * (np.sin(2 * np.pi * fi * tt) + 0.6 * np.sin(2 * np.pi * fi * rng.uniform(1.002, 1.008) * tt
                                                                + rng.uniform(0, 6.3))) * np.exp(-tt / di)
    c = samples(0.0003)
    exc = np.zeros(samples(0.004))
    exc[:c] = rng.normal(size=c)
    b = samples(rng.uniform(0.0015, 0.003))
    exc[b:b + c] += rng.normal(size=c) * bounce
    x = np.convolve(exc, ir)[:m]
    x /= np.max(np.abs(x)) + 1e-12
    h = np.zeros(m)
    h[:len(exc)] = exc
    h = filt(h, lo=3000, pad=0.01)
    x += tick * h / (np.max(np.abs(h)) + 1e-12)
    if knock:
        x += knock * np.sin(2 * np.pi * f_knock * tt) * np.exp(-tt / 0.003)
    return x * np.clip((m - np.arange(m)) / samples(0.003), 0, 1)


def _teeth(n, turns, per, push, phase=0.0):
    """A wheel of {@code per} teeth to a turn, turned {@code turns} times over the loop's n samples by a hand that
    pushes harder through part of each turn (its pace swinging by the share {@code push}): the sample where each
    tooth passes, and the pace there (1 on average)."""
    pace = 1 + push * np.sin(2 * np.pi * turns * np.arange(n) / n + phase)
    gone = np.cumsum(pace) * turns * per / np.sum(pace)
    at = np.searchsorted(gone, np.arange(turns * per) + 0.5)
    return at, pace[at]


def _cconv(x, ir):
    """Circular convolution (a loop's)."""
    return np.fft.irfft(np.fft.rfft(x) * np.fft.rfft(ir, len(x)), len(x))


def _creak(n, times_rates, part, rng):
    """Metal rubbing on metal under strain: stick-slip jolts at the rates given ((sample, jolts a second) pairs in
    order) ringing the part, circular."""
    x = np.zeros(n)
    for s, r in times_rates:
        x[s % n] += rng.uniform(0.4, 1.0)
    f, a, dec = part
    m = samples(6 * np.max(dec))
    tt = np.arange(m) / SR
    return _cconv(x, sum(ai * np.sin(2 * np.pi * fi * tt) * np.exp(-tt / di) for fi, ai, di in zip(f, a, dec)))


def _jolts(n, rate, rng):
    """Stick-slip jolt positions over n samples at rate(fraction of the loop) jolts a second."""
    out = []
    t = 0.0
    while t < n / SR:
        r = rate((t * SR / n) % 1)
        if r > 0:
            out.append((samples(t), r))
            t += rng.uniform(0.7, 1.3) / r
        else:
            t += 0.002
    return out


def crank_g(rng):
    """Loop: a heavy winch's crank (a turn in 1.2 s): a big steel pawl clacking over eight teeth to a turn, closer and
    harder through the push, each clack a heavy strike with the pawl's bounce and the wheel ringing low, a little
    higher as the spring tightens through the turn; the gears meshing under the hand in a fine steel chatter that
    quickens with the push; the spring groaning with the push; the handle's loose sleeve knocking twice as it goes
    over the top."""
    n = samples(2.4)
    turns = 2
    x = np.zeros(n)
    wheel = _steel(rng, 1100, 6500, 14, ring=(0.008, 0.02))
    at, pace = _teeth(n, turns, 8, 0.3)
    for s, p in zip(at, pace):
        u = (s * turns / n) % 1
        place(x, _strike(rng, wheel, pitch=1 + 0.04 * u, bounce=0.6, knock=0.25, f_knock=rng.uniform(900, 1200))
              * (0.6 + 0.4 * p) * (0.85 + 0.15 * u) * rng.uniform(0.9, 1.0), s)
    sleeve = _steel(rng, 2000, 7000, 8, ring=(0.002, 0.005))
    for j in range(turns):
        for k, a in ((0.0, 0.35), (0.03, 0.2)):
            place(x, _strike(rng, sleeve, bounce=0.2) * a, int((j + 0.75) * n / turns) + samples(k))
    fine, _ = _teeth(n, turns, 40, 0.3)
    small = _steel(rng, 2500, 8000, 8, ring=(0.001, 0.003))
    gears = np.zeros(n)
    for s in fine:
        place(gears, _strike(rng, small, bounce=0, tick=0.3) * rng.uniform(0.4, 1.0), s)
    effort = 0.5 + 0.5 * np.sin(2 * np.pi * turns * np.arange(n) / n)
    creak = _creak(n, _jolts(n, lambda u: 30 + 60 * (0.5 + 0.5 * np.sin(2 * np.pi * turns * u)), rng),
                   _steel(rng, 900, 2800, 6, ring=(0.004, 0.01)), rng) * effort ** 2
    y = x / np.max(np.abs(x)) + gears / np.max(np.abs(gears)) * 0.12 + creak / np.max(np.abs(creak)) * 0.14
    return level(y, -3, -27, loop=True)


def crank_h(rng):
    """Loop: a crank winding a spring over a ratchet: a steel pawl clicking over the wheel, twelve teeth to a turn
    (a turn in 0.9 s), quicker and harder through the push of each turn; each click a hard steel tick, the wheel
    ringing short after it and the case knocking; the spring tightening through each turn (the clicks a little
    higher, its metal creak growing); the gears' fine teeth turning under it."""
    n = samples(2.7)
    turns = 3
    x = np.zeros(n)
    wheel = _steel(rng, 2400, 10000, 12)
    at, pace = _teeth(n, turns, 12, 0.35)
    for s, p in zip(at, pace):
        u = (s * turns / n) % 1
        place(x, _strike(rng, wheel, pitch=1 + 0.03 * u, knock=0.3, f_knock=rng.uniform(1200, 1600))
              * (0.55 + 0.45 * p) * rng.uniform(0.85, 1.0), s)
    ramp = np.zeros(n)
    for a, b in zip(at, np.roll(at, -1)):
        k = (b - a) % n
        place(ramp, np.linspace(0, 1, k) ** 2, a)
    scrape = spectrum_filter(noise(n, 0, rng), lo=2500, hi=9000) * ramp
    fine, _ = _teeth(n, turns, 72, 0.35)
    small = _steel(rng, 3000, 9000, 8, ring=(0.001, 0.003))
    gears = np.zeros(n)
    for s in fine:
        place(gears, _strike(rng, small, bounce=0, tick=0.2) * rng.uniform(0.3, 1.0), s)
    creak = _creak(n, _jolts(n, lambda u: 40 + 90 * ((u * turns) % 1), rng), _steel(rng, 1800, 4500, 6, ring=(0.003, 0.007)), rng)
    creak *= ((np.arange(n) * turns / n) % 1) ** 2
    y = x / np.max(np.abs(x)) + gears / np.max(np.abs(gears)) * 0.1 + creak / np.max(np.abs(creak)) * 0.1 + nrm(scrape) * 0.012
    return level(y, -3, -28, loop=True)


def crank_i(rng):
    """Loop: a key winding a clockwork spring, twist by twist (a twist in 0.6 s): each twist a run of ten fine steel
    clicks (the click spring over the ratchet wheel), slow, quick and slow again with the wrist, rising a little and
    harder as the spring tightens, the spring's strain creaking under them; a pause as the fingers take the key
    again, and the pawl settling with one soft click."""
    n = samples(2.4)
    twists = 4
    T = n // twists
    x = np.zeros(n)
    wheel = _steel(rng, 3200, 12000, 12, ring=(0.003, 0.009))
    for j in range(twists):
        cnt = 10
        for k in range(cnt):
            u = (k + 0.5) / cnt
            at = j * T + int(T * 0.62 * (u + 0.1 * np.sin(2 * np.pi * u))) + int(rng.integers(-40, 40))
            place(x, _strike(rng, wheel, pitch=1 + 0.05 * u, knock=0.35, f_knock=rng.uniform(1700, 2100))
                  * (0.55 + 0.45 * u) * rng.uniform(0.85, 1.0), at)
        place(x, _strike(rng, wheel, pitch=0.97, knock=0.2, bounce=0.1) * 0.3, j * T + int(T * 0.7))
    creak = _creak(n, _jolts(n, lambda u: 50 + 120 * ((u * twists) % 1) / 0.62 if (u * twists) % 1 < 0.62 else 0, rng),
                   _steel(rng, 1500, 4000, 6, ring=(0.003, 0.008)), rng)
    creak *= np.minimum(((np.arange(n) * twists / n) % 1) / 0.62, 1) ** 2
    y = x / np.max(np.abs(x)) + creak / np.max(np.abs(creak)) * 0.12
    return level(y, -3, -28, loop=True)


# The oil's flinch: the first instant of the burn that oil_sear goes on with: a hiss alone did not read as a burn; a
# sizzle is a crackle, countless tiny bursts of steam, the sharper ones standing out of a fine fry.

def _sizzle(n, rng, dens, lo=2000, hi=10000, spread=0.7):
    """Hot fat, a hot iron on something wet: a dense crackle of tiny bursts of steam, its density following dens
    (bursts a second), their loudness lognormal (a fine fry with sharper ones standing out of it), none huge."""
    top = np.max(dens)
    at = rng.integers(0, n, rng.poisson(top * n / SR))
    at = at[rng.random(len(at)) < dens[at] / top]
    pops = np.zeros(n)
    np.add.at(pops, at, rng.choice([-1, 1], len(at)) * np.minimum(rng.lognormal(0, spread, len(at)), 4))
    return filt(pops, lo=lo, hi=hi, pad=0.05)


def _spits(n, rng, dens, lo=800, hi=6000):
    """Bigger spits in it: little bursts of a few samples, each its own colour."""
    x = np.zeros(n)
    top = np.max(dens)
    for s in rng.integers(0, n, rng.poisson(top * n / SR)):
        if rng.random() < dens[s] / top:
            m = int(rng.integers(4, 30))
            put(x, rng.normal(size=m) * np.hanning(m) * rng.uniform(0.5, 1.0), s / SR)
    return filt(x, lo=lo, hi=hi, pad=0.05)


def _squeal(n, f, rng, rough=0.025):
    """A thin hurt voice on the pitch curve f: a tone and a little of its octave, wavering roughly."""
    w = f * (1 + rough * smooth(n, 25, rng))
    return osc(w) + 0.25 * osc(2 * w, 1.0)


def oil_recoil_f(rng):
    """The light finds the oil: a hot iron meeting something wet: a sudden sizzling hiss, crackling and fluttering as
    the seared oil does, thinning out; the oil snatched back from the light in a wet slap; a short hurt squeal bending
    down into the seared oil's own thin note."""
    n = samples(1.0)
    t = np.arange(n) / SR
    shape = np.minimum(t / 0.003, 1) * (0.3 + 0.7 * np.exp(-t / 0.15)) * np.exp(-t / 0.5)
    fry = _sizzle(n, rng, 4000 * shape, spread=0.9)
    spit = _spits(n, rng, 70 * shape)
    hiss = filt(noise(n, 0, rng), lo=2200, hi=7500) * (0.6 + 0.4 * smooth(n, 14, rng))
    x = (nrm(fry) * 0.6 + peak(spit, 2.0) + nrm(hiss) * 0.5) * shape
    m = samples(0.09)
    put(x, nrm(stroke(m, 900, 0.65, rng, width=0.4, slope=-3)) * env(m, 0.002, 0.022) * 1.2, 0.02)
    put(x, nrm(filt(rng.normal(size=m), lo=50, hi=220)) * env(m, 0.003, 0.025) * 0.8, 0.02)
    f = 2300 + 800 * np.exp(-np.clip(t - 0.03, 0, None) / 0.1) + 300 * np.exp(-((t - 0.06) / 0.025) ** 2)
    x += _squeal(n, f, rng) * env(n, 0.03, 0.14) * np.minimum(np.maximum(t - 0.02, 0) / 0.01, 1) * 0.8
    return level(ends(cave(x, rt=0.5, wet=0.1, lp=7000, rng=rng)[:n], 0.3), -3, -24, fade=0.002, drive=2)


def oil_recoil_g(rng):
    """The light finds the oil: hot fat spitting: the slap of the oil jerking back from it first, then a fierce
    crackle of spits on a fine fry where it was struck, dying fast; a short high yelp."""
    n = samples(0.85)
    t = np.arange(n) / SR
    shape = np.minimum(t / 0.005, 1) * np.exp(-t / 0.2)
    fry = _sizzle(n, rng, 3000 * shape, lo=1800, hi=9000, spread=1.0)
    spit = _spits(n, rng, 160 * shape, lo=600, hi=6500)
    hiss = filt(noise(n, 0, rng), lo=2500, hi=8000) * (0.6 + 0.4 * smooth(n, 18, rng))
    x = (nrm(fry) * 0.6 + peak(spit, 3.5) + nrm(hiss) * 0.3) * shape
    m = samples(0.07)
    put(x, nrm(stroke(m, 700, -0.8, rng, width=0.35, slope=-3)) * env(m, 0.0015, 0.016) * 1.4, 0.0)
    put(x, nrm(filt(rng.normal(size=m), lo=50, hi=220)) * env(m, 0.003, 0.02) * 0.8, 0.0)
    f = 2700 + 700 * np.sin(np.pi * np.clip((t - 0.02) / 0.16, 0, 1)) ** 0.6
    x += _squeal(n, f, rng, 0.03) * env(n, 0.012, 0.07) * np.minimum(np.maximum(t - 0.015, 0) / 0.008, 1) * 0.9
    return level(ends(cave(x, rt=0.5, wet=0.1, lp=7000, rng=rng)[:n], 0.25), -3, -25.5, fade=0.002, drive=2)


def oil_recoil_h(rng, slap=1.0):
    """The light finds the oil and it snatches itself away: the sizzle bursts and is pulled off duller and lower as
    the burnt skin folds back into the oil, a heavy wet slop, a squeal wavering as the seared oil's does and
    breaking off."""
    n = samples(1.1)
    t = np.arange(n) / SR
    shape = np.minimum(t / 0.003, 1) * np.exp(-t / 0.3)
    fry = _sizzle(n, rng, 4000 * shape, lo=1800, spread=0.9)
    hiss = filt(noise(n, 0, rng), lo=2200, hi=7500) * (0.55 + 0.45 * smooth(n, 14, rng))
    x = (nrm(fry) * 0.7 + nrm(hiss) * 0.45) * shape
    x = mlp(x, 9000 * np.exp(-np.clip(t - 0.05, 0, None) / 0.25) + 1200)
    m = samples(0.25)
    put(x, nrm(stroke(m, 500, 0.6, rng, width=0.45)) * swell(m, 0.01, 0.2) * 0.7 * slap, 0.05)
    f = 2300 * (1 + 0.04 * smooth(n, 6, rng) + 0.03 * np.sin(2 * np.pi * 9 * t)) * (1 + 0.15 * np.exp(-t / 0.05))
    x += _squeal(n, f, rng) * np.minimum(np.maximum(t - 0.03, 0) / 0.02, 1) * np.clip((0.42 - t) / 0.02, 0, 1) \
        * (0.7 + 0.3 * smooth(n, 20, rng)) * 0.5
    return level(ends(cave(x, rt=0.5, wet=0.1, lp=7000, rng=rng)[:n], 0.35), -3, -26, fade=0.002, drive=1.5)


def oil_recoil_j(rng):
    """a without the wet slap of the pulling back (the owner, 2026-11-14: the hit heard behind it; take it out)."""
    return oil_recoil_a(rng, slap=0)


def oil_recoil_k(rng):
    """e without its slop back."""
    return oil_recoil_e(rng, slap=0)


def oil_recoil_l(rng):
    """h without its heavy wet slop."""
    return oil_recoil_h(rng, slap=0)


# ---- output and checks ------------------------------------------------------------------------------------------

def k_loudness(x):
    """Loudness of the whole file in LUFS (BS.1770's K-weighting, laid on in the frequency domain; ungated, so a
    sound with a long quiet tail reads lower than its body)."""
    n = len(x)
    w = 2 * np.pi * np.fft.rfftfreq(n, 1 / SR) / SR
    z = np.exp(-1j * w)

    def biquad(b, a):
        return (b[0] + b[1] * z + b[2] * z * z) / (a[0] + a[1] * z + a[2] * z * z)

    w0 = 2 * np.pi * 1681.974450955533 / SR
    amp, al = 10 ** (3.999843853973347 / 40), np.sin(w0) / (2 * 0.7071752369554196)
    c, s = np.cos(w0), 2 * np.sqrt(amp) * al
    shelf = biquad((amp * ((amp + 1) + (amp - 1) * c + s), -2 * amp * ((amp - 1) + (amp + 1) * c), amp * ((amp + 1) + (amp - 1) * c - s)),
                   ((amp + 1) - (amp - 1) * c + s, 2 * ((amp - 1) - (amp + 1) * c), (amp + 1) - (amp - 1) * c - s))
    w0 = 2 * np.pi * 38.13547087602444 / SR
    al, c = np.sin(w0) / (2 * 0.5003270373238773), np.cos(w0)
    high = biquad(((1 + c) / 2, -(1 + c), (1 + c) / 2), (1 + al, -2 * c, 1 - al))
    spec = np.abs(np.fft.rfft(x) * shelf * high) ** 2
    spec[1:-1] *= 2
    return -0.691 + 10 * np.log10(np.sum(spec) / n ** 2 + 1e-20)


def gentlest(x):
    """Where a loop is nearest to rest (small, and hardly moving, for a few milliseconds either side): the place to
    cut it. A loop is the same loop wherever it is cut, but Vorbis codes a file's two ends apart, and what it gets
    wrong there meets as a step at the join: a tick 40 dB under a deep rumble, at any quality. Cut where the loop
    is all but still, there is nothing to get wrong."""
    w = samples(0.004)
    cost = (np.abs(x) + 40 * np.abs(np.diff(x, append=x[:1]))) / (np.std(x) + 1e-12)
    box = np.zeros(len(x))
    box[:2 * w + 1] = 1 / (2 * w + 1)
    mean = np.fft.irfft(np.fft.rfft(cost) * np.conj(np.fft.rfft(box)), len(x))
    return int(np.argmin(np.roll(mean, w)))


def file_of(cue, v, take):
    variants, loop, takes = CUES[cue]
    return f'{cue}_{v}{take + 1}' if takes > 1 else f'{cue}_{v}'


#: Variants made from another's seed (the same recipe with one part left out): (cue, variant) -> the other.
SEED_AS = {('oil_recoil', 'j'): 'a', ('oil_recoil', 'k'): 'e', ('oil_recoil', 'l'): 'h'}


def make(cue, v, take):
    """The samples of one take of a cue's variant, by its recipe and seed."""
    variants, loop, takes = CUES[cue]
    own = globals().get(f'{cue}_{v}')  # a draft's cue's later variants are made here, the drafts' own there
    v = SEED_AS.get((cue, v), v)
    if cue in DRAFTS:
        order = list(d.ITEMS)
        rng = np.random.default_rng(1500 + 37 * order.index(cue) + 7 * 'abcdefghi'.index(v) + 1000 * take)
        return (own or getattr(d, f'{cue}_{v}'))(rng)
    order = [c for c in CUES if c not in DRAFTS]
    rng = np.random.default_rng(2600 + 37 * order.index(cue) + 7 * 'abcdefghi'.index(v) + 1000 * take)
    return own(rng)


def encode(name, x, qualities):
    """Writes the Ogg at the first of the qualities; a loop at whichever of them leaves the least at its join."""
    wav = os.path.join(OUT, name + '.wav')
    ogg = os.path.join(OUT, name + '.ogg')
    write_wav(wav, x)
    best = None
    for q in qualities:
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-c:a', 'libvorbis', '-q:a', str(q), '-ac', '1',
                        ogg + '.tmp.ogg'], check=True)
        at_join = d.seam(d.decode(ogg + '.tmp.ogg'))[3] if len(qualities) > 1 else 0
        if best is None or at_join < best - 3:
            best = at_join
            os.replace(ogg + '.tmp.ogg', ogg)
        else:
            os.remove(ogg + '.tmp.ogg')
    os.remove(wav)


def one_pass(twice):
    """One pass of a loop out of a preview of it played twice through, faded in over its first 2 s and out over its
    last 3 s: the pass from the second time through, its last 3 s from the first."""
    n, tail = len(twice) // 2, samples(3.0)
    return np.concatenate([twice[n:2 * n - tail], twice[n - tail:n]])


def read_wav(path):
    import wave
    with wave.open(path, 'rb') as w:
        return np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(float) / 32767


def seam_fails(x):
    """Whether a loop's join would be heard: a step, or a tick that stands out of the loop's own highs and is less
    than 45 dB under the loop's level (a tick is high and brief; the loops it stands out of are deep rumbles)."""
    click_, step, _, at_join = d.seam(x)
    return step > 1.0 or click_ > 1.5 and at_join > rms_db(x) - 45


def check(name, loop, made):
    """One line of the table for a file as the game will decode it, and what is wrong with it, if anything."""
    ogg = os.path.join(OUT, name + '.ogg')
    x = d.decode(ogg)
    pk = 20 * np.log10(np.max(np.abs(x)) + 1e-12)
    line = (f'{name:20s} {"loop" if loop else "shot"} {len(x) / SR:6.2f} s  peak {pk:5.1f} dBFS  rms {rms_db(x):6.1f} dBFS  '
            f'{k_loudness(x):6.1f} LUFS  {os.path.getsize(ogg) / 1024:4.0f} KB')
    problems = []
    if pk > -0.3:
        problems.append('near clipping')
    if loop:
        click_, step, lvl, at_join = d.seam(x)
        line += f' | join: click {click_:4.2f} ({at_join:5.1f} dBFS)  step {step:4.2f}  level {lvl:+4.1f} dB'
        if made is not None:
            cw, sw, _, _ = d.seam(made)
            line += f'  (wav click {cw:4.2f} step {sw:4.2f}, ogg length {"same" if len(x) == len(made) else len(x) - len(made)})'
            if len(x) != len(made):
                problems.append('ogg length')
        if seam_fails(x):
            problems.append('seam')
    else:
        on40, on20, tail = d.edges(x)
        line += f' | starts -40 dB at {on40:4.1f} ms, -20 dB at {on20:5.1f} ms; last 20 ms {tail:6.1f} dBFS'
        if on40 > 50 or tail > -50:
            problems.append('edges')
    return line + (f'   <-- {", ".join(problems)}' if problems else ''), not problems, x


def preview(cue, clips, loop, where):
    parts = []
    for takes in clips:
        for i, c in enumerate(takes):
            parts += [c, c] if loop else [c]
            parts.append(np.zeros(samples(0.3 if i < len(takes) - 1 else 0.5)))
    wav = os.path.join(where, f'_preview_{cue}.tmp.wav')
    write_wav(wav, np.concatenate(parts))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-c:a', 'libmp3lame', '-q:a', '2',
                    os.path.join(where, f'_preview_{cue}.mp3')], check=True)
    os.remove(wav)


def write_json():
    """sounds.json's block of the trial's events written anew at the file's end; the rest of the file as it is."""
    with open(JSON, encoding='utf-8', newline='') as f:
        text = f.read()
    nl = '\r\n' if '\r\n' in text else '\n'
    cut = text.find(f',{nl}  "trial.')
    body = (text[:cut] if cut >= 0 else text[:text.rstrip().rfind('}')].rstrip())
    for cue, (variants, loop, takes) in CUES.items():
        for v in variants:
            files = f',{nl}'.join(f'      {{"name": "tremor:trial/{file_of(cue, v, k)}"{ENTRY[cue]}}}' if cue in ENTRY
                                  else f'      "tremor:trial/{file_of(cue, v, k)}"' for k in range(takes))
            body += f',{nl}  "trial.{cue}.{v}": {{{nl}    "sounds": [{nl}{files}{nl}    ]{nl}  }}'
    for cue, mixes in MIX.items():
        for v, of in mixes.items():
            files = f',{nl}'.join(f'      "tremor:trial/{file_of(cue, x, 0)}"' for x in of)
            body += f',{nl}  "trial.{cue}.{v}": {{{nl}    "sounds": [{nl}{files}{nl}    ]{nl}  }}'
    with open(JSON, 'w', encoding='utf-8', newline='') as f:
        f.write(body + nl + '}' + nl)


def main():
    args = sys.argv[1:]
    opts = {'--drafts': os.path.join(ROOT, 'docs', 'sounds_draft', '1.5.0'),
            '--previews': os.path.join(ROOT, 'docs', 'review', 'media', 'sounds'), '--table': None,
            '--tension': os.path.join(ROOT, 'docs', 'sounds_draft', 'tension2')}
    while args and args[0] in opts:
        opts[args[0]] = args[1]
        args = args[2:]
    checking = bool(args) and args[0] == '--check'
    args = args[1:] if checking else args
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(opts['--previews'], exist_ok=True)
    lines, ok, note = [], True, {}
    for cue in args or list(CUES):
        variants, loop, takes = CUES[cue]
        clips, fresh = [], False
        for v in variants:
            row = []
            for take in range(takes):
                name = file_of(cue, v, take)
                draft = os.path.join(opts['--drafts'], name)
                made = None
                if checking:
                    pass
                elif name in TENSION:
                    draft = os.path.join(opts['--tension'], TENSION[name] + '.mp3')
                    if os.path.isfile(draft):
                        made = one_pass(d.decode(draft))
                        made = np.roll(made, -gentlest(made))
                        encode(name, made, (4, 5, 6, 7, 8, 9))
                        note[name] = f"the owner's tension draft {TENSION[name]}, one pass of its preview"
                    else:
                        note[name] = f"the owner's tension draft {TENSION[name]}, kept as it is"
                elif name in SAME:
                    shutil.copyfile(os.path.join(OUT, SAME[name] + '.ogg'), os.path.join(OUT, name + '.ogg'))
                    note[name] = SAME[name] + "'s file as it is"
                elif cue in DRAFTS and os.path.isfile(draft + '.ogg'):
                    shutil.copyfile(draft + '.ogg', os.path.join(OUT, name + '.ogg'))
                    if loop and seam_fails(d.decode(draft + '.ogg')) and os.path.isfile(draft + '.wav'):
                        # The draft's own samples, cut at their gentlest point: its Ogg ticks at the join.
                        made = read_wav(draft + '.wav')
                        made = np.roll(made, -gentlest(made))
                        encode(name, made, (4, 6))
                        note[name] = "the draft's WAV coded anew, cut at its gentlest point (its Ogg ticked at the join)"
                else:
                    made = make(cue, v, take)
                    fresh = True
                    if loop:
                        made = np.roll(made, -gentlest(made))
                    encode(name, made, (4, 6) if loop else (6,) if cue == 'light_enter' else (4,))
                line, good, x = check(name, loop, made)
                line += f'   [{note[name]}]' if name in note else ""
                print(line, flush=True)
                lines.append(line)
                ok &= good
                row.append(x)
            clips.append(row)
        if fresh or cue not in DRAFTS and not checking:
            preview(cue, clips, loop, opts['--previews'])
    write_json()
    lines.append('all checks passed' if ok else 'SOME CHECKS FAILED')
    print(lines[-1])
    if opts['--table']:
        with open(opts['--table'], 'w', encoding='utf-8') as f:
            f.write('\n'.join(lines) + '\n')


if __name__ == '__main__':
    main()
