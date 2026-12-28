"""The resonant helmet (tremor:resonant_helmet): an iron helmet with two lenses over the eyes, amethyst with the tremor
shard's red at their heart (it is crafted from an iron helmet, two tremor shards and two amethyst shards). Every colour
is read from a texture: the iron helmet's item and worn textures and the amethyst shard in the game's jar, the tremor
shard in the mod, so the helmet sits beside the game's own armour. The drawings give each pixel a shade; the shades are
then noised pixel by pixel by a seed, so that no fill is flat. Light from the upper left.

Any helmet with eight nests' hearts grown into it (tremor.item.EchoHelmet): the lair's own flesh creeping over it. The nest's heart (tremor:nest_heart): what is left of it in the hand, a dry lump
of that flesh with the stubs of its strands, still red in its cracks.

Writes the item textures (16 by 16) and the worn textures (the head of the armour layout, 64 by 32).

Run from the repository root, after a build has fetched the game:
    python tools/resonant_helmet_textures.py          into the mod
    python tools/resonant_helmet_textures.py dir      into a folder, with previews eight times as large
"""
import glob
import io
import os
import random
import sys
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = ROOT + "/src/main/resources/assets/tremor/textures/"
SEED = 23

# The item: iron 1 (the outline) to 7 (its shine), the inside 0; the lenses' amethyst a (their rim, its darkest) to
# e, and the shard's red r at their heart.
ITEM = [
    "................",
    "................",
    "................",
    ".....1111111....",
    "....145565441...",
    "...14566654431..",
    "...15665554431..",
    "...14aaa4aaa31..",
    "...14edc3edc31..",
    "...13drb3drb21..",
    "...13aaa2aaa21..",
    "...12000200021..",
    "....120000021...",
    ".....11...11....",
    "................",
    "................",
]

# The worn helmet: the head's six faces as the game lays them out (top at 8,0; right, front, left, back at 0..31,8),
# the same shades. Its face is open below the lenses but for the nose guard, as an iron helmet's.
WORN = {
    (8, 0): [
        "45566554",
        "45666554",
        "45665543",
        "45565543",
        "44555443",
        "44555443",
        "34454433",
        "33444332",
    ],
    (0, 8): [  # right
        "34554433",
        "45555443",
        "44544433",
        "34443332",
        "3433....",
    ],
    (8, 8): [  # front
        "45565544",
        "55666554",
        "44555443",
        "3ed33ed3",
        ".rb33rb.",
    ],
    (16, 8): [  # left
        "33445543",
        "34455554",
        "33444544",
        "23334443",
        "....3343",
    ],
    (24, 8): [  # back
        "34455443",
        "34555443",
        "33454433",
        "23444332",
        "23344332",
        "..2332..",
    ],
}

# The echo helmet: the lenses' shades are the flesh's (a its darkest .. e its glow), v and w its veins over the iron.
# The nests' flesh alone, creeping from the ears over whatever helmet it is put in (tremor.client.echo.EchoLook): on its
# picture only where every helmet of the game has metal.
ECHO = [
    "................",
    "................",
    "................",
    "................",
    ".....w....c.....",
    "....c......w....",
    "...wc.....w.c...",
    "...cd.w..w.dc...",
    "...dec....ced...",
    "...cd......dc...",
    "....wc....w.c...",
    "....c......w....",
    "................",
    "................",
    "................",
    "................",
]
ECHO_WORN = {
    (8, 0): [
        ".v...v..",
        ".wv..w..",
        "...wvv..",
        "....vw..",
        "...vw...",
        "..vw.v..",
        ".vw...v.",
        ".v....v.",
    ],
    (0, 8): [  # right, the ear on it
        "...v....",
        ".vvcw...",
        ".wcdcv..",
        "..vedwv.",
        "...c....",
    ],
    (8, 8): [  # front
        ".v.....v",
        ".wv..vw.",
        "...vw...",
    ],
    (16, 8): [  # left, the ear on it
        "....v...",
        "...wcvv.",
        "..vcdcw.",
        ".vwdev..",
        "....c...",
    ],
    (24, 8): [  # back
        "...v....",
        ".v.wv...",
        ".wv.wv..",
        "...v.w..",
        "...w.v..",
        "....v...",
    ],
}
# The heart: 1 its dark edge .. 5 its lit side, g and h the red still in its cracks, s and t the stubs of its strands.
HEART = [
    "................",
    "....s.......s...",
    "....st.s...st...",
    ".....t.st.st....",
    ".....1111tt1....",
    "....145443331...",
    "...14554g33221..",
    "...1454ghg3221..",
    "...144g3hh2321..",
    "...1343g3hg221..",
    "...133223g2211..",
    "....1332222211..",
    ".....112222111..",
    "...ss..11111....",
    "...s....t..tt...",
    ".............s..",
]


def shades(im):
    colours = {c[:3] for _, c in im.convert("RGBA").getcolors(1 << 16) if c[3] == 255}
    return sorted(colours, key=lambda c: 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2])


def palettes(jar):
    def game(name):
        return shades(Image.open(io.BytesIO(jar.read("assets/minecraft/textures/" + name + ".png"))))
    item_iron, worn_iron, amethyst = game("item/iron_helmet"), game("models/armor/iron_layer_1"), game("item/amethyst_shard")
    shard = shades(Image.open(TEX + "item/tremor_shard.png").crop((0, 0, 16, 16)))
    assert (len(item_iron), len(worn_iron), len(amethyst)) == (7, 7, 7), "not the 1.21.1 textures"
    lens = {"a": amethyst[0], "b": amethyst[1], "c": amethyst[2], "d": amethyst[3], "e": amethyst[4],
            "r": shard[-2], "s": shard[2]}  # the shard's red and a dark red of it, not its pink shine
    grip, lit = (shades(Image.open(TEX + "block/" + name + ".png").crop((0, 0, 16, 16))) for name in ("lair_grip", "lair_vein_lit"))
    flesh = {"a": grip[0], "b": lit[0], "c": lit[1], "d": lit[2], "e": lit[3], "v": lit[0], "w": grip[-2]}
    heart = {"1": grip[0], "2": grip[2], "3": grip[3], "4": grip[-1], "5": lit[0], "g": lit[1], "h": lit[2],
             "s": grip[1], "t": grip[-1]}
    return [{str(i): c for i, c in enumerate([iron[0]] + iron)} | more
            for more in (lens, flesh) for iron in (item_iron, worn_iron)] + [heart]


def paint(im, x0, y0, rows, pal, rnd):
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c == ".":
                continue
            if c.isdigit() and c not in "01":
                n = rnd.random()  # some pixels a shade off their neighbours
                c = str(max(2, min(7, int(c) + (-1 if n < 0.18 else 1 if n > 0.86 else 0))))
            im.putpixel((x0 + x, y0 + y), pal[c] + (255,))


def draw(jar):
    """Name in the mod's textures -> picture."""
    item_iron, worn_iron, item_flesh, worn_flesh, heart = palettes(jar)
    out = {}
    for item_name, worn_name, item_rows, worn_rows, item_pal, worn_pal in (
            ("resonant_helmet", "resonant_helmet_layer_1", ITEM, WORN, item_iron, worn_iron),
            ("echo_overlay", "echo_layer_1", ECHO, ECHO_WORN, item_flesh, worn_flesh)):
        rnd = random.Random(SEED)
        assert all(len(r) == 16 for r in item_rows)
        item = out["item/" + item_name] = Image.new("RGBA", (16, 16))
        paint(item, 0, 0, item_rows, item_pal, rnd)
        worn = out["models/armor/" + worn_name] = Image.new("RGBA", (64, 32))
        for (x, y), rows in worn_rows.items():
            assert all(len(r) == 8 for r in rows)
            paint(worn, x, y, rows, worn_pal, rnd)
    lump = out["item/nest_heart"] = Image.new("RGBA", (16, 16))
    assert all(len(r) == 16 for r in HEART)
    rnd = random.Random(SEED)
    for y, row in enumerate(HEART):
        for x, c in enumerate(row):
            if c in "2345":
                n = rnd.random()
                c = str(max(2, min(5, int(c) + (-1 if n < 0.2 else 1 if n > 0.84 else 0))))
            if c != ".":
                lump.putpixel((x, y), heart[c] + (255,))
    return out


if __name__ == "__main__":
    found = glob.glob(ROOT + "/build/moddev/artifacts/*minecraft-resources*.jar")
    if not found:
        raise SystemExit("no game jar under build/moddev/artifacts: build once")
    with zipfile.ZipFile(found[0]) as jar:
        pictures = draw(jar)
    for name, im in pictures.items():
        if len(sys.argv) > 1:
            path = sys.argv[1] + "/" + name.split("/")[-1]
            im.save(path + ".png")
            im.resize((im.width * 8, im.height * 8), Image.NEAREST).save(path + "_x8.png")
        else:
            os.makedirs(os.path.dirname(TEX + name), exist_ok=True)
            im.save(TEX + name + ".png")
    print("written")
