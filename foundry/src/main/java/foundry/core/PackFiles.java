package foundry.core;

import java.util.Map;
import java.util.TreeMap;

/**
 * The generated part of the resource pack, as text keyed by path under {@code assets/}. Pure and deterministic:
 * the same {@link ContentSet} always yields the same map in the same order, so pack hashes are stable.
 * Authored files (textures, hand-written models) are copied separately by the Minecraft layer.
 */
public final class PackFiles {
    private PackFiles() {}

    /** {@code demo:item/gem} to {@code demo/models/item/gem.json}. */
    public static String modelPath(Ident model) {
        return model.namespace() + "/models/" + model.path() + ".json";
    }

    /** {@code demo:item/gem} to {@code demo/textures/item/gem.png}. */
    public static String texturePath(Ident texture) {
        return texture.namespace() + "/textures/" + texture.path() + ".png";
    }

    /** The client item definition path for an item id: {@code demo:gem} to {@code demo/items/gem.json}. */
    public static String clientItemPath(Ident item) {
        return item.namespace() + "/items/" + item.path() + ".json";
    }

    /** True when the item needs a client item definition (it has its own model or texture). */
    public static boolean hasCustomLook(ItemDef def) {
        return def.model() != null || def.texture() != null;
    }

    /** Every display context except {@code none}: the 3D model shows wherever the item is drawn. */
    static final String[] CONTEXTS = {"gui", "ground", "fixed", "head", "on_shelf", "firstperson_righthand", "firstperson_lefthand",
            "thirdperson_righthand", "thirdperson_lefthand"};

    /** A client item definition that draws the 3D worn model in every context and the flat model only as the fallback. */
    public static String withWornModel(Ident flat, Ident worn) {
        StringBuilder when = new StringBuilder();
        for (String c : CONTEXTS) when.append(when.length() == 0 ? "" : ",").append('"').append(c).append('"');
        return "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:display_context\",\"cases\":[{\"when\":["
                + when + "],\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + worn
                + "\"}}],\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"" + flat + "\"}}}\n";
    }

    /**
     * The item tags enchantable items join (their enchantable "as" list), for the generated data pack: one file per tag,
     * {@code data/<ns>/tags/item/<path>.json}, adding to the tag (replace false), sorted so the files are stable.
     */
    public static Map<String, String> itemTags(ContentSet set) {
        Map<String, java.util.TreeSet<String>> members = new TreeMap<>();
        for (ItemDef def : set.items().values()) {
            for (String tag : def.enchantableAs()) members.computeIfAbsent(tag, t -> new java.util.TreeSet<>()).add(def.id().toString());
            // the repair item of gear of its own material, in the tag its armour material names
            if (def.gear() != null && def.gear().repair() != null) {
                members.computeIfAbsent(def.gear().repairTag().toString(), t -> new java.util.TreeSet<>()).add(def.gear().repair().toString());
            }
        }
        Map<String, String> out = new TreeMap<>();
        for (var e : members.entrySet()) {
            Ident tag = Ident.parse(e.getKey());
            StringBuilder values = new StringBuilder();
            for (String id : e.getValue()) values.append(values.length() == 0 ? "" : ",").append('"').append(id).append('"');
            out.put("data/" + tag.namespace() + "/tags/item/" + tag.path() + ".json", "{\"replace\":false,\"values\":[" + values + "]}\n");
        }
        return out;
    }

    /**
     * The block tags that make each furniture piece mine fast with its tool ({@link FurnitureDef#tool}), for the
     * generated data pack: {@code data/minecraft/tags/block/mineable/<tool>.json}, adding to the tag, sorted.
     */
    public static Map<String, String> mineableTags(ContentSet set) {
        Map<String, java.util.TreeSet<String>> members = new TreeMap<>();
        for (FurnitureDef def : set.furniture().values()) {
            if (def.tool() != null) members.computeIfAbsent(def.tool(), t -> new java.util.TreeSet<>()).add(def.id().toString());
        }
        Map<String, String> out = new TreeMap<>();
        for (var e : members.entrySet()) {
            StringBuilder values = new StringBuilder();
            for (String id : e.getValue()) values.append(values.length() == 0 ? "" : ",").append('"').append(id).append('"');
            out.put("data/minecraft/tags/block/mineable/" + e.getKey() + ".json", "{\"replace\":false,\"values\":[" + values + "]}\n");
        }
        return out;
    }

    public static Map<String, String> generate(ContentSet set) {
        Map<String, String> out = new TreeMap<>();
        for (ItemDef def : set.items().values()) {
            if (!hasCustomLook(def)) continue;
            Ident modelId = def.model();
            if (def.texture() != null) {
                // A flat generated model named after the item, so two items never share a generated file.
                modelId = new Ident(def.id().namespace(), "item/" + def.id().path());
                out.put(modelPath(modelId), "{\"parent\":\"minecraft:item/" + (def.handheld() ? "handheld" : "generated") + "\",\"textures\":{\"layer0\":\""
                        + def.texture() + "\"}}\n");
            }
            Ident threeD = def.wornModel() != null ? def.wornModel() : def.heldModel();
            String item = threeD == null
                    ? "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + modelId + "\"}}\n"
                    : withWornModel(modelId, threeD);
            String piece = trimPiece(def);
            if (piece != null && threeD == null) {
                // trimmable armour of its own (Runesteel, owner 2026-11-19): the icon shows the trim, as vanilla armour's does
                StringBuilder cases = new StringBuilder();
                for (String material : TRIM_MATERIALS) {
                    Ident trimmed = new Ident(modelId.namespace(), modelId.path() + "_" + material + "_trim");
                    out.put(modelPath(trimmed), "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\""
                            + def.texture() + "\",\"layer1\":\"minecraft:trims/items/" + piece + "_trim_" + material + "\"}}\n");
                    cases.append(cases.length() == 0 ? "" : ",").append("{\"when\":\"minecraft:").append(material)
                            .append("\",\"model\":{\"type\":\"minecraft:model\",\"model\":\"").append(trimmed).append("\"}}");
                }
                item = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:trim_material\",\"cases\":["
                        + cases + "],\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"" + modelId + "\"}}}\n";
            }
            if (SHIELD.equals(def.baseItem().toString())) {
                Ident raised = blockingModel(modelId);
                out.put(modelPath(raised), blockingModelJson(modelId));
                item = raisedWhenUsing(item, raised);
            }
            out.put(clientItemPath(def.id()), item);
        }
        return out;
    }

    static final String SHIELD = "minecraft:shield";

    /** Vanilla's trim materials (26.3, data/minecraft/trim_material), each with its own icon overlay texture. */
    public static final java.util.List<String> TRIM_MATERIALS = java.util.List.of("quartz", "iron", "netherite", "redstone",
            "copper", "gold", "emerald", "diamond", "lapis", "amethyst", "resin");

    /**
     * The armour piece ("helmet", "chestplate", "leggings" or "boots") a trimmable item with a flat icon of its own is, so
     * its icon gets the trim overlays; null for anything else. Trimmable means listed in minecraft:trimmable_armor.
     */
    public static String trimPiece(ItemDef def) {
        if (def.texture() == null || def.enchantableAs() == null || !def.enchantableAs().contains("minecraft:trimmable_armor")) return null;
        String base = def.baseItem().path();
        for (String piece : java.util.List.of("helmet", "chestplate", "leggings", "boots")) {
            if (base.endsWith("_" + piece)) return piece;
        }
        return null;
    }

    /**
     * Vanilla's shield_blocking hand poses (26.3). A custom shield model only has the lowered poses it gets from
     * minecraft:item/shield, so without these it never lifts when the player blocks.
     */
    static final String BLOCKING_DISPLAY = "{\"thirdperson_righthand\":{\"rotation\":[45,155,0],\"translation\":[-3.49,11,-2],\"scale\":[1,1,1]},"
            + "\"thirdperson_lefthand\":{\"rotation\":[45,155,0],\"translation\":[11.51,7,2.5],\"scale\":[1,1,1]},"
            + "\"firstperson_righthand\":{\"rotation\":[0,180,-5],\"translation\":[-15,3.25,-11],\"scale\":[1.25,1.25,1.25]},"
            + "\"firstperson_lefthand\":{\"rotation\":[0,180,-5],\"translation\":[5,5,-11],\"scale\":[1.25,1.25,1.25]}}";

    /** {@code kingdoms:item/held/stoneward} to {@code kingdoms:item/held/stoneward_blocking}. */
    public static Ident blockingModel(Ident model) {
        return new Ident(model.namespace(), model.path() + "_blocking");
    }

    /** The raised shield: the item's own model with the blocking hand poses on top. */
    static String blockingModelJson(Ident model) {
        return "{\"parent\":\"" + model + "\",\"display\":" + BLOCKING_DISPLAY + "}\n";
    }

    /** Wraps a client item definition so it draws the raised model while the item is in use (blocking). */
    static String raisedWhenUsing(String itemDefinition, Ident raised) {
        String inner = itemDefinition.substring("{\"model\":".length(), itemDefinition.length() - "}\n".length());
        return "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:using_item\",\"on_true\":{\"type\":\"minecraft:model\",\"model\":\""
                + raised + "\"},\"on_false\":" + inner + "}}\n";
    }
}
