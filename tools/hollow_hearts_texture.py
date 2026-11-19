"""Makes textures/gui/hollow_hearts.png: the pips of the hearts by the hollow's time bar, cut from the heart node's own
texture (its first frame, round its core) in a dark rim, whole, then cracking dark over four frames. Run from the repo:
python tools/hollow_hearts_texture.py"""
from PIL import Image

ASSETS = 'src/main/resources/assets/tremor/textures/'
SIZE = 9
FRAMES = 5
node = Image.open(ASSETS + 'block/heart_node.png').convert('RGBA')
core = node.crop((4, 4, 11, 11))  # 7 x 7 round the bright core of the first frame

RIM = (34, 8, 8, 255)
CRACK = (14, 3, 3, 255)
# The crack runs down from the top, ragged, and splits; each frame shows more of it.
CRACK_PATH = [(4, 1), (4, 2), (5, 3), (4, 4), (3, 5), (4, 6), (5, 7), (5, 4), (6, 5), (2, 6)]
SHOWN = [0, 2, 5, 8, 10]
DARK = [1.0, 0.85, 0.62, 0.45, 0.32]


def inside(x, y):
    """The pip's shape: a 9 x 9 square with its corners cut, the rim one pixel in."""
    return not ((x in (0, SIZE - 1)) and (y in (0, SIZE - 1)))


out = Image.new('RGBA', (64, 16), (0, 0, 0, 0))
for f in range(FRAMES):
    pip = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    for y in range(SIZE):
        for x in range(SIZE):
            if not inside(x, y):
                continue
            if x in (0, SIZE - 1) or y in (0, SIZE - 1):
                pip.putpixel((x, y), RIM)
                continue
            r, g, b, a = core.getpixel((x - 1, y - 1))
            k = DARK[f]
            pip.putpixel((x, y), (int(r * k), int(g * k), int(b * k), 255))
    for x, y in CRACK_PATH[:SHOWN[f]]:
        pip.putpixel((x, y), CRACK)
    if f == FRAMES - 1:
        pip.putpixel((SIZE - 2, 1), (0, 0, 0, 0))  # a chip off the corner
        pip.putpixel((SIZE - 1, 1), (0, 0, 0, 0))
        pip.putpixel((SIZE - 2, 0), (0, 0, 0, 0))
    out.paste(pip, (f * SIZE, 0))
out.save(ASSETS + 'gui/hollow_hearts.png')
