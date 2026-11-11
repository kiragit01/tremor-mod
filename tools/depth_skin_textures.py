"""Draws the dark skins of the Depth's creature (tremor:depth_<family>_1..5 for slick, basalt, hide and glass), its
eye's socket linings (tremor:depth_socket_amber, _pale, _cold) and bone-pale pupil (tremor:depth_pupil_bone), and its
specks, and writes their blockstates and models: 16x16 tiles in the vanilla manner, each family a palette of a few steps taken
from vanilla's dark blocks (obsidian, basalt, tuff, sculk, soul soil, dark oak), laid over with noise pixel by pixel,
never a flat fill or a gradient. Five tiles a family, so that no tile visibly repeats over the body.

Usage: python tools/depth_skin_textures.py  (needs Pillow; writes into src/main/resources/assets/tremor)
Deterministic: the same files on every run.
"""
import json
import os
import random

from PIL import Image

SIZE = 16
TILES = 5
ROOT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor')

# Palettes, darkest first, read off vanilla's own textures and pushed a step toward each family's colour.
SLICK = ['050409', '0a0811', '100c1c', '15132a', '1b1b36', '232645']  # obsidian, colder
SLICK_CATCH = ['3a4270', '56628f']  # the few pixels that catch the light
BASALT = ['1a2125', '222a2b', '2a3230', '333b37', '3c443e', '484f47']  # basalt side and tuff, toward sculk's green
HIDE = ['181210', '201713', '281e17', '30251c', '3a2c21', '443428']  # soul soil and dark oak, darker
HIDE_SPECK = ['76695a', '8e806c']
GLASS = ['000001', '06030b', '0d0918', '15102a', '1f1838', '2d2248']  # obsidian
GLASS_CHIP = ['5f43a0', '8d70d0']  # crying obsidian's violet, rare


# How much each family's palette is lifted over vanilla's (obsidian itself reads as pure black at the lantern's edge).
LIFT = {'slick': 1.9, 'basalt': 1.35, 'hide': 1.45, 'glass': 1.9}


def rgb(h, lift=1.0):
    return tuple(min(255, int(int(h[i:i + 2], 16) * lift)) for i in (0, 2, 4))


def value_noise(rng, cx, cy):
    """Smooth noise over the tile with cx by cy cells, wrapping at the edges, 0..1 per pixel."""
    grid = [[rng.random() for _ in range(cx)] for _ in range(cy)]
    out = [[0.0] * SIZE for _ in range(SIZE)]
    for y in range(SIZE):
        for x in range(SIZE):
            fx, fy = x * cx / SIZE, y * cy / SIZE
            x0, y0 = int(fx), int(fy)
            tx, ty = fx - x0, fy - y0
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            a = grid[y0 % cy][x0 % cx]
            b = grid[y0 % cy][(x0 + 1) % cx]
            c = grid[(y0 + 1) % cy][x0 % cx]
            d = grid[(y0 + 1) % cy][(x0 + 1) % cx]
            out[y][x] = (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty
    return out


def sprinkle(img, rng, colours, count, avoid_edge=False):
    """A few single bright pixels (now and then two side by side), never in a row."""
    for _ in range(count):
        x, y = rng.randrange(SIZE), rng.randrange(SIZE)
        if avoid_edge:
            x, y = 1 + x % (SIZE - 2), 1 + y % (SIZE - 2)
        img.putpixel((x, y), rgb(rng.choice(colours), LIFTING))
        if rng.random() < 0.3:
            img.putpixel(((x + 1) % SIZE, y), rgb(colours[0], LIFTING))


def tile(field, palette, rng, grain):
    pal = [rgb(h, LIFTING) for h in palette]
    img = Image.new('RGB', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            t = max(0.0, min(0.999, field(x, y) + (rng.random() - 0.5) * grain))
            img.putpixel((x, y), pal[int(t * len(pal))])
    return img


def slick(rng):
    broad, fine = value_noise(rng, 3, 3), value_noise(rng, 8, 8)
    img = tile(lambda x, y: 0.1 + 0.55 * broad[y][x] + 0.3 * fine[y][x], SLICK, rng, 0.22)
    sprinkle(img, rng, SLICK_CATCH, rng.randint(2, 4))
    return img


def basalt(rng):
    # Streaks along the tile's x, which on the body's flank runs along its length.
    rows, cross = value_noise(rng, 2, 9), value_noise(rng, 5, 5)
    return tile(lambda x, y: 0.15 + 0.6 * rows[y][x] + 0.2 * cross[y][x], BASALT, rng, 0.2)


def hide(rng):
    cells, fine = value_noise(rng, 4, 4), value_noise(rng, 8, 8)

    def leather(x, y):
        crease = abs(cells[y][x] - 0.5) < 0.05
        return 0.3 + 0.35 * fine[y][x] + 0.25 * cells[y][x] - (0.3 if crease else 0)
    img = tile(leather, HIDE, rng, 0.2)
    sprinkle(img, rng, HIDE_SPECK, rng.randint(3, 6))
    return img


def glass(rng):
    # Obsidian's smooth lumps: a few broad facets of their own shade, under finer noise and grain.
    seeds = [(rng.uniform(0, SIZE), rng.uniform(0, SIZE), rng.random()) for _ in range(5)]
    fine = value_noise(rng, 6, 6)

    def facet(x, y):
        best, val = 1e9, 0
        for sx, sy, v in seeds:
            dx = min(abs(x - sx), SIZE - abs(x - sx))
            dy = min(abs(y - sy), SIZE - abs(y - sy))
            d = dx * dx + dy * dy
            if d < best:
                best, val = d, v
        return 0.15 + 0.5 * val + 0.2 * fine[y][x]
    img = tile(facet, GLASS, rng, 0.25)
    if rng.random() < 0.6:
        sprinkle(img, rng, GLASS_CHIP, rng.randint(1, 2), avoid_edge=True)
    return img


LIFTING = 1.0
FAMILIES = {'slick': slick, 'basalt': basalt, 'hide': hide, 'glass': glass}


# The eye's socket linings, as a froglight seen through water: each a palette from a vanilla froglight or lantern,
# darkest first, under noise with a darker frame round the tile (the froglight's own), so the blocks read as blocks.
SOCKETS = {
    'amber': ['8a5a1c', 'a8732a', 'c18b3c', 'd7a658', 'e9c27a', 'f4d996'],  # ochre froglight, deeper
    'pale': ['8f8878', 'aca493', 'c4bca8', 'd8d0bb', 'e6dfcc', 'f1ebdc'],  # pearlescent froglight toward bone
    'cold': ['1f5a66', '2c7381', '3f8f9b', '58aab2', '7cc4c6', 'a6dcd8'],  # sea lantern toward cyan
}
BONE = ['8f8a76', 'aaa48e', 'c2bca5', 'd4ceb8', 'dedac5', 'e6e2d2']  # bone block, dirtied


def socket(rng, palette):
    broad, fine = value_noise(rng, 4, 4), value_noise(rng, 8, 8)

    def field(x, y):
        frame = x in (0, SIZE - 1) or y in (0, SIZE - 1)
        return 0.25 + 0.45 * broad[y][x] + 0.3 * fine[y][x] - (0.15 if frame else 0)
    return tile(field, palette, rng, 0.25)


def bone(rng):
    broad, pits = value_noise(rng, 4, 4), value_noise(rng, 8, 8)
    return tile(lambda x, y: 0.35 + 0.5 * broad[y][x] - (0.35 if pits[y][x] > 0.78 else 0), BONE, rng, 0.2)


def write_json(path, data):
    with open(path, 'w', newline='\n') as f:
        json.dump(data, f, indent=2)
        f.write('\n')


def main():
    global LIFTING
    rng = random.Random(1506)
    for family, draw in FAMILIES.items():
        LIFTING = LIFT[family]
        for n in range(1, TILES + 1):
            name = 'depth_%s_%d' % (family, n)
            draw(rng).save(os.path.join(ROOT, 'textures', 'block', name + '.png'))
            write_json(os.path.join(ROOT, 'blockstates', name + '.json'),
                       {'variants': {'': {'model': 'tremor:block/' + name}}})
            write_json(os.path.join(ROOT, 'models', 'block', name + '.json'),
                       {'parent': 'minecraft:block/cube_all', 'textures': {'all': 'tremor:block/' + name}})
    LIFTING = 1.0
    eye = [('depth_socket_' + name, socket(rng, pal)) for name, pal in SOCKETS.items()] + [('depth_pupil_bone', bone(rng))]
    for name, img in eye:
        img.save(os.path.join(ROOT, 'textures', 'block', name + '.png'))
        write_json(os.path.join(ROOT, 'blockstates', name + '.json'), {'variants': {'': {'model': 'tremor:block/' + name}}})
        write_json(os.path.join(ROOT, 'models', 'block', name + '.json'),
                   {'parent': 'minecraft:block/cube_all', 'textures': {'all': 'tremor:block/' + name}})
    # The speck: a few pixels on black, added to the face they lie on (black adds nothing), never a soft spot.
    img = Image.new('RGB', (SIZE, SIZE))
    for x, y, c in [(7, 6, 'd8d0b8'), (8, 6, '9c9480'), (6, 9, '9c9480'), (10, 10, 'c8c0a4')]:
        img.putpixel((x, y), rgb(c))
    img.save(os.path.join(ROOT, 'textures', 'entity', 'depth', 'speck.png'))


if __name__ == '__main__':
    main()
