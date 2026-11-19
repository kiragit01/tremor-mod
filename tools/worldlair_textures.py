"""Draws the textures of a lair in the world: tremor:oiled_stone (stone black with the creature's oil) and tremor:lair_vein
(dark flesh grown through it, dark, dimming and lit by the heart's pulse). Hard pixels, every pixel its own tone: the
stone from vanilla deepslate's palette sunk toward black, oil running down it in streaks with a few cold glints of its
film; the veins in the node's flesh palette (tools/node_texture.py), wandering across the block edge to edge so that
blocks side by side read as one ragged web.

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


def veins(rng):
    """Strands from edge to edge: across, down, and a short branch; each pixel how far into a strand it is (0..1)."""
    w = [[0.0] * SIZE for _ in range(SIZE)]

    def strand(x, y, dx, dy, steps, strength):
        for _ in range(steps):
            if 0 <= x < SIZE and 0 <= y < SIZE:
                w[y][x] = max(w[y][x], strength * rng.uniform(0.75, 1.0))
                if rng.random() < 0.35:  # a pixel thicker here and there
                    nx, ny = x + dy, y + dx
                    if 0 <= nx < SIZE and 0 <= ny < SIZE:
                        w[ny][nx] = max(w[ny][nx], strength * 0.6)
            x += dx
            y += dy
            if rng.random() < 0.4:
                if dx:
                    y += rng.choice((-1, 1))
                else:
                    x += rng.choice((-1, 1))
            x = max(0, min(SIZE - 1, x)) if dy else x
            y = max(0, min(SIZE - 1, y)) if dx else y

    strand(0, rng.randrange(4, 12), 1, 0, SIZE, 1.0)
    strand(rng.randrange(4, 12), 0, 0, 1, SIZE, 1.0)
    strand(rng.randrange(3, 13), rng.randrange(3, 13), rng.choice((-1, 1)), 0, rng.randint(4, 7), 0.7)
    return w


def write(name, img):
    out = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            out.putpixel((x, y), img[y][x])
    out.save(os.path.join(OUT, name + '.png'))


def main():
    write('oiled_stone', stone(random.Random(0x0115)))
    # Four webs of their own, each lit and dimmed the same way, so no two blocks side by side need match.
    for variant in range(4):
        base = stone(random.Random(0x7E1 + 16 * variant))
        w = veins(random.Random(0x7E2 + 16 * variant))
        grain = random.Random(0x7E3 + 16 * variant)
        tones = [[grain.random() for _ in range(SIZE)] for _ in range(SIZE)]
        for name, palette in VEIN.items():
            img = [row[:] for row in base]
            for y in range(SIZE):
                for x in range(SIZE):
                    if w[y][x] > 0:
                        t = min(0.999, w[y][x] * 0.7 + tones[y][x] * 0.3)
                        img[y][x] = palette[int(t * len(palette))]
            write(name + ('' if variant == 0 else '_' + str(variant + 1)), img)


if __name__ == '__main__':
    main()
