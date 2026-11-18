"""Renders a player wearing worn armour layers (64 by 32 humanoid and humanoid_leggings textures), so a set can be
judged in 3D before it is in game. A sketch, not the game: the body is built from cuboids at vanilla's sizes, the armour
boxes are inflated as vanilla inflates them (1 pixel for the main layer, half a pixel for leggings), and the faces take
the standard box uv layout. tools/preview_model.py does the drawing.

Run from the foundry folder: python tools/preview_armour.py [out.png]. It renders the Runesteel set (tools/gen_runesteel.py)
full and mixed (helmet and chestplate only), front, back and three quarters. Default out: tools/previews/runesteel_worn.png.
"""
import json
import os
import shutil
import sys
import tempfile

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import preview_model  # noqa: E402

ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "entity", "equipment")


def skin():
    """A plain skin in the classic 64 by 32 layout: face and hands, a blue shirt, dark trousers."""
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, 31, 15], fill=(198, 150, 112, 255))      # head
    d.rectangle([8, 8, 15, 15], fill=(206, 160, 120, 255))
    d.rectangle([9, 11, 10, 12], fill=(60, 40, 30, 255)); d.rectangle([13, 11, 14, 12], fill=(60, 40, 30, 255))
    d.rectangle([16, 16, 39, 31], fill=(70, 100, 150, 255))     # body
    d.rectangle([40, 16, 55, 31], fill=(70, 100, 150, 255))     # arm
    d.rectangle([40, 28, 55, 31], fill=(198, 150, 112, 255))    # hand
    d.rectangle([0, 16, 15, 31], fill=(50, 50, 70, 255))        # leg
    return img


def box(frm, to, uv0, size, tex, grow=0.0, mirror=False):
    """A cuboid from frm to to (pixels), grown by grow on every side, its faces taking the box uv at uv0 (u, v in
    texture pixels) for a w by h by d box on a 64 by 32 texture. preview_model reads uv in 0 to 16, so pixels scale."""
    (u, v), (w, h, d) = uv0, size
    su, sv = 16 / 64, 16 / 32

    def r(a, b, c, e):
        return [a * su, b * sv, c * su, e * sv]

    faces = {
        "up": r(u + d, v, u + d + w, v + d),
        "down": r(u + d + w, v, u + d + 2 * w, v + d),
        "north": r(u + d, v + d, u + d + w, v + d + h),
        "south": r(u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h),
        "west": r(u, v + d, u + d, v + d + h),
        "east": r(u + d + w, v + d, u + 2 * d + w, v + d + h),
    }
    if mirror:
        faces = {k: [f[2], f[1], f[0], f[3]] for k, f in faces.items()}
        faces["west"], faces["east"] = faces["east"], faces["west"]
    return {"from": [frm[0] - grow, frm[1] - grow, frm[2] - grow], "to": [to[0] + grow, to[1] + grow, to[2] + grow],
            "faces": {k: {"uv": f, "texture": tex} for k, f in faces.items()}}


def figure(pieces):
    """The body and the armour named in pieces (helmet, chestplate, leggings, boots). y runs from -4 (feet) to 28."""
    y = -4
    els = [
        box((4, y + 24, 4), (12, y + 32, 12), (0, 0), (8, 8, 8), "#skin"),          # head
        box((4, y + 12, 6), (12, y + 24, 10), (16, 16), (8, 12, 4), "#skin"),       # body
        box((0, y + 12, 6), (4, y + 24, 10), (40, 16), (4, 12, 4), "#skin"),        # arms
        box((12, y + 12, 6), (16, y + 24, 10), (40, 16), (4, 12, 4), "#skin", mirror=True),
        box((4, y, 6), (8, y + 12, 10), (0, 16), (4, 12, 4), "#skin"),              # legs
        box((8, y, 6), (12, y + 12, 10), (0, 16), (4, 12, 4), "#skin", mirror=True),
    ]
    if "leggings" in pieces:
        els += [box((4, y + 12, 6), (12, y + 24, 10), (16, 16), (8, 12, 4), "#legs", 0.5),
                box((4, y, 6), (8, y + 12, 10), (0, 16), (4, 12, 4), "#legs", 0.5),
                box((8, y, 6), (12, y + 12, 10), (0, 16), (4, 12, 4), "#legs", 0.5, mirror=True)]
    if "boots" in pieces:
        els += [box((4, y, 6), (8, y + 12, 10), (0, 16), (4, 12, 4), "#armor", 1.0),
                box((8, y, 6), (12, y + 12, 10), (0, 16), (4, 12, 4), "#armor", 1.0, mirror=True)]
    if "chestplate" in pieces:
        els += [box((4, y + 12, 6), (12, y + 24, 10), (16, 16), (8, 12, 4), "#armor", 1.0),
                box((0, y + 12, 6), (4, y + 24, 10), (40, 16), (4, 12, 4), "#armor", 1.0),
                box((12, y + 12, 6), (16, y + 24, 10), (40, 16), (4, 12, 4), "#armor", 1.0, mirror=True)]
    if "helmet" in pieces:
        els.append(box((4, y + 24, 4), (12, y + 32, 12), (0, 0), (8, 8, 8), "#armor", 1.0))
    return {"textures": {"skin": "kingdoms:item/preview_skin", "armor": "kingdoms:item/preview_armor",
                         "legs": "kingdoms:item/preview_legs"}, "elements": els}


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "previews", "runesteel_worn.png")
    root = tempfile.mkdtemp()
    try:
        items = os.path.join(root, "kingdoms", "textures", "item")
        os.makedirs(items)
        skin().save(os.path.join(items, "preview_skin.png"))
        shutil.copy(os.path.join(ASSETS, "humanoid", "runesteel.png"), os.path.join(items, "preview_armor.png"))
        shutil.copy(os.path.join(ASSETS, "humanoid_leggings", "runesteel.png"), os.path.join(items, "preview_legs.png"))
        sets = [("full set", ["helmet", "chestplate", "leggings", "boots"]), ("helmet and chestplate", ["helmet", "chestplate"])]
        views = [("front", 0, 0), ("back", 180, 0), ("three quarters", 35, -15)]
        tiles = []
        for label, pieces in sets:
            model = figure(pieces)
            for vname, yaw, pitch in views:
                img = preview_model.render(model, root, yaw, pitch, size=560, scale=9.0)
                tiles.append((f"{label}, {vname}", img))
        w, h = tiles[0][1].size
        sheet = Image.new("RGBA", (w * 3, (h + 22) * 2), (34, 38, 46, 255))
        d = ImageDraw.Draw(sheet)
        for i, (label, img) in enumerate(tiles):
            x, yy = (i % 3) * w, (i // 3) * (h + 22)
            d.text((x + 8, yy + 4), label, fill=(230, 230, 230, 255))
            sheet.alpha_composite(img, (x, yy + 22))
        os.makedirs(os.path.dirname(out), exist_ok=True)
        sheet.save(out)
        print("wrote", out)
    finally:
        shutil.rmtree(root, ignore_errors=True)


if __name__ == "__main__":
    main()
