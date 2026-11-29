"""Draws the textures of the Depth creature's eye: the dark blocks round its black (iris_block.png, see iris()) and its
pupils (textures/entity/depth/pupil_block.png), the white blocks each pupil is made of: 16x16 in the vanilla manner, near white and cold, a few steps of a pale blue-grey laid over
with noise pixel by pixel, and a few darker texels so a face is never blank; nothing of bone, quartz or any other
vanilla block (no grain running one way, no veins, no border). The renderer draws it full bright.

Usage: python tools/depth_pupil_texture.py  (needs Pillow; writes into src/main/resources/assets/tremor)
Deterministic: the same file on every run.
"""
import os
import random

from PIL import Image

SIZE = 16
ROOT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor')
# Lightest last: a cold near white, the steps under it greyer and bluer, as snow's and powder snow's are.
STEPS = ['dfe5ee', 'e7ecf3', 'eef2f7', 'f5f7fb']
DARK = ['aab3c2', 'bcc4d1']  # the few texels that keep a face from being blank


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def iris():
    """The dark blocks that live round the black of the staring eye (textures/entity/depth/iris_block.png): nearly
    black and cold, in small blotches of a few texels as blackstone's are, noise over them pixel by pixel, a few
    paler texels so that a face shows in the lantern's light and a few black ones; the renderer lights it as the hide."""
    steps = ['1c1b23', '26242f', '312f3c', '3e3b4b']
    pale, black = ['524d66', '625c78'], '0f0f15'
    rnd = random.Random(2707)
    # Blotches: a coarse value every three texels, eased between, cut into the four steps.
    coarse = [[rnd.random() for _ in range(7)] for _ in range(7)]
    im = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            fx, fy = x / 3.0, y / 3.0
            x0, y0 = int(fx), int(fy)
            tx, ty = fx - x0, fy - y0
            v = ((coarse[y0][x0] * (1 - tx) + coarse[y0][x0 + 1] * tx) * (1 - ty)
                 + (coarse[y0 + 1][x0] * (1 - tx) + coarse[y0 + 1][x0 + 1] * tx) * ty)
            step = min(3, max(0, int(v * 4 + (rnd.random() - 0.5) * 1.3)))
            im.putpixel((x, y), rgb(steps[step]))
    for n in range(6):
        im.putpixel((rnd.randrange(SIZE), rnd.randrange(SIZE)), rgb(pale[n % 2]))
    for n in range(6):
        im.putpixel((rnd.randrange(SIZE), rnd.randrange(SIZE)), rgb(black))
    out = os.path.join(ROOT, 'textures', 'entity', 'depth', 'iris_block.png')
    im.save(out)
    print('wrote', os.path.normpath(out))


def main():
    iris()
    rnd = random.Random(1311)
    im = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            # Mostly the two lightest steps, now and then a greyer one: noise pixel by pixel, no flat fill.
            r = rnd.random()
            step = 3 if r < 0.45 else 2 if r < 0.8 else 1 if r < 0.95 else 0
            im.putpixel((x, y), rgb(STEPS[step]))
    # A few darker texels, apart and uneven, one of them a pair.
    for n in range(7):
        x, y = rnd.randrange(SIZE), rnd.randrange(SIZE)
        im.putpixel((x, y), rgb(DARK[n % 2]))
        if n == 3:
            im.putpixel(((x + 1) % SIZE, y), rgb(DARK[1]))
    out = os.path.join(ROOT, 'textures', 'entity', 'depth', 'pupil_block.png')
    im.save(out)
    print('wrote', os.path.normpath(out))


if __name__ == '__main__':
    main()
