package foundry.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

/**
 * A trimmed helmet keeps its trim while a race look sits on it (owner, 2026-11-19: "fix helmet trims"), for every helmet,
 * vanilla and Runesteel. The combined copy HeadVisual serves keeps the helmet's TRIM, the client gets it, and every
 * look on a helmet draws, picked by that trim, an overlay shell with vanilla's trim texture for the pattern in the
 * material's colours (darker on a helmet of the same metal), from textures the items atlas makes.
 */
public final class HelmetTrimGameTest {
    static final List<String> PATTERNS = List.of("bolt", "coast", "dune", "eye", "flow", "host", "raiser", "rib", "sentry",
            "shaper", "silence", "snout", "spire", "tide", "vex", "ward", "wayfinder", "wild");
    static final List<String> MATERIALS = List.of("quartz", "iron", "netherite", "redstone", "copper", "gold", "emerald",
            "diamond", "lapis", "amethyst", "resin");

    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    static Path assets() {
        return Path.of(System.getProperty("foundry.assets"));
    }

    @GameTest
    public void aTrimmedHelmetKeepsItsTrimUnderARaceLook(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var trim = new ArmorTrim(level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.GOLD),
                level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.COAST));
        for (var helmet : List.of(new ItemStack(Items.IRON_HELMET), new ItemStack(item("kingdoms:runesteel_helmet")))) {
            helmet.set(DataComponents.TRIM, trim);
            var visual = foundry.mc.HeadVisual.combine(helmet, new ItemStack(item("kingdoms:dwarf_beard")));
            helper.assertTrue(visual != null && trim.equals(visual.get(DataComponents.TRIM)),
                    "the combined copy of a trimmed " + helmet + " lost its trim: " + visual);
        }
        // every look on every real helmet: a composite of the look and an overlay picked by the trim, every overlay there
        Set<String> overlays = new HashSet<>();
        int defs = 0;
        try (var files = Files.list(assets().resolve("kingdoms").resolve("items"))) {
            for (Path file : (Iterable<Path>) files::iterator) {
                String name = file.getFileName().toString();
                if (!name.contains("_on_") || name.contains("safety_goggles")) continue;
                String helmet = name.substring(name.lastIndexOf("_on_") + 4, name.length() - 5);
                JsonObject model = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("model");
                helper.assertTrue(model.get("type").getAsString().equals("minecraft:composite"), name + " draws no trim");
                var select = model.getAsJsonArray("models").get(1).getAsJsonObject();
                helper.assertTrue(select.get("component").getAsString().equals("minecraft:trim")
                        && select.getAsJsonArray("cases").size() == PATTERNS.size() * MATERIALS.size(), name + " misses trims");
                for (var c : select.getAsJsonArray("cases")) {
                    var when = c.getAsJsonObject().getAsJsonObject("when");
                    String material = when.get("material").getAsString().substring("minecraft:".length());
                    String overlay = c.getAsJsonObject().getAsJsonObject("model").get("model").getAsString();
                    boolean darker = material.equals(helmet) && Set.of("iron", "gold", "diamond", "netherite", "copper").contains(material);
                    helper.assertTrue(overlay.endsWith("_" + material + (darker ? "_darker" : "")),
                            name + ": " + material + " is drawn as " + overlay);
                    overlays.add(overlay);
                }
                defs++;
            }
        }
        helper.assertTrue(defs >= 99, "only " + defs + " looks on helmets");
        for (String overlay : overlays) {
            var id = Identifier.parse(overlay);
            helper.assertTrue(Files.isRegularFile(assets().resolve(id.getNamespace()).resolve("models").resolve(id.getPath() + ".json")),
                    "missing overlay model " + overlay);
        }
        // the atlas makes every trim texture an overlay names
        var atlas = JsonParser.parseString(Files.readString(assets().resolve("minecraft/atlases/items.json"))).getAsJsonObject();
        JsonObject permutations = null;
        for (var s : atlas.getAsJsonArray("sources")) {
            if (s.getAsJsonObject().get("type").getAsString().equals("minecraft:paletted_permutations")) permutations = s.getAsJsonObject();
        }
        helper.assertTrue(permutations != null && permutations.getAsJsonArray("textures").size() == PATTERNS.size()
                && permutations.getAsJsonObject("permutations").size() == MATERIALS.size() + 5, "the items atlas does not make the trims");
        for (String overlay : overlays) {
            String suffix = overlay.substring(overlay.lastIndexOf('/') + 1);
            String pattern = PATTERNS.stream().filter(p -> suffix.startsWith(p + "_")).findFirst().orElse("?");
            helper.assertTrue(permutations.getAsJsonObject("permutations").has(suffix.substring(pattern.length() + 1)),
                    "the atlas has no colour for " + overlay);
        }
        helper.succeed();
    }
}
