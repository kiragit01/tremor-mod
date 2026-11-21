# The textures of the grip round a world lair's heart (tremor:lair_grip): its flesh, and the crack down a finger's side
# as it waits (marked), as the one to strike (lit) and burst. Hard pixels in the mod's own flesh ramp (the lair veins'
# and the node's), per-pixel noise, no flat fills. The crack enters every face at x 7 and leaves it at x 7, so it runs
# on unbroken down a column of them.
# Run: python tools/lair-grip-textures.py  (writes src/main/resources/assets/tremor/textures/block/lair_grip*.png)
import os
import random

from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'textures',
                   'block')
# The flesh ramp of lair_vein, lair_vein_dim, lair_vein_lit and node_N, darkest first; then two hotter steps for
# the heart's light at a lit point's core.
RAMP = ['1e060a', '2c080e', '3a0a12', '4a0e18', '5c141e', '6e1620', '8c1e28', 'b02834', 'd64642', 'e86e5c',
        'f2906e', 'ffb48c']
HOLE = '0e0204'
CRACK = [7, 7, 8, 8, 7, 6, 6, 7, 8, 8, 7, 7, 8, 8, 7, 7]  # x of the crack's core in each row
KNOT = {6: (6, 9), 7: (5, 10), 8: (5, 10), 9: (6, 9)}  # rows where it swells into the point: x from, to (inclusive)


def rgb(i):
    h = RAMP[max(0, min(len(RAMP) - 1, i))]
    return tuple(int(h[k:k + 2], 16) for k in (0, 2, 4))


def flesh(seed):
    """Dark flesh with sinews running down it and a red vein or two, as ramp indices."""
    r = random.Random(seed)
    px = [[r.choice([1, 1, 1, 2, 2, 2, 3]) for _ in range(16)] for _ in range(16)]
    # Sinews: meandering lines down the face, a step lighter, a dark seam beside each.
    for start in (1, 4, 11, 14):
        x = start
        for y in range(16):
            if r.random() < 0.3:
                x += r.choice([-1, 1])
            x %= 16
            px[y][x] = min(3, px[y][x] + 1)
            px[y][(x + 1) % 16] = max(0, px[y][(x + 1) % 16] - 1)
    # Veins: thin red lines wandering over it, slanting and turning, each forking once (the node's look).
    def vein(x, y, dx, dy, steps, fork):
        for i in range(steps):
            if 0 <= x < 16 and 0 <= y < 16:
                px[y][x] = r.choice([3, 4, 4, 5]) if i < steps - 2 else 3
            if fork and i == steps // 2:
                vein(x, y, dx, -dy or 1, steps // 2, False)
            if r.random() < 0.55:
                x += dx
            if r.random() < 0.55:
                y += dy
            if r.random() < 0.2:
                dx, dy = (dx, -dy) if r.random() < 0.5 else (dx, dy)
    vein(0, r.randint(2, 5), 1, 1, 13, True)
    vein(15, r.randint(9, 13), -1, -1, 11, True)
    return px


def crack(px, core, lip, knot, centre, seed):
    """The crack down the middle: its core lit from within (ramp index core), the lips round it, the swelling point."""
    r = random.Random(seed)
    for y, x in enumerate(CRACK):
        px[y][x] = core + (1 if r.random() < 0.3 else 0)
        for side in (-1, 1):
            if 0 <= x + side < 16:
                px[y][x + side] = 0 if r.random() < 0.6 else lip  # the crack's dark lip, a lighter edge now and then
    for y, (a, b) in KNOT.items():
        for x in range(a, b + 1):
            edge = x in (a, b)
            px[y][x] = lip if edge else knot + (1 if r.random() < 0.35 else 0)
    for y, x in centre:
        px[y][x] = knot + 2


def save(name, px):
    im = Image.new('RGB', (16, 16))
    for y in range(16):
        for x in range(16):
            v = px[y][x]
            im.putpixel((x, y), tuple(int(HOLE[k:k + 2], 16) for k in (0, 2, 4)) if v < 0 else rgb(v))
    im.save(os.path.join(OUT, name + '.png'))


base = flesh(0x6219)
save('lair_grip', base)

marked = [row[:] for row in base]
crack(marked, 6, 4, 7, [(7, 7), (8, 8), (7, 8)], 1)
save('lair_grip_marked', marked)

lit = [row[:] for row in base]
crack(lit, 8, 6, 9, [(7, 7), (7, 8), (8, 7), (8, 8)], 1)
for y, x in ((5, 7), (10, 8), (7, 4), (8, 11)):  # the light spilling round the point, a step brighter
    lit[y][x] = max(lit[y][x], 5)
save('lair_grip_lit', lit)

burst = [row[:] for row in base]
crack(burst, 1, 2, 1, [], 1)
r = random.Random(3)
HOLE_ROWS = {4: (6, 9), 5: (5, 10), 6: (4, 10), 7: (4, 11), 8: (4, 11), 9: (5, 11), 10: (5, 10), 11: (6, 9)}
for y, (a, b) in HOLE_ROWS.items():  # the point torn open: a ragged hole, raw flesh round its rim, strings across it
    a += r.choice([0, 0, 1])
    b -= r.choice([0, 0, 1])
    for x in range(a, b + 1):
        rim = x in (a, b) or y in (4, 11)
        burst[y][x] = r.choice([6, 7, 7, 8]) if rim else -1 if r.random() < 0.8 else 0
for y, x in ((6, 8), (7, 7), (9, 8), (8, 6)):
    burst[y][x] = 1  # a string of flesh left across the hole
for y, x in ((3, 7), (12, 8), (7, 3), (9, 12)):
    burst[y][x] = 5  # torn flesh round it, a step lighter
save('lair_grip_burst', burst)

# The models: each part of a finger a knuckled lump or two of flesh, leaning to the north-west (the heart, at turn 0),
# one lump turned a little as the heart's lumps are; the crack on their sides (where the knot falls on the knuckle).
import json

MODELS = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'models', 'block')
STATES = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'tremor', 'blockstates')
PARTS = {  # kind: [(from, to, turned)]
    'root': [([1, 0, 1], [15, 5, 14], 0), ([4, 0, 0], [11, 7, 7], 22.5)],
    'foot': [([2, 0, 2], [15, 6, 15], 0), ([1, 6, 1], [12, 16, 12], 0)],
    'knuckle': [([1, 0, 1], [11, 16, 11], 0), ([0, 5, 0], [12, 11, 12], 22.5)],
    'tip': [([1, 0, 1], [11, 10, 11], 0), ([0, 4, 0], [7, 10, 7], -22.5)],
}
CRACKS = ['whole', 'marked', 'lit', 'burst']


def model(kind, crack):
    side = 'tremor:block/lair_grip' if crack == 'whole' or kind == 'root' else 'tremor:block/lair_grip_' + crack
    elements = []
    for a, b, turned in PARTS[kind]:
        e = {'from': a, 'to': b, 'faces': {}}
        for face in ('north', 'south', 'east', 'west'):
            e['faces'][face] = {'texture': '#side'}
        for face in ('up', 'down'):
            e['faces'][face] = {'texture': '#end'}
        if turned:
            e['rotation'] = {'origin': [(a[0] + b[0]) / 2, 8, (a[2] + b[2]) / 2], 'axis': 'y', 'angle': turned}
        elements.append(e)
    return {'textures': {'particle': side, 'side': side, 'end': 'tremor:block/lair_grip'}, 'elements': elements}


for old in ('lair_grip', 'lair_grip_marked', 'lair_grip_lit', 'lair_grip_burst'):
    path = os.path.join(MODELS, old + '.json')
    if os.path.exists(path):
        os.remove(path)  # the first pass's whole-block models
variants = {}
for k, kind in enumerate(['root', 'foot', 'knuckle', 'tip']):
    for c, crack in enumerate(CRACKS):
        name = 'lair_grip_' + kind + ('' if kind == 'root' else '_' + crack)
        if kind != 'root' or crack == 'whole':
            with open(os.path.join(MODELS, name + '.json'), 'w', newline='\n') as f:
                json.dump(model(kind, crack), f, indent=2)
                f.write('\n')
        for turn in range(4):
            v = {'model': 'tremor:block/' + name}
            if turn:
                v['y'] = 90 * turn
            variants['crack=%d,kind=%d,turn=%d' % (c, k, turn)] = v
with open(os.path.join(STATES, 'lair_grip.json'), 'w', newline='\n') as f:
    json.dump({'variants': variants}, f, indent=2)
    f.write('\n')
