"""The night picture of the apps, drawn from scratch: an even evening sky, stars, hills and a ger with its light on, by still water.
Every edge is sharp: no mist, no blur, no glow. The ground has the colour of the page below it, so nothing has to fade.

python tools/make_night.py   needs Pillow and NumPy; writes sky_night.webp, used by all three apps"""
import math, pathlib, random
import numpy as np
from PIL import Image, ImageDraw

out = pathlib.Path(__file__).resolve().parents[1] / "android/app/src/main/res/drawable-nodpi"
W, H, K = 1071, 1628, 4
WIDE = 1440  # as wide as the widest phones, so that it is never enlarged
PAGE, TOP, LOW, FAR, NEAR, LINE = [tuple(bytes.fromhex(c)) for c in ("1b4b8a", "1b4b8a", "2f70c4", "2560ac", "20559c", "4a86cf")]

y = np.linspace(0, 1, H)[:, None, None]
sky = np.array(TOP) + (np.array(LOW) - np.array(TOP)) * np.clip(y / .72, 0, 1) ** 1.6
sky = np.repeat(sky, W, axis=1) + np.random.default_rng(3).uniform(-.5, .5, (H, W, 1))  # even steps of colour are not seen
img = Image.fromarray(np.clip(sky.round(), 0, 255).astype("uint8")).resize((W * K, H * K), Image.BICUBIC)
d = ImageDraw.Draw(img)

rnd = random.Random(12)
for i in range(80):
    x, h = rnd.random() * W, rnd.random() ** 1.25 * .6 * H
    if x < .84 * W and .05 < h / H < .37: continue  # words stand here
    r = rnd.choice([1.0, 1.0, 1.3, 1.3, 1.7, 2.3]); a = .35 + .6 * rnd.random()
    c = tuple(round(v * a + w * (1 - a)) for v, w in zip((255, 250, 236), LOW))
    d.ellipse([(x - r) * K, (h - r) * K, (x + r) * K, (h + r) * K], fill=c)


def hill(colour, base, waves):
    pts = [(x * K, (base + sum(a * math.sin(x / w + p) for a, w, p in waves)) * H * K) for x in range(-2, W + 3, 3)]
    d.polygon(pts + [((W + 2) * K, H * K), (-2 * K, H * K)], fill=colour)


hill(FAR, .688, [(.017, 118, .6), (.007, 47, 2.0), (.004, 210, 1.0)])
hill(NEAR, .728, [(.013, 165, 3.6), (.005, 61, .4)])
SHORE = .782 * H
d.rectangle([0, SHORE * K, W * K, H * K], fill=PAGE)  # still water, down to the page below it

# the ger: the felt roof and wall, the crown, two ropes, the door with the light behind it
cx = .872 * W
WALL, SHADE, ROOF, ROPE, LIGHT, DOOR = (238, 214, 172), (214, 186, 140), (255, 240, 210), (190, 148, 92), (255, 205, 104), (196, 92, 52)
PARTS = [(WALL, (-54, 0), (-52, 28), (52, 28), (54, 0)), (SHADE, (24, 0), (24, 28), (52, 28), (54, 0)),
         (ROOF, (-59, 27), (-11, 55), (11, 55), (59, 27)), (WALL, (26, 27), (7, 55), (11, 55), (59, 27)),
         (ROPE, (-59, 27), (-58, 24), (58, 24), (59, 27)), (ROPE, (-53, 12), (-53, 10), (53, 10), (53, 12)),
         (LIGHT, (-11, 55), (-8, 60), (8, 60), (11, 55)), (ROPE, (3, 60), (3, 72), (6, 72), (6, 60)),
         (DOOR, (-20, 0), (-20, 25), (2, 25), (2, 0)), (LIGHT, (-17, 0), (-17, 22), (-1, 22), (-1, 0))]
foot = SHORE - 13  # on the bank
for colour, *xy in PARTS:
    d.polygon([((cx + x) * K, (foot - h) * K) for x, h in xy], fill=colour)
# light lying on the water: thin, sharp lines; under the ger the light of its door
for x, y, w in ((.05, 9, 150), (.30, 20, 90), (.55, 12, 120), (.16, 34, 210), (.47, 42, 130), (.03, 58, 80), (.62, 62, 100)):
    d.rounded_rectangle([x * W * K, (SHORE + y) * K, (x * W + w) * K, (SHORE + y + 2) * K], radius=K, fill=LINE)
for y, w, part in ((10, 74, .8), (21, 52, .6), (32, 62, .42), (43, 34, .28)):
    c = tuple(round(v * part + u * (1 - part)) for v, u in zip(LIGHT, PAGE))
    d.rounded_rectangle([(cx - 9 - w / 2) * K, (SHORE + y) * K, (cx - 9 + w / 2) * K, (SHORE + y + 3) * K], radius=1.5 * K, fill=c)

img.resize((WIDE, round(WIDE * H / W)), Image.LANCZOS).save(out / "sky_night.webp", quality=93, method=6)
