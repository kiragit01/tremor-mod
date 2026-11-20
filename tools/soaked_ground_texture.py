"""Draws tremor:wasteland_ground_soaked and its two neighbours in the drained lake's tide bands: the wasteland's pink
ground where the oil lay and drained away (the belly's ending, after the Depth). The pink ground's own texels taken dark
and wet, every texel its own tone, with ragged clumps of the oil's black left in it and a few glints of wet on them; no
flat fill. Tiles (the clumps wrap round the edges). _wet: next to the oil, nearly black, more glints; _dry: toward the
old shore, the pink coming back through, the clumps dried to a grey crust, no glints.

Usage: python tools/soaked_ground_texture.py  (needs Pillow; reads wasteland_ground.png, writes
wasteland_ground_soaked*.png beside it). Deterministic: the same files on every run.
"""
import os
import random

from PIL import Image

SIZE = 16
DIR = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures', 'block')
# The oil's own tones (oil_bed, oil_still), darkest first, and its glints of wet (oil_wet).
OIL = [(8, 8, 11), (13, 12, 17), (19, 17, 24), (26, 23, 31)]
GLINT = [(58, 60, 72), (78, 80, 95)]
# The oil dried on the ground: a grey crust, deepslate's tones warmed a little toward the pink.
CRUST = [(40, 35, 43), (49, 43, 52), (58, 51, 61), (66, 58, 68)]


def draw(name, seed, clumps, grow, k0, kspan, mix, max_glints, black_tones):
    rng = random.Random(seed)
    ground = Image.open(os.path.join(DIR, 'wasteland_ground.png')).convert('RGB')
    # Ragged clumps of black, each grown texel by texel from a seed onto a random neighbour of what it has (so full,
    # not threads), wrapping round, about a third of the texels.
    black = [[False] * SIZE for _ in range(SIZE)]
    for _ in range(clumps):
        clump = [(rng.randrange(SIZE), rng.randrange(SIZE))]
        for _ in range(rng.randint(3, grow)):
            x, y = rng.choice(clump)
            dx, dy = rng.choice([(1, 0), (-1, 0), (0, 1), (0, -1)])
            clump.append(((x + dx) % SIZE, (y + dy) % SIZE))
        for x, y in clump:
            black[y][x] = True
    out = Image.new('RGB', (SIZE, SIZE))
    glints = 0
    for y in range(SIZE):
        for x in range(SIZE):
            grain = rng.random()
            if black[y][x]:
                # A glint only on the black, never two side by side.
                if glints < max_glints and grain > 0.93 and not (x > 0 and out.getpixel((x - 1, y)) in GLINT):
                    glints += 1
                    out.putpixel((x, y), GLINT[rng.randrange(len(GLINT))])
                else:
                    out.putpixel((x, y), black_tones[min(len(black_tones) - 1, int(grain * len(black_tones)))])
                continue
            # The pink taken dark and wet: its own texel dimmed, cooled toward the oil, a little of its grain kept.
            r, g, b = ground.getpixel((x, y))
            k = k0 + kspan * grain
            out.putpixel((x, y), tuple(int(round((c * k) * (1 - mix) + o * mix)) for c, o in zip((r, g, b), OIL[2])))
    out.save(os.path.join(DIR, name + '.png'))


def main():
    draw('wasteland_ground_soaked', 0x50A4ED, 7, 12, 0.3, 0.22, 0.3, 3, OIL)
    draw('wasteland_ground_soaked_wet', 0x0E7A11, 10, 14, 0.17, 0.16, 0.42, 6, OIL)
    draw('wasteland_ground_soaked_dry', 0xD27C2A, 5, 8, 0.5, 0.24, 0.16, 0, CRUST)


if __name__ == '__main__':
    main()
