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

    /**
     * The shader fix (owner, 2026-11-20: "build the shader fix"): a Fae wearing a trimmed iron helmet is sent their own
     * helmet slot copy without the trim, so a client that draws the trim layer black shows the helmet untrimmed. The
     * copy keeps the look's model, the mark (a creative client cannot keep it), its name, lore and enchantments. Everyone
     * else is still served the trimmed copy, and the real helmet keeps its trim (trim bonuses read that one).
     */
    @GameTest(maxTicks = 80)
    @SuppressWarnings("removal")
    public void theWearerSeesTheirOwnLookedHelmetWithoutItsTrim(GameTestHelper helper) {
        var level = helper.getLevel();
        var wearer = helper.makeMockServerPlayerInLevel();
        wearer.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5));
        wearer.snapTo(at.x, at.y, at.z, 0f, 0f);
        TestPerms.grant(wearer, "race:faeloria");
        var trim = new ArmorTrim(level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.GOLD),
                level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.SILENCE));
        var helmet = new ItemStack(Items.IRON_HELMET);
        helmet.set(DataComponents.TRIM, trim);
        helmet.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Runic Helm"));
        helmet.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(
                List.of(net.minecraft.network.chat.Component.literal("Gold trim: a bonus line"))));
        helmet.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION), 4);
        wearer.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, helmet);
        helper.runAfterDelay(30, () -> {
            var served = foundry.mc.WornDisplays.headItemFor(wearer.getUUID());
            helper.assertTrue(served != null && trim.equals(served.get(DataComponents.TRIM))
                    && String.valueOf(served.get(DataComponents.ITEM_MODEL)).equals("kingdoms:antler_circlet_on_iron"),
                    "other players are not served the trimmed antlers on iron: " + served);
            helper.assertTrue(foundry.mc.WornDisplays.showsOwnHelmet(wearer.getUUID()), "the wearer is not shown their own head look");
            var own = foundry.mc.WornDisplays.ownHeadSentTo(wearer.getUUID());
            helper.assertTrue(own != null && !own.has(DataComponents.TRIM), "the wearer's own copy still carries the trim: " + own);
            helper.assertTrue(String.valueOf(own.get(DataComponents.ITEM_MODEL)).equals("kingdoms:antler_circlet_on_iron")
                    && foundry.mc.HeadVisual.isMarked(own), "the wearer's own copy lost its look or its mark: " + own);
            helper.assertTrue(java.util.Objects.equals(own.get(DataComponents.LORE), helmet.get(DataComponents.LORE))
                    && java.util.Objects.equals(own.get(DataComponents.CUSTOM_NAME), helmet.get(DataComponents.CUSTOM_NAME))
                    && java.util.Objects.equals(own.get(DataComponents.ENCHANTMENTS), helmet.get(DataComponents.ENCHANTMENTS)),
                    "the wearer's own copy lost its name, lore or enchantments: " + own);
            var real = wearer.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
            helper.assertTrue(trim.equals(real.get(DataComponents.TRIM)) && !foundry.mc.HeadVisual.isMarked(real),
                    "the real helmet changed: " + real);
            var plain = new ItemStack(Items.IRON_HELMET);
            helper.assertTrue(foundry.mc.WornDisplays.ownView(plain) == plain, "an untrimmed head item is copied for nothing");
            helper.succeed();
        });
    }
}
