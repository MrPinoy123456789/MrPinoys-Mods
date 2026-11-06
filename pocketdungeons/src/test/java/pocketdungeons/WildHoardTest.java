package pocketdungeons;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

/**
 * The Hoard is started, not finished (decision 2026-11-06): this keeps its one rule honest against the loot tables, so
 * the box cannot drift from what the war tier pays, and pins that nothing calls it yet.
 */
public class WildHoardTest {

    private static final Path ROOT = Path.of("src/main/resources/data/pocketdungeons/loot_table");
    private static final Set<String> BARREL = Set.of("minecraft:gold_ingot", "minecraft:golden_apple",
            "minecraft:iron_ingot", "minecraft:emerald", "minecraft:nether_wart", "minecraft:trial_key");

    public static void main(String[] args) throws Exception {
        for (int tier = 3; tier <= 4; tier++) {
            Set<String> items = new TreeSet<>();
            collect(JsonParser.parseString(Files.readString(
                    ROOT.resolve(LootTables.tierTable(tier, false) + WildLoot.SUFFIX + ".json"))), items);
            for (String item : items) {
                check(WildHoard.carried(item) != BARREL.contains(item),
                        item + " must ride in exactly one of the box and the barrel");
            }
        }
        try (var sources = Files.list(Path.of("src/main/java/pocketdungeons"))) {
            for (Path file : sources.filter(Files::isRegularFile).toList()) {
                check(file.endsWith("WildHoard.java") || !Files.readString(file).contains("WildHoard."),
                        file + " calls the Hoard, which is not finished; update this test when it is wired in");
            }
        }
        System.out.println("WildHoardTest passed");
    }

    private static void collect(JsonElement element, Set<String> items) {
        if (element.isJsonArray()) {
            for (JsonElement e : (JsonArray) element) {
                collect(e, items);
            }
        } else if (element.isJsonObject()) {
            JsonObject o = element.getAsJsonObject();
            if (o.has("type") && "minecraft:item".equals(o.get("type").getAsString()) && o.has("name")) {
                items.add(o.get("name").getAsString());
            }
            for (String key : o.keySet()) {
                collect(o.get(key), items);
            }
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
