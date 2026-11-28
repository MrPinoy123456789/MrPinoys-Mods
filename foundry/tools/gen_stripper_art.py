"""The Enchant Stripper's block art (owner, 2026-11-28: "needs it's own block art (needs to have the style of a vanilla
minecraft block)"). 16 by 16 faces painted from character grids in vanilla's palette and shading, our own art.

python tools/gen_stripper_art.py sketch   writes both options as previews (tools/previews/stripper_<option>*.png)
python tools/gen_stripper_art.py <option> writes the chosen option's textures, block model and Bedrock icon
"""

import json
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
BEDROCK_ICONS = os.path.join(HERE, "..", "examples", "bedrock", "icons", "kingdoms")
PREVIEWS = os.path.join(HERE, "previews")


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


# shared colours: vanilla-ish obsidian, deepslate, book leather, pages, iron, enchant purple, oak
COMMON = {
    "O": "#100c1c", "o": "#1c1530", "q": "#2e2448", "Q": "#3d3160",
    "C": "#5a1c16", "c": "#7e2c22", "r": "#a03c2c",
    "P": "#ece3c6", "p": "#cdbf98", "l": "#a89a74",
    "S": "#3a1410",
    "B": "#eef1f5", "b": "#b9bfc9", "k": "#6c717b", "K": "#3e4148",
    "h": "#6b4a28", "H": "#8a6439",
    "M": "#7d3cc8", "m": "#c895ff",
    "G": "#e3b23c", "g": "#b07d1e",
    "D": "#2c2c33", "d": "#3c3c44", "e": "#52525c", "E": "#6a6a74",
    "W": "#3a2816", "w": "#4a3420", "v": "#5e4430", "V": "#76573b",
}

OPTIONS = {
    # A: stone, mined like an enchanting table. An obsidian block with a worn red book open on top and an iron scraper
    # lying across its right page, purple glints lifting off where the blade has been.
    "stone": {
        "top": [
            "OoOOOOoOOOOOoOOO",
            "OOOqOOOOOOOqOOmO",
            "OCCCCCCCCCCCCCCO",
            "OCPPPPPSSPPPPmCO",
            "OCPllpPSSPPmPBCO",
            "OCPPPPpSSPlPBbCO",
            "OCPllppSSPmBbPCO",
            "OCPPPPpSSPBbPPCO",
            "OCPlllpSSBbllpCO",
            "OCPPPPpSKbPPPPCO",
            "OCPllppHKSPllpCO",
            "OCPPPPHhSSPPPPCO",
            "OCPllhHpSSPllpCO",
            "OCCCCCCCCCCCCCCO",
            "OOqOOOOOOOqOOOOO",
            "OoOOOOOoOOOOOoOO",
        ],
        "side": [
            "QqqqqqqqqqqqqqqQ",
            "qCcccccccccccccq",
            "qrPpPpPpPpPpPpcq",
            "qcCCCCCCCCCCCCCq",
            "OoOOOOOOOOOOOoOO",
            "OOOqOOOoOOOOOOOO",
            "OOOOOOOOOOqOOOmO",
            "OoOOOMOOOOOOOOOO",
            "OOOOOOOOoOOOOOOO",
            "OqOOOOOOOOOOMOqO",
            "OOOOOoOOOOOOOOOO",
            "OOOOOOOOOOOOoOOO",
            "OOmOOOOOqOOOOOOO",
            "OOOOOOOOOOOOOOOO",
            "oOOOoOOOOOOoOOOo",
            "QqqqqqqqqqqqqqqQ",
        ],
        "bottom": [
            "OoOOOOoOOOOOoOOO",
            "OOOqOOOOOOOqOOOO",
            "OOOOOOOOoOOOOOOO",
            "OqOOOOOOOOOOOOqO",
            "OOOOOoOOOOOOOOOO",
            "OOOOOOOOOOqOOOOO",
            "OoOOOOOOOOOOOOOO",
            "OOOOOOOqOOOOOoOO",
            "OOOqOOOOOOOOOOOO",
            "OOOOOOOOOOOOqOOO",
            "OOOOoOOOOOOOOOOO",
            "OqOOOOOOOOOOOOOO",
            "OOOOOOOOOoOOOOqO",
            "OOOOOOqOOOOOOOOO",
            "OOoOOOOOOOOOOOOO",
            "OOOOOOOOOOOOOoOO",
        ],
    },
    # B: wood, mined like a bookshelf. A dark oak case with a small grindstone wheel set in each side between leaning
    # books, and the open book and scraper on an oak plank top.
    "wood": {
        "top": [
            "VvvvvvvVvvvvvvvV",
            "vWWWWWWWWWWWWWWv",
            "vWCCCCCCCCCCCCWv",
            "vWCPPPPSSPPPPmWv",
            "vWCPllPSSPPmBCWv",
            "vWCPPPpSSPlBbCWv",
            "vWCPllpSSPBbPCWv",
            "vWCPPPpSSBbPPCWv",
            "vWCPllpSKbllpCWv",
            "vWCPPPHKSPPPPCWv",
            "vWCPlHhSSPllpCWv",
            "vWCPhHpSSPPPPCWv",
            "vWCCCCCCCCCCCCWv",
            "vWWWWWWWWWWWWWWv",
            "VvvvvvvVvvvvvvvV",
            "vvvVvvvvvvvVvvvv",
        ],
        "side": [
            "VVVVVVVVVVVVVVVV",
            "vwwwwwwwwwwwwwwv",
            "wWWWWWWWWWWWWWWw",
            "wcrWWdeeeedWWGgw",
            "wcrWdeEEEEedWGgw",
            "wcrdeEeeeeEedGgw",
            "wcCdeEeKKeEedGgw",
            "wcCdeEeKKeEedggw",
            "wcrdeEeeeeEedGgw",
            "wcrWdeEEEEedWGgw",
            "wcCWWdeeeedWWggw",
            "wcrWWWhhhhWWWGgw",
            "wWWWWWWWWWWWWWWw",
            "vwwwwwwwwwwwwwwv",
            "VVVVVVVVVVVVVVVV",
            "vvvvvvvvvvvvvvvv",
        ],
        "bottom": [
            "VvvvvvvVvvvvvvvV",
            "vvvvvvvVvvvVvvvv",
            "vvVvvvvvvvvvvvvv",
            "WWWWWWWWWWWWWWWW",
            "vvvvvvvvvVvvvvvv",
            "vvvvVvvvvvvvvvVv",
            "vvvvvvvvvvvvvvvv",
            "WWWWWWWWWWWWWWWW",
            "VvvvvvvVvvvvvvvV",
            "vvvVvvvvvvvvVvvv",
            "vvvvvvvvvvvvvvvv",
            "WWWWWWWWWWWWWWWW",
            "vvvvvvvvVvvvvvvv",
            "vVvvvvvvvvvvvvvv",
            "vvvvvvvvvvvvvVvv",
            "WWWWWWWWWWWWWWWW",
        ],
    },
}


def paint(rows):
    assert len(rows) == 16, rows
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y, row in enumerate(rows):
        assert len(row) == 16, (y, row)
        for x, ch in enumerate(row):
            px[x, y] = rgb(COMMON[ch])
    return img


def shade(img, f):
    out = img.copy()
    px = out.load()
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            px[x, y] = (int(r * f), int(g * f), int(b * f), a)
    return out


def iso(top, side, size=24):
    """A block as the inventory draws it: top, left side (lit) and right side (darker), each pixel a little rhombus."""
    w = size * 16
    canvas = Image.new("RGBA", (w * 2 + 8, w * 2 + 8), (0, 0, 0, 0))
    cx, cy = w + 4, 4
    from PIL import ImageDraw
    d = ImageDraw.Draw(canvas)
    t, l, r = top.load(), shade(side, 0.82).load(), shade(side, 0.62).load()
    s = size
    for y in range(16):
        for x in range(16):
            # top face: x runs down-right, y runs down-left
            ox, oy = cx + (x - y) * s, cy + (x + y) * s / 2
            d.polygon([(ox, oy), (ox + s, oy + s / 2), (ox, oy + s), (ox - s, oy + s / 2)], fill=t[x, y])
    for y in range(16):
        for x in range(16):
            # left face
            ox, oy = cx - 16 * s + x * s, cy + 8 * s + x * s / 2 + y * s
            d.polygon([(ox, oy), (ox + s, oy + s / 2), (ox + s, oy + s * 1.5), (ox, oy + s)], fill=l[x, y])
            # right face
            ox2, oy2 = cx + x * s, cy + 16 * s - x * s / 2 + y * s
            d.polygon([(ox2, oy2), (ox2 + s, oy2 - s / 2), (ox2 + s, oy2 + s / 2), (ox2, oy2 + s)], fill=r[x, y])
    return canvas


def sketch():
    os.makedirs(PREVIEWS, exist_ok=True)
    sheets = []
    for name, faces in OPTIONS.items():
        top, side, bottom = paint(faces["top"]), paint(faces["side"]), paint(faces["bottom"])
        flat = Image.new("RGBA", (16 * 3 * 16 + 32, 16 * 16), (0, 0, 0, 0))
        for i, f in enumerate((top, side, bottom)):
            flat.paste(f.resize((256, 256), Image.NEAREST), (i * (256 + 16), 0))
        flat.save(os.path.join(PREVIEWS, f"stripper_{name}_faces.png"))
        block = iso(top, side)
        block.save(os.path.join(PREVIEWS, f"stripper_{name}_block.png"))
        sheets.append((flat, block))
    # one sheet: each option's block render beside its faces
    row_h = max(b.height for _, b in sheets)
    width = max(b.width + 40 + f.width for f, b in sheets)
    sheet = Image.new("RGBA", (width + 40, (row_h + 40) * len(sheets) + 40), (198, 198, 198, 255))
    for i, (flat, block) in enumerate(sheets):
        y = 40 + i * (row_h + 40)
        sheet.alpha_composite(block, (20, y))
        sheet.alpha_composite(flat, (20 + block.width + 40, y + (row_h - flat.height) // 2))
    sheet.save(os.path.join(PREVIEWS, "stripper_options.png"))


def write(name):
    faces = OPTIONS[name]
    tex = os.path.join(ASSETS, "textures", "block")
    models = os.path.join(ASSETS, "models", "block")
    os.makedirs(tex, exist_ok=True)
    os.makedirs(models, exist_ok=True)
    os.makedirs(BEDROCK_ICONS, exist_ok=True)
    for part in ("top", "side", "bottom"):
        paint(faces[part]).save(os.path.join(tex, f"enchant_stripper_{part}.png"))
    with open(os.path.join(models, "enchant_stripper.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"parent": "minecraft:block/cube_bottom_top", "textures": {
            "top": "kingdoms:block/enchant_stripper_top", "side": "kingdoms:block/enchant_stripper_side",
            "bottom": "kingdoms:block/enchant_stripper_bottom"}}, f, indent=2)
        f.write("\n")
    # the Bedrock item icon is the top face (the open book and scraper), as the Forge's icon is its face
    paint(faces["top"]).save(os.path.join(BEDROCK_ICONS, "enchant_stripper.png"))


if __name__ == "__main__":
    arg = sys.argv[1] if len(sys.argv) > 1 else "sketch"
    if arg == "sketch":
        sketch()
    else:
        write(arg)
