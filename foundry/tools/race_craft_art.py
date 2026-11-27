"""
The race craft icons, redrawn to sit beside vanilla items (owner, 2026-11-22: "upgrade the art of the new race craft's
icons/models, should be vanilla minecraft quality", then "redo all 17, and the bola").

16 by 16, lit from the top left, outlined in a dark shade of each item's own colour, a few hue shifted shades per
material, no gradients or anti aliasing. Where a vanilla item is the natural base (a potion, a glass bottle, bread,
the cod, the goat horn, the nautilus shell) its own pixels are recoloured shade for shade, so it sits next to it;
the rest are drawn here as letter grids on the same rules.

Vanilla textures are read from the 26.3 client jar Loom keeps (or MC_CLIENT_JAR). Run:
    python tools/race_craft_art.py            writes examples/assets/kingdoms/textures/item/<key>.png
gen_race_crafts.py calls this for its icons; the bola's is written here too.
"""
import io
import os
import sys
import zipfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
TEXTURES = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "item")
JAR = os.environ.get("MC_CLIENT_JAR") or os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom", "26.3",
                                                      "minecraft-client.jar")

_jar = None


def vanilla(name):
    global _jar
    if _jar is None:
        _jar = zipfile.ZipFile(JAR)
    im = Image.open(io.BytesIO(_jar.read(f"assets/minecraft/textures/item/{name}.png"))).convert("RGBA")
    return im.crop((0, 0, 16, 16))


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def recolor(im, ramp, keep=()):
    """Every opaque colour, ranked by brightness, takes the ramp shade at the same rank (dark to light)."""
    px = im.load()
    cols = sorted({px[x, y] for y in range(16) for x in range(16) if px[x, y][3] > 0 and px[x, y][:3] not in keep},
                  key=lum)
    out = im.copy()
    o = out.load()
    for y in range(16):
        for x in range(16):
            c = px[x, y]
            if c[3] == 0 or c[:3] in keep:
                continue
            i = cols.index(c)
            r = ramp[min(len(ramp) - 1, i * len(ramp) // len(cols))]
            o[x, y] = (*r, c[3])
    return out


def shift(im, hue=0.0, sat=1.0, val=1.0):
    """Turns every colour round the colour wheel by {@code hue} (0 to 1) and scales its saturation and value, so the
    vanilla shading survives in a new colour."""
    import colorsys
    px = im.load()
    out = im.copy()
    o = out.load()
    for y in range(16):
        for x in range(16):
            c = px[x, y]
            if not c[3]:
                continue
            h, s_, v = colorsys.rgb_to_hsv(c[0] / 255, c[1] / 255, c[2] / 255)
            r, g, b = colorsys.hsv_to_rgb((h + hue) % 1, min(1, s_ * sat), min(1, v * val))
            o[x, y] = (round(r * 255), round(g * 255), round(b * 255), c[3])
    return out


def tint(im, rgb):
    px = im.load()
    out = im.copy()
    o = out.load()
    for y in range(16):
        for x in range(16):
            c = px[x, y]
            if c[3]:
                o[x, y] = (c[0] * rgb[0] // 255, c[1] * rgb[1] // 255, c[2] * rgb[2] // 255, c[3])
    return out


def grid(rows, pal, base=None):
    assert len(rows) == 16, len(rows)
    im = base.copy() if base else Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(rows):
        assert len(row) == 16, (y, row, len(row))
        for x, ch in enumerate(row):
            if ch == "." or ch == " ":
                continue
            c = pal[ch]
            px[x, y] = c if len(c) == 4 else (*c, 255)
    return im


def over(base, top):
    out = base.copy()
    out.alpha_composite(top)
    return out


# ---- shared colours (dark to light, the darker ones a little cooler, the lighter ones a little warmer) ----
CORD = {"c": (58, 38, 24), "C": (104, 70, 42), "k": (146, 104, 64)}
STRING = {"s": (236, 236, 228), "S": (168, 168, 176)}


def potion(colour):
    return over(tint(vanilla("potion_overlay"), colour), vanilla("potion"))


def message_bottle():
    # the glass bottle, a rolled note inside tied with a red thread
    note = [
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "......pP........",
        ".....pPPd.......",
        ".....PPrd.......",
        "......Prdd......",
        ".......dd.......",
        "................",
        "................",
        "................",
    ]
    pal = {"p": (250, 244, 222), "P": (226, 214, 180), "d": (168, 146, 104), "r": (190, 44, 40)}
    return grid(note, pal, vanilla("glass_bottle"))


def knights_loaf():
    # vanilla bread, baked a shade richer, with a gold band across the middle
    bread = recolor(vanilla("bread"), [(74, 40, 14), (122, 70, 24), (170, 108, 40), (206, 146, 60), (232, 186, 96),
                                       (246, 214, 140)])
    # a red ribbon round the middle, across the loaf (top left to bottom right), only where there is bread
    px = bread.load()
    ribbon = {(4, 6): "G", (5, 7): "G", (6, 8): "y", (7, 9): "y", (8, 10): "Y", (9, 11): "Y",
              (5, 6): "g", (6, 7): "G", (7, 8): "G", (8, 9): "y", (9, 10): "Y", (10, 11): "o"}
    pal = {"g": (255, 214, 96), "G": (214, 52, 44), "y": (168, 30, 30), "Y": (120, 20, 24), "o": (70, 12, 16)}
    for (x, y), k in ribbon.items():
        if px[x, y][3]:
            px[x, y] = (*pal[k], 255)
    return bread


def trail_rations():
    # a hardtack biscuit and a strip of jerky, tied with string
    rows = [
        "................",
        "................",
        "........ojjo....",
        "......ojJKkjo...",
        "....ojJKkJjo....",
        "...oojjjjjoooo..",
        "..ohllllsSlllmo.",
        "..ohldllsSlldmo.",
        "..olllllsSlllmo.",
        "..ossssssSsssso.",
        "..olldllsSldlmo.",
        "..olllllsSlllmo.",
        "..ommmmmsSmmmdo.",
        "...ooooooooooo..",
        "................",
        "................",
    ]
    pal = {"o": (92, 62, 34), "d": (150, 112, 66), "m": (188, 148, 92), "l": (220, 186, 128), "h": (244, 222, 168),
           "j": (70, 24, 18), "J": (122, 46, 30), "K": (168, 82, 52), "k": (196, 116, 76), **STRING}
    return grid(rows, pal)


def smiths_pasty():
    # a half moon pasty with a crimped edge, lying on the diagonal like the bread
    rows = [
        "................",
        "................",
        "..........ooo...",
        "........oohhlo..",
        "......oohhllmo..",
        ".....ohhllllmo..",
        "....ohlllldlmo..",
        "...ohllllllmmo..",
        "..ohlldllllmdo..",
        "..ohllllllmmdo..",
        ".ocCcCcCcCcdo...",
        ".oCcCcCcCcCo....",
        "..ooooooooo.....",
        "................",
        "................",
        "................",
    ]
    pal = {"o": (94, 50, 16), "d": (152, 92, 34), "m": (196, 128, 52), "l": (226, 166, 82), "h": (246, 206, 132),
           "c": (238, 196, 120), "C": (176, 112, 44)}
    return grid(rows, pal)


def elixir(colour):
    return potion(colour)


# the charm pendants: a leather cord loop, a pendant hung below it
def cord(rows):
    top = [
        "....cCCCCCc.....",
        "...cC.....kc....",
        "...C.......k....",
        "...c.......c....",
        "....c.....c.....",
        ".....c...c......",
    ]
    return top + rows


def pearl_charm():
    rows = cord([
        "......cqc.......",
        ".....oPPPo......",
        "....oWWPPPo.....",
        "....oWPPPMo.....",
        "....oPPPMMo.....",
        "....oPPMMDo.....",
        ".....oMMDo......",
        "......ooo.......",
        "................",
        "................",
    ])
    pal = {**CORD, "q": (200, 170, 60), "o": (78, 70, 104), "D": (132, 124, 160), "M": (184, 182, 208),
           "P": (226, 226, 238), "W": (255, 255, 255)}
    return grid(rows, pal)


def tide_charm():
    rows = cord([
        "......cqc.......",
        ".....oTTTo......",
        "....oWLLTTo.....",
        "...oWLLTTMMo....",
        "...oLLTTMMDo....",
        "...oLTTMMDDo....",
        "....oTMMDDo.....",
        ".....oMDDo......",
        "......ooo.......",
        "................",
    ])
    pal = {**CORD, "q": (200, 170, 60), "o": (14, 46, 54), "D": (26, 88, 92), "M": (44, 136, 128),
           "T": (86, 186, 164), "L": (150, 228, 202), "W": (220, 255, 240)}
    return grid(rows, pal)


def conch_charm():
    rows = cord([
        "......cqc.......",
        "......oSSo......",
        ".....oSLLSo.....",
        "....oSLppLSo....",
        "....oLpoopLMo...",
        "....oLpopLMMo...",
        "....oSLLLMMDo...",
        ".....oSMMDDo....",
        "......oooDo.....",
        ".........o......",
    ])
    pal = {**CORD, "q": (200, 170, 60), "o": (110, 52, 42), "D": (170, 92, 74), "M": (214, 140, 112),
           "S": (236, 178, 148), "L": (250, 214, 186), "p": (226, 120, 116)}
    return grid(rows, pal)


def driftwood_charm():
    rows = cord([
        "......cqc.......",
        "...ooooWoooo....",
        "..oWWwWwwwwwo...",
        ".oWwwgggwwkwmo..",
        ".owggwwwwgkkmo..",
        "..ommwwggwwmmo..",
        "...oommmmmmoo...",
        ".....oooooo.....",
        "................",
        "................",
    ])
    pal = {**CORD, "q": (200, 170, 60), "o": (58, 46, 38), "m": (112, 98, 84), "k": (78, 64, 52),
           "g": (138, 124, 106), "w": (176, 164, 144), "W": (222, 214, 198)}
    return grid(rows, pal)


def oh_my_sharks():
    # a shark's tooth, serrated, hung point down
    rows = cord([
        "......cqc.......",
        "...oooooooooo...",
        "...oWWWWWWWmo...",
        "....oWWWWWWmo...",
        "....oWWWWWmmo...",
        ".....oWWWWmo....",
        ".....oWWWmmo....",
        "......oWWmo.....",
        "......oWmo......",
        ".......oo.......",
    ])
    pal = {**CORD, "q": (200, 170, 60), "o": (96, 90, 78), "m": (196, 190, 170), "W": (248, 246, 232)}
    return grid(rows, pal)


def mermaids_comb():
    # a prismarine comb with a pearl in its spine, teeth down, tilted like a held item
    rows = [
        "................",
        "................",
        "................",
        "..........oo....",
        "......oooo LLo..",
        "...oooLLLLTTpo..",
        "..oLLTTTTTTTMo..",
        "..oTTTTTTTMMo...",
        "..oMTMTMTMTMo...",
        "..oM.M.M.M.Mo...",
        "..oM.M.M.M.o....",
        "..oo.M.M.Mo.....",
        "....oo.o.o......",
        "................",
        "................",
        "................",
    ]
    return grid([r.replace(" ", "o") for r in rows], {"o": (14, 46, 54), "M": (40, 122, 118), "T": (86, 186, 164),
                                                      "L": (170, 236, 210), "p": (255, 250, 240)})


def the_fih():
    # the cod's shape in goldfish orange, wide eyed
    fish = recolor(vanilla("cod"), [(70, 24, 10), (140, 52, 16), (214, 96, 28), (244, 150, 52), (255, 204, 120),
                                    (255, 236, 190)])
    px = fish.load()
    px[3, 11] = (255, 255, 255, 255)
    return fish


def sniffers_whistle():
    # the goat horn in old bone, a mossy cord round its middle
    horn = recolor(vanilla("goat_horn"), [(70, 54, 40), (118, 98, 72), (168, 150, 116), (208, 196, 160),
                                          (236, 230, 204), (252, 248, 232)])
    px = horn.load()
    for x, y, c in [(2, 9, (58, 90, 34)), (3, 10, (92, 128, 46)), (3, 9, (92, 128, 46)), (4, 10, (58, 90, 34)),
                    (2, 10, (36, 58, 22)), (4, 11, (36, 58, 22))]:
        if px[x, y][3]:
            px[x, y] = (*c, 255)
    return horn


def singing_shell():
    # the nautilus in coral pink, with a glint of amethyst where it sings
    shell = shift(vanilla("nautilus_shell"), hue=-0.05, sat=0.9, val=1.06)
    px = shell.load()
    for x, y, c in [(13, 1, (204, 160, 255)), (14, 2, (156, 108, 224)), (12, 2, (156, 108, 224)), (13, 3, (120, 76, 188))]:
        px[x, y] = (*c, 255)
    return shell


def shoal_conch():
    # the goat horn turned into a pink conch, cream ridges spiralling round it and a pale lip at the mouth
    horn = recolor(vanilla("goat_horn"), [(96, 34, 52), (168, 66, 90), (220, 110, 132), (240, 156, 168),
                                          (250, 206, 200), (255, 240, 226)])
    px = horn.load()
    cream, shade = (255, 236, 214, 255), (196, 92, 112, 255)
    # cream bands spiral round the shell, each with a darker groove beside it; the dark outline is left as it is
    for y in range(16):
        for x in range(16):
            if not px[x, y][3] or px[x, y][:3] == (96, 34, 52):
                continue
            if (x - y) % 4 == 0:
                px[x, y] = cream
            elif (x - y) % 4 == 1:
                px[x, y] = shade
    return horn


def wall_safe_shell():
    # the nautilus turned to stone, a gold keyhole at its heart
    shell = shift(vanilla("nautilus_shell"), hue=0.5, sat=0.18, val=0.86)
    px = shell.load()
    for x, y, c in [(7, 6, (255, 226, 110)), (8, 6, (214, 160, 40)), (7, 7, (214, 160, 40)), (8, 7, (150, 98, 20)),
                    (7, 8, (110, 66, 12)), (7, 5, (150, 98, 20)), (8, 5, (150, 98, 20)), (6, 6, (150, 98, 20)),
                    (9, 6, (110, 66, 12)), (6, 7, (150, 98, 20)), (8, 8, (110, 66, 12))]:
        px[x, y] = (*c, 255)
    return shell


def bola():
    # three stone weights on cords that meet in a knot
    rows = [
        "................",
        "..ooo...........",
        ".oHLMo..........",
        ".oLMMDo.........",
        ".oMMDDo.........",
        "..oDDo.....ooo..",
        "...oC.....oHLMo.",
        "....Cc...cLMMDo.",
        ".....cKKk.oMDDo.",
        "......KKcc.oDo..",
        ".....cK.........",
        "....oCo.........",
        "...oHLMo........",
        "..oLMMMDo.......",
        "..oMMMDDo.......",
        "...oDDDo........",
    ]
    pal = {**CORD, "K": (120, 86, 52), "o": (38, 38, 46), "D": (82, 84, 92), "M": (124, 126, 132),
           "L": (168, 170, 174), "H": (214, 216, 216)}
    return grid(rows, pal)


def lucky_horseshoe():
    """An iron horseshoe, open end up for luck, nail holes along it and one gold nail, lit from the top left."""
    inside = set()
    for y in range(16):
        for x in range(16):
            cx, cy = x + 0.5, y + 0.5
            arm = cy < 8 and (1 <= x <= 5 or 10 <= x <= 14) and y >= 1
            r = ((cx - 8) ** 2 + (cy - 8) ** 2) ** 0.5
            bend = cy >= 8 and 2.4 <= r <= 7.2 and y <= 15
            if arm or bend:
                inside.add((x, y))
    ramp = {"o": (34, 34, 42), "D": (88, 90, 100), "M": (138, 140, 148), "L": (190, 192, 198), "H": (236, 236, 238)}
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    rim = {(x, y) for (x, y) in inside
           if any((x + dx, y + dy) not in inside for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)))}
    body = inside - rim
    for (x, y) in inside:
        if (x, y) in rim:
            c = "o"
        elif (x - 1, y) not in body or (x, y - 1) not in body:
            c = "L"
        elif (x + 1, y) not in body or (x, y + 1) not in body:
            c = "D"
        else:
            c = "M"
        px[x, y] = (*ramp[c], 255)
    # the top of each arm catches the light; nail holes down each side; one gold nail
    for x in (2, 11):
        px[x, 2] = (*ramp["H"], 255)
    for x, y in [(3, 4), (12, 4), (3, 7), (12, 7), (4, 11), (11, 11)]:
        px[x, y] = (*ramp["D"], 255)
    px[8, 13] = (255, 214, 72, 255)
    px[7, 13] = (196, 140, 24, 255)
    return im


ART = {
    "trail_rations": trail_rations, "smiths_pasty": smiths_pasty, "knights_loaf": knights_loaf,
    "elixir_of_the_long_night": lambda: elixir((52, 44, 168)),
    "delvers_draught": lambda: elixir((255, 178, 30)),
    "bloomwake": lambda: elixir((92, 200, 74)),
    "pearl_charm": pearl_charm, "tide_charm": tide_charm, "conch_charm": conch_charm,
    "driftwood_charm": driftwood_charm, "mermaids_comb": mermaids_comb, "the_fih": the_fih,
    "sniffers_whistle": sniffers_whistle, "oh_my_sharks": oh_my_sharks, "singing_shell": singing_shell,
    "wall_safe_shell": wall_safe_shell, "message_bottle": message_bottle, "bola": bola,
    "lucky_horseshoe": lucky_horseshoe, "shoal_conch": shoal_conch,
}


def main(out=TEXTURES):
    if not os.path.isfile(JAR):
        print("race_craft_art: no Minecraft client jar at", JAR, "(set MC_CLIENT_JAR); icons left as they are")
        return False
    os.makedirs(out, exist_ok=True)
    for key, draw in ART.items():
        draw().save(os.path.join(out, key + ".png"))
    print(f"race_craft_art: wrote {len(ART)} icons")
    return True


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else TEXTURES)
