"""The nest's heart (tremor:nest_heart) as it lies in the hand: the nest's bud, shut (the owner, 2026-12-28: «первая красивое,
но второе больше подходит, но желтая эта фигня в центре бдуто неуместна»), with the wet light and the vein of the one he
found beautiful. Palettes read off vanilla's items: spider eye, nether wart, beetroot; the vein is a chorus fruit's.
Each pixel's shade is noised by a seed, two neighbours a little alike, so that no fill is flat. Light from the upper left.
Run: python tools/nest_heart_texture.py [another folder]"""
import os
import random
import sys

from PIL import Image

FLESH = [bytes.fromhex(c) for c in "2a0010 450521 5c151a 71160d 8f2d2f a62530 be3f4a c45f6b ddb5b7".split()]
VEIN = [bytes.fromhex(c) for c in "3a143a 5e2e5c".split()]
# K the edges of the petals (dark away from the light), A to E the flesh from its shade to its light, W the wet light, g the vein.
BUD = """\
................
.......KK.......
......KDDK......
...KK.KEDK.KK...
..KDDKDEDCKCDK..
..KDEKEWDCBKBK..
.KDEDKEEDDgKCAK.
.KDEDKDDCgBKBAK.
.KDDCKDCgCBKBAK.
.KCDCKDCCgBKBAK.
..KCCKCCgBBKAK..
..KBCCKCgBKBAK..
...KBCCKKKBAK...
....KBBBBAAK....
...KKKAAAKKK....
..KBK.KK..KAK...""".split("\n")


def draw():
    im, rnd, alike = Image.new("RGBA", (16, 16)), random.Random(141), {}

    def at(x, y):
        return BUD[y][x] if 0 <= x < 16 and 0 <= y < 16 else "."
    assert len(BUD) == 16 and all(len(r) == 16 for r in BUD)
    for y in range(16):
        for x in range(16):
            c = at(x, y)
            if c == ".":
                continue
            q, z = alike.setdefault((x + y % 2 >> 1, y), rnd.random()) - 0.5, rnd.random() - 0.5
            if c == "K":
                left, right, up, down = (at(x + i, y + j) == "." for i, j in ((-1, 0), (1, 0), (0, -1), (0, 1)))
                lit, outer = left + up - right - down, left or right or up or down
                i = (3 if lit > 0 else 1 if lit == 0 else 0) if outer else 2
                if outer and lit > 0 and z > 0.25:
                    i = 2
                if outer and lit < 0 and z > 0.2:
                    i = 1
                colour = FLESH[i]
            elif c == "W":
                colour = FLESH[8]
            elif c == "g":
                colour = VEIN[z < 0.1]
            else:
                colour = FLESH[max(2, min(7, round(" .ABCDE".index(c) + 1.7 * q + 1.5 * z)))]
            im.putpixel((x, y), tuple(colour) + (255,))
    return im


if __name__ == "__main__":
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../src/main/resources/assets/tremor/textures/item")
    draw().save(os.path.join(sys.argv[1] if len(sys.argv) > 1 else here, "nest_heart.png"))
