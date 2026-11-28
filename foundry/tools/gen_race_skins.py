"""Builds the alternate race skins from the race looks that gen_trinket_models.py paints.

Run from the foundry folder, after gen_trinket_models.py: python tools/gen_race_skins.py [preview_dir]. Then run
gen_bedrock_looks.py and gen_bedrock.py. A skin is only a recolour: for each look it writes a copy of the worn model (with
the helmet versions and wing halves it has), the client items, the textures and the icon, plus a Foundry item, all under
<look>_<suffix>. The shapes are the look's own to the texel. A skin is worn through its node (the SKINS block in
WornPlacement.defaultSkins and worn_displays.json) and never changes a trait. With a preview_dir it also writes one
picture per skin, the race's own look beside the skin.

A recolour is a list of rules, tried in order. Each picks pixels by hue, saturation and brightness, ranks the picked pixels
from darkest to lightest, and runs that rank through a list of colours, so the shading and the grain survive. A pixel no
rule picks keeps its colour.
"""
import colorsys
import glob
import json
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
CONTENT = os.path.join(HERE, "..", "examples", "content", "kingdoms", "items")
WORN_TEX = os.path.join(ASSETS, "textures", "item", "worn")
ICON_TEX = os.path.join(ASSETS, "textures", "item")
MODELS = os.path.join(ASSETS, "models", "item", "worn")
CLIENT = os.path.join(ASSETS, "items")


def rule(stops, hue=None, sat=(0, 1), val=(0, 1)):
    """hue is a (from, to) range in degrees, which may wrap past 360; stops are colours from darkest to lightest."""
    return {"stops": stops, "hue": hue, "sat": sat, "val": val}


# node, suffix, display name, the two colours, then each look: item, display name, lore, recolour rules
SKINS = [
    {"node": "skin:dwarf_frost", "suffix": "frost", "name": "Frostbeard", "main": "#B8CFDD", "accent": "#3D5A80", "looks": [
        ("dwarf_beard", "Frostbeard", "A beard that wintered under the mountain.",
         [rule(["#2E4A68", "#3D5A80", "#5B7EA3"], hue=(25, 60), sat=(0.45, 1), val=(0.72, 1)),
          rule(["#4F6F8C", "#8FB0C6", "#B8CFDD", "#EEF6FA"])]),
    ]},
    {"node": "skin:aurelia_gilded", "suffix": "gilded", "name": "Gilded Oath", "main": "#7A1420", "accent": "#D4A93A", "looks": [
        ("aurelia_banner", "Gilded Oath Banner", "The crowned skull of Aurelia, in crimson and gold.",
         [rule(["#4E0C14", "#7A1420", "#7A1420", "#B8862B", "#D4A93A", "#F4DF9A"])]),
    ]},
    {"node": "skin:fae_autumn", "suffix": "autumn", "name": "Autumn Court", "main": "#A8481E", "accent": "#E8B13A", "looks": [
        ("antler_circlet", "Autumn Circlet", "Antlers in a wreath of turned leaves.",
         [rule(["#6B2A10", "#A8481E", "#D07A2A"], hue=(65, 175), sat=(0.2, 1)),
          rule(["#C98F24", "#E8B13A", "#F6D98A"], hue=(190, 345), sat=(0.15, 1), val=(0.6, 1))]),
        ("fae_wings", "Autumn Wings", "Leaf wings the colour of the turning year.",
         [rule(["#4A1A0C", "#A8481E", "#D07A2A", "#E8B13A", "#FFE9A8"])]),
    ]},
    {"node": "skin:fairy_monarch", "suffix": "monarch", "name": "Monarch", "main": "#E8741E", "accent": "#1C1410", "looks": [
        ("fairy_wings", "Monarch Wings", "Wings marked like the great migrating butterflies.",
         [rule(["#1C1410", "#1C1410", "#F2600A", "#F2600A", "#FF8A1E", "#FFF1D6"])]),
    ]},
    {"node": "skin:goblin_redcap", "suffix": "redcap", "name": "Redcap", "main": "#9C2F25", "accent": "#D9CBA6", "looks": [
        ("goblin_ears", "Redcap Ears", "Long notched ears, stained the old way.",
         [rule(["#5C1712", "#9C2F25", "#C2503E"], hue=(56, 110), sat=(0.25, 1)),
          rule(["#7A1F18", "#D9CBA6"], hue=(340, 40), sat=(0.15, 0.7), val=(0.45, 0.85))]),
        ("goblin_sack", "Redcap Sack", "Everything a Redcap owns, and some of what you do.",
         [rule(["#8A7D62", "#D9CBA6", "#F0E7CE"], hue=(65, 175), sat=(0.15, 1)),
          rule(["#3E1410", "#7A241C", "#9C2F25", "#C2503E"], hue=(0, 62), sat=(0.1, 1))]),
    ]},
    # the Shel'dorian (2026-11-11): a harvest moon night, an amber hat with a night blue band, night wings veined in gold
    {"node": "skin:sheldorian_harvest", "suffix": "harvest", "name": "Harvest Moon", "main": "#2E3A6B", "accent": "#E8B13A", "looks": [
        ("sheldorian_hat", "Harvest Moon Hat", "Straw burnt amber under the harvest moon.",
         [rule(["#141C3A", "#2E3A6B", "#4A5C9A"], hue=(330, 20), sat=(0.35, 1)),
          rule(["#5E2E0E", "#9C5418", "#D07A26", "#F2B04E"], hue=(25, 70), sat=(0.2, 1))]),
        ("sheldorian_wings", "Harvest Moon Wings", "Dragonfly wings the blue of a harvest night, veined in moon gold.",
         [rule(["#9C7224", "#E8B13A", "#FFE29A"], hue=(30, 62), sat=(0.45, 1), val=(0.45, 1)),
          rule(["#0B1028", "#1A2550", "#2E3A6B", "#46599A"])]),
    ]},
]


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def picks(r, g, b, r_):
    h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
    if not r_["sat"][0] <= s <= r_["sat"][1] or not r_["val"][0] <= v <= r_["val"][1]:
        return False
    if r_["hue"] is None:
        return True
    d = h * 360
    lo, hi = r_["hue"]
    return lo <= d <= hi if lo <= hi else d >= lo or d <= hi


def ramp(stops, t):
    cs = [rgb(c) for c in stops]
    x = max(0.0, min(1.0, t)) * (len(cs) - 1)
    i = min(int(x), len(cs) - 2)
    k = x - i
    return tuple(int(round(cs[i][n] + (cs[i + 1][n] - cs[i][n]) * k)) for n in range(3))


def recolour(img, rules):
    """Each rule's pixels, ranked by brightness inside that rule, through its colours. Pixels are shared by no two rules."""
    img = img.convert("RGBA")
    px = img.load()
    w, h = img.size
    taken = {}
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            for n, ru in enumerate(rules):
                if picks(r, g, b, ru):
                    taken.setdefault(n, []).append((x, y, 0.3 * r + 0.59 * g + 0.11 * b))
                    break
    for n, cells in taken.items():
        lum = sorted(c[2] for c in cells)
        lo, hi = lum[len(lum) // 50], lum[-1 - len(lum) // 50]
        span = max(1.0, hi - lo)
        for x, y, l in cells:
            a = px[x, y][3]
            px[x, y] = ramp(rules[n]["stops"], (l - lo) / span) + (a,)
    return img


def rewrite(text, look, skin):
    """The model or client item with every name of the look moved to the skin (the banner's cloth included)."""
    return text.replace(f"kingdoms:item/worn/{look}", f"kingdoms:item/worn/{skin}")


def copy_json(src, dst, look, skin):
    with open(src, encoding="utf8") as f:
        text = f.read()
    with open(dst, "w", encoding="utf8", newline="\n") as f:
        f.write(rewrite(text, look, skin))


def build_look(look, name, lore, rules, suffix):
    skin = f"{look}_{suffix}"
    for path in glob.glob(os.path.join(WORN_TEX, look + "*.png")):
        base = os.path.basename(path)[:-4]
        if base != look and not base.startswith(look + "_cloth"):
            continue
        recolour(Image.open(path), rules).save(os.path.join(WORN_TEX, skin + base[len(look):] + ".png"))
    recolour(Image.open(os.path.join(ICON_TEX, look + ".png")), rules).save(os.path.join(ICON_TEX, skin + ".png"))
    variants = ["", "_left", "_right"] + [f"_on_{m}" for m in ("leather", "chainmail", "iron", "gold", "diamond",
                                                                "netherite", "turtle_scute", "copper",
                                                                "safety_goggles", "runesteel", "goblin_helm_1",
                                                                "goblin_helm_2", "goblin_helm_3", "goblin_helm_4")]
    for v in variants:
        if os.path.isfile(os.path.join(MODELS, look + v + ".json")):
            copy_json(os.path.join(MODELS, look + v + ".json"), os.path.join(MODELS, skin + v + ".json"), look, skin)
        if v and os.path.isfile(os.path.join(CLIENT, look + v + ".json")):
            copy_json(os.path.join(CLIENT, look + v + ".json"), os.path.join(CLIENT, skin + v + ".json"), look, skin)
    with open(os.path.join(CONTENT, look + ".json"), encoding="utf8") as f:
        item = json.load(f)
    item.update({"id": f"kingdoms:{skin}", "display_name": name, "lore": [lore, "A skin: it changes the look and nothing else."],
                 "texture": f"kingdoms:item/{skin}", "worn_model": f"kingdoms:item/worn/{skin}"})
    with open(os.path.join(CONTENT, skin + ".json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(item, f, indent=2)
        f.write("\n")
    return skin


def preview(skin, out):
    """The race's own textures on the left, the skin's on the right, on grey."""
    rows = []
    for look, *_ in skin["looks"]:
        names = [look] + (["aurelia_banner_cloth"] if look == "aurelia_banner" else [])
        for n in names:
            rows.append(n)
    cell = 420
    sheet = Image.new("RGBA", (cell * 2 + 30, (cell + 10) * len(rows) + 10), (120, 124, 130, 255))
    for i, n in enumerate(rows):
        a = Image.open(os.path.join(WORN_TEX, n + ".png")).convert("RGBA")
        look = n if n != "aurelia_banner_cloth" else "aurelia_banner"
        cloth = n[len(look):]
        b = Image.open(os.path.join(WORN_TEX, f"{look}_{skin['suffix']}{cloth}.png")).convert("RGBA")
        for j, t in enumerate((a, b)):
            box = t.getbbox()
            t = t.crop(box)
            k = min(cell / t.width, cell / t.height)
            k = max(1, int(k)) if k >= 1 else k
            t = t.resize((max(1, int(t.width * k)), max(1, int(t.height * k))), Image.NEAREST)
            sheet.alpha_composite(t, (10 + j * (cell + 10), 10 + i * (cell + 10)))
    os.makedirs(out, exist_ok=True)
    sheet.convert("RGB").save(os.path.join(out, f"skin_{skin['suffix']}_preview.png"))


def main():
    for skin in SKINS:
        for look, name, lore, rules in skin["looks"]:
            print(skin["node"], build_look(look, name, lore, rules, skin["suffix"]))
        if len(sys.argv) > 1:
            preview(skin, sys.argv[1])


if __name__ == "__main__":
    main()
