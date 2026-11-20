"""The trap's blocks' models, the looks chosen from proto/traplook and proto/thumper2 (the owner, 2026-11-20): the
geophone is look A, the thumper look D. Written as the game's own block models are: few boxes, vanilla textures (the
anvil's iron, the iron block, copper, the redstone torch's tip for a lit pip), rotations of 22.5 and 45 degrees only.

The thumper, the instrument: an iron rod and a copper plate on top that carries the geophone; its heavy collar is a
model of its own, drawn sliding on the rod by the block entity renderer (tremor.client.ThumperRenderer); the item shows
it down, as it rests.

The geophone, an ear to the ground: a cast plate of the anvil's iron, a low copper housing (the head of a spike driven
down through it), an iron needle out of the housing's top, and on the plate before and behind it a row of three pips.
It shows what it hears by shape: power 0 silent, the needle upright; 1 to 7 a small swing, 8 to 15 a wide one, to one
side or the other by its swing property, which flips at each of its checks while it hears, so the needle sweeps back
and forth; the pips light by thirds of the power.

Run from the repository root:
    python tools/traplook.py
"""
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = ROOT + "/src/main/resources/assets/tremor"

ANVIL, COPPER, CUT = "minecraft:block/anvil", "minecraft:block/copper_block", "minecraft:block/cut_copper"
TORCH, TORCH_OFF = "minecraft:block/redstone_torch", "minecraft:block/redstone_torch_off"
IRON = "minecraft:block/iron_block"
FACES = ("north", "south", "east", "west", "up", "down")
SIDES = ("north", "south", "east", "west")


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


def pip(lo, lit):
    """A lit pip: one pixel of the redstone torch's tip, its light's source (off: the unlit torch's)."""
    hi = (lo[0] + 1, lo[1] + 1, lo[2] + 1)
    return box(lo, hi, TORCH if lit else TORCH_OFF, uv={f: [7, 6, 9, 8] for f in FACES})


def model(elements, particle):
    """The faces name their textures by path above; a model names them by variable, so they are gathered here."""
    textures = {"particle": particle}
    for e in elements:
        for face in e["faces"].values():
            var = face["texture"].split("/")[-1]
            textures[var] = face["texture"]
            face["texture"] = "#" + var
    return {"parent": "minecraft:block/block", "textures": textures, "elements": elements}


def geophone(power, side):
    """Geophone A at a power, its needle to one side or the other while it hears."""
    a = 0 if power == 0 else (22.5 if power <= 7 else 45) * (1 if side else -1)
    els = [box((1, 0, 1), (15, 2, 15), ANVIL),
           box((5, 2, 5), (11, 6, 11), {"north": CUT, "south": CUT, "east": CUT, "west": CUT, "up": COPPER}),
           box((7.5, 6, 7.5), (8.5, 13, 8.5), ANVIL, ("north", "south", "east", "west", "up"),
               rot=((8, 6.5, 8), "z", a) if a else None)]
    lit = 0 if power == 0 else 1 if power <= 5 else 2 if power <= 10 else 3
    for i, x in enumerate((5.75, 7.5, 9.25)):
        els.append(pip((x, 2, 2.5), i < lit))
        els.append(pip((x, 2, 12.5), i < lit))
    return model(els, CUT)


def frame():
    """The thumper: an iron rod, a copper plate on top that carries the geophone."""
    return [box((6, 0, 6), (10, 14, 10), IRON, SIDES), box((1, 14, 1), (15, 16, 15), CUT)]


def collar():
    """Its collar at rest: a heavy ring of the anvil's iron round the rod, a copper band under and over it."""
    return [box((2, 0, 2), (14, 1, 14), COPPER, SIDES + ("down",)),
            box((2, 1, 2), (14, 5, 14), ANVIL, SIDES),
            box((2, 5, 2), (14, 6, 14), COPPER, SIDES + ("up",))]


def write(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def main():
    seen, variants = {}, {}
    for p in range(16):
        for side in (False, True):
            m = geophone(p, side)
            key = json.dumps(m, sort_keys=True)
            if key not in seen:
                seen[key] = "geophone" if not seen else f"geophone_{len(seen)}"
                write(f"{ASSETS}/models/block/{seen[key]}.json", m)
            variants[f"power={p},swing={str(side).lower()}"] = {"model": "tremor:block/" + seen[key]}
    write(f"{ASSETS}/blockstates/geophone.json", {"variants": variants})
    write(f"{ASSETS}/models/item/geophone.json", {"parent": "tremor:block/geophone"})
    write(f"{ASSETS}/models/block/thumper.json", model(frame(), IRON))
    write(f"{ASSETS}/models/block/thumper_collar.json", model(collar(), ANVIL))
    write(f"{ASSETS}/blockstates/thumper.json", {"variants": {"": {"model": "tremor:block/thumper"}}})
    write(f"{ASSETS}/models/item/thumper.json", model(frame() + collar(), IRON))


if __name__ == "__main__":
    main()
