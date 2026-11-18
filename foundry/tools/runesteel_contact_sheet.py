"""One contact sheet of all the Runesteel art for review (owner, 2026-11-17: "I still haven't seen the models"): the ten
16 by 16 icons, the five 3D held models from three angles, and a player wearing the set (full, and helmet and
chestplate) from the front, back and three quarters.

Run from the foundry folder after gen_runesteel.py and gen_weapon_models.py: python tools/runesteel_contact_sheet.py.
Writes docs/art/runesteel_all.png.
"""
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import preview_armour  # noqa: E402
import preview_model  # noqa: E402

ROOT = os.path.join(HERE, "..")
ASSETS = os.path.join(ROOT, "examples", "assets")
ICONS = ["runesteel_ingot", "runesteel_helmet", "runesteel_chestplate", "runesteel_leggings", "runesteel_boots",
         "runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles", "axe_of_dwarven_lords"]
NAMES = {"runesteel_ingot": "Runesteel Ingot", "runesteel_helmet": "Helmet", "runesteel_chestplate": "Chestplate",
         "runesteel_leggings": "Leggings", "runesteel_boots": "Boots", "runesteel_sword": "Runesteel Sword",
         "runesteel_axe": "Runesteel Axe", "runesteel_warhammer": "Runesteel Warhammer", "rune_knuckles": "Rune Knuckles",
         "axe_of_dwarven_lords": "Axe of Dwarven Lords"}
HELD = ["runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles", "axe_of_dwarven_lords"]
BG = (34, 38, 46, 255)
INK = (232, 232, 232, 255)
GOLD = (240, 200, 100, 255)


def trim(img, pad=10):
    """Crops a render to what was drawn, with a little space round it."""
    # the renders have an opaque backdrop: crop to what differs from the corner colour
    from PIL import ImageChops
    back = Image.new("RGBA", img.size, img.getpixel((0, 0)))
    box = ImageChops.difference(img.convert("RGB"), back.convert("RGB")).getbbox()
    if box is None:
        return img
    x0, y0, x1, y1 = box
    return img.crop((max(0, x0 - pad), max(0, y0 - pad), min(img.width, x1 + pad), min(img.height, y1 + pad)))


def main():
    out = os.path.join(ROOT, "docs", "art", "runesteel_all.png")
    width = 1500
    sections = []

    # the icons, 8 times size
    icon_row = Image.new("RGBA", (width, 200), BG)
    d = ImageDraw.Draw(icon_row)
    for i, name in enumerate(ICONS):
        img = Image.open(os.path.join(ASSETS, "kingdoms", "textures", "item", name + ".png")).convert("RGBA")
        x = 14 + i * 148
        icon_row.alpha_composite(img.resize((128, 128), Image.NEAREST), (x, 18))
        d.text((x, 156), NAMES[name], fill=INK)
    sections.append(("Icons: inventory on Bedrock, and the 16 by 16 art behind every model", icon_row))

    # the held models, three angles each
    views = [("front", 0, 0), ("three quarters", 35, -25), ("side", 90, 0)]
    for name in HELD:
        model = preview_model.load_model(os.path.join(ASSETS, "kingdoms", "models", "item", "held", name + ".json"), ASSETS)
        tiles = [trim(preview_model.render(model, ASSETS, yaw, pitch, size=420, scale=13.0)) for _, yaw, pitch in views]
        h = max(t.height for t in tiles) + 26
        row = Image.new("RGBA", (width, h), BG)
        d = ImageDraw.Draw(row)
        x = 14
        for (vname, _, _), t in zip(views, tiles):
            d.text((x, 4), vname, fill=INK)
            row.alpha_composite(t, (x, 22))
            x += t.width + 40
        sections.append((NAMES[name] + ", 3D held model", row))

    # the armour as worn
    root = __import__("tempfile").mkdtemp()
    try:
        items = os.path.join(root, "kingdoms", "textures", "item")
        os.makedirs(items)
        preview_armour.skin().save(os.path.join(items, "preview_skin.png"))
        eq = os.path.join(ASSETS, "kingdoms", "textures", "entity", "equipment")
        Image.open(os.path.join(eq, "humanoid", "runesteel.png")).save(os.path.join(items, "preview_armor.png"))
        Image.open(os.path.join(eq, "humanoid_leggings", "runesteel.png")).save(os.path.join(items, "preview_legs.png"))
        for label, pieces in (("Full set worn", ["helmet", "chestplate", "leggings", "boots"]),
                              ("Helmet and chestplate only", ["helmet", "chestplate"])):
            model = preview_armour.figure(pieces)
            tiles = [trim(preview_model.render(model, root, yaw, pitch, size=640, scale=12.0))
                     for yaw, pitch in ((0, 0), (180, 0), (35, -15))]
            h = max(t.height for t in tiles) + 26
            row = Image.new("RGBA", (width, h), BG)
            d = ImageDraw.Draw(row)
            x = 14
            for vname, t in zip(("front", "back", "three quarters"), tiles):
                d.text((x, 4), vname, fill=INK)
                row.alpha_composite(t, (x, 22))
                x += t.width + 60
            sections.append((label + " (Java; Bedrock shows netherite armour)", row))
    finally:
        __import__("shutil").rmtree(root, ignore_errors=True)

    total = sum(r.height + 30 for _, r in sections) + 40
    sheet = Image.new("RGBA", (width, total), BG)
    d = ImageDraw.Draw(sheet)
    d.text((14, 10), "Runesteel: all the art (Foundry, feature/runesteel)", fill=GOLD)
    y = 40
    for title, row in sections:
        d.text((14, y + 6), title, fill=GOLD)
        sheet.alpha_composite(row, (0, y + 28))
        y += row.height + 30
    sheet.save(out)
    print("wrote", out, sheet.size)


if __name__ == "__main__":
    main()
