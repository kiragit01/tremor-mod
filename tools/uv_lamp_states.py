"""The ultraviolet lamp's states, from its drawn texture (uv_lamp.png): the body with its crank in four places of a turn
(uv_lamp_crank0..3, crank0 as drawn) and the lens alone in four charges (uv_lamp_lens_full, _mid, _low, _spent), laid
over each other by the item's models; and the plain lamp (lamp.png), the same body without its crank and with a
warm lens instead of the violet one. Run from the repository root: python tools/uv_lamp_states.py"""
from PIL import Image

D = "src/main/resources/assets/tremor/textures/item/"
src = Image.open(D + "uv_lamp.png").convert("RGBA")
W, H = src.size


def violet(p):
    r, g, b, a = p
    return a and b > 100 and b > g + 40 and r > g


def copper(p):
    r, g, b, a = p
    return a and r > 130 and r > b + 40 and g > 60


lens = Image.new("RGBA", (W, H))
body = Image.new("RGBA", (W, H))
crank = {}
for y in range(H):
    for x in range(W):
        p = src.getpixel((x, y))
        if violet(p):
            lens.putpixel((x, y), p)
        elif copper(p) or p[3] and x >= 9 and y >= 11:  # the knob's own dark rim goes round with it
            crank[(x, y)] = p
        else:
            body.putpixel((x, y), p)

# The lens by charge: the drawn violet, dimmed toward the lamp's dark grey, and spent a dull dark violet.
for name, k in (("full", 1.0), ("mid", 0.62), ("low", 0.36), ("spent", 0.0)):
    im = Image.new("RGBA", (W, H))
    for y in range(H):
        for x in range(W):
            r, g, b, a = lens.getpixel((x, y))
            if a:
                # Per pixel the drawn noise is kept: each pixel scaled by itself toward 0x2a2236.
                base = (0x2a + (r % 7), 0x22 + (g % 5), 0x36 + (b % 9))
                im.putpixel((x, y), tuple(int(base[i] + ((r, g, b)[i] - base[i]) * k) for i in range(3)) + (255,))
    im.save(D + "uv_lamp_lens_" + name + ".png")

# The crank: its arm and knob as drawn (pivot at the arm's first pixel), turned a quarter at a time about the pivot.
arm = sorted(crank)
px, py = min(arm, key=lambda q: q[0] + q[1])
turns = [lambda dx, dy: (dx, dy), lambda dx, dy: (-dy, dx), lambda dx, dy: (-dx, -dy), lambda dx, dy: (dy, -dx)]
for n, turn in enumerate(turns):
    im = body.copy()
    for (x, y), p in crank.items():
        nx, ny = turn(x - px, y - py)
        nx, ny = px + nx, py + ny
        if 0 <= nx < W and 0 <= ny < H:
            im.putpixel((nx, ny), p)
    im.save(D + "uv_lamp_crank%d.png" % n)
print("pivot", (px, py), "crank pixels", len(crank), "lens pixels", sum(1 for y in range(H) for x in range(W) if lens.getpixel((x, y))[3]))

# The plain lamp: the body alone (no crank: it is no generator), its lens warm as a vanilla lantern's flame, each pixel
# taking the flame's shade by its own brightness in the drawn violet, so the drawn noise is kept pixel by pixel.
FLAME = [(0x8a, 0x4a, 0x1c), (0xc8, 0x7a, 0x2a), (0xe6, 0xa1, 0x32), (0xf7, 0xc8, 0x5a), (0xff, 0xec, 0xa8)]
plain = body.copy()
shades = sorted({sum(lens.getpixel((x, y))[:3]) for y in range(H) for x in range(W) if lens.getpixel((x, y))[3]})
for y in range(H):
    for x in range(W):
        q = lens.getpixel((x, y))
        if q[3]:
            k = shades.index(sum(q[:3])) / max(1, len(shades) - 1)
            plain.putpixel((x, y), FLAME[min(len(FLAME) - 1, int(k * len(FLAME)))] + (255,))
plain.save(D + "lamp.png")
