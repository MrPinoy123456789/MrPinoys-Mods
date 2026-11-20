package foundry.gametest;

import foundry.mc.RecipeUnlocks;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Runesteel (owner, 2026-11-17: "build it as recommended", docs/2026-11-17-dwarf-alloy-plan.md): netherite's armour and
 * toughness with more knockback resistance and a slower step, not fireproof; a sword and axe that hit harder and swing
 * slower; every recipe for Dwarves only, by the book, by hand and in a crafter; anyone wears and wields it.
 */
public final class RunesteelGameTest {
    private static final List<String> PIECES = List.of("helmet", "chestplate", "leggings", "boots");

    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String... races) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        for (String race : races) TestPerms.grant(p, race);
        return p;
    }

    private static EquipmentSlot slot(String piece) {
        return switch (piece) {
            case "helmet" -> EquipmentSlot.HEAD;
            case "chestplate" -> EquipmentSlot.CHEST;
            case "leggings" -> EquipmentSlot.LEGS;
            default -> EquipmentSlot.FEET;
        };
    }

    /** A full set: netherite's 20 armour and 12 toughness, 0.6 knockback resistance (netherite 0.4), 8% slower. */
    @GameTest(maxTicks = 20)
    public void aFullSetMatchesNetheriteButHoldsAndSlows(GameTestHelper helper) {
        var rune = player(helper, 1.5, 1.5);
        var nether = player(helper, 3.5, 1.5);
        double base = rune.getAttributeValue(Attributes.MOVEMENT_SPEED);
        for (String piece : PIECES) {
            rune.setItemSlot(slot(piece), new ItemStack(item("kingdoms:runesteel_" + piece)));
            nether.setItemSlot(slot(piece), new ItemStack(item("minecraft:netherite_" + piece)));
        }
        RaceArmsGameTest.ready(rune);
        RaceArmsGameTest.ready(nether);
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(Math.abs(rune.getAttributeValue(Attributes.ARMOR) - 20) < 1e-6, "armour " + rune.getAttributeValue(Attributes.ARMOR));
            helper.assertTrue(Math.abs(rune.getAttributeValue(Attributes.ARMOR) - nether.getAttributeValue(Attributes.ARMOR)) < 1e-6,
                    "armour matches netherite");
            helper.assertTrue(Math.abs(rune.getAttributeValue(Attributes.ARMOR_TOUGHNESS) - 12) < 1e-6,
                    "toughness " + rune.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            helper.assertTrue(Math.abs(rune.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) - 0.6) < 1e-6,
                    "knockback resistance " + rune.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
            helper.assertTrue(Math.abs(nether.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) - 0.4) < 1e-6, "netherite's is 0.4");
            double slow = rune.getAttributeValue(Attributes.MOVEMENT_SPEED) / base;
            helper.assertTrue(Math.abs(slow - 0.92) < 1e-6, "a full set is 8% slower, got " + slow);
            helper.assertTrue(Math.abs(nether.getAttributeValue(Attributes.MOVEMENT_SPEED) / base - 1) < 1e-6, "netherite is not slower");
            helper.succeed();
        });
    }

    /** Every piece is worn with the Runesteel look, mends with the ingot, and burns where netherite would not. */
    @GameTest(maxTicks = 20)
    public void itIsWornAsRunesteelMendsWithTheIngotAndBurns(GameTestHelper helper) {
        var ingot = new ItemStack(item("kingdoms:runesteel_ingot"));
        for (String piece : PIECES) {
            var stack = new ItemStack(item("kingdoms:runesteel_" + piece));
            var eq = stack.get(DataComponents.EQUIPPABLE);
            helper.assertTrue(eq != null && eq.slot() == slot(piece)
                    && eq.assetId().map(k -> k.identifier().toString().equals("kingdoms:runesteel")).orElse(false),
                    piece + " is not worn as kingdoms:runesteel: " + eq);
            helper.assertTrue(stack.isValidRepairItem(ingot), piece + " does not mend with a Runesteel Ingot");
            helper.assertFalse(stack.has(DataComponents.DAMAGE_RESISTANT), piece + " is fireproof");
            helper.assertTrue(stack.is(net.minecraft.tags.ItemTags.TRIMMABLE_ARMOR), piece + " takes no trim");
        }
        for (String weapon : List.of("sword", "axe")) {
            var stack = new ItemStack(item("kingdoms:runesteel_" + weapon));
            helper.assertTrue(stack.isValidRepairItem(ingot), weapon + " does not mend with a Runesteel Ingot");
            helper.assertFalse(stack.has(DataComponents.DAMAGE_RESISTANT), weapon + " is fireproof");
        }
        helper.assertTrue(new ItemStack(Items.NETHERITE_AXE).has(DataComponents.DAMAGE_RESISTANT), "netherite stays fireproof");
        helper.assertTrue(new ItemStack(item("kingdoms:guardbreaker")).has(DataComponents.DAMAGE_RESISTANT),
                "the Guardbreaker stays fireproof");
        helper.succeed();
    }

    /**
     * Live, 2026-11-19: a Fabric API client was kicked two seconds after each join, failing to decode set_equipment for a
     * player in Runesteel. Runesteel's REPAIRABLE names Foundry's own tag (foundry:repairs/kingdoms/runesteel_ingot),
     * which the client does not hold. No item a client is sent may name it: not the Runesteel pieces, not armoured wings
     * made from a Runesteel chestplate (a plain elytra); the server's own items still mend with the ingot.
     */
    @GameTest(maxTicks = 20)
    public void noClientIsSentFoundrysRepairTag(GameTestHelper helper) {
        var p = player(helper, 1.5, 1.5, "race:azrak");
        java.util.function.Function<ItemStack, ItemStack> toClient = stack -> net.fabricmc.fabric.api.networking.v1.context.PacketContext
                .supplyWithContext(p.connection, () -> eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,
                        net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), p.registryAccess()));
        var ingot = new ItemStack(item("kingdoms:runesteel_ingot"));
        var stacks = new java.util.ArrayList<ItemStack>();
        for (String piece : List.of("helmet", "chestplate", "leggings", "boots", "sword", "axe")) {
            stacks.add(new ItemStack(item("kingdoms:runesteel_" + piece)));
        }
        var wings = foundry.mc.WingArmour.armoured(helper.getLevel().registryAccess(), new ItemStack(item("kingdoms:runesteel_chestplate")));
        helper.assertTrue(wings.is(Items.ELYTRA) && foundry.mc.ClientSafeStacks.serverOnlyRepair(wings),
                "armoured wings from a Runesteel chestplate no longer carry its repair tag, so this test checks nothing: " + wings);
        stacks.add(wings);
        for (ItemStack stack : stacks) {
            helper.assertTrue(foundry.mc.ClientSafeStacks.serverOnlyRepair(stack) && stack.isValidRepairItem(ingot),
                    stack + " does not mend with the ingot on the server");
            var sent = toClient.apply(stack);
            var repairable = sent.get(DataComponents.REPAIRABLE);
            helper.assertTrue(repairable == null || repairable.items().unwrapKey().map(t -> !t.location().getNamespace().equals("foundry")).orElse(true),
                    stack + " is sent to the client naming Foundry's repair tag: " + repairable);
        }
        var sentWings = toClient.apply(wings);
        helper.assertTrue(sentWings.has(DataComponents.GLIDER) && sentWings.has(DataComponents.EQUIPPABLE),
                "the wings sent to the client lost their glider or their worn slot: " + sentWings);
        var plainElytra = toClient.apply(new ItemStack(Items.ELYTRA));
        helper.assertTrue(plainElytra.has(DataComponents.REPAIRABLE), "a plain elytra lost its vanilla repair (phantom membrane)");
        helper.succeed();
    }

    /**
     * Every vanilla trim goes on Runesteel at the smithing table (owner, 2026-11-19: "add all th armour trims to the dwarven
     * runesteel armour"), for each piece; the trimmed piece carries the TRIM component Pocket Dungeons' trim bonuses read
     * from any worn armour; and the generated icon picks a trimmed model for every material.
     */
    @GameTest(maxTicks = 20)
    public void everyTrimGoesOnRunesteel(GameTestHelper helper) {
        var level = helper.getLevel();
        var materials = List.of(Items.QUARTZ, Items.IRON_INGOT, Items.NETHERITE_INGOT, Items.REDSTONE, Items.COPPER_INGOT,
                Items.GOLD_INGOT, Items.EMERALD, Items.DIAMOND, Items.LAPIS_LAZULI, Items.AMETHYST_SHARD, Items.RESIN_BRICK);
        var templates = List.of(Items.COAST_ARMOR_TRIM_SMITHING_TEMPLATE, Items.SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE,
                Items.SILENCE_ARMOR_TRIM_SMITHING_TEMPLATE, Items.FLOW_ARMOR_TRIM_SMITHING_TEMPLATE);
        int i = 0;
        for (String piece : List.of("helmet", "chestplate", "leggings", "boots")) {
            for (var material : materials) {
                var template = templates.get(i++ % templates.size());
                var input = new net.minecraft.world.item.crafting.SmithingRecipeInput(new ItemStack(template),
                        new ItemStack(item("kingdoms:runesteel_" + piece)), new ItemStack(material));
                var recipe = level.recipeAccess().getRecipeFor(RecipeType.SMITHING, input, level);
                helper.assertTrue(recipe.isPresent(), "no smithing trim for Runesteel " + piece + " with " + material);
                var made = recipe.get().value().assemble(input);
                var trim = made.get(DataComponents.TRIM);
                helper.assertTrue(made.is(item("kingdoms:runesteel_" + piece)) && trim != null,
                        "Runesteel " + piece + " with " + material + " came out " + made);
            }
        }
        var generated = foundry.core.PackFiles.generate(foundry.mc.FoundryMod.loaded());
        for (String piece : List.of("helmet", "chestplate", "leggings", "boots")) {
            String def = generated.get("kingdoms/items/runesteel_" + piece + ".json");
            helper.assertTrue(def != null && def.contains("minecraft:trim_material") && def.contains("runesteel_" + piece + "_resin_trim"),
                    "the Runesteel " + piece + " icon has no trims: " + def);
        }
        helper.succeed();
    }

    private static CraftingInput grid(ItemStack... stacks) {
        return CraftingInput.of(3, 3, java.util.Arrays.asList(java.util.stream.Stream.concat(java.util.Arrays.stream(stacks),
                java.util.stream.Stream.generate(() -> ItemStack.EMPTY)).limit(9).toArray(ItemStack[]::new)));
    }

    private static CraftingInput ingotGrid() {
        return grid(new ItemStack(Items.NETHERITE_SCRAP), new ItemStack(Items.NETHERITE_SCRAP), new ItemStack(Items.NETHERITE_SCRAP),
                new ItemStack(Items.NETHERITE_SCRAP), new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.GOLD_INGOT),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT), new ItemStack(item("minecraft:copper_block")));
    }

    /** Laid out by hand, the ingot crafts for a Dwarf and for nobody else; a crafter never makes it; plain recipes are untouched. */
    @GameTest(maxTicks = 20)
    public void onlyADwarfCraftsItAndNeverACrafter(GameTestHelper helper) {
        var dwarf = player(helper, 1.5, 1.5, "race:azrak");
        var human = player(helper, 3.5, 1.5, "race:aurelia");
        var level = helper.getLevel();
        var input = ingotGrid();
        var holder = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null);
        helper.assertTrue(holder != null && holder.id().identifier().toString().equals("kingdoms:runesteel_ingot"),
                "the ingot recipe matches: " + holder);
        var made = holder.value().assemble(input);
        helper.assertTrue(made.is(item("kingdoms:runesteel_ingot")), "it makes a Runesteel Ingot");
        helper.assertTrue(RecipeUnlocks.allowed(made.copy(), dwarf, input).is(item("kingdoms:runesteel_ingot")), "a Dwarf crafts it");
        helper.assertTrue(RecipeUnlocks.allowed(made.copy(), human, input).isEmpty(), "a Human crafted it by hand");
        helper.assertTrue(CrafterBlock.getPotentialResults(level, input).isEmpty(), "a crafter made Runesteel");
        var planks = grid(new ItemStack(Items.OAK_LOG));
        helper.assertTrue(CrafterBlock.getPotentialResults(level, planks).isPresent(), "a crafter no longer makes planks");
        var plain = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, planks, level).orElseThrow().value().assemble(planks);
        helper.assertFalse(RecipeUnlocks.allowed(plain, human, planks).isEmpty(), "planks are kept from a Human");
        helper.succeed();
    }

    /**
     * The War Drum stays open to craft (owner, 2026-11-18): its unlock_permission (kingdoms:war_drum) only fills a
     * holder's book, so a player without it crafts a drum by hand and a crafter makes one. Race recipes stay locked.
     */
    @GameTest(maxTicks = 20)
    public void theWarDrumStaysOpenToCraft(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        var level = helper.getLevel();
        var input = grid(new ItemStack(item("minecraft:goat_horn")), new ItemStack(item("minecraft:white_banner")), new ItemStack(Items.LEATHER));
        var holder = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null);
        helper.assertTrue(holder != null && holder.id().identifier().toString().equals("kingdoms:war_drum"), "the drum recipe matches: " + holder);
        var drum = holder.value().assemble(input);
        helper.assertTrue(RecipeUnlocks.allowed(drum, human, input).is(item("kingdoms:war_drum")), "a player without the node got no drum");
        helper.assertTrue(CrafterBlock.getPotentialResults(level, input).isPresent(), "a crafter no longer makes a drum");
        helper.assertTrue(RecipeUnlocks.lockFor(Identifier.parse("kingdoms:war_drum")) == null, "the drum is locked");
        helper.assertValueEqual(RecipeUnlocks.lockFor(Identifier.parse("kingdoms:runesteel_ingot")), "race:azrak", "the ingot lock");
        helper.assertValueEqual(RecipeUnlocks.lockFor(Identifier.parse("kingdoms:azrak_pick_1")), "race:azrak", "the war pick starter lock");
        var ingot = ingotGrid();
        var made = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, ingot, level).orElseThrow().value().assemble(ingot);
        helper.assertTrue(RecipeUnlocks.allowed(made, human, ingot).isEmpty(), "a Human crafted Runesteel by hand");
        helper.succeed();
    }

    /**
     * Race looks on a Runesteel helmet (owner, 2026-11-18: "add Runesteel helmet looks"): each of the eleven looks sits on
     * the helmet as "<look>_on_runesteel", the helmet keeps its enchantment glint, and a head item that is not a helmet
     * still gives nothing to combine.
     */
    @GameTest(maxTicks = 20)
    public void raceLooksSitOnARunesteelHelmet(GameTestHelper helper) {
        var helmet = new ItemStack(item("kingdoms:runesteel_helmet"));
        var protection = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
        helmet.enchant(protection, 2);
        for (String look : List.of("antler_circlet", "antler_circlet_autumn", "bombadil_cap", "dwarf_beard", "dwarf_beard_frost",
                "goblin_ears", "goblin_ears_redcap", "merfolk_fins", "merfolk_fins_dusk", "sheldorian_hat", "sheldorian_hat_harvest")) {
            var shown = foundry.mc.HeadVisual.combine(helmet, new ItemStack(item("kingdoms:" + look)));
            helper.assertTrue(shown != null && String.valueOf(shown.get(DataComponents.ITEM_MODEL)).equals("kingdoms:" + look + "_on_runesteel"),
                    look + " does not sit on the Runesteel helmet: " + (shown == null ? null : shown.get(DataComponents.ITEM_MODEL)));
            helper.assertTrue(shown.hasFoil() && foundry.mc.HeadVisual.isMarked(shown) && !shown.has(DataComponents.EQUIPPABLE),
                    look + " on the helmet lost its glint, its mark, or kept the worn asset");
        }
        helper.assertTrue(foundry.mc.HeadVisual.combine(new ItemStack(Items.CARVED_PUMPKIN), new ItemStack(item("kingdoms:dwarf_beard"))) == null,
                "a pumpkin combined with a look");
        helper.assertTrue(foundry.mc.HeadVisual.combine(new ItemStack(item("kingdoms:runesteel_chestplate")), new ItemStack(item("kingdoms:dwarf_beard"))) == null,
                "a chestplate combined with a head look");
        helper.succeed();
    }

    /**
     * What the client is really sent for a race look on a Runesteel helmet (owner, 2026-11-18: "it wears properly
     * originally but then turns into the icon floating over my head"): the combined model and no worn asset, so it is drawn
     * as the helmet with the look on it. The Runesteel helmet is a Polymer item, so Polymer used to swap the model back
     * for the helmet's own icon. A plain Runesteel helmet is still sent with its icon and its worn look.
     */
    @GameTest(maxTicks = 20)
    public void aLookOnARunesteelHelmetReachesTheClientAsTheCombinedModel(GameTestHelper helper) {
        var p = player(helper, 1.5, 1.5, "race:azrak");
        var helmet = new ItemStack(item("kingdoms:runesteel_helmet"));
        var visual = foundry.mc.HeadVisual.combine(helmet, new ItemStack(item("kingdoms:dwarf_beard")));
        helper.assertTrue(visual != null, "no combined copy for the beard on a Runesteel helmet");
        java.util.function.Function<ItemStack, ItemStack> toClient = stack -> net.fabricmc.fabric.api.networking.v1.context.PacketContext
                .supplyWithContext(p.connection, () -> eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack,
                        net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), p.registryAccess()));
        var sent = toClient.apply(visual);
        helper.assertTrue(String.valueOf(sent.get(DataComponents.ITEM_MODEL)).equals("kingdoms:dwarf_beard_on_runesteel"),
                "the client is sent the model " + sent.get(DataComponents.ITEM_MODEL) + ", not the beard on the helmet");
        helper.assertFalse(sent.has(DataComponents.EQUIPPABLE), "the combined copy is still worn as armour on the client");
        var plain = toClient.apply(helmet);
        helper.assertTrue(String.valueOf(plain.get(DataComponents.ITEM_MODEL)).equals("kingdoms:runesteel_helmet"),
                "a plain Runesteel helmet lost its own model: " + plain.get(DataComponents.ITEM_MODEL));
        var eq = plain.get(DataComponents.EQUIPPABLE);
        helper.assertTrue(eq != null && eq.assetId().map(k -> k.identifier().toString().equals("kingdoms:runesteel")).orElse(false),
                "a plain Runesteel helmet is not worn as Runesteel on the client: " + eq);
        helper.succeed();
    }

    /** The Axe of Dwarven Lords' beard on a non Dwarf wearing a Runesteel helmet sits on the helmet. */
    @GameTest(maxTicks = 20)
    public void theLordsBeardSitsOnARunesteelHelmet(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemSlot(EquipmentSlot.HEAD, new ItemStack(item("kingdoms:runesteel_helmet")));
        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:axe_of_dwarven_lords")));
        foundry.mc.WornDisplays.refresh(human);
        helper.assertTrue(foundry.mc.WornDisplays.itemsShownFor(human.getUUID()).contains("kingdoms:dwarf_beard"), "no beard");
        var head = foundry.mc.WornDisplays.headItemFor(human.getUUID());
        helper.assertTrue(head != null && String.valueOf(head.get(DataComponents.ITEM_MODEL)).equals("kingdoms:dwarf_beard_on_runesteel"),
                "the beard is not drawn on the Runesteel helmet: " + (head == null ? null : head.get(DataComponents.ITEM_MODEL)));
        helper.succeed();
    }

    /** A Dwarf's recipe book gets every Runesteel recipe; anyone else's gets none. */
    @GameTest(maxTicks = 20)
    public void theRecipeBookIsForDwarves(GameTestHelper helper) {
        var dwarf = player(helper, 1.5, 1.5, "race:azrak");
        var human = player(helper, 3.5, 1.5, "race:aurelia");
        RecipeUnlocks.check(dwarf);
        RecipeUnlocks.check(human);
        for (String r : List.of("runesteel_ingot", "runesteel_helmet", "runesteel_chestplate", "runesteel_leggings",
                "runesteel_boots", "runesteel_sword", "runesteel_axe")) {
            var key = ResourceKey.create(Registries.RECIPE, Identifier.parse("kingdoms:" + r));
            helper.assertTrue(dwarf.getRecipeBook().contains(key), "a Dwarf lacks " + r);
            helper.assertFalse(human.getRecipeBook().contains(key), "a Human has " + r);
        }
        helper.succeed();
    }

    /** A diamond chestplate and an ingot make a Runesteel one that keeps its enchantments, trim and wear. */
    @GameTest(maxTicks = 20)
    public void anUpgradeKeepsEnchantsTrimAndWear(GameTestHelper helper) {
        var level = helper.getLevel();
        var diamond = new ItemStack(Items.DIAMOND_CHESTPLATE);
        var protection = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
        diamond.enchant(protection, 3);
        var trimMaterial = level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL)
                .getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD);
        var trimPattern = level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN)
                .getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.COAST);
        diamond.set(DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(trimMaterial, trimPattern));
        diamond.setDamageValue(100);
        var input = grid(diamond, new ItemStack(item("kingdoms:runesteel_ingot")));
        var holder = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
        var made = holder.value().assemble(input);
        helper.assertTrue(made.is(item("kingdoms:runesteel_chestplate")), "it makes a Runesteel Chestplate: " + made);
        helper.assertValueEqual(made.getEnchantments().getLevel(protection), 3, "Protection III stays");
        var trim = made.get(DataComponents.TRIM);
        helper.assertTrue(trim != null && trim.material().is(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD), "the trim stays");
        helper.assertValueEqual(made.getDamageValue(), 100, "the wear stays");
        helper.succeed();
    }

    private static net.minecraft.world.entity.Mob still(GameTestHelper helper, net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> type,
                                                       double x, double z) {
        var m = (net.minecraft.world.entity.Mob) helper.spawn(type, new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    /** One blow of the held weapon, begun with the swing meter at {@code scale} (1 is full). */
    private static void blow(ServerPlayer p, net.minecraft.world.entity.LivingEntity target, float scale) {
        foundry.mc.Combo.attacking(p, scale);
        var stack = p.getMainHandItem();
        target.damageCooldownTime = 0;
        stack.getItem().hurtEnemy(stack, target, p);
    }

    /** The Warhammer's Crack: a full blow takes 5% off the armour for 4s, up to 15%; a weak blow cracks nothing. */
    @GameTest(maxTicks = 120)
    public void theWarhammerCracksArmourOnFullBlows(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:runesteel_warhammer")));
        var zombie = still(helper, net.minecraft.world.entity.EntityTypes.ZOMBIE, 1.5, 3.5);
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        helper.runAfterDelay(1, () -> {
            double armour = zombie.getAttributeValue(Attributes.ARMOR);
            helper.assertTrue(armour >= 8, "the zombie wears its diamond chestplate: " + armour);
            blow(human, zombie, 0.3f);
            helper.assertValueEqual(foundry.mc.Crack.stacks(zombie), 0, "a weak blow cracks nothing");
            for (int i = 1; i <= 4; i++) {
                blow(human, zombie, 1f);
                helper.assertValueEqual(foundry.mc.Crack.stacks(zombie), Math.min(i, 3), "stacks after full blow " + i);
            }
            double cracked = zombie.getAttributeValue(Attributes.ARMOR);
            helper.assertTrue(Math.abs(cracked - armour * 0.85) < 1e-6, "three stacks take 15% off, " + armour + " to " + cracked);
            helper.runAfterDelay(84, () -> {
                helper.assertValueEqual(foundry.mc.Crack.stacks(zombie), 0, "Crack ends after 4s");
                helper.assertTrue(Math.abs(zombie.getAttributeValue(Attributes.ARMOR) - armour) < 1e-6, "the armour comes back");
                helper.succeed();
            });
        });
    }

    /** The Knuckles' Build: 0, 0.5, 1, 1.5, 2 more on full blows in a row, then 2 a blow while it keeps going; a weak blow starts it over. */
    @GameTest(maxTicks = 40)
    public void theKnucklesBuildAndHoldAtTheTop(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:rune_knuckles")));
        var golem = still(helper, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 1.5, 3.5);
        float[] expected = {0f, 0.5f, 1f, 1.5f, 2f, 2f, 2f};
        for (int i = 0; i < expected.length; i++) {
            float before = golem.getHealth();
            blow(human, golem, 1f);
            float lost = before - golem.getHealth();
            helper.assertTrue(Math.abs(lost - expected[i]) < 0.01f, "full blow " + (i + 1) + " adds " + expected[i] + ", added " + lost);
        }
        float before = golem.getHealth();
        blow(human, golem, 0.3f);
        blow(human, golem, 1f);
        helper.assertTrue(golem.getHealth() == before, "a weak blow starts the build over, then a first full blow adds nothing");
        helper.succeed();
    }

    /** The Knuckles' Guard stops the next melee blow; the one after lands. */
    @GameTest(maxTicks = 20)
    public void theKnucklesGuardStopsTheNextBlow(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:rune_knuckles")));
        var golem = still(helper, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 1.5, 3.5);
        var level = helper.getLevel();
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Guard", human), "the guard goes up");
        float health = human.getHealth();
        human.hurtServer(level, level.damageSources().mobAttack(golem), 4f);
        helper.assertTrue(human.getHealth() == health, "the guard stopped the blow");
        human.damageCooldownTime = 0;
        human.hurtServer(level, level.damageSources().mobAttack(golem), 4f);
        helper.assertTrue(human.getHealth() < health, "the next blow lands");
        helper.succeed();
    }

    /** The Runesteel weapons wear a point a blow, as a sword does, so their extra durability is real. */
    @GameTest(maxTicks = 20)
    public void theWeaponsWear(GameTestHelper helper) {
        for (String id : List.of("runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles")) {
            var stack = new ItemStack(item("kingdoms:" + id));
            helper.assertTrue(stack.has(DataComponents.WEAPON), id + " has no weapon component, so it never wears");
            helper.assertValueEqual(stack.getMaxDamage(), 2500, id + " durability");
        }
        helper.succeed();
    }

    /** Anyone may wield the weapons: a Human's Runesteel sword hits a mob for its full 8.5. */
    @GameTest(maxTicks = 20)
    public void anyRaceWieldsIt(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:runesteel_sword")));
        RaceArmsGameTest.ready(human);
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(Math.abs(human.getAttributeValue(Attributes.ATTACK_DAMAGE) - 8.5) < 1e-6,
                    "attack damage " + human.getAttributeValue(Attributes.ATTACK_DAMAGE));
            helper.assertTrue(Math.abs(human.getAttributeValue(Attributes.ATTACK_SPEED) - 1.5) < 1e-6,
                    "attack speed " + human.getAttributeValue(Attributes.ATTACK_SPEED));
            var def = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:runesteel_sword"));
            helper.assertTrue(def.requirePermission().isEmpty(), "the sword is locked to a race");
            helper.succeed();
        });
    }
}
