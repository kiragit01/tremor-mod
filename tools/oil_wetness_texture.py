"""The oil creature's wet face (block/oil_wet.png, the wet look of /tremor depth oil glint): 32 frames of 16 by 16 one
under another, the game's to animate (its .mcmeta: 4 ticks a frame, each frame eased into the next, a loop of 6.4 s).
Every texel is opaque and almost all are pure black, so that drawn on the oil's faces and lit by the world's own light
nothing shows but where light falls on one of the few pale texels: drops running slowly one way (down the texture),
each with a short dimmer tail and a pace and a life of its own, a crest or two of a few texels sliding the same way, and
a few still glints that breathe. Everything fades in and out; nothing jumps; a frame passes into the next by a texel
at most. Run from the repository root: python tools/oil_wetness_texture.py [preview.png]"""
import math
import random
import sys

from PIL import Image

OUT = "src/main/resources/assets/tremor/textures/block/oil_wet.png"
SIZE, FRAMES = 16, 32
# The glint's own greys (the old glint's steps, a cold water grey), brightest first.
BRIGHT, MID, DIM = (176, 188, 204), (98, 108, 124), (48, 54, 66)
r = random.Random(11)


def envelope(t, rise, fall):
    """0 at both ends of a life (t in 0..1), 1 between, eased over `rise` and `fall` of it."""
    if t < 0 or t > 1:
        return 0.0
    e = min(t / rise, (1 - t) / fall, 1.0)
    return e * e * (3 - 2 * e)


def life(frame, start, length):
    """How far through its life (0..1) a thing born at `start` and living `length` frames is, the loop wrapping."""
    return ((frame - start) % FRAMES) / length


things = []
# Drops: a column, a row to start from, how far it runs, when, how long, and how long its tail is.
for n in range(6):
    things.append(("drop", r.randrange(SIZE), r.randrange(SIZE), 4 + r.randrange(6), r.randrange(FRAMES),
                   14 + r.randrange(9), 1 + r.randrange(2)))
# Crests: a short dash across, sliding the same way more slowly.
for n in range(2):
    things.append(("crest", r.randrange(SIZE - 3), r.randrange(SIZE), 2 + r.randrange(2), r.randrange(FRAMES),
                   16 + r.randrange(8), 2 + r.randrange(2)))
# Still glints that breathe.
for n in range(5):
    things.append(("glint", r.randrange(SIZE), r.randrange(SIZE), 0, r.randrange(FRAMES), 10 + r.randrange(10), 0))


def frame_levels(frame):
    """The frame as brightness per texel: (strength 0..1, tone), the brightest thing on a texel winning."""
    grid = [[(0.0, DIM) for _ in range(SIZE)] for _ in range(SIZE)]

    def put(x, y, strength, tone):
        x, y = x % SIZE, y % SIZE
        if strength * sum(tone) > grid[y][x][0] * sum(grid[y][x][1]):
            grid[y][x] = (strength, tone)

    for kind, x, y, run, start, length, extra in things:
        t = life(frame, start, length)
        if kind == "drop":
            e = envelope(t, 0.2, 0.25)
            at = y + run * t
            row, part = math.floor(at), at - math.floor(at)
            # The head passes from one row to the next by sharing its light between them.
            put(x, row, e * (1 - part), BRIGHT)
            put(x, row + 1, e * part, BRIGHT)
            for k in range(1, extra + 1):
                put(x, row + 1 - k, e * (0.9 if k == 1 else 0.6), MID if k == 1 else DIM)
        elif kind == "crest":
            e = envelope(t, 0.3, 0.3)
            at = y + run * t
            row, part = math.floor(at), at - math.floor(at)
            for k in range(extra):
                tone = MID if k == extra // 2 else DIM
                put(x + k, row, e * (1 - part), tone)
                put(x + k, row + 1, e * part, tone)
        else:
            put(x, y, envelope(t, 0.4, 0.4) * 0.9, MID if (x + y) % 3 else BRIGHT)
    return grid


def frame_image(frame):
    im = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 255))
    grid = frame_levels(frame)
    for y in range(SIZE):
        for x in range(SIZE):
            s, tone = grid[y][x]
            if s > 0.02:
                im.putpixel((x, y), tuple(round(c * s) for c in tone) + (255,))
    return im


sheet = Image.new("RGBA", (SIZE, SIZE * FRAMES), (0, 0, 0, 255))
for f in range(FRAMES):
    sheet.paste(frame_image(f), (0, f * SIZE))
sheet.save(OUT)
with open(OUT + ".mcmeta", "w", newline="\n") as meta:
    meta.write('{\n  "animation": {\n    "frametime": 4,\n    "interpolate": true\n  }\n}\n')
lit = sum(1 for f in range(FRAMES) for row in frame_levels(f) for s, _ in row if s > 0.25) / FRAMES
print(OUT, "about", round(lit, 1), "lit texels of 256 a frame")

if len(sys.argv) > 1:
    # Every other frame side by side, twelve times the size, to look at.
    shown = range(0, FRAMES, 2)
    strip = Image.new("RGB", (len(shown) * (SIZE * 12 + 4), SIZE * 12), (60, 0, 0))
    for i, f in enumerate(shown):
        strip.paste(frame_image(f).convert("RGB").resize((SIZE * 12, SIZE * 12), Image.NEAREST), (i * (SIZE * 12 + 4), 0))
    strip.save(sys.argv[1])
