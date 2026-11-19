"""The belly's item, the Rope from the Depth (tremor:belly_lure, the texture keeps the old id's name): a coil of the rope
the Depth's route lanterns hang on, its free end tied to a lantern's iron hook. Every colour is read from a vanilla
texture in the game's jar (the lead's rope, mud's grey-brown for the rope's shadows, the lantern's iron, obsidian for
the oil soaked into it), so the item sits beside the game's own things. The coil is worked out as two windings of a
twisted rope lit from the upper left, the hook drawn by hand; then each pixel is noised by a seed, so no fill is flat.

Run from the repository root, after a build has fetched the game:
    python tools/rope_texture.py               into the mod
    python tools/rope_texture.py out.png       anywhere else (a preview eight times as large beside it)
"""
import glob
import io
import math
import os
import random
import sys
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = ROOT + "/src/main/resources/assets/tremor/textures/item/belly_lure.png"
SEED = 41

# The hook, 16 by 16 over the coil: the lantern's iron, a (its shadow) to d. It hangs from the rope's free end, its
# point turned up.
HOOK = [
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "..............c.",
    "..............d.",
    "..........a...c.",
    "..........a..cb.",
    "...........abb..",
]


def shades(jar, name):
    """A vanilla texture's opaque colours, dark to light."""
    im = Image.open(io.BytesIO(jar.read("assets/minecraft/textures/" + name + ".png"))).convert("RGBA")
    colours = {c[:3] for _, c in im.getcolors(1 << 16) if c[3] == 255}
    return sorted(colours, key=lambda c: 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2])


def palettes(jar):
    lead, mud = shades(jar, "item/lead"), shades(jar, "block/mud")
    iron = [c for c in shades(jar, "block/lantern") if c[2] > c[0]]  # the lantern's iron, not its flame
    obsidian, ingot = shades(jar, "block/obsidian"), shades(jar, "item/iron_ingot")
    assert (len(lead), len(mud), len(iron), len(obsidian)) == (8, 7, 4, 5), "not the 1.21.1 textures"
    greys = [c for c in lead if abs(c[0] - c[2]) < 60]  # the lead's weathered greys, not its browns
    return {
        "rope": [mud[3], mud[4]] + greys,  # six: shadow to the sun-bleached top of a strand
        "iron": [iron[0], iron[1], iron[3], ingot[4]],
        "oil": [obsidian[1], obsidian[2]],
    }


def path():
    """The rope's middle line: a spiral of a turn and three quarters from the coil's heart outward, then the free end
    running off to the hook at the lower right, as points a fifth of a pixel apart."""
    cx, cy, points = 6.4, 6.2, []
    a0, turns = 2.2, 1.5
    steps = 900
    for k in range(steps + 1):
        f = k / steps
        a = a0 + f * turns * 2 * math.pi
        r = 1.5 + 4.6 * f
        points.append((cx + r * math.cos(a), cy + 0.88 * r * math.sin(a)))
    # Off the coil's last turn, down to where the hook's eye is.
    x0, y0 = points[-1]
    for k in range(1, 40):
        f = k / 39
        points.append((x0 + (14.4 - x0) * f, y0 + (10.6 - y0) * f ** 1.4))
    return points


def coil():
    """The rope's shades (1 to 6) by pixel: a twisted rope two pixels thick along the path, lit from the upper left,
    the later stretch of it lying over the earlier where they cross."""
    pts = path()
    length = [0.0]
    for (ax, ay), (bx, by) in zip(pts, pts[1:]):
        length.append(length[-1] + math.hypot(bx - ax, by - ay))
    out = {}
    for y in range(16):
        for x in range(16):
            px, py = x + 0.5, y + 0.5
            best = None
            for k in range(len(pts) - 1, 0, -3):  # the later stretch wins a crossing
                (ax, ay), (bx, by) = pts[k - 1], pts[k]
                d = math.hypot(px - bx, py - by)
                if d < 1.05:
                    tx, ty = bx - ax, by - ay
                    tl = math.hypot(tx, ty) or 1
                    side = ((px - bx) * -ty + (py - by) * tx) / tl  # across the rope, signed
                    best = (side, length[k], -ty / tl, tx / tl)
                    break
            if best is None:
                continue
            side, s, nx, ny = best
            across = max(-1.0, min(1.0, side / 1.0))
            lit = across * (nx * -0.6 + ny * -0.75)  # the side toward the upper left catches the light
            shade = 3.5 + 2.2 * lit
            if int(math.floor(s / 1.4 - across * 0.8)) % 2 == 0:
                shade -= 1  # the strands twisting
            if abs(across) > 0.8 and lit < 0:
                shade = 1  # the rope's shadowed edge
            out[(x, y)] = max(1, min(6, int(round(shade))))
    return out


def draw(pal):
    rnd = random.Random(SEED)
    grid = coil()
    for y, row in enumerate(HOOK):
        assert len(row) == 16
        for x, c in enumerate(row):
            if c != ".":
                grid[(x, y)] = c
    # The oil soaked into the coil here and there: a few ragged dark runs on its lower side, not a sprinkle.
    lower = sorted(p for p, c in grid.items() if c in (2, 3) and p[1] > 7)
    for _ in range(3):
        x, y = rnd.choice(lower)
        for _ in range(rnd.randint(1, 2)):
            if isinstance(grid.get((x, y)), int):
                grid[(x, y)] = "o" if grid[(x, y)] <= 2 else "p"
            x, y = x + rnd.choice((-1, 0, 1)), y + rnd.choice((0, 1))
    im = Image.new("RGBA", (16, 16))
    for (x, y), c in grid.items():
        n = rnd.random()
        step = -1 if n < 0.15 else 1 if n > 0.85 else 0  # some pixels a shade off their neighbours
        if isinstance(c, int) or c.isdigit():
            i = int(c) - 1
            if 0 < i < 5:
                i = min(5, max(1, i + step))
            im.putpixel((x, y), pal["rope"][i] + (255,))
        elif c in "abcd":
            i = min(3, max(0, "abcd".index(c) + (step if 0 < "abcd".index(c) < 3 else 0)))
            im.putpixel((x, y), pal["iron"][i] + (255,))
        else:
            im.putpixel((x, y), pal["oil"]["op".index(c)] + (255,))
    return im


if __name__ == "__main__":
    found = glob.glob(ROOT + "/build/moddev/artifacts/*minecraft-resources*.jar")
    if not found:
        raise SystemExit("no game jar under build/moddev/artifacts: build once")
    with zipfile.ZipFile(found[0]) as jar:
        pal = palettes(jar)
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    image = draw(pal)
    image.save(out)
    if len(sys.argv) > 1:
        image.resize((128, 128), Image.NEAREST).save(out[:-4] + "_x8.png")
    print("written to", out)
