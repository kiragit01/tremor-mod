"""Prototype (proto/traplook): the geophone's and the thumper's looks to choose from, three of each, written as the
game's own block models are: few boxes, vanilla textures wherever the part is a vanilla material (the anvil's iron, the
lightning rod's copper, dark oak, the piston, the chain, the redstone torch's tip for a lit pip), rotations of 22.5 and
45 degrees only. One texture is new: the seismometer's paper roll, its ink trace scratched across it, every colour read
from the game's paper and ink sac and each pixel noised by a seed.

Writes for each variant (tremor:geophone_a.._c, tremor:thumper_a.._c) its block models, blockstate, item model and loot
table. A geophone shows what it hears by shape: power 0 silent; 1 to 7 a small swing, 8 to 15 a wide one, to one side
on an odd power and to the other on an even one, so the needle twitches back and forth as a tremor comes nearer; pips
light by thirds where the variant has a row of them. A thumper has one model per state of its stroke (0 down, it just
struck; 1 rising; 2 up and ready).

Run from the repository root, after a build has fetched the game (or with MC_JAR naming the game's resources jar):
    python tools/traplook.py
"""
import glob
import io
import json
import os
import random
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = ROOT + "/src/main/resources/assets/tremor"
DATA = ROOT + "/src/main/resources/data/tremor"
SEED = 23

ANVIL, COPPER, CUT = "minecraft:block/anvil", "minecraft:block/copper_block", "minecraft:block/cut_copper"
TORCH, TORCH_OFF, CHAIN, LEVER = "minecraft:block/redstone_torch", "minecraft:block/redstone_torch_off", \
    "minecraft:block/chain", "minecraft:block/lever"
OAK, OAK_TOP, STRIPPED = "minecraft:block/dark_oak_log", "minecraft:block/dark_oak_log_top", \
    "minecraft:block/stripped_dark_oak_log"
STONE, STONE_SIDE = "minecraft:block/smooth_stone", "minecraft:block/smooth_stone_slab_side"
P_SIDE, P_TOP, P_BOTTOM, P_INNER = ("minecraft:block/piston_" + n for n in ("side", "top", "bottom", "inner"))
DRUM = "tremor:block/traplook_drum"
FACES = ("north", "south", "east", "west", "up", "down")


def box(lo, hi, tex, faces=FACES, rot=None, uv=None):
    """A box from lo to hi; tex is one texture or a dict by face (missing faces are left out); uv a dict by face where
    the auto uv will not do. Faces on the block's boundary cull against a full neighbour, as the game's own do."""
    out = {}
    for f in faces:
        t = tex.get(f) if isinstance(tex, dict) else tex
        if t is None:
            continue
        face = {"texture": t}
        if uv and f in uv:
            face["uv"] = uv[f]
        edge = {"down": lo[1] == 0, "up": hi[1] == 16, "north": lo[2] == 0, "south": hi[2] == 16,
                "west": lo[0] == 0, "east": hi[0] == 16}[f]
        if edge and not rot:
            face["cullface"] = f
        out[f] = face
    e = {"from": list(lo), "to": list(hi), "faces": out}
    if rot:
        e["rotation"] = {"origin": list(rot[0]), "axis": rot[1], "angle": rot[2]}
    return e


def chain(y0, y1, x=8, z=8, rot=None):
    """The game's chain (two crossed planes at 45 degrees) from y0 to y1."""
    n = y1 - y0
    a = box((x - 1.5, y0, z), (x + 1.5, y1, z), CHAIN, ("north", "south"),
            uv={"north": [3, 0, 0, n], "south": [0, 0, 3, n]})
    b = box((x, y0, z - 1.5), (x, y1, z + 1.5), CHAIN, ("east", "west"),
            uv={"west": [6, 0, 3, n], "east": [3, 0, 6, n]})
    for e in (a, b):
        e["rotation"] = {"origin": [x, 8, z], "axis": "y", "angle": 45}
        e["shade"] = False
    if rot:  # a chain swinging with what it carries: shown as one straight plane pair along the swing instead
        for e in (a, b):
            e["rotation"] = {"origin": list(rot[0]), "axis": rot[1], "angle": rot[2]}
    return [a, b]


def pip(lo, lit, rot=None):
    """A lit pip: one pixel and a half of the redstone torch's tip, its light's source (off: the unlit torch's)."""
    hi = (lo[0] + 1, lo[1] + 1, lo[2] + 1)
    return box(lo, hi, TORCH if lit else TORCH_OFF, rot=rot, uv={f: [7, 6, 9, 8] for f in FACES})


def model(elements, particle, extra=None):
    """The faces name their textures by path above; a model names them by variable, so they are gathered here."""
    textures = {"particle": particle}
    for e in elements:
        for face in e["faces"].values():
            var = face["texture"].split("/")[-1]
            textures[var] = face["texture"]
            face["texture"] = "#" + var
    m = {"parent": "minecraft:block/block", "textures": textures, "elements": elements}
    if extra:
        m.update(extra)
    return m


def swing(power):
    """The geophone's swing for a power: 0 silent, else 22.5 or 45 degrees, its side by the power's parity."""
    if power == 0:
        return 0
    return (22.5 if power <= 7 else 45) * (1 if power % 2 else -1)


def pips(power):
    return 0 if power == 0 else 1 if power <= 5 else 2 if power <= 10 else 3


# --- geophones -------------------------------------------------------------------------------------------------------

def geophone_a(power):
    """An ear to the ground: a heavy cast plate of the anvil's iron, a copper spike driven down through it of which
    only its head shows (the lightning rod turned over: its head grown to the low copper housing on the plate), an iron
    needle out of the housing's top that swings when it hears, and on the plate before and behind it a row of three
    pips lighting by thirds, as the comparator's torches stand on its slab."""
    a = swing(power)
    els = [box((1, 0, 1), (15, 2, 15), ANVIL),
           box((5, 2, 5), (11, 6, 11), {"north": CUT, "south": CUT, "east": CUT, "west": CUT, "up": COPPER})]
    needle = box((7.5, 6, 7.5), (8.5, 13, 8.5), ANVIL, ("north", "south", "east", "west", "up"),
                 rot=((8, 6.5, 8), "z", a) if a else None)
    els.append(needle)
    n = pips(power)
    for i, x in enumerate((5.75, 7.5, 9.25)):
        els.append(pip((x, 2, 2.5), i < n))
        els.append(pip((x, 2, 12.5), i < n))
    return model(els, CUT)


def geophone_b(power):
    """A seismometer: a copper case on three short iron feet, open front and back, a weight hung inside on a spring
    that sways when it hears, a paper roll on top with the pen's trace scratched across it, a pip at each open side
    lit while it hears."""
    a = 22.5 * (1 if power % 2 else -1) if power else 0
    rot = ((8, 12, 8), "z", a) if a else None
    els = [box((3, 0, 3), (5, 3, 5), ANVIL), box((11, 0, 3), (13, 3, 5), ANVIL), box((7, 0, 11), (9, 3, 13), ANVIL),
           box((2, 3, 2), (14, 4, 14), CUT),
           box((2, 4, 2), (3, 12, 14), CUT), box((13, 4, 2), (14, 12, 14), CUT),
           box((2, 12, 2), (14, 13, 14), {"north": CUT, "south": CUT, "east": CUT, "west": CUT, "up": COPPER,
                                          "down": CUT}),
           box((6, 5, 6), (10, 9, 10), "minecraft:block/iron_block", rot=rot)]
    els += chain(9, 12, rot=rot)
    els += [box((3, 13, 6.5), (13, 16, 9.5), {"north": DRUM, "south": DRUM, "up": DRUM},
                uv={"north": [3, 6, 13, 9], "south": [3, 6, 13, 9], "up": [3, 6, 13, 9]}),
            box((2, 13, 7), (3, 16, 9), ANVIL), box((13, 13, 7), (14, 16, 9), ANVIL),
            pip((4, 13, 3), power > 0), pip((11, 13, 12), power > 0)]
    return model(els, CUT)


def geophone_c(power):
    """An ear trumpet: a copper horn with its mouth pressed to the ground, narrowing up as the bell does turned over,
    and on its neck a lever's arm with a pip at its end: down along the horn while silent, level when it hears, raised
    when the tremor is near."""
    a = 0 if power == 0 else 1 if power <= 7 else 2
    angle = (45, 0, -45)[a]
    rot = ((8, 10.5, 8), "x", angle) if angle else None
    els = [box((2, 0, 2), (14, 2, 14), CUT),
           box((4, 2, 4), (12, 6, 12), COPPER),
           box((6, 6, 6), (10, 11, 10), COPPER),
           box((7.5, 10, 8), (8.5, 11, 15), LEVER, ("north", "south", "east", "west", "up", "down"), rot=rot,
               uv={"east": [7, 6, 9, 13], "west": [7, 6, 9, 13], "up": [7, 6, 8, 13], "down": [7, 6, 8, 13],
                   "north": [7, 6, 8, 7], "south": [7, 6, 8, 7]}),
           pip((7.5, 10.5, 15), power > 0, rot=rot)]
    return model(els, COPPER)


# --- thumpers --------------------------------------------------------------------------------------------------------

LOG = {"north": OAK, "south": OAK, "east": OAK, "west": OAK, "up": OAK_TOP, "down": OAK_TOP}
PLATE = {"north": STONE_SIDE, "south": STONE_SIDE, "east": STONE_SIDE, "west": STONE_SIDE, "up": STONE,
         "down": STONE}


def thumper_a(state):
    """A pile driver: four dark oak posts and a frame over them, an iron head of the anvil's metal hung on a chain from
    the frame's middle beam, dropping onto the stone plate it strikes: up, half way, down on the plate."""
    y = (2, 5, 8)[state]
    els = [box((0, 0, 0), (16, 2, 16), PLATE)]
    for x, z in ((0, 0), (14, 0), (0, 14), (14, 14)):
        els.append(box((x, 2, z), (x + 2, 16, z + 2), LOG))
    els += [box((2, 14, 0), (14, 16, 2), STRIPPED), box((2, 14, 14), (14, 16, 16), STRIPPED),
            box((7, 14, 2), (9, 16, 14), STRIPPED),
            box((4.5, y, 4.5), (11.5, y + 5, 11.5), ANVIL)]
    els += chain(y + 5, 14)
    return model(els, ANVIL)


def thumper_b(state):
    """A stamp: a squat closed machine of the piston's own stone on four short legs, its wide foot (the piston's head)
    stamping down under it on an iron stem: tucked up, half way, down on the ground."""
    y = (0, 2.5, 5)[state]
    side = {f: P_SIDE for f in ("north", "south", "east", "west")}
    els = [box((0, 7, 0), (16, 16, 16), dict(side, up=P_BOTTOM, down=P_INNER),
               uv={f: [0, 4, 16, 13] for f in ("north", "south", "east", "west")})]
    for x, z in ((0, 0), (13.5, 0), (0, 13.5), (13.5, 13.5)):
        els.append(box((x, 0, z), (x + 2.5, 7, z + 2.5), P_BOTTOM))
    els.append(box((2.5, y, 2.5), (13.5, y + 2, 13.5), dict({f: P_SIDE for f in side}, up=P_TOP, down=P_TOP),
                   uv={f: [2.5, 0, 13.5, 2] for f in side}))
    if y + 2 < 7:
        els.append(box((6, y + 2, 6), (10, 7, 10), ANVIL, ("north", "south", "east", "west")))
    return model(els, P_SIDE)


def thumper_c(state):
    """A tilt hammer: two dark oak posts and a beam over them, an arm pivoting on the near post with an iron head at
    its far end; the arm raised at 45 degrees, at 22.5 on its way, and lying with the head on the stone plate."""
    angle = (0, 22.5, 45)[state]
    rot = ((2.5, 6.75, 8), "z", angle) if angle else None
    els = [box((0, 0, 0), (16, 2, 16), PLATE),
           box((1.5, 2, 7), (3.5, 16, 9), LOG), box((13, 2, 7), (15, 16, 9), LOG),
           box((3.5, 14, 7), (13, 16, 9), STRIPPED),
           box((1.5, 6, 7.25), (12.5, 7.5, 8.75), STRIPPED, rot=rot),
           box((7.5, 2, 4.5), (12.5, 6.5, 11.5), ANVIL, rot=rot)]
    return model(els, ANVIL)


# --- thumpers, second round (proto/thumper2): a frame that stands still and a ram shown by a moving display ---------

IRON, PLANKS = "minecraft:block/iron_block", "minecraft:block/dark_oak_planks"
SPRUCE, SPRUCE_TOP = "minecraft:block/stripped_spruce_log", "minecraft:block/stripped_spruce_log_top"
SIDES = ("north", "south", "east", "west")


def collar():
    """D's and F's ram: a heavy collar of the anvil's iron round the rod, a copper band under and over it."""
    return model([box((2, 0, 2), (14, 1, 14), COPPER, SIDES + ("down",)),
                  box((2, 1, 2), (14, 5, 14), ANVIL, SIDES),
                  box((2, 5, 2), (14, 6, 14), COPPER, SIDES + ("up",))], ANVIL)


def thumper_d():
    """The instrument: an iron rod, a copper plate on top that carries the geophone; the collar slides on the rod."""
    return model([box((6, 0, 6), (10, 14, 10), IRON, SIDES),
                  box((1, 14, 1), (15, 16, 15), CUT)], IRON)


def thumper_f():
    """The mast: D's rod two blocks tall (the model reaches into the block above), a copper cap; uv cropped by hand
    above 16, where the auto uv would leave the texture."""
    return model([box((6, 0, 6), (10, 16, 10), IRON, SIDES),
                  box((6, 16, 6), (10, 30, 10), IRON, SIDES, uv={f: [6, 2, 10, 16] for f in SIDES}),
                  box((3, 30, 3), (13, 32, 13), CUT, SIDES + ("up", "down"),
                      uv={f: [3, 0, 13, 2] for f in SIDES})], IRON)


def thumper_p():
    """The log: four dark oak corner posts and a ring of planks over them, a 10 by 10 hole the ram comes out of."""
    els = [box((x, 0, z), (x + 3, 16, z + 3), LOG) for x, z in ((0, 0), (13, 0), (0, 13), (13, 13))]
    els += [box((3, 13, 0), (13, 16, 3), PLANKS), box((3, 13, 13), (13, 16, 16), PLANKS),
            box((0, 13, 3), (3, 16, 13), PLANKS), box((13, 13, 3), (16, 16, 13), PLANKS)]
    return model(els, OAK)


def log_ram():
    """P's ram: one long log, an iron shoe, a copper band at the top whose face is the log's end grain."""
    return model([box((3, 0, 3), (13, 4, 13), ANVIL, SIDES + ("down",)),
                  box((3, 4, 3), (13, 14, 13), SPRUCE, SIDES),
                  box((3, 14, 3), (13, 16, 13), {"north": COPPER, "south": COPPER, "east": COPPER, "west": COPPER,
                                                 "up": SPRUCE_TOP})], SPRUCE)


THUMPER2 = {"thumper_d": thumper_d, "thumper_d_ram": collar, "thumper_p": thumper_p, "thumper_p_ram": log_ram,
            "thumper_f": thumper_f}


# --- the paper roll --------------------------------------------------------------------------------------------------

def shades(jar, name):
    im = Image.open(io.BytesIO(jar.read("assets/minecraft/textures/" + name + ".png"))).convert("RGBA")
    colours = {c[:3] for _, c in im.getcolors(1 << 16) if c[3] == 255}
    return sorted(colours, key=lambda c: 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2])


def drum(jar):
    """16x16; the roll shows rows 6 to 8: paper with a pale ruled line, the pen's trace jagging across it in ink."""
    paper, ink = shades(jar, "item/paper"), shades(jar, "item/ink_sac")
    light = [c for c in paper if sum(c) > 500][-3:]  # the sheet's three lightest: no loud grain
    rnd = random.Random(SEED)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), light[rnd.randrange(len(light))] + (255,))
    for x in range(16):
        if rnd.random() < 0.7:
            im.putpixel((x, 3), paper[-6] + (255,))
            im.putpixel((x, 12), paper[-6] + (255,))
    y = 7
    for x in range(16):
        last, y = y, max(6, min(8, y + rnd.choice((-1, 0, 1)) if y == 7 else 7))
        for yy in range(min(last, y), max(last, y) + 1):  # the pen's stroke, upright where it jumps
            im.putpixel((x, yy), ink[rnd.randrange(4, 6)] + (255,))  # the sac's lighter inks: a pen line, not a band
    return im


def write(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def main():
    for v, make in (("a", geophone_a), ("b", geophone_b), ("c", geophone_c)):
        name, seen, variants = "geophone_" + v, {}, {}
        for p in range(16):
            m = make(p)
            key = json.dumps(m, sort_keys=True)
            if key not in seen:
                seen[key] = name if not seen else f"{name}_{len(seen)}"
                write(f"{ASSETS}/models/block/{seen[key]}.json", m)
            variants[f"power={p}"] = {"model": "tremor:block/" + seen[key]}
        write(f"{ASSETS}/blockstates/{name}.json", {"variants": variants})
        write(f"{ASSETS}/models/item/{name}.json", {"parent": "tremor:block/" + name})
    for v, make in (("a", thumper_a), ("b", thumper_b), ("c", thumper_c)):
        name = "thumper_" + v
        for s in range(3):
            write(f"{ASSETS}/models/block/{name}_{s}.json", make(s))
        write(f"{ASSETS}/blockstates/{name}.json",
              {"variants": {f"hammer={s}": {"model": f"tremor:block/{name}_{s}"} for s in range(3)}})
        write(f"{ASSETS}/models/item/{name}.json", {"parent": f"tremor:block/{name}_2"})
    for name, make in THUMPER2.items():  # demo only: no item, no loot
        write(f"{ASSETS}/models/block/{name}.json", make())
        write(f"{ASSETS}/blockstates/{name}.json", {"variants": {"": {"model": "tremor:block/" + name}}})
    for n in ("geophone_a", "geophone_b", "geophone_c", "thumper_a", "thumper_b", "thumper_c"):
        write(f"{DATA}/loot_table/blocks/{n}.json", {"type": "minecraft:block", "pools": [{
            "rolls": 1, "entries": [{"type": "minecraft:item", "name": "tremor:" + n}],
            "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    found = glob.glob(os.environ.get("MC_JAR") or ROOT + "/build/moddev/artifacts/*minecraft-resources*.jar")
    if not found:
        raise SystemExit("no game jar under build/moddev/artifacts: build once")
    with zipfile.ZipFile(found[0]) as jar:
        drum(jar).save(ASSETS + "/textures/block/traplook_drum.png")


if __name__ == "__main__":
    main()
