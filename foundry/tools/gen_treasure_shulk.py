"""The Treasure Shulk's icon (owner, 2026-11-26, Expeditions note 13: "a treasure chest and shulker box combined"): a
yellow shulker box seen from the front and a little above, bound like a treasure chest (bronze corner straps and a big
gold latch), its lid lifted a crack on the shulker's seam with gold glinting inside. 16 by 16, drawn here pixel by pixel
in the shulker's own yellows (read from the game's shulker_yellow texture).

Run from the foundry folder: python tools/gen_treasure_shulk.py, then python tools/gen_bedrock.py.
"""
import io
import os
import zipfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "item", "treasure_shulk.png")
JAR = os.environ.get("MC_CLIENT_JAR") or os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom", "26.3",
                                                      "minecraft-client.jar")


def palette():
    """Light, mid and dark yellow from the shulker's shell, falling back to fixed values without the jar."""
    try:
        im = Image.open(io.BytesIO(zipfile.ZipFile(JAR).read("assets/minecraft/textures/entity/shulker/shulker_yellow.png")))
        px = sorted({im.convert("RGB").getpixel((x, y)) for x in range(0, 24) for y in range(0, 12)}, key=sum)
        return px[-2], px[len(px) // 2], px[len(px) // 6]
    except (OSError, KeyError):
        return (248, 208, 64), (222, 172, 32), (160, 112, 20)


def main():
    light, mid, dark = palette()
    outline = (58, 36, 14)
    seam = (40, 22, 40)
    gold, gold_light, gold_dark = (255, 214, 72), (255, 244, 170), (176, 124, 24)
    rows = [
        # 0123456789abcdef
        "................",
        "...oooooooooo...",
        "..oLLLLLLLLLLo..",   # the lid's top, lit
        ".oLLLLLLLLLLLLo.",
        ".oGMMMMMMMMMMGo.",   # lid front, bronze straps at the corners
        ".oGMMMMMMMMMMGo.",
        ".oGMMMoKKoMMMGo.",   # the latch's top, outlined
        ".oDDDDoKKoDDDDo.",   # lid rim
        ".oS*S*oKKo*S*So.",   # the shulker's seam, gold glinting inside
        ".oGMMMoKKoMMMGo.",
        ".oGMMMokkoMMMGo.",   # latch keyhole
        ".oGMMMMooMMMMGo.",
        ".oGDDDDDDDDDDGo.",
        ".oGDDDDDDDDDDGo.",
        "..oooooooooooo..",
        "................",
    ]
    bronze = (128, 80, 22)
    colours = {"o": outline, "L": light, "M": mid, "D": dark, "S": seam, "*": gold_light, "G": bronze, "K": gold_light,
               "k": outline}
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c in colours:
                img.putpixel((x, y), (*colours[c], 255))
    # a shine on the lid and the latch, and the straps catching the light at the top
    for x, y in [(4, 2), (5, 2), (3, 3)]:
        img.putpixel((x, y), (255, 236, 150, 255))
    for x, y in [(8, 6), (8, 7), (8, 8), (8, 9)]:
        img.putpixel((x, y), (*gold, 255))
    for x, y in [(2, 4), (13, 4)]:
        img.putpixel((x, y), (*gold_dark, 255))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    img.save(OUT)
    print("wrote", OUT)


if __name__ == "__main__":
    main()
