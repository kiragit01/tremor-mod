"""The Depth's two lamps (tremor:lamp, tremor:uv_lamp), drawn from the game's own palettes: every colour is read from a
vanilla texture in the game's jar (the copper bulb unlit and lit, the copper ingot, oxidized copper, the lantern, the
amethyst shard, obsidian), so the lamps sit beside the game's own things. The drawings below give each pixel a material
and a shade; the shades are then noised pixel by pixel and the copper gets its verdigris, by a seed, so that no fill is
flat and the two lamps of a pair do not wear alike.

Three designs of the pair, each an old diver's hand lamp of copper with iron fittings: "bullseye" (a can with a round
lens in a bolted ring and a bail, seen from the front), "cage" (a ship's lantern, its glass behind a guard) and
"torpedo" (a hand lamp with a bell head and a carrying loop, held like a tool). The ultraviolet lamp of each has violet
glass and a crank on its left, the side the main hand turns toward the middle of the screen.

For a design it writes ten textures: lamp_body and lamp_lens (the plain lamp), uv_lamp_crank0..3 (the ultraviolet
lamp's body, its crank in four places of a turn) and uv_lamp_lens_full, _mid, _low, _spent (its lens by charge). With
no folder given they go into the mod, and the item models with them.

Run from the repository root, after a build has fetched the game:
    python tools/lamp_textures.py                  the chosen design, into the mod
    python tools/lamp_textures.py cage some/dir    a design's ten textures into a folder
"""
import argparse
import glob
import io
import json
import os
import random
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = ROOT + "/src/main/resources/assets/tremor/"
CHOSEN = "torpedo"


def shades(jar, name):
    """A vanilla texture's opaque colours, dark to light."""
    im = Image.open(io.BytesIO(jar.read("assets/minecraft/textures/" + name + ".png"))).convert("RGBA")
    colours = {c[:3] for _, c in im.getcolors(1 << 16) if c[3] == 255}
    return sorted(colours, key=lambda c: 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2])


def palettes(jar):
    """The lamps' materials, each a ramp dark to light, keyed by the letters the drawings use."""
    bulb, lit = shades(jar, "block/copper_bulb"), shades(jar, "block/copper_bulb_lit")
    ingot = shades(jar, "item/copper_ingot")
    iron = [c for c in shades(jar, "block/lantern") if c[2] > c[0]]  # the lantern's dark iron, not its flame
    flame, violet = shades(jar, "item/lantern"), shades(jar, "block/obsidian")[1:] + shades(jar, "item/amethyst_shard")
    assert (len(bulb), len(lit), len(ingot), len(iron), len(violet)) == (11, 12, 8, 4, 11), "not the 1.21.1 textures"
    warm = [flame[4]] + [c for c in lit if c not in bulb]  # the lantern flame's orange under the lit bulb's four
    return {
        # old copper: the unlit bulb's browns, and one shade of the ingot's for what still shines
        "copper": [bulb[i] for i in (0, 1, 2, 3, 5, 7, 9, 10)] + ingot[6:7],
        "iron": iron,
        "patina": shades(jar, "block/oxidized_copper")[:4],  # its darker half: verdigris in the recesses, not mint
        "warm": warm,
        # the ultraviolet lens by charge: one ramp, obsidian into amethyst, read lower as the charge goes
        "full": [violet[i] for i in (5, 6, 7, 8, 9)],
        "mid": [violet[i] for i in (3, 4, 5, 6, 7)],
        "low": [violet[i] for i in (2, 3, 3, 4, 5)],
        "spent": [violet[i] for i in (1, 2, 2, 3, 4)],
    }


# The drawings, 16 by 16, lit from the upper left. Copper 1 (its outline) to 9; iron a to d; glass p (its rim) to t
# (its heart); the crank's arm x and knob o, the knob lit by where it sits. "plain" and "uv" are the two lamps, "crank"
# the four places of a turn laid over "uv": the crank is seen side on, its knob up, toward the eye, down and away.
DESIGNS = {
    "bullseye": {
        "seed": 11,
        "plain": [
            "................",
            ".....bccccb.....",
            "....bc....ba....",
            "....b......a....",
            "....13686431....",
            "...1368754321...",
            "...128cdcb621...",
            "...14cqrrqb41...",
            "...15crttra31...",
            "...15brtsra41...",
            "...14bqrrpa31...",
            "...136baaa421...",
            "...1242322211...",
            "..146875433211..",
            "...1122221111...",
            "................",
        ],
        "uv": [
            "................",
            ".......bccccb...",
            "......bc....ba..",
            "......b......a..",
            "......13686431..",
            ".....1368754321.",
            ".....128cdcb621.",
            ".....14cqrrqb41.",
            "....b15crttra31.",
            ".....15brtsra41.",
            ".....14bqrrpa31.",
            ".....136baaa421.",
            ".....1242322211.",
            "....146875433211",
            ".....1122221111.",
            "................",
        ],
        "crank": [
            {(3, 7): "x", (3, 6): "x", (2, 5): "o", (3, 5): "o", (2, 4): "o", (3, 4): "o"},
            {(2, 8): "o", (3, 8): "o", (2, 9): "o", (3, 9): "o"},
            {(3, 9): "x", (3, 10): "x", (2, 11): "o", (3, 11): "o", (2, 12): "o", (3, 12): "o"},
            {(3, 8): "x", (2, 8): "x"},
        ],
    },
    "cage": {
        "seed": 23,
        "plain": [
            "......bcb.......",
            "......b.a.......",
            "......161.......",
            "....1368531.....",
            "...135786421....",
            "....bqrbrqa.....",
            "....brtcsra.....",
            "....bcdcbaa.....",
            "....brsbsqa.....",
            "....bqrbqpa.....",
            "...136875421....",
            "....1243221.....",
            "....1467531.....",
            "....1356421.....",
            "....1122111.....",
            "................",
        ],
        "uv": [
            ".......bcb......",
            ".......b.a......",
            ".......161......",
            ".....1368531....",
            "....135786421...",
            ".....bqrbrqa....",
            ".....brtcsra....",
            ".....bcdcbaa....",
            ".....brsbsqa....",
            ".....bqrbqpa....",
            "....136875421...",
            "....124332211...",
            "...b146765321...",
            "....135654211...",
            "....112222111...",
            "................",
        ],
        "crank": [
            {(2, 11): "x", (2, 10): "x", (1, 9): "o", (2, 9): "o", (1, 8): "o", (2, 8): "o"},
            {(1, 12): "o", (2, 12): "o", (1, 13): "o", (2, 13): "o"},
            {(2, 13): "x", (2, 14): "x", (1, 15): "o", (2, 15): "o"},
            {(2, 12): "x", (1, 12): "x"},
        ],
    },
    "torpedo": {
        "seed": 37,
        "plain": [
            "................",
            "................",
            ".........cdc....",
            ".......ccqrrb...",
            ".......5drstsb..",
            "......576crsra..",
            "......6865bqqa..",
            "......56543aa...",
            ".....5754321a...",
            "....5853121.....",
            "...57531..b.....",
            "..47531..b......",
            "..3531..a.......",
            "...11aaa........",
            "................",
            "................",
        ],
        "uv": [
            "................",
            "................",
            ".........cdc....",
            ".......ccqrrb...",
            ".......5drstsb..",
            "......576crsra..",
            "......6865bqqa..",
            "......56543aa...",
            ".....5754321a...",
            "...b5853121.....",
            "...57531..b.....",
            "..47531..b......",
            "..3531..a.......",
            "...11aaa........",
            "................",
            "................",
        ],
        "crank": [
            {(2, 8): "x", (3, 7): "x", (3, 5): "o", (4, 5): "o", (3, 6): "o", (4, 6): "o"},
            {(1, 7): "o", (2, 7): "o", (1, 8): "o", (2, 8): "o"},
            {(2, 8): "x", (0, 9): "o", (1, 9): "o", (0, 10): "o", (1, 10): "o"},
            {(2, 8): "x"},
        ],
    },
}

GLASS = "pqrst"
IRON = "abcd"


def draw(design, lamp, turn, pal, lens):
    """One lamp of a design as (body, glass) images: its crank at a place of its turn, its glass in a ramp."""
    d = DESIGNS[design]
    grid = {(x, y): c for y, row in enumerate(d[lamp]) for x, c in enumerate(row) if c != "."}
    # The noise and the wear by the lamp alone, whatever its crank and charge: it does not change as it is wound.
    rnd = random.Random(d["seed"] * 7919 + (lamp == "uv"))
    noise = {(x, y): rnd.random() for y in range(16) for x in range(16)}
    # Verdigris where water would sit: begun in the copper's recesses (its darker shades), run a pixel or two down
    # or aside, in a few ragged patches and not a sprinkle.
    stains = set()
    inner = {p for p, c in grid.items() if c.isdigit() and c != "1"}
    recess = sorted(p for p in inner if grid[p] in "234")
    for _ in range(max(2, len(inner) // 16)):
        x, y = rnd.choice(recess)
        for _ in range(rnd.randint(1, 3)):
            if (x, y) in inner:
                stains.add((x, y))
            x, y = x + rnd.choice((-1, 0, 1)), y + rnd.choice((0, 1))
    if lamp == "uv":
        grid.update(d["crank"][turn])
    body, glass = Image.new("RGBA", (16, 16)), Image.new("RGBA", (16, 16))
    for (x, y), c in grid.items():
        n = noise[(x, y)]
        step = -1 if n < 0.16 else 1 if n > 0.84 else 0  # a third of the pixels a shade off their neighbours
        if c in GLASS:
            i = GLASS.index(c)
            i = min(4, max(0, i + (step if 0 < i < 4 else 0)))
            glass.putpixel((x, y), pal[lens][i] + (255,))
        elif c in IRON:
            i = min(3, max(0, IRON.index(c) + (step if n < 0.08 or n > 0.92 else 0)))
            body.putpixel((x, y), pal["iron"][i] + (255,))
        elif c == "x":
            body.putpixel((x, y), pal["iron"][2 + (n > 0.5)] + (255,))
        elif c == "o":  # the knob: lit from the upper left, by which of its neighbours are knob too
            lit = ((x - 1, y) not in grid or grid[(x - 1, y)] != "o") + ((x, y - 1) not in grid or grid[(x, y - 1)] != "o")
            body.putpixel((x, y), pal["copper"][(2, 4, 6)[lit]] + (255,))
        else:
            i = int(c) - 1
            if 0 < i < 7:
                i = min(7, max(1, i + step))
            if (x, y) in stains:
                body.putpixel((x, y), pal["patina"][min(3, i // 2)] + (255,))
            else:
                body.putpixel((x, y), pal["copper"][i] + (255,))
    return body, glass


def write(design, out, pal):
    """A design's ten textures into a folder."""
    for lamp in ("plain", "uv"):
        rows = DESIGNS[design][lamp]
        assert len(rows) == 16 and all(len(row) == 16 for row in rows), (design, lamp)
    os.makedirs(out, exist_ok=True)
    body, glass = draw(design, "plain", 0, pal, "warm")
    body.save(out + "/lamp_body.png")
    glass.save(out + "/lamp_lens.png")
    for turn in range(4):
        draw(design, "uv", turn, pal, "full")[0].save(out + "/uv_lamp_crank%d.png" % turn)
    for charge in ("full", "mid", "low", "spent"):
        draw(design, "uv", 0, pal, charge)[1].save(out + "/uv_lamp_lens_" + charge + ".png")


# In the first person a flat item is drawn so large that only its upper half is on the screen (a lamp's lens and crank
# would be under its edge), so the lamps are held a little higher, smaller and turned a little toward the eye: the whole
# lamp in the corner, as a lantern is held up. The off hand mirrors it by itself.
HELD = {"rotation": [0, -80, 12], "translation": [1.0, 5.0, -1.0], "scale": [0.42, 0.42, 0.42]}


def model(body, lens, overrides=None):
    """An item of two layers, the lens one drawn at full light and unshaded (NeoForge's own loader, the mod's render type
    tremor:item_lens, which is NeoForge's item_unlit with a shader a shader pack knows): a lit lamp looks lit in the dark
    and in the hand, and the ultraviolet lamp's charge can be read in the dark."""
    m = {"parent": "tremor:item/lamp_held", "loader": "neoforge:item_layers",
         "textures": {"layer0": "tremor:item/" + body, "layer1": "tremor:item/" + lens},
         "render_types": {"tremor:item_lens": [1]},
         "neoforge_data": {"layers": {"1": {"block_light": 15, "sky_light": 15}}}}
    if overrides:
        m["overrides"] = overrides
    return m


def write_models(out):
    """The models the item's two properties pick from: the crank's place by tremor:crank, the lens by tremor:charge."""
    models = {"lamp_held": {"parent": "minecraft:item/generated", "display": {"firstperson_righthand": HELD}},
              "lamp": model("lamp_body", "lamp_lens")}
    overrides = []
    for turn in range(4):
        for name, least in (("spent", 0.0), ("low", 0.02), ("mid", 0.34), ("full", 0.67)):
            state = "uv_lamp_c%d_%s" % (turn, name)
            overrides.append({"predicate": {"tremor:crank": turn / 4, "tremor:charge": least}, "model": "tremor:item/" + state})
            models[state] = model("uv_lamp_crank%d" % turn, "uv_lamp_lens_" + name)
    models["uv_lamp"] = model("uv_lamp_crank0", "uv_lamp_lens_full", overrides)
    for name, m in models.items():
        with open(out + name + ".json", "w", newline="\n") as f:
            f.write(json.dumps(m, indent=2) + "\n")


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    args.add_argument("design", nargs="?", default=CHOSEN, choices=sorted(DESIGNS))
    args.add_argument("out", nargs="?", help="a folder for the textures alone; by default the mod's own, with the models")
    args.add_argument("--jar", help="the game's jar; by default the one this checkout's build fetched")
    a = args.parse_args()
    found = glob.glob(ROOT + "/build/moddev/artifacts/*minecraft-resources*.jar")
    if not (a.jar or found):
        raise SystemExit("no game jar under build/moddev/artifacts: build once, or pass --jar")
    with zipfile.ZipFile(a.jar or found[0]) as jar:
        pal = palettes(jar)
    write(a.design, a.out or ASSETS + "textures/item", pal)
    if not a.out:
        write_models(ASSETS + "models/item/")
    print(a.design, "written to", a.out or "the mod")
