"""Draws the creature's hide that the copies round a swallowed player turn into (tremor:block/swallow_hide, the flesh
inside of the swallow): a 16x16 tile in the vanilla manner, a palette of a few steps between netherrack's dull reds
and red nether brick's near black, soft lumps with fine creases wandering between them (cells bent by noise, so
nothing reads as scales), per-pixel grain, a few paler specks; it wraps round, so the faces join without seams.

Usage: python tools/swallow_hide_texture.py  (needs Pillow; writes into src/main/resources/assets/tremor)
Deterministic: the same file on every run.
"""
import math
import os
import random

from PIL import Image

SIZE = 16
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block', 'swallow_hide.png')
# Darkest first: netherrack's reds pushed toward red nether brick.
PALETTE = ['2a0604', '380c0a', '461412', '531c18', '5f241f', '6b2c26', '76342c']
SPECKS = ['8c4038', '9a4c40']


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


def cells(rng, n):
    """Distance to the nearest of n seeds and to the second nearest, wrapping (the lumps and the creases between)."""
    seeds = [(rng.uniform(0, SIZE), rng.uniform(0, SIZE)) for _ in range(n)]
    f1 = [[0.0] * SIZE for _ in range(SIZE)]
    f2 = [[0.0] * SIZE for _ in range(SIZE)]
    for y in range(SIZE):
        for x in range(SIZE):
            ds = []
            for sx, sy in seeds:
                dx = min(abs(x + 0.5 - sx), SIZE - abs(x + 0.5 - sx))
                dy = min(abs(y + 0.5 - sy), SIZE - abs(y + 0.5 - sy))
                ds.append(math.sqrt(dx * dx + dy * dy))
            ds.sort()
            f1[y][x], f2[y][x] = ds[0], ds[1]
    return f1, f2


def main():
    rng = random.Random(1512)
    pal = [rgb(h) for h in PALETTE]
    f1, f2 = cells(rng, 11)
    fine, bend = value_noise(rng, 8), value_noise(rng, 4)
    img = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            crease = f2[y][x] - f1[y][x] < 0.7 + 0.9 * bend[y][x]
            t = (0.1 if crease else 0.38) + 0.4 * fine[y][x] + 0.12 * bend[y][x] + (rng.random() - 0.5) * 0.24
            img.putpixel((x, y), pal[int(max(0.0, min(0.999, t)) * len(pal))])
    for _ in range(rng.randint(3, 5)):
        x, y = rng.randrange(SIZE), rng.randrange(SIZE)
        img.putpixel((x, y), rgb(rng.choice(SPECKS)))
        if rng.random() < 0.35:
            img.putpixel(((x + 1) % SIZE, y), rgb(SPECKS[0]))
    img.save(OUT)
    print(OUT)


if __name__ == '__main__':
    main()
