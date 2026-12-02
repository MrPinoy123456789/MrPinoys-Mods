"""Draws the Kill Counter icon (16 by 16): a brass tally plate with five red tally marks, four down and one across.

Run from the foundry folder: python tools/gen_kill_counter.py, then python tools/gen_bedrock.py for the Bedrock pack.
"""
import os
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "item", "kill_counter.png")

EDGE = (58, 36, 16, 255)      # dark outline
DARK = (150, 98, 30, 255)     # brass shade
MID = (205, 150, 52, 255)     # brass
LIGHT = (246, 214, 110, 255)  # brass highlight
RED = (178, 28, 28, 255)
RED_DARK = (110, 14, 14, 255)

im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
px = im.load()
# the plate: rows 3 to 12, columns 1 to 14, corners cut
for y in range(3, 13):
    for x in range(1, 15):
        if (x, y) in ((1, 3), (14, 3), (1, 12), (14, 12)):
            continue
        edge = y in (3, 12) or x in (1, 14) or (x, y) in ((2, 3), (13, 3), (2, 12), (13, 12))
        if edge:
            px[x, y] = EDGE
        elif y == 4 or x == 2:
            px[x, y] = LIGHT
        elif y == 11 or x == 13:
            px[x, y] = DARK
        else:
            px[x, y] = MID
# two rivets
px[3, 5] = DARK
px[12, 10] = DARK
# four tally marks, rows 5 to 10, at columns 4, 6, 8, 10
for x in (4, 6, 8, 10):
    for y in range(5, 11):
        px[x, y] = RED
    px[x, 10] = RED_DARK
# the fifth across them, one pixel thick, from (3, 9) up to (12, 6)
for x in range(3, 13):
    px[x, 9 - ((x - 3) * 3 + 4) // 9] = RED
im.save(OUT)
print("wrote", OUT)
