"""Builds the Bedrock side of Foundry's textured items, for servers that run Geyser.

Run from the foundry folder: python tools/gen_bedrock.py. It reads every item in examples/content that has a
texture and writes, under examples/bedrock:
  custom_mappings/foundry.json   Geyser custom item mappings (format 2): Java item model to Bedrock item
  foundry_bedrock.mcpack         the Bedrock resource pack (manifest, item_texture.json, the PNGs)
Items with their own 3D model and no flat texture (the single tier arms) are mapped too when an icon for them sits at
bedrock/icons/<namespace>/<path>.png (drawn by gen_weapon_models.py); that folder is Bedrock's alone, so Java is unchanged.
It also maps SKINS: vanilla items another mod stamps with an item_model that Foundry's pack serves (the Charter
Currency coins), so Bedrock shows them too.
Copy the first into config/Geyser-Fabric/custom_mappings and the second into config/Geyser-Fabric/packs, set
enable-custom-content to true in Geyser's config.yml, and restart. Bedrock players then see the same icons, and a
handheld item is held like a tool. Re-run after adding or changing a textured item.
"""
import json
import os
import uuid
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.join(HERE, "..", "examples")
OUT = os.path.join(BASE, "bedrock")
PACK_NAME = "Foundry Items"
# Fixed ids so a rebuilt pack replaces the old one on a player's device instead of stacking; the version (below) follows the content.
PACK_UUID = "5b0e6d0e-2a0a-4c63-9f1d-6e0f0a7c1001"
MODULE_UUID = "5b0e6d0e-2a0a-4c63-9f1d-6e0f0a7c1002"


# Vanilla items shown with a model from Foundry's pack: another mod sets minecraft:item_model on the stack and keeps the
# vanilla item, so Geyser matches on that model. The texture is the 16 by 16 icon under examples/assets.
SKINS = [
    {"base_item": "minecraft:gold_nugget", "model": "chartercurrency:gold_sovereign", "display_name": "Gold Sovereign",
     "texture": "chartercurrency:item/gold_sovereign", "stack_size": 64},
    {"base_item": "minecraft:iron_nugget", "model": "chartercurrency:iron_crown", "display_name": "Iron Crown",
     "texture": "chartercurrency:item/iron_crown", "stack_size": 64},
    {"base_item": "minecraft:copper_nugget", "model": "chartercurrency:copper_mark", "display_name": "Copper Mark",
     "texture": "chartercurrency:item/copper_mark", "stack_size": 64},
]


def items():
    root = os.path.join(BASE, "content")
    for ns in sorted(os.listdir(root)):
        folder = os.path.join(root, ns, "items")
        if not os.path.isdir(folder):
            continue
        for name in sorted(os.listdir(folder)):
            if not name.endswith(".json"):
                continue
            with open(os.path.join(folder, name), encoding="utf8") as f:
                item = json.load(f)
            if item.get("texture") or os.path.isfile(bedrock_icon(item)):
                yield item


def bedrock_icon(item):
    """A Bedrock only icon for an item drawn in Java by its own model, which cannot also have a flat texture."""
    ns, path = item["id"].split(":")
    return os.path.join(OUT, "icons", ns, path + ".png")


def texture_file(item):
    if not item.get("texture"):
        return bedrock_icon(item)
    ns, path = item["texture"].split(":")
    return os.path.join(BASE, "assets", ns, "textures", path + ".png")


def creative_category(item):
    """Where Bedrock files the item: weapons and tools under equipment, furniture under construction, the rest items."""
    if item.get("handheld"):
        return "equipment"
    if item.get("furniture"):
        return "construction"
    return "items"


def main():
    mappings = {}
    pack_textures = {}
    files = {}
    for item in items():
        ident = item["id"]
        ns, path = ident.split(":")
        source = texture_file(item)
        if not os.path.isfile(source):
            print("skipping", ident, "(no texture file)")
            continue
        key = f"{ns}_{path}"
        with open(source, "rb") as f:
            files[f"textures/items/{key}.png"] = f.read()
        pack_textures[ident] = {"textures": [f"textures/items/{key}"]}
        mappings.setdefault(item["base_item"], []).append({
            "type": "definition",
            "model": ident,
            "bedrock_identifier": ident,
            "display_name": item["display_name"],
            "bedrock_options": {
                "icon": ident,
                "display_handheld": bool(item.get("handheld")),
                "allow_offhand": True,
                # Bedrock lists a recipe in its recipe book only when the result has a creative category (Geyser's
                # custom item docs); without one the item is left out of the creative inventory and the book.
                "creative_category": creative_category(item),
            },
            "components": {"minecraft:max_stack_size": int(item.get("stack_size", 64))},
        })
    for skin in SKINS:
        ident = skin["model"]
        ns, path = ident.split(":")
        key = f"{ns}_{path}"
        with open(texture_file(skin), "rb") as f:
            files[f"textures/items/{key}.png"] = f.read()
        pack_textures[ident] = {"textures": [f"textures/items/{key}"]}
        mappings.setdefault(skin["base_item"], []).append({
            "type": "definition",
            "model": ident,
            "bedrock_identifier": ident,
            "display_name": skin["display_name"],
            "bedrock_options": {"icon": ident, "display_handheld": False, "allow_offhand": True, "creative_category": "items"},
            "components": {"minecraft:max_stack_size": skin["stack_size"]},
        })

    os.makedirs(os.path.join(OUT, "custom_mappings"), exist_ok=True)
    with open(os.path.join(OUT, "custom_mappings", "foundry.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"format_version": 2, "items": mappings}, f, indent=2, ensure_ascii=False)
        f.write("\n")

    item_texture = {"resource_pack_name": PACK_NAME, "texture_name": "atlas.items", "texture_data": pack_textures}
    # A Bedrock client keeps a pack it has downloaded and only fetches it again when the version changes. The version
    # comes from the pack's own content, so adding or changing a texture changes it and players get the new icons.
    crc = zlib.crc32(json.dumps(item_texture, sort_keys=True).encode("utf8"))
    for name, data in sorted(files.items()):
        crc = zlib.crc32(name.encode("utf8") + data, crc)
    version = [1, (crc >> 16) & 0xFFFF, crc & 0xFFFF]
    manifest = {
        "format_version": 2,
        "header": {"name": PACK_NAME, "description": "Textures for Foundry items", "uuid": PACK_UUID,
                   "version": version, "min_engine_version": [1, 21, 0]},
        "modules": [{"type": "resources", "uuid": MODULE_UUID, "version": version}],
    }
    pack = os.path.join(OUT, "foundry_bedrock.mcpack")
    with zipfile.ZipFile(pack, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("manifest.json", json.dumps(manifest, indent=2))
        z.writestr("textures/item_texture.json", json.dumps(item_texture, indent=2))
        for name, data in sorted(files.items()):
            z.writestr(name, data)
    count = sum(len(v) for v in mappings.values())
    print(f"wrote {count} item mappings and a pack with {len(files)} textures to {OUT}")


if __name__ == "__main__":
    main()
