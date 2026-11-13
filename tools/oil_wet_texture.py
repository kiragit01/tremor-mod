"""The oil's wet glint under the plain lamp (oil_wet.png): four frames of 16 by 16 side by side, almost all black (added
over the oil, black adds nothing), with a few specks of a pale water grey at the game's grain where the lamp catches its
wet face, in three steps, a different scatter each frame so the glint crawls. Run from the repository root:
python tools/oil_wet_texture.py"""
import random
from PIL import Image

OUT = "src/main/resources/assets/tremor/textures/entity/depth/oil_wet.png"
STEPS = [(50, 58, 68), (96, 108, 122), (170, 182, 196)]
r = random.Random(7)
im = Image.new("RGBA", (64, 16), (0, 0, 0, 255))
for f in range(4):
    for _ in range(14 + r.randrange(5)):
        x, y = r.randrange(16), r.randrange(16)
        step = r.choice((0, 0, 1, 1, 2))
        im.putpixel((f * 16 + x, y), STEPS[step] + (255,))
        if r.random() < 0.4:  # now and then a speck two texels long, as a wet ridge catches the light
            im.putpixel((f * 16 + min(15, x + 1), y), STEPS[max(0, step - 1)] + (255,))
im.save(OUT)
