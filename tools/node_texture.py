"""Draws the textures of tremor:node, the trap's node (the hollow's node set in the real world): dark flesh in hard
pixels, every pixel its own tone of a small palette, with veins that light up on each beat (lub-dub) and a ragged
core of a few bright pixels at the beat's peak, no soft glow. One strip of frames per fill stage, 0 (empty) to 4
(full): the fuller, the faster it beats and the brighter its veins, matching TrapRules.BEAT_TICKS.

Usage: python tools/node_texture.py  (needs Pillow; writes into src/main/resources/assets/tremor/textures/block)
Deterministic: the same files on every run.
"""
import json
import math
import os
import random

from PIL import Image

SIZE = 16
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block')
# Per stage: ticks a beat lasts (TrapRules.BEAT_TICKS) and ticks a frame lasts.
STAGES = [(64, 4), (48, 3), (32, 2), (16, 1), (10, 1)]
# The flesh's tones, darkest first (the heart node's flesh, darker: it lies in the ground).
FLESH = [(30, 6, 10), (44, 8, 14), (58, 10, 18), (74, 14, 24), (92, 20, 30)]
VEIN = [(110, 22, 32), (140, 30, 40), (176, 40, 52), (214, 70, 66)]
CORE = [(232, 110, 92), (255, 150, 120), (255, 196, 160)]


def beat(phase):
    """Strength of the beat at a phase of one beat, 0..1: a strong knock, a weaker one, then rest."""
    lub = math.exp(-((phase - 0.08) / 0.08) ** 2)
    dub = 0.6 * math.exp(-((phase - 0.36) / 0.08) ** 2)
    return min(1.0, lub + dub)


def layout(rng):
    """Per pixel: its own grain, how much of a vein it is, and whether it is of the core."""
    grain = [[rng.random() for _ in range(SIZE)] for _ in range(SIZE)]
    jitter = [[rng.random() * 0.18 for _ in range(SIZE)] for _ in range(SIZE)]
    veins = [[0.0] * SIZE for _ in range(SIZE)]
    centre = (SIZE - 1) / 2
    for i in range(8):
        angle = i * 2 * math.pi / 8 + rng.uniform(-0.35, 0.35)
        x, y = centre + rng.uniform(-1, 1), centre + rng.uniform(-1, 1)
        strength = 1.0
        for _ in range(13):
            angle += rng.uniform(-0.7, 0.7)
            x += math.cos(angle)
            y += math.sin(angle)
            px, py = int(round(x)), int(round(y))
            if not (0 <= px < SIZE and 0 <= py < SIZE):
                break
            veins[py][px] = max(veins[py][px], strength)
            strength *= 0.86
    core = set()
    for _ in range(9):
        core.add((int(round(centre + rng.uniform(-1.6, 1.6))), int(round(centre + rng.uniform(-1.6, 1.6)))))
    return grain, jitter, veins, core


def pick(palette, t):
    """A tone of {palette} by t (0..1), as a hard step."""
    return palette[max(0, min(len(palette) - 1, int(t * len(palette))))]


def frame(grain, jitter, veins, core, stage, pulse):
    image = Image.new('RGBA', (SIZE, SIZE))
    centre = (SIZE - 1) / 2
    lit = 0.35 + 0.65 * stage / 4  # an empty node's veins hardly light
    for y in range(SIZE):
        for x in range(SIZE):
            edge = max(abs(x - centre), abs(y - centre)) / centre
            noise = jitter[y][x]  # each pixel its own step of tone, so it never reads as a flat fill
            colour = pick(FLESH, grain[y][x] * 0.75 + 0.25 * (1 - edge) + 0.15 * pulse * lit - 0.1 + noise)
            v = veins[y][x]
            if v > 0.25:
                colour = pick(VEIN, v * (0.25 + 0.75 * pulse * lit) + noise)
            if (x, y) in core and pulse * lit > 0.45:
                colour = pick(CORE, (pulse * lit - 0.45) / 0.55 + noise)
            image.putpixel((x, y), colour + (255,))
    return image


def main():
    os.makedirs(OUT, exist_ok=True)
    for stage, (beat_ticks, frame_ticks) in enumerate(STAGES):
        rng = random.Random(20261119)
        grain, jitter, veins, core = layout(rng)
        frames = beat_ticks // frame_ticks
        strip = Image.new('RGBA', (SIZE, SIZE * frames))
        for i in range(frames):
            strip.paste(frame(grain, jitter, veins, core, stage, beat(i / frames)), (0, i * SIZE))
        name = 'node_%d' % stage
        strip.save(os.path.join(OUT, name + '.png'))
        meta = {'animation': {'frametime': frame_ticks, 'interpolate': True}}
        with open(os.path.join(OUT, name + '.png.mcmeta'), 'w', encoding='utf-8', newline='\n') as f:
            f.write(json.dumps(meta, indent=2) + '\n')


if __name__ == '__main__':
    main()
