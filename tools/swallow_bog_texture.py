"""Draws the black bog the swallowed player sinks into (tremor:block/swallow_bog, the look bog of the swallow): a 16x16
tile in the vanilla manner, near black, a cold navy in its lighter pixels, soft dark swirls under per-pixel grain and
a few navy glints, so it reads as a thick liquid and not as a hole cut in the picture; it wraps round, so the faces
join without seams.

Usage: python tools/swallow_bog_texture.py  (needs Pillow; writes into src/main/resources/assets/tremor)
Deterministic: the same file on every run.
"""
import os
import random

from PIL import Image

SIZE = 16
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block', 'swallow_bog.png')
# Darkest first: black toward a cold navy.
PALETTE = ['050609', '07090e', '0a0d14', '0d111b', '111623', '151b2c']
GLINTS = ['1c2438', '232c44']


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def value_noise(rng, cells):
    """Smooth noise over the tile with `cells` cells a side, wrapping at the edges, 0..1 per pixel."""
    grid = [[rng.random() for _ in range(cells)] for _ in range(cells)]
    out = [[0.0] * SIZE for _ in range(SIZE)]
    for y in range(SIZE):
        for x in range(SIZE):
            fx, fy = x * cells / SIZE, y * cells / SIZE
            x0, y0 = int(fx), int(fy)
            tx, ty = fx - x0, fy - y0
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            a = grid[y0 % cells][x0 % cells]
            b = grid[y0 % cells][(x0 + 1) % cells]
            c = grid[(y0 + 1) % cells][x0 % cells]
            d = grid[(y0 + 1) % cells][(x0 + 1) % cells]
            out[y][x] = (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty
    return out


def main():
    rng = random.Random(20261113)
    coarse, fine = value_noise(rng, 4), value_noise(rng, 8)
    img = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            v = 0.55 * coarse[y][x] + 0.25 * fine[y][x] + 0.2 * rng.random()
            colour = PALETTE[min(len(PALETTE) - 1, int(v * len(PALETTE)))]
            if rng.random() < 0.025:
                colour = GLINTS[rng.randrange(len(GLINTS))]
            img.putpixel((x, y), rgb(colour))
    img.save(OUT)


if __name__ == '__main__':
    main()
