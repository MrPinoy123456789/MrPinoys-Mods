"""The yellow shulker box made into the Treasure Shulk (owner, 2026-11-26: "just change the yellow shulker and reserve it
for this mod"): Wild Dungeons Expeditions' locked reward box is a yellow shulker box, so every yellow shulker box now looks
like a treasure chest (Expeditions note 13: "a treasure chest and shulker box combined"). The look only: players can
still dye a shulker box yellow (owner's choice, 2026-11-26).

The game's own yellow shulker texture, painted over: bronze corner straps down every side of the lid and the base and a
bronze frame on the lid's top, a gold latch with a keyhole on each side of the lid, gold studs along the lid's rim. Only
pixels that are already drawn are painted, so the shape is unchanged. Written for Java (the jar's resource pack) and for
Bedrock (the same file in foundry_bedrock.mcpack, which uses the same layout).

Run from the foundry folder: python tools/gen_treasure_shulk.py, then python tools/gen_bedrock.py.
"""
import io
import os
import zipfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "minecraft", "textures", "entity", "shulker", "shulker_yellow.png")
# the 16 by 16 block texture (break particles on Java; Bedrock's shulker_top_yellow, its inventory icon): the painted lid top
TOP = os.path.join(HERE, "..", "src", "main", "resources", "assets", "minecraft", "textures", "block", "yellow_shulker_box.png")
JAR = os.environ.get("MC_CLIENT_JAR") or os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom", "26.3",
                                                      "minecraft-client.jar")

BRONZE, BRONZE_DARK = (128, 80, 22, 255), (92, 56, 14, 255)
GOLD, GOLD_LIGHT, OUTLINE = (255, 214, 72, 255), (255, 244, 170, 255), (58, 36, 14, 255)

# the 64 by 64 shulker layout: the lid's top face, the lid's four sides, the base's four sides
LID_TOP = (16, 0, 16, 16)
LID_SIDES = [(x, 16, 16, 12) for x in (0, 16, 32, 48)]
BASE_SIDES = [(x, 44, 16, 8) for x in (0, 16, 32, 48)]


def main():
    img = Image.open(io.BytesIO(zipfile.ZipFile(JAR).read("assets/minecraft/textures/entity/shulker/shulker_yellow.png"))).convert("RGBA")
    px = img.load()

    def paint(x, y, c):
        if px[x, y][3] > 0:
            px[x, y] = c

    # straps: two pixels wide, one in from each edge of every side, the full height
    for x0, y0, w, h in LID_SIDES + BASE_SIDES:
        for y in range(y0, y0 + h):
            for dx in (1, w - 3):
                paint(x0 + dx, y, BRONZE)
                paint(x0 + dx + 1, y, BRONZE_DARK)
    # a bronze frame on the lid's top
    x0, y0, w, h = LID_TOP
    for i in range(w):
        for edge in (1, h - 2):
            paint(x0 + i, y0 + edge, BRONZE)
            paint(x0 + edge, y0 + i, BRONZE)
    # a gold latch with a keyhole on each side of the lid, and gold studs along its rim
    for x0, y0, w, h in LID_SIDES:
        for y in range(y0 + 3, y0 + 10):
            for x in range(x0 + 5, x0 + 11):
                edge = x in (x0 + 5, x0 + 10) or y in (y0 + 3, y0 + 9)
                paint(x, y, OUTLINE if edge else GOLD_LIGHT)
        for x in (x0 + 6, x0 + 9):
            for y in range(y0 + 4, y0 + 9):
                paint(x, y, GOLD)
        for x, y in ((7, 5), (8, 5), (7, 6), (8, 6), (7, 7), (8, 7)):
            paint(x0 + x, y0 + y, OUTLINE if y < 7 else GOLD)
        for x in (x0 + 4, x0 + 11):
            paint(x, y0 + 1, GOLD)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    img.save(OUT)
    os.makedirs(os.path.dirname(TOP), exist_ok=True)
    x0, y0, w, h = LID_TOP
    img.crop((x0, y0, x0 + w, y0 + h)).save(TOP)
    print("wrote", OUT, "and", TOP)


if __name__ == "__main__":
    main()
