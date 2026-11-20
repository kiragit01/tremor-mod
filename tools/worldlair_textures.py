"""Draws the textures of a lair in the world: tremor:oiled_stone (stone black with the creature's oil) and the creature's
flesh, tremor:lair_vein, dark, dimming and lit by the heart's beat. Hard pixels, every pixel its own tone: the stone
from vanilla deepslate's palette sunk toward black, oil running down it in streaks with a few cold glints of its film;
the flesh in the node's palette (tools/node_texture.py), a tile that repeats without a seam: the socket's lumps are
blocks of it, and the veins the client draws over the lair's stone take its pixels where they run, so a strand is
never one flat tone and lights up pixel for pixel when the pulse passes.

Usage: python tools/worldlair_textures.py  (needs Pillow; writes into src/main/resources/assets/tremor/textures/block)
Deterministic: the same files on every run.
"""
import os
import random

from PIL import Image

SIZE = 16
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block')
# Vanilla deepslate's tones, sunk toward black (the oil soaked into it), darkest first.
STONE = [(12, 11, 14), (17, 16, 20), (22, 21, 25), (27, 26, 31), (33, 32, 37)]
# Where the oil runs thick: near black.
OIL = [(6, 5, 8), (9, 8, 11), (12, 11, 15)]
# Its film catching what light there is: cold, few.
GLINT = [(44, 42, 54), (54, 52, 66)]
# The node's flesh: dark, between, lit.
VEIN = {
    'lair_vein': [(30, 6, 10), (44, 8, 14), (58, 10, 18), (74, 14, 24)],
    'lair_vein_dim': [(74, 14, 24), (92, 20, 30), (110, 22, 32), (140, 30, 40)],
    'lair_vein_lit': [(140, 30, 40), (176, 40, 52), (214, 70, 66), (232, 110, 92)],
}


def stone(rng):
    img = [[rng.choice(STONE[1:4]) if rng.random() < 0.8 else rng.choice(STONE) for _ in range(SIZE)]
           for _ in range(SIZE)]
    # The oil runs down in streaks, ragged, of its own lengths.
    for _ in range(5):
        x, y = rng.randrange(SIZE), rng.randrange(SIZE)
        for _ in range(rng.randint(3, 9)):
            img[y % SIZE][x % SIZE] = rng.choice(OIL)
            y += 1
            if rng.random() < 0.25:
                x += rng.choice((-1, 1))
    for _ in range(rng.randint(3, 5)):
        img[rng.randrange(SIZE)][rng.randrange(SIZE)] = rng.choice(GLINT)
    return img


def flesh(rng):
    """How far up the flesh's tones each pixel lies (0..1): grain, dark creases wandering across, a few raised flecks.
    Everything wraps round the tile's edges."""
    w = [[0.3 + 0.35 * rng.random() for _ in range(SIZE)] for _ in range(SIZE)]
    for _ in range(5):  # creases
        x, y = rng.randrange(SIZE), rng.randrange(SIZE)
        dx, dy = rng.choice(((1, 0), (0, 1), (1, 1), (1, -1)))
        for _ in range(rng.randint(5, 11)):
            w[y % SIZE][x % SIZE] = 0.02 + 0.2 * rng.random()
            x += dx
            y += dy
            if rng.random() < 0.35:
                x += rng.choice((-1, 1)) if dy else 0
                y += rng.choice((-1, 1)) if dx and not dy else 0
    for _ in range(14):  # flecks, mostly single pixels
        x, y = rng.randrange(SIZE), rng.randrange(SIZE)
        w[y][x] = 0.78 + 0.2 * rng.random()
        if rng.random() < 0.3:
            w[y][(x + 1) % SIZE] = 0.7 + 0.2 * rng.random()
    return w


def write(name, img):
    out = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            out.putpixel((x, y), img[y][x])
    out.save(os.path.join(OUT, name + '.png'))


def main():
    write('oiled_stone', stone(random.Random(0x0115)))
    w = flesh(random.Random(0x7E2))
    for name, palette in VEIN.items():
        write(name, [[palette[min(len(palette) - 1, int(w[y][x] * len(palette)))] for x in range(SIZE)]
                     for y in range(SIZE)])


if __name__ == '__main__':
    main()
