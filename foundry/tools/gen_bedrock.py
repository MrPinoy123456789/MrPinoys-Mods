"""Builds the Bedrock side of Foundry's textured items, for servers that run Geyser.

Run from the foundry folder: python tools/gen_bedrock.py. It reads every item in examples/content that has a
texture and writes, under examples/bedrock:
  custom_mappings/foundry.json   Geyser custom item mappings (format 2): Java item model to Bedrock item
  foundry_bedrock.mcpack         the Bedrock resource pack (manifest, item_texture.json, the PNGs)
Items with their own 3D model and no flat texture (the single tier arms) are mapped too when an icon for them sits at
bedrock/icons/<namespace>/<path>.png (drawn by gen_weapon_models.py); that folder is Bedrock's alone, so Java is unchanged.
It also maps SKINS: vanilla items another mod stamps with an item_model that Foundry's pack serves (the Charter
Currency coins), so Bedrock shows them too.
  custom_mappings/foundry_blocks.json  Geyser custom block mappings (format 1) for furniture drawn as real blocks
    (block_model): each overrides the spare vanilla states Polymer hands that piece (bedrock/block_states.json, which a
    gametest checks against the real allocation), with Bedrock geometry made from the Java block model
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
            # worn armour of its own look (Runesteel) is left to the base: a mapped Bedrock item has no worn look without
            # an attachable, so Bedrock shows it as the netherite piece it is built on, under its own name
            if item.get("gear", {}).get("asset") and item.get("base_item", "").rsplit("_", 1)[-1] in ("helmet", "chestplate", "leggings", "boots"):
                continue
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


def bedrock_geometry(identifier, model, size):
    """A Java block model (axis aligned cuboids, uv in 0 to 16 over a square texture of {@code size} pixels) as Bedrock
    block geometry: one bone, a cube per element. Bedrock's x runs the other way from Java's, so x is mirrored about the
    block's centre (as Blockbench converts); up and down uvs are read from the far corner, as Bedrock draws them. An
    element turned about one axis keeps its turn about its own origin; the x mirror turns rotations about y and z the
    other way (the same rule as gen_bedrock_looks.py, whose skins are live on Bedrock)."""
    scale = size / 16.0
    cubes = []
    for e in model["elements"]:
        f, t = e["from"], e["to"]
        uv = {}
        for face, fd in e["faces"].items():
            if fd.get("rotation"):
                raise ValueError(identifier + ": a rotated face uv cannot be converted yet")
            u1, v1, u2, v2 = (round(c * scale, 4) for c in fd["uv"])
            if face in ("up", "down"):
                uv[face] = {"uv": [u2, v2], "uv_size": [round(u1 - u2, 4), round(v1 - v2, 4)]}
            else:
                uv[face] = {"uv": [u1, v1], "uv_size": [round(u2 - u1, 4), round(v2 - v1, 4)]}
        cube = {"origin": [round(8 - t[0], 4), round(f[1], 4), round(f[2] - 8, 4)],
                "size": [round(t[0] - f[0], 4), round(t[1] - f[1], 4), round(t[2] - f[2], 4)], "uv": uv}
        r = e.get("rotation")
        if r and r.get("angle", 0):
            o = r["origin"]
            turn = [0, 0, 0]
            turn["xyz".index(r["axis"])] = r["angle"] * {"x": 1, "y": -1, "z": -1}[r["axis"]]
            cube["pivot"] = [round(8 - o[0], 4), round(o[1], 4), round(o[2] - 8, 4)]
            cube["rotation"] = turn
        cubes.append(cube)
    return {"format_version": "1.16.0", "minecraft:geometry": [{
        "description": {"identifier": identifier, "texture_width": size, "texture_height": size},
        "bones": [{"name": "root", "pivot": [0, 0, 0], "cubes": cubes}]}]}


def selftest_geometry():
    """One marked cube: where its origin, size and uvs must land."""
    geo = bedrock_geometry("geometry.t", {"elements": [{"from": [1, 2, 3], "to": [5, 7, 11], "faces": {
        "north": {"uv": [0, 0, 4, 5]}, "up": {"uv": [4, 0, 8, 8]}}}]}, 32)
    cube = geo["minecraft:geometry"][0]["bones"][0]["cubes"][0]
    assert cube["origin"] == [3, 2, -5] and cube["size"] == [4, 5, 8], cube
    assert cube["uv"]["north"] == {"uv": [0, 0], "uv_size": [8, 10]}, cube["uv"]["north"]
    assert cube["uv"]["up"] == {"uv": [16, 16], "uv_size": [-8, -16]}, cube["uv"]["up"]
    turned = bedrock_geometry("geometry.t", {"elements": [{"from": [7, 7, 5], "to": [9, 9, 15], "rotation": {
        "origin": [8, 8, 15], "axis": "x", "angle": 45}, "faces": {}}]}, 16)["minecraft:geometry"][0]["bones"][0]["cubes"][0]
    assert turned["pivot"] == [0, 8, 7] and turned["rotation"] == [45, 0, 0], turned


# Java y rotation of each facing's model (the model's front is its north face) and Bedrock's turn for the same facing:
# World fixtures registered in code, not furniture. The Pale Maze sigil (2026-11-16): a wall lever in creaking heart
# colours, one model per look (the jar's own assets), on spare open trapdoor states by look and facing
# (bedrock/block_states.json: {"unlit": {facing: state}, "lit": {...}}). Boxes are Bedrock units for the model pointing
# north; the facing's transformation turns them with the geometry. Collision is the base only, selection the whole lever.
FIXTURES = [
    {"id": "kingdoms:maze_sigil", "display_name": "Sigil",
     "looks": {"unlit": ("maze_sigil", 0), "lit": ("maze_sigil_lit", 15)},
     "collision_box": {"origin": [-3, 4, 5], "size": [6, 8, 3]},
     "selection_box": {"origin": [-3, 1, 0], "size": [6, 14, 8]}},
]
JAR_ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets")


# Java turns clockwise seen from above, Bedrock's rotation the other way.
FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}


def blocks():
    """Furniture drawn as a real block: (furniture definition, its one spare state, or its states by facing)."""
    path = os.path.join(OUT, "block_states.json")
    if not os.path.isfile(path):
        return []
    with open(path, encoding="utf8") as f:
        states = json.load(f)
    out = []
    root = os.path.join(BASE, "content")
    for ns in sorted(os.listdir(root)):
        folder = os.path.join(root, ns, "furniture")
        if not os.path.isdir(folder):
            continue
        for name in sorted(os.listdir(folder)):
            with open(os.path.join(folder, name), encoding="utf8") as f:
                d = json.load(f)
            if d.get("block_model"):
                if d["id"] not in states:
                    raise SystemExit(d["id"] + " has a block_model but no states in bedrock/block_states.json")
                out.append((d, states[d["id"]]))
    return out


REALM = os.path.join(HERE, "art", "realm")


def realm_paintings():
    """Bedrock repaints of vanilla paintings (the Races of the Realm set, 2026-11-16; see gen_paintings.py). Newer paintings
    have a file each; the classic ones share one sheet, textures/painting/kz.png, laid out like Java's (kz_layout.json,
    found by matching every Java painting against it), so the new art goes onto Mojang's sheet in those places and every
    other classic painting keeps its own. Each file gets a plain texture set so Vibrant Visuals keeps no old surface map."""
    from io import BytesIO
    from PIL import Image
    with open(os.path.join(REALM, "map.json"), encoding="utf8") as f:
        slots = json.load(f)
    with open(os.path.join(REALM, "kz_layout.json"), encoding="utf8") as f:
        layout = json.load(f)
    out = {}
    kz = Image.open(os.path.join(REALM, "bedrock_kz_vanilla.png")).convert("RGBA")
    def put(name, img):
        buf = BytesIO()
        img.save(buf, "PNG")
        out[f"textures/painting/{name}.png"] = buf.getvalue()
        out[f"textures/painting/{name}.texture_set.json"] = json.dumps(
            {"format_version": "1.16.100", "minecraft:texture_set": {"color": name}}, indent=2).encode("utf8")
    for slot in sorted(slots):
        art = Image.open(os.path.join(REALM, "out", slot + ".png")).convert("RGBA")
        if slot in layout:
            x, y, w, h = layout[slot][:4]
            if art.size != (w, h):
                raise SystemExit(f"{slot}: {art.size} does not fit its place on kz.png, {w} by {h}")
            kz.paste(art, (x, y))
        else:
            put(slot, art)
    put("kz", kz)
    return out


def creative_category(item):
    """Where Bedrock files the item: weapons and tools under equipment, furniture under construction, the rest items."""
    if item.get("handheld"):
        return "equipment"
    if item.get("furniture"):
        return "construction"
    return "items"


def components(item):
    """Geyser's item components: the stack size, and for something eaten or drunk (consume) the eat or drink and its food,
    so a Bedrock player can start eating it at all (the race crafts, 2026-11-20)."""
    out = {"minecraft:max_stack_size": int(item.get("stack_size", 64))}
    c = item.get("consume")
    if c:
        out["minecraft:consumable"] = {"consume_seconds": c.get("seconds", 1.6),
                                       "animation": "drink" if c.get("drink") else "eat"}
        if c.get("nutrition", 0) > 0 or c.get("always"):
            out["minecraft:food"] = {"nutrition": c.get("nutrition", 0), "saturation": c.get("saturation", 0),
                                     "can_always_eat": bool(c.get("always"))}
    return out


def main():
    mappings = {}
    pack_textures = {}
    files = {}
    for item in items():
        ident = item["id"]
        ns, path = ident.split(":")
        # built on the Book and Quill (the Message in a Bottle): Bedrock must see a real one to open its writing screen,
        # so it gets no custom item, only the plain book with the item's name
        if item.get("base_item") == "minecraft:writable_book":
            print("leaving", ident, "as a plain Book and Quill for Bedrock")
            continue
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
                # Geyser lets a Bedrock player put the item in the off hand slot only when this is true; an item whose
                # powers are main hand only (gear main_hand_only: the Rune Knuckles, the Axe of Dwarven Lords) stays out
                "allow_offhand": not item.get("gear", {}).get("main_hand_only", False),
                # Bedrock lists a recipe in its recipe book only when the result has a creative category (Geyser's
                # custom item docs); without one the item is left out of the creative inventory and the book.
                "creative_category": creative_category(item),
            },
            "components": components(item),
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

    # furniture drawn as real blocks: geometry and a terrain texture in the pack, and Geyser's block mapping
    selftest_geometry()
    block_mappings = {}
    terrain = {}
    # Furniture drawn as real blocks, each on spare vanilla states (bedrock/block_states.json). Geyser maps one custom
    # block per Java block, so every piece on note_block states shares one custom block, "foundry_station", and each
    # state carries its own look in state_overrides: a plain cube (the Bounty Board, Guild Board, 2026-11-11) just its
    # face all round on Bedrock's own full cube; a modelled piece (the Fortune machine) its geometry, turned per facing.
    for d, states in blocks():
        ns, path = d["id"].split(":")
        key = f"{ns}_{path}"
        mns, mpath = d["block_model"].split(":")
        with open(os.path.join(BASE, "assets", mns, "models", mpath + ".json"), encoding="utf8") as f:
            model = json.load(f)
        textures = model["textures"]
        tns, tpath = (textures.get("all") or textures.get("side") or textures["0"]).split(":")
        tex = os.path.join(BASE, "assets", tns, "textures", tpath + ".png")
        with open(tex, "rb") as f:
            files[f"textures/blocks/{key}.png"] = f.read()
        terrain[key] = {"textures": f"textures/blocks/{key}"}
        material = {"*": {"texture": key, "render_method": "opaque"}}
        if textures.get("end"):
            # a column: the face on the four sides, its own texture on the top and bottom
            ens, epath = textures["end"].split(":")
            with open(os.path.join(BASE, "assets", ens, "textures", epath + ".png"), "rb") as f:
                files[f"textures/blocks/{key}_top.png"] = f.read()
            terrain[key + "_top"] = {"textures": f"textures/blocks/{key}_top"}
            material["up"] = {"texture": key + "_top", "render_method": "opaque"}
            material["down"] = {"texture": key + "_top", "render_method": "opaque"}
        for face, part in (("up", "top"), ("down", "bottom")):
            # a cube_bottom_top (the Enchant Stripper, 2026-11-28): its own top and its own bottom
            if textures.get(part) and not textures.get("end"):
                pns, ppath = textures[part].split(":")
                with open(os.path.join(BASE, "assets", pns, "textures", ppath + ".png"), "rb") as f:
                    files[f"textures/blocks/{key}_{part}.png"] = f.read()
                terrain[f"{key}_{part}"] = {"textures": f"textures/blocks/{key}_{part}"}
                material[face] = {"texture": f"{key}_{part}", "render_method": "opaque"}
        name = d.get("display_name", path.replace("_", " ").title())
        # Bedrock's own break time for the piece, the same hardness the Java block has (2026-11-11: planks 2, iron 5)
        hardness = float(d.get("hardness", 2.0))
        if isinstance(states, str):
            looks = {states: {"display_name": name, "material_instances": material, "destructible_by_mining": hardness}}
        else:
            from PIL import Image
            size = Image.open(tex).width
            files[f"models/blocks/{key}.geo.json"] = json.dumps(bedrock_geometry("geometry." + key, model, size), indent=1).encode("utf8")
            looks = {}
            for facing, state in states.items():
                looks[state] = {"display_name": name, "geometry": "geometry." + key, "destructible_by_mining": hardness,
                                "material_instances": {"*": {"texture": key, "render_method": "alpha_test"}},
                                "transformation": {"rotation": [0, (360 - FACING_Y[facing]) % 360, 0]}}
        for state, look in looks.items():
            java_block, props = state.split("[", 1)
            entry = block_mappings.setdefault(java_block, {
                "name": "foundry_station", "display_name": "Station", "destructible_by_mining": hardness,
                "material_instances": {"*": {"texture": key, "render_method": "opaque"}},
                "only_override_states": True, "state_overrides": {}})
            entry["state_overrides"][props.rstrip("]")] = look

    states_path = os.path.join(OUT, "block_states.json")
    all_states = {}
    if os.path.isfile(states_path):
        with open(states_path, encoding="utf8") as f:
            all_states = json.load(f)
    for fx in FIXTURES:
        if fx["id"] not in all_states:
            raise SystemExit(fx["id"] + " has no states in bedrock/block_states.json")
        ns = fx["id"].split(":")[0]
        for look, (texture, light) in fx["looks"].items():
            key = f"{ns}_{texture}"
            with open(os.path.join(JAR_ASSETS, ns, "textures", "block", texture + ".png"), "rb") as f:
                files[f"textures/blocks/{key}.png"] = f.read()
            terrain[key] = {"textures": f"textures/blocks/{key}"}
            with open(os.path.join(JAR_ASSETS, ns, "models", "block", texture + ".json"), encoding="utf8") as f:
                model = json.load(f)
            files[f"models/blocks/{key}.geo.json"] = json.dumps(bedrock_geometry("geometry." + key, model, 16), indent=1).encode("utf8")
            for facing, state in all_states[fx["id"]][look].items():
                java_block, props = state.split("[", 1)
                # a fixture cannot be mined on Java; Bedrock is only told it takes a very long time
                override = {"display_name": fx["display_name"], "geometry": "geometry." + key,
                            "destructible_by_mining": 1000.0, "light_dampening": 0,
                            "collision_box": fx["collision_box"], "selection_box": fx["selection_box"],
                            "material_instances": {"*": {"texture": key, "render_method": "alpha_test", "ambient_occlusion": False}},
                            "transformation": {"rotation": [0, (360 - FACING_Y[facing]) % 360, 0]}}
                if light:
                    override["light_emission"] = light
                # Geyser maps one custom block per Java block, and its name must be unique
                entry = block_mappings.setdefault(java_block, {
                    "name": "foundry_" + java_block.split(":")[1], "display_name": fx["display_name"],
                    "destructible_by_mining": 1000.0, "light_dampening": 0,
                    "material_instances": {"*": {"texture": key, "render_method": "alpha_test"}},
                    "only_override_states": True, "state_overrides": {}})
                entry["state_overrides"][props.rstrip("]")] = override

    files.update(realm_paintings())
    # every yellow shulker box is the Treasure Shulk (tools/gen_treasure_shulk.py); Bedrock's shulker uses the same layout
    shulk = os.path.join(HERE, "..", "src", "main", "resources", "assets", "minecraft", "textures", "entity", "shulker",
                         "shulker_yellow.png")
    with open(shulk, "rb") as f:
        files["textures/entity/shulker/shulker_yellow.png"] = f.read()
    with open(os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(shulk))), "block", "yellow_shulker_box.png"), "rb") as f:
        files["textures/blocks/shulker_top_yellow.png"] = f.read()

    os.makedirs(os.path.join(OUT, "custom_mappings"), exist_ok=True)
    blocks_file = os.path.join(OUT, "custom_mappings", "foundry_blocks.json")
    if block_mappings:
        with open(blocks_file, "w", encoding="utf8", newline="\n") as f:
            json.dump({"format_version": 1, "blocks": block_mappings}, f, indent=2, ensure_ascii=False)
            f.write("\n")
    elif os.path.isfile(blocks_file):
        os.remove(blocks_file)
    with open(os.path.join(OUT, "custom_mappings", "foundry.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"format_version": 2, "items": mappings}, f, indent=2, ensure_ascii=False)
        f.write("\n")

    item_texture = {"resource_pack_name": PACK_NAME, "texture_name": "atlas.items", "texture_data": pack_textures}
    # A Bedrock client keeps a pack it has downloaded and only fetches it again when the version changes. The version
    # comes from the pack's own content, so adding or changing a texture changes it and players get the new icons.
    crc = zlib.crc32(json.dumps([item_texture, terrain], sort_keys=True).encode("utf8"))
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
        if terrain:
            z.writestr("textures/terrain_texture.json", json.dumps(
                {"resource_pack_name": PACK_NAME, "texture_name": "atlas.terrain", "texture_data": terrain}, indent=2))
        for name, data in sorted(files.items()):
            z.writestr(name, data)
    count = sum(len(v) for v in mappings.values())
    print(f"wrote {count} item mappings, {len(block_mappings)} block mappings and a pack with {len(files)} files to {OUT}")


if __name__ == "__main__":
    main()
