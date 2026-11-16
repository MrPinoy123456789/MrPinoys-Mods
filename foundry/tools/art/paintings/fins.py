"""Repaints the Merfolk ears as fins on the full size sheet, before anything is scaled down. Writes sheet_fixed.png."""
import json, random
from PIL import Image, ImageDraw, ImageFilter

SRC = r'A:/winTemp/claude/eee4068fc8898d13/dff6e475-d8ef-4336-857e-481c63310923/images/1.webp'
im = Image.open(SRC).convert('RGB')
boxes = json.load(open('boxes.json'))
random.seed(7)

MEM = (24, 196, 184)      # membrane
MEM_HI = (96, 232, 214)  # membrane highlight
RIB = (10, 84, 120)       # spines
LINE = (14, 36, 84)       # outline, the navy the art already uses


def fin(draw, base, tips, width=2):
    """A fan fin: membrane between the spines with a scalloped edge, then the spines and outline on top."""
    # scalloped rim: each gap between two tips dips a little toward the base
    rim = []
    for a, b in zip(tips, tips[1:]):
        mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        dip = (mid[0] + (base[0] - mid[0]) * 0.22, mid[1] + (base[1] - mid[1]) * 0.22)
        rim += [a, dip]
    rim.append(tips[-1])
    draw.polygon([base] + rim, fill=MEM)
    # a lighter band near the rim
    inner = [(base[0] + (p[0] - base[0]) * 0.62, base[1] + (p[1] - base[1]) * 0.62) for p in rim]
    draw.polygon(rim + inner[::-1], fill=MEM_HI)
    draw.line([base] + rim + [base], fill=LINE, width=width, joint='curve')
    for t in tips:
        draw.line([base, t], fill=RIB, width=width)


# ---- King of the Tide: a pointed pink ear on the left of the head -------------------------------------------------
ox, oy = boxes['races_0_0'][:2]
px = im.load()
# 1. paint the old ear away with the sky to its left (same rows), so nothing of it is left under the fin
ear = [(24, 42), (42, 42), (51, 48), (54, 56), (53, 70), (44, 70), (28, 60), (23, 50)]
mask = Image.new('L', im.size, 0)
ImageDraw.Draw(mask).polygon([(ox + x, oy + y) for x, y in ear], fill=255)
mp = mask.load()
for y in range(oy + 40, oy + 72):
    for x in range(ox + 20, ox + 58):
        if mp[x, y]:
            px[x, y] = px[ox + 6 + (x - ox) % 14, y]
d = ImageDraw.Draw(im)
# 2. the fin, rooted on the head just under the crown where the ear was attached
base = (ox + 53, oy + 62)
fin(d, base, [(ox + 40, oy + 40), (ox + 29, oy + 46), (ox + 24, oy + 57), (ox + 28, oy + 68), (ox + 38, oy + 75)], width=3)

# ---- Three Races Walk Into a Bar: a frilled pink ear each side of the blue head -------------------------------------
ox, oy = boxes['races_1_2'][:2]
wall = (58, 26, 30)
# left ear: wipe it to the tavern wall, then a fin rooted at the side of the head
ear = [(0, 58), (12, 56), (28, 62), (31, 74), (30, 84), (18, 84), (4, 74)]
mask = Image.new('L', im.size, 0)
ImageDraw.Draw(mask).polygon([(ox + x, oy + y) for x, y in ear], fill=255)
mp = mask.load()
for y in range(oy + 54, oy + 86):
    for x in range(ox, ox + 33):
        if mp[x, y]:
            j = random.randint(-5, 5)
            px[x, y] = (wall[0] + j, wall[1] + j // 2, wall[2] + j // 2)
base = (ox + 30, oy + 76)
fin(d, base, [(ox + 22, oy + 58), (ox + 11, oy + 60), (ox + 4, oy + 68), (ox + 5, oy + 78), (ox + 13, oy + 85)])
# right ear: the small pale spike on the other side of the head
for y in range(oy + 66, oy + 76):
    for x in range(ox + 50, ox + 60):
        r, g, b = px[x, y]
        if r > 120 and g > 110:          # the pale spike, not the blue head
            px[x, y] = wall
base = (ox + 51, oy + 76)
fin(d, base, [(ox + 54, oy + 64), (ox + 60, oy + 68), (ox + 61, oy + 76)], width=1)

im.save('sheet_fixed.png')
for key, box in [('races_0_0', (20, 20, 110, 110)), ('races_1_2', (0, 40, 80, 120))]:
    bx = boxes[key]
    c = im.crop((bx[0] + box[0], bx[1] + box[1], bx[0] + box[2], bx[1] + box[3]))
    c.resize((c.width * 8, c.height * 8), Image.LANCZOS).save(f'srcfix_{key}.png')
