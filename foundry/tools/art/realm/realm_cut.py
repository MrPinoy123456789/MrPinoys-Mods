"""Run from tools/art/realm: python realm_cut.py sheet.png. Cuts the 24 pictures out of the Races of the Realm sheet (owner, 2026-11-16): 4 rows of 6, columns in the sheet's
size order 1x1, 1x2, 2x1, 2x2, 4x2, 4x4. Writes realm/tiles/<row>_<col>.png, realm/boxes.json and an overlay."""
import json, os, sys
import numpy as np
from PIL import Image, ImageDraw

SRC = sys.argv[1]
im = Image.open(SRC).convert('RGB')
a = np.asarray(im).astype(int)
lum = a.max(axis=2)


def spans(profile, thresh, min_len):
    out, start = [], None
    for i, v in enumerate(list(profile) + [0]):
        if v > thresh and start is None:
            start = i
        elif v <= thresh and start is not None:
            if i - start >= min_len:
                out.append((start, i))
            start = None
    return out


TOP = 60  # below the title line
body = lum[TOP:]
rows = spans((body > 40).mean(axis=1), 0.5, 120)
print('rows', [(r[0] + TOP, r[1] + TOP) for r in rows])
os.makedirs('tiles', exist_ok=True)
boxes = {}
for ri, (ra, rb) in enumerate(rows):
    strip = body[ra:rb]
    cols = []
    for t in (0.5, 0.35, 0.25, 0.15):
        cols = spans((strip > 35).mean(axis=0), t, 80)
        if len(cols) == 6:
            break
    if len(cols) != 6:
        print('row', ri, 'found', len(cols), cols)
    for ci, (ca, cb) in enumerate(cols):
        cell = strip[:, ca:cb]
        r2 = spans((cell > 35).mean(axis=1), 0.3, 60)
        ta, tb = (r2[0][0], r2[-1][1]) if r2 else (0, rb - ra)
        box = (ca, TOP + ra + ta, cb, TOP + ra + tb)
        boxes[f'{ri}_{ci}'] = box
        im.crop(box).save(f'tiles/{ri}_{ci}.png')
json.dump(boxes, open('boxes.json', 'w'), indent=1)
o = im.copy()
d = ImageDraw.Draw(o)
for k, b in boxes.items():
    d.rectangle(b, outline=(0, 255, 0), width=2)
    d.text((b[0] + 4, b[1] + 4), k, fill=(255, 255, 0))
o.save('cuts_overlay.png')
print(len(boxes), 'tiles')
for k, b in boxes.items():
    print(k, b, b[2] - b[0], 'x', b[3] - b[1])
