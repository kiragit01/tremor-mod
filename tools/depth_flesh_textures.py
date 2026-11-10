"""Draws the textures of the Depth creature's flesh (tremor:depth_flesh_1..4) and of its scars (tremor:depth_scar):
dark 16x16 tiles of flesh, each made of a palette taken from a vanilla block of dark red or maroon, laid over with
noise that wraps round the tile (so the tiles join without seams) and per-pixel grain, never a flat fill.

Usage: python tools/depth_flesh_textures.py  (needs Pillow; writes into src/main/resources/assets/tremor/textures/block)
Deterministic: the same files on every run.
"""
import math
import os
import random

from PIL import Image

SIZE = 16
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block')

# Palettes read off vanilla's own textures, darkest first.
NETHER_WART_BLOCK = ['5a0000', '6a0400', '7b0000', '941818', 'ac2020']
RED_NETHER_BRICKS = ['2e0001', '340103', '390405', '440507', '560e10', '6b1317', '73171a']
CRIMSON_STEM = ['442131', '4b2737', '521810', '562c3e', '7b0000', '890f0f', '961515', 'b12727']
NETHERRACK = ['411616', '501b1b', '511515', '572121', '652828', '723232', '854242']
STRIPPED_CRIMSON_STEM = ['782c49', '7e3452', '803853', '82385a', '89395b', '963e62', 'a04468']


def rgb(hexes):
    return [tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) for h in hexes]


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


def paint(name, palette, field, rng, darken=0.95, grain=0.16):
    """Colours each pixel from the palette by the field (0..1) plus grain, then darkens it all a little."""
    pal = rgb(palette)
    img = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            t = field(x, y) + (rng.random() - 0.5) * grain
            t = max(0.0, min(0.999, t))
            c = pal[int(t * len(pal))]
            img.putpixel((x, y), tuple(min(255, int(v * darken)) for v in c))
    img.save(os.path.join(OUT, name + '.png'))


def main():
    rng = random.Random(1505)
    # 1: mottled, swollen flesh in blobs.
    blobs, fine = value_noise(rng, 4), value_noise(rng, 8)
    paint('depth_flesh_1', NETHER_WART_BLOCK, lambda x, y: 0.15 + 0.65 * blobs[y][x] ** 1.5 + 0.2 * fine[y][x], rng)
    # 2: muscle, strands running across the tile.
    strands = value_noise(rng, 8)
    paint('depth_flesh_2', RED_NETHER_BRICKS,
          lambda x, y: 0.5 + 0.4 * math.sin(2 * math.pi * (y / SIZE * 3 + 0.5 * strands[y][x])) * strands[y][x]
          + 0.1 * strands[(y + 5) % SIZE][x], rng, darken=1.1)
    # 3: flesh with dark veins winding through it.
    base, wind = value_noise(rng, 4), value_noise(rng, 2)

    def veined(x, y):
        vein = abs(math.sin(2 * math.pi * (x / SIZE * 2 + wind[y][x] * 1.5)))
        return 0.35 + 0.45 * base[y][x] - (0.4 if vein < 0.22 else 0)
    paint('depth_flesh_3', CRIMSON_STEM, veined, rng, darken=0.9)
    # 4: pitted, older flesh.
    pits, lumps = value_noise(rng, 8), value_noise(rng, 4)
    paint('depth_flesh_4', NETHERRACK,
          lambda x, y: 0.2 + 0.6 * lumps[y][x] - (0.3 if pits[y][x] > 0.75 else 0), rng, darken=1.0)
    # The scar: a paler raised ridge down the middle of the tile, stitched across now and then.
    ridge = value_noise(rng, 4)

    def scar(x, y):
        d = abs(x + 0.5 - SIZE / 2 + (ridge[y][x] - 0.5) * 3) / (SIZE / 2)
        stitch = 0.25 if y % 5 == 2 and d < 0.5 else 0
        return 0.85 - d * 0.9 - stitch
    paint('depth_scar', STRIPPED_CRIMSON_STEM, scar, rng, darken=0.85, grain=0.2)


if __name__ == '__main__':
    main()
