package foundry.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Parses and validates {@code <namespace>/furniture/*.json}. Reports every problem with a fix. */
public final class FurnitureParser {
    private FurnitureParser() {}

    public record Result(FurnitureDef def, List<Problem> problems) {}

    /** A parsed definition paired with the file it came from. */
    public record Sourced(String source, FurnitureDef def) {}

    public static Result parse(String source, String json) {
        List<Problem> out = new ArrayList<>();
        JsonObject o;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                out.add(Problem.error(source, "file", "The file is not a JSON object.", "Wrap the definition in { } braces."));
                return new Result(null, out);
            }
            o = root.getAsJsonObject();
        } catch (RuntimeException e) {
            out.add(Problem.error(source, "file", "The file is not valid JSON: " + e.getMessage(),
                    "Check for a missing comma, quote or bracket."));
            return new Result(null, out);
        }
        int version = o.has("schema_version") ? number(o, "schema_version", 1, source, out) : 1;
        if (version != FurnitureDef.SCHEMA_VERSION) {
            out.add(Problem.error(source, "schema_version", "Unsupported schema version " + version + ".", "Use schema_version 1."));
        }
        Ident id = ident(o, "id", true, source, out);
        Ident placedBy = ident(o, "placed_by", true, source, out);
        Ident block = null;
        Ident item = null;
        if (!o.has("display") || !o.get("display").isJsonObject()) {
            out.add(Problem.error(source, "display", "Missing display.",
                    "Add \"display\": { \"block\": \"minecraft:crafting_table\" } or { \"item\": \"demo:glow_gem\" }."));
        } else {
            JsonObject d = o.getAsJsonObject("display");
            block = ident(d, "block", false, source, out);
            item = ident(d, "item", false, source, out);
            if ((block == null) == (item == null)) {
                out.add(Problem.error(source, "display", "display needs exactly one of block or item.",
                        "Keep \"block\" to draw a vanilla block, or \"item\" to draw an item."));
            }
        }
        double scale = decimal(o, "scale", 1.0, source, out);
        double offsetY = decimal(o, "offset_y", 0.0, source, out);
        double hardness = decimal(o, "hardness", 2.0, source, out);
        String material = null;
        if (o.has("material")) {
            material = o.get("material").isJsonPrimitive() ? o.get("material").getAsString() : "";
            if (!FurnitureDef.MATERIALS.contains(material)) {
                out.add(Problem.error(source, "material", "Unknown material \"" + material + "\".",
                        "Use one of " + FurnitureDef.MATERIALS + ", or remove it to mine like planks with any tool."));
            }
        }
        boolean solid = !o.has("solid") || o.get("solid").getAsBoolean();
        boolean requiresTool = o.has("requires_tool") && o.get("requires_tool").isJsonPrimitive() && o.get("requires_tool").getAsBoolean();
        if (requiresTool && material == null) {
            out.add(Problem.error(source, "requires_tool", "requires_tool needs a material, which names the tool.",
                    "Add \"material\": \"stone\" (a pickaxe) or \"wood\" (an axe)."));
        }
        double width = 1.0;
        double height = 1.0;
        if (o.has("interaction") && o.get("interaction").isJsonObject()) {
            JsonObject i = o.getAsJsonObject("interaction");
            width = decimal(i, "width", 1.0, source, out);
            height = decimal(i, "height", 1.0, source, out);
        }
        // what Bedrock players see in place of the display, which Geyser cannot draw
        Ident bedrockBlock = ident(o, "bedrock_block", false, source, out);
        // or a real textured block on a spare vanilla state, for both editions (Geyser maps the state)
        Ident blockModel = ident(o, "block_model", false, source, out);
        if (blockModel != null && bedrockBlock != null) {
            out.add(Problem.warning(source, "bedrock_block", "bedrock_block is not used with block_model.",
                    "Bedrock players see the block_model through Geyser's mapping; remove bedrock_block."));
        }
        Station station = null;
        if (o.has("station")) {
            if (!o.get("station").isJsonObject()) {
                out.add(Problem.error(source, "station", "station must be an object.",
                        "Use { \"on_place\": \"...\", \"on_break\": \"...\" } with commands the owning mod answers."));
            } else {
                JsonObject st = o.getAsJsonObject("station");
                String onPlace = text(st, "on_place", source, out), onBreak = text(st, "on_break", source, out);
                String onUse = text(st, "on_use", source, out), permission = text(st, "place_permission", source, out);
                if (permission.isEmpty()) permission = Station.DEFAULT_PERMISSION;
                if (!permission.equals(Station.ANYONE) && Ident.parse(permission) == null) {
                    out.add(Problem.error(source, "station.place_permission", "\"" + permission + "\" is not a permission node.",
                            "Use a node such as " + Station.DEFAULT_PERMISSION + ", or \"*\" to leave it to on_place."));
                }
                if (onPlace.isEmpty() && onUse.isEmpty()) {
                    out.add(Problem.error(source, "station", "A station needs on_place (to register it with its mod) or on_use.",
                            "Add the owning mod's command, such as \"on_place\": \"fortune admin machine add %x% %y% %z%\"."));
                }
                if (!onPlace.isEmpty() && onBreak.isEmpty()) {
                    out.add(Problem.warning(source, "station.on_break", "A station registered on place is never unregistered.",
                            "Add on_break with the mod's remove command, so a broken station stops answering."));
                }
                String swapFrom = text(st, "swap_from", source, out);
                String swapCheck = text(st, "swap_check", source, out), onSwap = text(st, "on_swap", source, out);
                if (!swapFrom.isEmpty() && Ident.parse(swapFrom) == null) {
                    out.add(Problem.error(source, "station.swap_from", "\"" + swapFrom + "\" is not a block id.",
                            "Name the vanilla block existing stations stand on, such as minecraft:lectern."));
                }
                if (swapFrom.isEmpty() && !(swapCheck.isEmpty() && onSwap.isEmpty())) {
                    out.add(Problem.warning(source, "station.swap_from", "swap_check and on_swap do nothing without swap_from.",
                            "Add swap_from, or remove them."));
                }
                String breaker = text(st, "break_permission", source, out);
                if (breaker.isEmpty()) breaker = Station.DEFAULT_PERMISSION;
                if (!breaker.equals(Station.ANYONE) && Ident.parse(breaker) == null) {
                    out.add(Problem.error(source, "station.break_permission", "\"" + breaker + "\" is not a permission node.",
                            "Use a node such as " + Station.DEFAULT_PERMISSION + ", or \"*\" to leave it to land protection."));
                }
                int expect = st.has("swap_check_expect") ? number(st, "swap_check_expect", 0, source, out) : Station.ANY_POSITIVE;
                station = new Station(onPlace, onBreak, onUse, permission, swapFrom, swapCheck, expect, onSwap, breaker);
            }
        }
        range(scale, 0.1, 4.0, "scale", source, out);
        range(offsetY, -2.0, 2.0, "offset_y", source, out);
        range(hardness, 0.0, 50.0, "hardness", source, out);
        range(width, 0.1, 4.0, "interaction.width", source, out);
        range(height, 0.1, 4.0, "interaction.height", source, out);
        if (out.stream().anyMatch(Problem::blocking)) return new Result(null, out);
        return new Result(new FurnitureDef(version, id, placedBy, block, item, scale, offsetY, solid, width, height, hardness,
                bedrockBlock, station, blockModel, material, requiresTool), out);
    }

    /**
     * Cross checks against the validated item set: ids unique across furniture, {@code placed_by} is a loaded item that
     * no other furniture uses, and the display ids are real. A definition with any blocking problem is dropped whole.
     */
    public static Map<Ident, FurnitureDef> validate(List<Sourced> parsed, Map<Ident, ItemDef> items,
            Predicate<Ident> blockExists, Predicate<Ident> itemExists, List<Problem> problems) {
        Map<Ident, FurnitureDef> out = new LinkedHashMap<>();
        Map<Ident, String> origin = new LinkedHashMap<>();
        Map<Ident, Ident> usedPlacers = new LinkedHashMap<>();
        for (Sourced s : parsed) {
            FurnitureDef d = s.def();
            String id = d.id().toString();
            int before = problems.size();
            if (origin.containsKey(d.id())) {
                problems.add(Problem.error(id, "id", "Another file already defines " + id + " (" + origin.get(d.id())
                        + "). This one is " + s.source() + ".", "Give one of them a different id."));
                continue;
            }
            origin.put(d.id(), s.source());
            if (!items.containsKey(d.placedBy())) {
                problems.add(Problem.error(id, "placed_by", d.placedBy() + " is not a loaded Foundry item.",
                        "Create that item first (see add-foundry-item); it is what players hold to place this."));
            } else if (usedPlacers.containsKey(d.placedBy())) {
                problems.add(Problem.error(id, "placed_by", d.placedBy() + " already places " + usedPlacers.get(d.placedBy()) + ".",
                        "Each placing item can place only one piece of furniture."));
            }
            if (d.block() != null && !blockExists.test(d.block())) {
                problems.add(Problem.error(id, "display.block", d.block() + " is not a Minecraft block.",
                        "Pick a real block such as minecraft:crafting_table."));
            }
            if (d.station() != null && d.station().swappable() && !blockExists.test(Ident.parse(d.station().swapFrom()))) {
                problems.add(Problem.error(id, "station.swap_from", d.station().swapFrom() + " is not a Minecraft block.",
                        "Name the vanilla block existing stations stand on, such as minecraft:lectern."));
            }
            if (d.bedrockBlock() != null && !blockExists.test(d.bedrockBlock())) {
                problems.add(Problem.error(id, "bedrock_block", d.bedrockBlock() + " is not a Minecraft block.",
                        "Pick a vanilla block Bedrock players will see, such as minecraft:lectern."));
            }
            if (d.item() != null && !itemExists.test(d.item()) && !items.containsKey(d.item())) {
                problems.add(Problem.error(id, "display.item", d.item() + " is not a Minecraft or Foundry item.",
                        "Pick a real item or one of your Foundry items."));
            }
            if (problems.subList(before, problems.size()).stream().noneMatch(Problem::blocking)) {
                out.put(d.id(), d);
                usedPlacers.put(d.placedBy(), d.id());
            }
        }
        return out;
    }

    private static void range(double v, double min, double max, String name, String src, List<Problem> out) {
        if (v < min || v > max) {
            out.add(Problem.error(src, name, name + " must be between " + min + " and " + max + ", not " + v + ".",
                    "Use a value in that range."));
        }
    }

    private static int number(JsonObject o, String key, int dflt, String src, List<Problem> out) {
        try {
            return o.get(key).getAsInt();
        } catch (RuntimeException e) {
            out.add(Problem.error(src, key, key + " must be a whole number.", "Use a number such as " + dflt + "."));
            return dflt;
        }
    }

    private static double decimal(JsonObject o, String key, double dflt, String src, List<Problem> out) {
        if (!o.has(key)) return dflt;
        try {
            return o.get(key).getAsDouble();
        } catch (RuntimeException e) {
            out.add(Problem.error(src, key, key + " must be a number.", "Use a number such as " + dflt + "."));
            return dflt;
        }
    }

    /** An optional text field, empty when absent. */
    private static String text(JsonObject o, String key, String src, List<Problem> out) {
        if (!o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString().strip();
        } catch (RuntimeException e) {
            out.add(Problem.error(src, key, key + " must be text.", "Put the command in quotes."));
            return "";
        }
    }

    private static Ident ident(JsonObject o, String key, boolean required, String src, List<Problem> out) {
        if (!o.has(key)) {
            if (required) {
                out.add(Problem.error(src, key, "Missing required field " + key + ".",
                        "Add " + key + " as a namespaced id such as demo:oak_table."));
            }
            return null;
        }
        String text;
        try {
            text = o.get(key).getAsString();
        } catch (RuntimeException e) {
            out.add(Problem.error(src, key, key + " must be text.", "Put the value in quotes."));
            return null;
        }
        Ident id = Ident.parse(text);
        if (id == null) {
            out.add(Problem.error(src, key, "\"" + text + "\" is not a valid identifier.",
                    "Use lowercase letters, digits and underscores in the form namespace:name."));
        }
        return id;
    }
}
