"""The Kingdoms painting pack (owner, 2026-11-16: "Can we make custom minecraft painting packs using these sprites?",
"use this sheet, mixed, paintings (should also work for bedrock)", "Build the pack").

The art is the master session's, approved by the owner on a contact sheet, kept in tools/art/paintings: one PNG per
painting at 16 pixels per block (square, 2, 3 or 4 blocks), sizes.json (id, title, blocks, collection), and the scripts
that cut it (cut.py, fins.py, convert.py). Do not redraw it here.

This writes, into the jar's own resources (nothing to stage besides the jar):
  data/kingdoms/painting_variant/<id>.json             26.3 painting variants: asset_id, width, height, title
  data/minecraft/tags/painting_variant/placeable.json  adds them to the normal pool (replace false: vanilla stays)
  assets/kingdoms/textures/painting/<id>.png           the art; the vanilla paintings atlas takes every namespace
Bedrock cannot show new painting art; PaintingStandIns gives Bedrock players a vanilla painting of the same size.

It also repaints vanilla paintings with the Races of the Realm set (owner, 2026-11-16: "generate a new set of paintings
to replace the vanilla set", from the sheet in tools/art/realm, cut by realm_cut.py and brought to vanilla density by
realm_convert.py; map.json says which vanilla painting each one replaces and its new title):
  assets/minecraft/textures/painting/<vanilla id>.png  the new art over the vanilla texture
  data/minecraft/painting_variant/<vanilla id>.json    the same painting, new title, no author (Mojang art moved
                                                       to another place keeps its own title and author)
gen_bedrock.py puts the same art in the Bedrock pack, where vanilla paintings can be repainted.

Run from the foundry folder: python tools/gen_paintings.py
"""
import json
import os
import shutil

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ART = os.path.join(HERE, "art", "paintings")
RES = os.path.join(HERE, "..", "src", "main", "resources")
NS = "kingdoms"


def main():
    with open(os.path.join(ART, "sizes.json"), encoding="utf8") as f:
        sizes = json.load(f)
    variants = os.path.join(RES, "data", NS, "painting_variant")
    textures = os.path.join(RES, "assets", NS, "textures", "painting")
    for folder in (variants, textures):
        if os.path.isdir(folder):
            shutil.rmtree(folder)
        os.makedirs(folder)
    ids = []
    for pid, info in sizes.items():
        n = int(info["blocks"])
        src = os.path.join(ART, "out", pid + ".png")
        with Image.open(src) as img:
            if img.size != (16 * n, 16 * n):
                raise SystemExit(f"{pid}: {img.size} is not {n} blocks at 16 pixels a block")
        shutil.copyfile(src, os.path.join(textures, pid + ".png"))
        variant = {"asset_id": f"{NS}:{pid}", "width": n, "height": n,
                   "title": {"text": info["title"], "color": "yellow"}}
        with open(os.path.join(variants, pid + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(variant, f, indent=2, ensure_ascii=False)
            f.write("\n")
        ids.append(f"{NS}:{pid}")
    tags = os.path.join(RES, "data", "minecraft", "tags", "painting_variant")
    os.makedirs(tags, exist_ok=True)
    with open(os.path.join(tags, "placeable.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"replace": False, "values": ids}, f, indent=2)
        f.write("\n")
    print(f"wrote {len(ids)} paintings")
    realm()


REALM = os.path.join(HERE, "art", "realm")


def realm():
    with open(os.path.join(REALM, "map.json"), encoding="utf8") as f:
        slots = json.load(f)
    textures = os.path.join(RES, "assets", "minecraft", "textures", "painting")
    variants = os.path.join(RES, "data", "minecraft", "painting_variant")
    for folder in (textures, variants):
        if os.path.isdir(folder):
            shutil.rmtree(folder)
        os.makedirs(folder)
    for slot, info in slots.items():
        src = os.path.join(REALM, "out", slot + ".png")
        with Image.open(src) as img:
            if img.size != (16 * info["width"], 16 * info["height"]):
                raise SystemExit(f"{slot}: {img.size} is not {info['width']} by {info['height']} blocks")
        shutil.copyfile(src, os.path.join(textures, slot + ".png"))
        variant = {"asset_id": "minecraft:" + slot, "width": info["width"], "height": info["height"]}
        if info.get("vanilla"):
            # Mojang's own art moved to another place keeps that painting's title and author
            src = info["vanilla"]
            variant["title"] = {"translate": f"painting.minecraft.{src}.title", "color": "yellow"}
            variant["author"] = {"translate": f"painting.minecraft.{src}.author", "color": "gray"}
        else:
            variant["title"] = {"text": info["title"], "color": "yellow"}
        with open(os.path.join(variants, slot + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(variant, f, indent=2, ensure_ascii=False)
            f.write("\n")
    print(f"repainted {len(slots)} vanilla paintings")


if __name__ == "__main__":
    main()
