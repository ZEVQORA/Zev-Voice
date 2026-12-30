"""The night picture of the apps, drawn from scratch: an even evening sky, stars, hills and a ger with its light on.
Every edge is sharp: no mist, no blur, no glow. The ground has the colour of the page below it, so nothing has to fade.

python tools/make_night.py   needs Pillow and NumPy; writes sky_night.webp, used by all three apps"""
import math, pathlib, random
import numpy as np
from PIL import Image, ImageDraw

out = pathlib.Path(__file__).resolve().parents[1] / "android/app/src/main/res/drawable-nodpi"
W, H, K = 1071, 1628, 4
WIDE = 1440  # as wide as the widest phones, so that it is never enlarged
PAGE, TOP, LOW, FAR, NEAR = (38, 56, 80), (38, 56, 80), (62, 90, 128), (49, 72, 103), (43, 63, 91)

y = np.linspace(0, 1, H)[:, None, None]
sky = np.array(TOP) + (np.array(LOW) - np.array(TOP)) * np.clip(y / .78, 0, 1) ** 1.6
sky = np.repeat(sky, W, axis=1) + np.random.default_rng(3).uniform(-.5, .5, (H, W, 1))  # even steps of colour are not seen
img = Image.fromarray(np.clip(sky.round(), 0, 255).astype("uint8")).resize((W * K, H * K), Image.BICUBIC)
d = ImageDraw.Draw(img)

rnd = random.Random(12)
for i in range(80):
    x, h = rnd.random() * W, rnd.random() ** 1.25 * .66 * H
    if x < .84 * W and .05 < h / H < .37: continue  # words stand here
    r = rnd.choice([1.0, 1.0, 1.3, 1.3, 1.7, 2.3]); a = .35 + .6 * rnd.random()
    c = tuple(round(v * a + w * (1 - a)) for v, w in zip((255, 246, 226), (46, 68, 97)))
    d.ellipse([(x - r) * K, (h - r) * K, (x + r) * K, (h + r) * K], fill=c)


def hill(colour, base, waves):
    pts = [(x * K, (base + sum(a * math.sin(x / w + p) for a, w, p in waves)) * H * K) for x in range(-2, W + 3, 3)]
    d.polygon(pts + [((W + 2) * K, H * K), (-2 * K, H * K)], fill=colour)


hill(FAR, .752, [(.017, 118, .6), (.007, 47, 2.0), (.004, 210, 1.0)])
hill(NEAR, .79, [(.013, 165, 3.6), (.005, 61, .4)])
hill(PAGE, .832, [(.004, 240, 1.2)])

# the ger: the felt roof and wall, the crown, two ropes, the door with the light behind it
cx, foot = .872 * W, .858 * H
def p(*xy): return [((cx + a) * K, (foot - b) * K) for a, b in xy]
WALL, SHADE, ROOF, ROPE, LIGHT, DOOR = (238, 214, 172), (214, 186, 140), (250, 232, 198), (190, 148, 92), (255, 205, 104), (196, 92, 52)
d.polygon(p((-54, 0), (-52, 28), (52, 28), (54, 0)), fill=WALL); d.polygon(p((24, 0), (24, 28), (52, 28), (54, 0)), fill=SHADE)
d.polygon(p((-59, 27), (-11, 55), (11, 55), (59, 27)), fill=ROOF); d.polygon(p((26, 27), (7, 55), (11, 55), (59, 27)), fill=WALL)
d.polygon(p((-59, 27), (-58, 24), (58, 24), (59, 27)), fill=ROPE); d.polygon(p((-53, 12), (-53, 10), (53, 10), (53, 12)), fill=ROPE)
d.polygon(p((-11, 55), (-8, 60), (8, 60), (11, 55)), fill=LIGHT); d.polygon(p((3, 60), (3, 72), (6, 72), (6, 60)), fill=ROPE)
d.polygon(p((-20, 0), (-20, 25), (2, 25), (2, 0)), fill=DOOR); d.polygon(p((-17, 0), (-17, 22), (-1, 22), (-1, 0)), fill=LIGHT)

img.resize((WIDE, round(WIDE * H / W)), Image.LANCZOS).save(out / "sky_night.webp", quality=93, method=6)
