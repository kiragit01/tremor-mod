"""Tooth textures for the hunting creature's maw: vanilla palettes (bone block side, calcite, dripstone), noise pixel by
pixel, no flat fill. Writes depth_tooth_1..4.png into argv[2]."""
import random, sys, zipfile, io
from collections import Counter
from PIL import Image
jar, out = sys.argv[1], sys.argv[2]
z = zipfile.ZipFile(jar)
def pal(name):
    im = Image.open(io.BytesIO(z.read(f"assets/minecraft/textures/block/{name}.png"))).convert("RGB")
    return [c for c, _ in Counter(im.getdata()).most_common()]
bone, calcite, drip = pal("bone_block_side"), pal("calcite"), pal("dripstone_block")
print(len(bone), len(calcite), len(drip))
for n in range(1, 5):
    rnd = random.Random(n * 7919)
    im = Image.new("RGB", (16, 16))
    # each tooth its own wear: more stain on some
    stain = 0.02 + 0.04 * rnd.random()
    for y in range(16):
        for x in range(16):
            r = rnd.random()
            if r < stain:
                c = rnd.choice(sorted(drip, key=sum)[-2:])
            elif r < 0.55:
                c = rnd.choice(bone[: max(3, len(bone) // 2)])
            else:
                c = rnd.choice(calcite[: max(3, len(calcite) // 2)])
            im.putpixel((x, y), c)
    im.save(f"{out}/depth_tooth_{n}.png")
