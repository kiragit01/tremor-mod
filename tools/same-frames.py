"""Whether screenshots are the same pixel for pixel (autotest/perf-same.txt holds the scene still for it).

tools/same-frames.py <report dir>                 every <name>_cut.png against its <name>_whole.png
tools/same-frames.py <report dir> <report dir 2>  every <name>_cut.png of the first against the second's
Adds --sheet <out.png>: the two shots of every pair side by side with where they differ in white (third column).
Needs Pillow."""
import glob
import os
import sys

from PIL import Image, ImageChops

args = [a for a in sys.argv[1:] if not a.startswith('--')]
sheet = sys.argv[sys.argv.index('--sheet') + 1] if '--sheet' in sys.argv else None
if sheet:
    args.remove(sheet)
first = os.path.join(args[0], 'screenshots')
second = os.path.join(args[1], 'screenshots') if len(args) > 1 else None
rows, same = [], 0
for path in sorted(glob.glob(os.path.join(first, '*_cut.png'))):
    name = os.path.basename(path)[:-len('_cut.png')]
    other = os.path.join(second, name + '_cut.png') if second else os.path.join(first, name + '_whole.png')
    if not os.path.exists(other):
        continue
    a, b = Image.open(path).convert('RGB'), Image.open(other).convert('RGB')
    if a.size != b.size:
        print(f'{name}: sizes differ, {a.size} and {b.size}')
        continue
    # The largest difference of any of a pixel's three channels.
    red, green, blue = ImageChops.difference(a, b).split()
    diff = ImageChops.lighter(ImageChops.lighter(red, green), blue)
    box = diff.getbbox()
    differing = a.width * a.height - diff.histogram()[0]
    most = diff.getextrema()[1]
    if differing == 0:
        same += 1
        print(f'{name}: the same, all {a.width * a.height} pixels')
    else:
        print(f'{name}: {differing} pixels differ (by up to {most} of 255), within {box}')
    rows.append((a, b, diff.point(lambda v: 255 if v else 0).convert('RGB')))
print(f'{same} of {len(rows)} pairs the same')
if sheet and rows:
    w, h = 480, 270
    out = Image.new('RGB', (3 * w, h * len(rows)))
    for n, row in enumerate(rows):
        for c, im in enumerate(row):
            out.paste(im.resize((w, h)), (c * w, n * h))
    out.save(sheet)
    print(sheet)
