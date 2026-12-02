"""
The Bottle of Stored XP icon (owner, 2026-12-02: "Have them store 16 XP each and stack up to 64"): vanilla's Bottle
o' Enchanting with its yellow green liquid turned teal, the glass and cork left as they are, so it sits
beside the vanilla bottle and reads as a different one. Same rules as race_craft_art.py (16 by 16, vanilla pixels
recoloured shade for shade). Run:
    python tools/gen_xp_bottle.py      writes examples/assets/kingdoms/textures/item/xp_bottle.png
"""
import colorsys
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import race_craft_art as art  # noqa: E402


def xp_bottle():
    im = art.vanilla("experience_bottle")
    px = im.load()
    out = im.copy()
    o = out.load()
    for y in range(16):
        for x in range(16):
            c = px[x, y]
            if not c[3]:
                continue
            h, s, v = colorsys.rgb_to_hsv(c[0] / 255, c[1] / 255, c[2] / 255)
            # only the liquid turns; the dark cork keeps its colour
            if 0.15 <= h < 0.45 and v > 0.4:
                r, g, b = colorsys.hsv_to_rgb((h + 0.28) % 1, s, v)
                o[x, y] = (round(r * 255), round(g * 255), round(b * 255), c[3])
    return out


def main(out=art.TEXTURES):
    if not os.path.isfile(art.JAR):
        print("gen_xp_bottle: no Minecraft client jar at", art.JAR, "(set MC_CLIENT_JAR); icon left as it is")
        return False
    os.makedirs(out, exist_ok=True)
    xp_bottle().save(os.path.join(out, "xp_bottle.png"))
    print("gen_xp_bottle: wrote xp_bottle.png")
    return True


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else art.TEXTURES)
