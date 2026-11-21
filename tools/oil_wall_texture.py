"""The sides of tremor:oil_wall (block/oil_wall.png), rock wholly in the creature's oil with the oil running down it:
32 frames of 16 by 16 one under another, the game's to animate (its .mcmeta: 3 ticks a frame, each eased into the next,
a loop of 4.8 s). A thin film of the oil over the rock (the world lair's oiled stone taken darker, texel by texel, a few
specks of the rock where it is thinnest); three runs of thick black oil down it the tile's whole height, each stepping a
texel aside somewhere and back, its one edge catching the light, a glossy crest sliding down it once a loop (so it tiles
in time and up the wall); and drops running down the film between them, each leaving a black trail that thins away
behind it, its head the wet glint (oil_wet's greys). Nothing jumps; a frame passes into the next by half a texel.
Run from the repository root: python tools/oil_wall_texture.py [preview.png]"""
import math
import random
import sys

from PIL import Image

OUT = "src/main/resources/assets/tremor/textures/block/oil_wall.png"
SIZE, FRAMES = 16, 32
# The film over the rock (oiled_stone's tones taken darker), darkest first; a run's thick black, its lit edge, its
# gloss; the rock where the film is thinnest.
BASE = [(9, 9, 12), (11, 11, 14), (13, 12, 16), (16, 15, 19)]
THICK = [(3, 3, 4), (4, 4, 6)]
EDGE = [(19, 19, 24), (23, 23, 29)]
GLOSS = [(30, 30, 39), (42, 43, 54), (56, 59, 71)]
ROCK = [(23, 22, 27), (28, 27, 32)]
# The wet glint (oil_wet's greys), brightest first.
BRIGHT, MID, DIM = (88, 97, 112), (58, 62, 74), (32, 35, 44)
r = random.Random(31)

base = [[BASE[min(3, max(0, round(r.gauss(1.3, 0.7))))] for _ in range(SIZE)] for _ in range(SIZE)]
# Runs: a column each (spread over the tile), a stretch of rows where it stands a texel aside, a stretch two wide, the
# side its edge is lit on, and where its crest is at the loop's start.
runs = []
for x0 in (r.randrange(0, 3), r.randrange(5, 9), r.randrange(11, 14)):
    a, b = sorted(r.sample(range(SIZE), 2))
    side = r.choice((-1, 1))
    path = [(x0 + (side if a <= y < b else 0)) % SIZE for y in range(SIZE)]
    w0 = r.randrange(SIZE)
    wide = [(y - w0) % SIZE < 3 + r.randrange(4) for y in range(SIZE)]
    runs.append((path, wide, r.choice((-1, 1)), r.random() * SIZE))
taken = {((path[y] + d) % SIZE, y) for path, _, _, _ in runs for y in range(SIZE) for d in (-1, 0, 1, 2)}
for _ in range(4):
    x, y = r.randrange(SIZE), r.randrange(SIZE)
    if (x, y) not in taken:
        base[y][x] = r.choice(ROCK)
# Drops down the film: a column clear of the runs, the row it starts at, how far it runs, when, how long it lives.
free = sorted({x for x in range(SIZE)} - {x for x, _ in taken})
drops = [(r.choice(free), r.randrange(SIZE), 6 + r.randrange(5), r.randrange(FRAMES), 16 + r.randrange(8))
         for _ in range(3)]


def mix(a, b, s):
    s = max(0.0, min(1.0, s))
    return tuple(round(x + (y - x) * s) for x, y in zip(a, b))


def frame(f):
    px = [row[:] for row in base]
    for path, wide, lit, start in runs:
        for y in range(SIZE):
            # One crest a loop, sliding down the tile's height: half a texel a frame.
            u = ((y - SIZE * f / FRAMES - start) % SIZE) / SIZE
            crest = max(0.0, math.cos(math.pi * (u - 0.5) * 2.5)) ** 4 if abs(u - 0.5) < 0.2 else 0.0
            x = path[y]
            px[y][x] = mix(THICK[(y * 7 + x) % 2], GLOSS[min(2, int(crest * 3))], crest)
            right = x
            if wide[y]:
                right = (x + 1) % SIZE
                px[y][right] = mix(THICK[1], GLOSS[0], crest * 0.6)
            edge = (right + 1) % SIZE if lit > 0 else (x - 1) % SIZE
            px[y][edge] = mix(EDGE[(y * 3 + edge) % 2], GLOSS[0], crest * 0.5)
    for x, y0, length, start, life in drops:
        t = ((f - start) % FRAMES) / life
        if t > 1:
            continue
        # The head runs down for the first two thirds of its life, then the drop thins away where it stopped.
        go = min(1.0, t / 0.66)
        fade = 1.0 if t < 0.66 else 1 - (t - 0.66) / 0.34
        appear = min(1.0, t / 0.12)
        at = y0 + length * (go * go * (3 - 2 * go))
        row, part = math.floor(at), at - math.floor(at)
        for k in range(0, row - y0 + 1):
            y = (y0 + k) % SIZE
            px[y][x] = mix(px[y][x], THICK[0], 0.8 * fade * appear * (0.5 + 0.5 * k / max(1, row - y0)))
        for k, s in ((0, 1 - part), (1, part)):
            y = (row + k) % SIZE
            px[y][x] = mix(px[y][x], BRIGHT if t < 0.66 else MID, s * fade * appear)
        y = (row - 1) % SIZE
        if row > y0:
            px[y][x] = mix(px[y][x], DIM, 0.7 * fade * appear)
    im = Image.new("RGBA", (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            im.putpixel((x, y), px[y][x] + (255,))
    return im


sheet = Image.new("RGBA", (SIZE, SIZE * FRAMES))
for f in range(FRAMES):
    sheet.paste(frame(f), (0, f * SIZE))
sheet.save(OUT)
with open(OUT + ".mcmeta", "w", newline="\n") as meta:
    meta.write('{\n  "animation": {\n    "frametime": 3,\n    "interpolate": true\n  }\n}\n')
print(OUT)

if len(sys.argv) > 1:
    # Every fourth frame as a wall of 3 by 3 tiles, ten times the size: as it is, and three times as bright.
    shown = range(0, FRAMES, 4)
    tile = SIZE * 3 * 10
    strip = Image.new("RGB", (len(shown) * (tile + 6), 2 * tile + 6), (90, 0, 0))
    for i, f in enumerate(shown):
        wall = Image.new("RGB", (SIZE * 3, SIZE * 3))
        one = frame(f).convert("RGB")
        for a in range(3):
            for b in range(3):
                wall.paste(one, (a * SIZE, b * SIZE))
        big = wall.resize((tile, tile), Image.NEAREST)
        strip.paste(big, (i * (tile + 6), 0))
        strip.paste(big.point(lambda v: min(255, v * 3)), (i * (tile + 6), tile + 6))
    strip.save(sys.argv[1])
