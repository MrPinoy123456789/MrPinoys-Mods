"""Cuts the 60 pictures out of the sheet: 4 panels, each 3 rows of 5. Writes tiles/<panel>_<row>_<col>.png and boxes.json."""
import json, os
import numpy as np
from PIL import Image

SRC = r'A:/winTemp/claude/eee4068fc8898d13/dff6e475-d8ef-4336-857e-481c63310923/images/1.webp'
im = Image.open(SRC).convert('RGB')
a = np.asarray(im).astype(int)
lum = a.max(axis=2)

def spans(profile, thresh, min_len):
    """Runs where profile > thresh, at least min_len long."""
    out, start = [], None
    for i, v in enumerate(list(profile) + [0]):
        if v > thresh and start is None:
            start = i
        elif v <= thresh and start is not None:
            if i - start >= min_len:
                out.append((start, i))
            start = None
    return out

PANELS = {'kingdom': (0, 768, 40, 556), 'races': (768, 1536, 40, 556), 'life': (0, 768, 598, 1016), 'good': (768, 1536, 598, 1016)}
os.makedirs('tiles', exist_ok=True)
boxes = {}
for name, (x0, x1, y0, y1) in PANELS.items():
    p = lum[y0:y1, x0:x1]
    # A row of pictures: most of its width is lit. Gutters are dark across the whole panel.
    rows = spans((p > 40).mean(axis=1), 0.55, 90)
    print(name, 'rows', [(r[0] + y0, r[1] + y0) for r in rows])
    for ri, (ra, rb) in enumerate(rows):
        strip = p[ra:rb]
        cols = spans((strip > 40).mean(axis=0), 0.5, 90)
        for t in (0.35, 0.25, 0.15, 0.08):
            if len(cols) == 5: break
            cols = spans((strip > 30).mean(axis=0), t, 90)
        if len(cols) != 5:
            print('  row', ri, 'found', len(cols), 'columns', cols)
        for ci, (ca, cb) in enumerate(cols):
            # Tighten the row span for this one picture.
            cell = strip[:, ca:cb]
            r2 = spans((cell > 30).mean(axis=1), 0.12, 60)
            ta, tb = (r2[0][0], r2[-1][1]) if r2 else (0, rb - ra)
            box = (x0 + ca, y0 + ra + ta, x0 + cb, y0 + ra + tb)
            key = f'{name}_{ri}_{ci}'
            boxes[key] = box
            im.crop(box).save(f'tiles/{key}.png')
json.dump(boxes, open('boxes.json', 'w'), indent=1)
print(len(boxes), 'tiles')
ws = [b[2] - b[0] for b in boxes.values()]; hs = [b[3] - b[1] for b in boxes.values()]
print('widths', min(ws), max(ws), 'heights', min(hs), max(hs))

# An overlay to check the cuts by eye.
from PIL import ImageDraw
o = im.copy(); d = ImageDraw.Draw(o)
for k, b in boxes.items():
    d.rectangle(b, outline=(0, 255, 0), width=2)
o.save('cuts_overlay.png')
