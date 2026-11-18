package foundry.gametest;

import foundry.mc.Bolts;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The kingdom weapons: melee numbers, armour-piercing hits that land inside the hit window, hold-to-charge at release,
 * the returning trident, and the upgrade recipes with the advancements that put them in the recipe book.
 */
public final class WeaponsGameTest {
    private static final List<String> WEAPONS = List.of("kingdoms:azrak_pick", "kingdoms:aurelia_oathblade",
            "kingdoms:azurius_trident", "kingdoms:faeloria_staff", "kingdoms:everdelle_wand", "kingdoms:goblin_snaghook");

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static long now(ServerPlayer p) {
        return p.level().getServer().getTickCount();
    }

    @SuppressWarnings("removal")
    private static ServerPlayer holder(GameTestHelper helper, String id) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        TestPerms.grant(player, NODES.get(id.replaceAll("_[123]$", "")));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        return player;
    }

    private static final java.util.Map<String, String> NODES = java.util.Map.of(
            "kingdoms:azrak_pick", "race:azrak", "kingdoms:aurelia_oathblade", "race:aurelia",
            "kingdoms:azurius_trident", "race:azurius", "kingdoms:faeloria_staff", "race:faeloria",
            "kingdoms:everdelle_wand", "race:everdelle", "kingdoms:goblin_snaghook", "race:goblin");

    @SuppressWarnings("removal")
    private static ServerPlayer outsider(GameTestHelper helper, String id) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        return player;
    }

    private static Mob still(GameTestHelper helper, int x, int y, int z) {
        Mob zombie = (Mob) helper.spawn(EntityTypes.ZOMBIE, x, y, z);
        zombie.setNoAi(true);
        return zombie;
    }

    private static String tier(String weapon, int t) {
        return weapon + "_" + t;
    }

    private static net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment(GameTestHelper helper, String id) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(id)));
    }

    /**
     * The melee race weapons take the vanilla melee enchantments (Sharpness, Looting, Fire Aspect and the rest); the
     * staves and wands take only Foundry's own three (Spellpower, Quickcast, Potency), which nothing else takes.
     */
    @GameTest
    public void meleeWeaponsTakeMeleeEnchantmentsAndMagicOnesTheirOwn(GameTestHelper helper) {
        var sharpness = enchantment(helper, "minecraft:sharpness").value();
        var looting = enchantment(helper, "minecraft:looting").value();
        var spellpower = enchantment(helper, "foundry:spellpower").value();
        enchantment(helper, "foundry:quickcast");
        enchantment(helper, "foundry:potency");
        for (String melee : List.of("kingdoms:azrak_pick_1", "kingdoms:aurelia_oathblade_2", "kingdoms:azurius_trident_3")) {
            var stack = new ItemStack(item(melee));
            helper.assertTrue(stack.has(DataComponents.ENCHANTABLE), melee + " is enchantable");
            helper.assertTrue(sharpness.isSupportedItem(stack) && looting.isSupportedItem(stack), melee + " takes Sharpness and Looting");
            helper.assertFalse(spellpower.isSupportedItem(stack), melee + " takes Spellpower");
        }
        for (String magic : List.of("kingdoms:faeloria_staff_1", "kingdoms:everdelle_wand_3")) {
            var stack = new ItemStack(item(magic));
            helper.assertTrue(stack.has(DataComponents.ENCHANTABLE), magic + " is enchantable");
            helper.assertTrue(spellpower.isSupportedItem(stack), magic + " takes Spellpower");
            helper.assertFalse(sharpness.isSupportedItem(stack), magic + " takes Sharpness");
        }
        helper.assertFalse(spellpower.isSupportedItem(new ItemStack(Items.DIAMOND_SWORD)), "a sword takes Spellpower");
        helper.succeed();
    }

    /**
     * The war pick mines as a stone, iron and diamond pickaxe by rank: the same speed on every block and the same blocks
     * drop as the vanilla pickaxe of that tier, and the client's copy carries the same tool so mining looks right too.
     */
    @SuppressWarnings("removal")
    @GameTest
    public void theWarPickMinesAsAStoneIronAndDiamondPickaxeByRank(GameTestHelper helper) {
        var blocks = List.of(net.minecraft.world.level.block.Blocks.STONE, net.minecraft.world.level.block.Blocks.IRON_ORE,
                net.minecraft.world.level.block.Blocks.DIAMOND_ORE, net.minecraft.world.level.block.Blocks.OBSIDIAN,
                net.minecraft.world.level.block.Blocks.DEEPSLATE, net.minecraft.world.level.block.Blocks.DIRT,
                net.minecraft.world.level.block.Blocks.OAK_LOG);
        var viewer = helper.makeMockServerPlayerInLevel();
        Item[] vanilla = {Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE};
        for (int rank = 1; rank <= 3; rank++) {
            var pick = new ItemStack(item(tier("kingdoms:azrak_pick", rank)));
            var like = new ItemStack(vanilla[rank - 1]);
            for (var block : blocks) {
                var state = block.defaultBlockState();
                helper.assertTrue(pick.getDestroySpeed(state) == like.getDestroySpeed(state),
                        "war pick " + rank + " mines " + block + " at " + pick.getDestroySpeed(state) + ", not " + like.getDestroySpeed(state));
                helper.assertTrue(pick.isCorrectToolForDrops(state) == like.isCorrectToolForDrops(state),
                        "war pick " + rank + " drops " + block + " differently from " + like.getItem());
            }
            ItemStack client = net.fabricmc.fabric.api.networking.v1.context.PacketContext.supplyWithContext(viewer.connection,
                    () -> eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(pick,
                            net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), viewer.registryAccess()));
            helper.assertTrue(java.util.Objects.equals(client.get(DataComponents.TOOL), pick.get(DataComponents.TOOL)),
                    "the client's copy of war pick " + rank + " mines as the server's does");
        }
        helper.assertFalse(new ItemStack(item("kingdoms:faeloria_staff_1")).has(DataComponents.TOOL), "a staff mines like a hand");
        helper.succeed();
    }

    /** Spellpower III adds 3 to what a wand's sparkle does; Potency II makes its Slowness last half again as long. */
    @GameTest
    public void spellpowerAndPotencyStrengthenTheWand(GameTestHelper helper) {
        var plain = holder(helper, "kingdoms:everdelle_wand_1");
        var charged = holder(helper, "kingdoms:everdelle_wand_1");
        charged.getMainHandItem().enchant(enchantment(helper, "foundry:spellpower"), 3);
        charged.getMainHandItem().enchant(enchantment(helper, "foundry:potency"), 2);
        Mob a = still(helper, 3, 2, 3);
        Mob b = still(helper, 5, 2, 5);
        float aBefore = a.getHealth(), bBefore = b.getHealth();
        helper.assertTrue(foundry.mc.MechanicHost.strike("sparkle", plain, a), "the plain wand's sparkle ran");
        helper.assertTrue(foundry.mc.MechanicHost.strike("sparkle", charged, b), "the enchanted wand's sparkle ran");
        float aLost = aBefore - a.getHealth(), bLost = bBefore - b.getHealth();
        helper.assertTrue(Math.abs(bLost - aLost - 3f) < 0.01f, "Spellpower III should add 3: plain " + aLost + ", enchanted " + bLost);
        int aTicks = a.getEffect(MobEffects.SLOWNESS).getDuration(), bTicks = b.getEffect(MobEffects.SLOWNESS).getDuration();
        helper.assertTrue(bTicks == aTicks * 3 / 2, "Potency II should make the Slowness half again as long: " + aTicks + " and " + bTicks);
        helper.succeed();
    }

    @GameTest
    public void everyTierIsRegisteredAndEveryUpgradeCraftsTheNextTier(GameTestHelper helper) {
        var manager = helper.getLevel().getServer().getRecipeManager();
        for (String weapon : WEAPONS) {
            for (int t = 1; t <= 3; t++) {
                String id = tier(weapon, t);
                helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Identifier.parse(id)), id + " is registered");
                if (t == 1) continue;
                var key = ResourceKey.create(Registries.RECIPE, Identifier.parse(id));
                var holder = manager.byKey(key);
                helper.assertTrue(holder.isPresent(), id + " has an upgrade recipe");
                helper.assertTrue(holder.get().value().placementInfo() != null, id + " recipe is a crafting recipe");
            }
        }
        helper.succeed();
    }

    @GameTest
    public void everyUpgradeRecipeHasAnAdvancementThatUnlocksItInTheBook(GameTestHelper helper) {
        var advancements = helper.getLevel().getServer().getAdvancements();
        for (String weapon : WEAPONS) {
            for (int t = 2; t <= 3; t++) {
                var id = Identifier.parse(tier(weapon, t));
                var unlock = Identifier.fromNamespaceAndPath(id.getNamespace(), "recipes/foundry/" + id.getPath());
                var found = advancements.get(unlock);
                helper.assertTrue(found != null, unlock + " advancement is loaded");
                helper.assertTrue(found.value().rewards().recipes().contains(ResourceKey.create(Registries.RECIPE, id)),
                        unlock + " rewards the recipe");
            }
        }
        helper.succeed();
    }

    /**
     * Each upgrade crafts: the shipped recipe's ingredients, as a player lays them in a crafting table, give the next rank
     * (the server's own recipe lookup, the one the crafting table runs).
     */
    @GameTest
    public void everyUpgradeCraftsFromItsIngredients(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = level.getServer().getRecipeManager();
        for (String weapon : WEAPONS) {
            for (int t = 2; t <= 3; t++) {
                String id = tier(weapon, t);
                var holder = manager.byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(id)));
                helper.assertTrue(holder.isPresent(), id + " has an upgrade recipe");
                List<ItemStack> grid = new java.util.ArrayList<>();
                for (var ingredient : holder.get().value().placementInfo().ingredients()) {
                    grid.add(new ItemStack(ingredient.items().findFirst().orElseThrow().value()));
                }
                Item before = item(tier(weapon, t - 1));
                helper.assertTrue(grid.stream().anyMatch(s -> s.is(before)), id + " is made from rank " + (t - 1));
                // more than 4 items will not fit the inventory's 2 by 2 grid: the lower rank's lore has to say so
                if (grid.size() > 4) {
                    var lore = new ItemStack(before).get(DataComponents.LORE);
                    helper.assertTrue(lore != null && lore.lines().stream().anyMatch(l -> l.getString().contains("at a crafting table")),
                            id + " needs " + grid.size() + " items, so rank " + (t - 1) + " says to use a crafting table");
                }
                while (grid.size() < 9) grid.add(ItemStack.EMPTY);
                var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, grid);
                var found = manager.getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level);
                helper.assertTrue(found.isPresent(), id + " does not craft from " + grid);
                var out = found.get().value().assemble(input);
                helper.assertTrue(out.is(item(id)), id + " crafts " + out);
            }
        }
        helper.succeed();
    }

    /** Lays a recipe's ingredients in a 3 by 3 grid the way a player would, first item of each ingredient. */
    private static List<ItemStack> grid(net.minecraft.world.item.crafting.RecipeHolder<?> holder) {
        List<ItemStack> grid = new java.util.ArrayList<>();
        for (var ingredient : holder.value().placementInfo().ingredients()) {
            grid.add(new ItemStack(ingredient.items().findFirst().orElseThrow().value()));
        }
        return grid;
    }

    private static java.util.Optional<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.CraftingRecipe>> craft(
            net.minecraft.server.level.ServerLevel level, List<ItemStack> grid) {
        var padded = new java.util.ArrayList<>(grid);
        while (padded.size() < 9) padded.add(ItemStack.EMPTY);
        return level.getServer().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,
                net.minecraft.world.item.crafting.CraftingInput.of(3, 3, padded), level);
    }

    /**
     * Every rank 1 weapon has a starter recipe of plain materials, 4 items or fewer so it fits the inventory grid, and
     * those items craft exactly that recipe (not a vanilla one, and no vanilla recipe is shadowed).
     */
    @GameTest
    public void everyRankOneCraftsFromPlainMaterials(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = level.getServer().getRecipeManager();
        var advancements = level.getServer().getAdvancements();
        for (String weapon : WEAPONS) {
            String id = tier(weapon, 1);
            var key = ResourceKey.create(Registries.RECIPE, Identifier.parse(id));
            var holder = manager.byKey(key);
            helper.assertTrue(holder.isPresent(), id + " has a rank 1 recipe");
            var grid = grid(holder.get());
            helper.assertTrue(grid.size() <= 4, id + " fits the 2 by 2 grid (" + grid.size() + " items)");
            var found = craft(level, grid);
            helper.assertTrue(found.isPresent() && found.get().id().equals(key), id + " crafts from " + grid + ", found " + found);
            helper.assertTrue(craftsResult(level, grid, id), id + " gives the weapon");
            // no pickup unlock: holding an iron ingot must not put every race's weapon in every book
            helper.assertTrue(advancements.get(Identifier.fromNamespaceAndPath("kingdoms", "recipes/foundry/" + id.substring(9))) == null,
                    id + " has no pickup advancement");
        }
        helper.succeed();
    }

    private static boolean craftsResult(net.minecraft.server.level.ServerLevel level, List<ItemStack> grid, String id) {
        var padded = new java.util.ArrayList<>(grid);
        while (padded.size() < 9) padded.add(ItemStack.EMPTY);
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, padded);
        return craft(level, grid).map(h -> h.value().assemble(input).is(item(id))).orElse(false);
    }

    /**
     * The recipe book may draw a rank 1 weapon as its base item (a stone pickaxe for the war pick), but the server only
     * takes the real weapon: a plain base item, or one renamed and dressed up to look like the weapon, crafts no
     * upgrade. Covers all ten upgrade recipes.
     */
    @GameTest
    public void aPlainBaseItemCraftsNoUpgrade(GameTestHelper helper) {
        var level = helper.getLevel();
        var manager = level.getServer().getRecipeManager();
        for (String weapon : WEAPONS) {
            for (int t = 2; t <= 3; t++) {
                String id = tier(weapon, t);
                String lower = tier(weapon, t - 1);
                var grid = grid(manager.byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(id))).orElseThrow());
                int slot = -1;
                for (int i = 0; i < grid.size(); i++) if (grid.get(i).is(item(lower))) slot = i;
                helper.assertTrue(slot >= 0, id + " takes " + lower);
                helper.assertTrue(craft(level, grid).isPresent(), id + " crafts with the real " + lower);
                var def = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse(lower));
                Item base = item(def.baseItem().toString());
                var real = new ItemStack(item(lower));
                var plain = new java.util.ArrayList<>(grid);
                plain.set(slot, new ItemStack(base));
                helper.assertTrue(craft(level, plain).isEmpty(), id + " must not craft from a plain " + base);
                var dressed = new ItemStack(base);
                dressed.set(DataComponents.ITEM_NAME, real.get(DataComponents.ITEM_NAME));
                dressed.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(def.displayName()));
                dressed.set(DataComponents.LORE, real.get(DataComponents.LORE));
                dressed.set(DataComponents.ITEM_MODEL, Identifier.parse(lower));
                var fake = new java.util.ArrayList<>(grid);
                fake.set(slot, dressed);
                helper.assertTrue(craft(level, fake).isEmpty(), id + " must not craft from a " + base + " dressed as " + lower);
            }
        }
        helper.succeed();
    }

    /**
     * A rank 1 recipe goes into the recipe book of a player of that race (with the chat line every client shows) and
     * no one else's; it comes out again if the race is taken away.
     */
    @GameTest
    public void rankOneRecipesUnlockForTheirRaceOnly(GameTestHelper helper) {
        @SuppressWarnings("removal")
        var player = helper.makeMockServerPlayerInLevel();
        var book = player.getRecipeBook();
        java.util.function.Function<String, ResourceKey<net.minecraft.world.item.crafting.Recipe<?>>> key =
                id -> ResourceKey.create(Registries.RECIPE, Identifier.parse(id));
        helper.assertTrue(foundry.mc.RecipeUnlocks.check(player) == 0, "a player with no race gets no race recipe");
        TestPerms.grant(player, "race:azrak");
        try {
            // the war pick, the Dwarves' Stoneward shield and the Quake Maul (tools/gen_arms.py), and the seven Runesteel
            // recipes and the two Dwarf weapon types (the ingot, four armour pieces, sword, axe, Warhammer and Rune
            // Knuckles; owner 2026-11-17)
            int got = foundry.mc.RecipeUnlocks.check(player);
            helper.assertTrue(got == 12, "a Dwarf gets exactly twelve new recipes, got " + got);
            helper.assertTrue(book.contains(key.apply("kingdoms:azrak_pick_1")), "the war pick recipe is in the Dwarf's book");
            helper.assertTrue(book.contains(key.apply("kingdoms:stoneward")), "and the Stoneward's");
            for (String weapon : WEAPONS) {
                if (weapon.equals("kingdoms:azrak_pick")) continue;
                helper.assertFalse(book.contains(key.apply(tier(weapon, 1))), tier(weapon, 1) + " is not in a Dwarf's book");
            }
            helper.assertTrue(foundry.mc.RecipeUnlocks.check(player) == 0, "a second check adds nothing (one toast, one chat line)");
        } finally {
            TestPerms.revoke(player, "race:azrak");
        }
        foundry.mc.RecipeUnlocks.check(player);
        helper.assertFalse(book.contains(key.apply("kingdoms:azrak_pick_1")), "the recipe leaves the book with the race");
        helper.succeed();
    }

    @GameTest
    public void theMeleeWeaponsCarryTheirOwnAttackNumbers(GameTestHelper helper) {
        var pick = new ItemStack(item("kingdoms:azrak_pick_1"));
        var modifiers = pick.get(DataComponents.ATTRIBUTE_MODIFIERS);
        helper.assertTrue(modifiers != null, "the pick has attribute modifiers");
        boolean damage = modifiers.modifiers().stream().anyMatch(e -> e.attribute().is(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE.unwrapKey().get())
                && Math.abs(e.modifier().amount() - 6.0) < 1.0E-6);
        helper.assertTrue(damage, "a 7 damage pick adds 6 to the player's 1");
        helper.assertTrue(new ItemStack(item("kingdoms:faeloria_staff_1")).get(DataComponents.ATTRIBUTE_MODIFIERS) == null
                || new ItemStack(item("kingdoms:faeloria_staff_1")).get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().isEmpty(),
                "a staff with no melee numbers keeps the default");
        helper.succeed();
    }

    @GameTest
    public void thePickBonusIgnoresArmourAndLandsInsideTheHitWindow(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azrak_pick_1");
        var pick = item("kingdoms:azrak_pick_1");
        for (boolean armoured : new boolean[] {false, true}) {
            Mob zombie = still(helper, armoured ? 4 : 1, 2, 3);
            if (armoured) {
                zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
            }
            // The swing lands first and starts the target's hit window; the bonus must still land in full.
            zombie.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 4f);
            float afterSwing = zombie.getHealth();
            pick.hurtEnemy(player.getMainHandItem(), zombie, player);
            helper.assertTrue(afterSwing - zombie.getHealth() >= 1.9f,
                    (armoured ? "armoured" : "bare") + " target lost the 2 point bonus inside the hit window, lost " + (afterSwing - zombie.getHealth()));
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 120)
    public void aChargedRightClickStartsAHoldAndFiresOnlyWhenReleasedLateEnough(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        var staff = item("kingdoms:faeloria_staff_1");
        // a hold starts only once the client has been sent a copy it can draw (Charging.poses)
        helper.runAfterDelay(DRAW_SETTLES, () -> chargedHold(helper, player, staff));
    }

    /** Ticks after a player takes up a charged weapon (or changes sneak) before a right click may start a hold. */
    static final int DRAW_SETTLES = 8;

    /** A hold shows its charge on the action bar, says Ready when full, and the meter goes when the hold is let go. */
    @GameTest(maxTicks = 120)
    public void aChargeShowsAMeterThatSaysReadyAndClearsOnRelease(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        var staff = item("kingdoms:faeloria_staff_1");
        helper.runAfterDelay(DRAW_SETTLES, () -> {
            staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(player.isUsingItem(), "the right click starts a hold");
            helper.assertTrue("Glamour □□□□□".equals(foundry.mc.Charging.meterShown(player.getUUID())), "the meter starts empty: " + foundry.mc.Charging.meterShown(player.getUUID()));
            helper.runAfterDelay(5, () -> {
                String mid = foundry.mc.Charging.meterShown(player.getUUID());
                helper.assertTrue(mid != null && mid.startsWith("Glamour ■") && mid.contains("□"), "the meter fills: " + mid);
                helper.runAfterDelay(8, () -> {
                    helper.assertTrue("Glamour Ready".equals(foundry.mc.Charging.meterShown(player.getUUID())), "a full charge says Ready: " + foundry.mc.Charging.meterShown(player.getUUID()));
                    staff.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
                    player.stopUsingItem();
                    helper.assertTrue(foundry.mc.Charging.meterShown(player.getUUID()) == null, "letting go clears the meter: " + foundry.mc.Charging.meterShown(player.getUUID()));
                    helper.succeed();
                });
            });
        });
    }

    /** A hold dropped without a release (the item left the hand) takes its meter with it. */
    @GameTest(maxTicks = 60)
    public void aCancelledChargeClearsItsMeter(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        var staff = item("kingdoms:faeloria_staff_1");
        helper.runAfterDelay(DRAW_SETTLES, () -> {
            staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(foundry.mc.Charging.meterShown(player.getUUID()) != null, "the hold shows a meter");
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.runAfterDelay(4, () -> {
                helper.assertTrue(foundry.mc.Charging.meterShown(player.getUUID()) == null, "a cancelled hold clears its meter: " + foundry.mc.Charging.meterShown(player.getUUID()));
                helper.succeed();
            });
        });
    }

    /** A Bedrock tap casts, and the cast shows the same meter while it counts down. */
    @GameTest(maxTicks = 120)
    public void aBedrockCastShowsTheChargeMeter(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), true);
        item("kingdoms:faeloria_staff_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(foundry.mc.Charging.casting(player.getUUID()), "the tap casts");
        helper.assertTrue("Glamour □□□□□".equals(foundry.mc.Charging.meterShown(player.getUUID())), "the cast shows the meter at once: " + foundry.mc.Charging.meterShown(player.getUUID()));
        helper.runAfterDelay(5, () -> {
            String mid = foundry.mc.Charging.meterShown(player.getUUID());
            helper.assertTrue(mid != null && mid.startsWith("Glamour ■"), "the cast's meter fills: " + mid);
            helper.runAfterDelay(8, () -> {
                helper.assertTrue(!foundry.mc.Charging.casting(player.getUUID()), "the cast has fired");
                helper.assertTrue(foundry.mc.Charging.readyShowing(player.getUUID(), now(player)), "and says Ready for a moment");
                helper.assertTrue(foundry.mc.Charging.meterShown(player.getUUID()) == null, "and its meter is done: " + foundry.mc.Charging.meterShown(player.getUUID()));
                foundry.core.Floodgate.treatAsBedrock(player.getUUID(), false);
                helper.succeed();
            });
        });
    }

    private static void chargedHold(GameTestHelper helper, ServerPlayer player, Item staff) {
        var used = staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(player.isUsingItem(), "right click starts a hold, like drawing a bow");
        helper.assertTrue(used != null && !player.hasEffect(MobEffects.INVISIBILITY), "nothing fires while holding");
        // Letting go at once cancels it.
        staff.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
        helper.assertFalse(player.hasEffect(MobEffects.INVISIBILITY), "releasing early fires nothing");
        player.stopUsingItem();

        staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.runAfterDelay(12, () -> {
            staff.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
            helper.assertTrue(player.hasEffect(MobEffects.INVISIBILITY), "released after half a second it casts Glamour");
            player.stopUsingItem();
            helper.assertTrue(foundry.mc.AbilityBar.tracking(player.getUUID()), "the ability line tracks Glamour's recharge");
            helper.assertTrue(foundry.mc.AbilityBar.poseHidden(player), "while it recharges the staff draws no pose");
            // The recharge now blocks a new hold.
            staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(!player.isUsingItem(), "on cooldown a right click starts no hold");
            helper.succeed();
        });
    }

    /**
     * A Bedrock client never says it let go of an item Bedrock does not see as usable, so a hold would never end. A
     * Bedrock tap casts instead: nothing at once, no hold, and Glamour comes by itself after the same half second.
     */
    @GameTest(maxTicks = 120)
    public void aBedrockTapCastsGlamourByItselfAfterTheChargeTime(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), true);
        var staff = item("kingdoms:faeloria_staff_1");
        staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(!player.isUsingItem(), "a Bedrock tap starts no hold");
        helper.assertFalse(player.hasEffect(MobEffects.INVISIBILITY), "nothing fires at once");
        staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(player.hasEffect(MobEffects.INVISIBILITY), "the cast fired");
            player.removeAllEffects();
            player.setInvisible(false);
            staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.runAfterDelay(30, () -> {
                helper.assertFalse(player.hasEffect(MobEffects.INVISIBILITY), "on cooldown a tap casts nothing");
                foundry.core.Floodgate.treatAsBedrock(player.getUUID(), false);
                helper.succeed();
            });
        });
    }

    /** Geyser turns a Bedrock right click aimed at a block into a block click only; the staff must still cast, once. */
    @GameTest(maxTicks = 120)
    public void aBedrockClickOnTheGroundStillCastsAndOnlyOnce(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), true);
        var staff = item("kingdoms:faeloria_staff_1");
        var below = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(below),
                net.minecraft.core.Direction.UP, below, false);
        var result = staff.useOn(new net.minecraft.world.item.context.UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        helper.assertTrue(result.consumesAction(), "a click on the ground with the staff is taken as a cast: " + result);
        staff.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(player.hasEffect(MobEffects.INVISIBILITY), "the cast fired");
            helper.assertFalse(foundry.mc.Charging.casting(player.getUUID()), "and no second cast is waiting");
            foundry.core.Floodgate.treatAsBedrock(player.getUUID(), false);
            helper.succeed();
        });
    }

    /**
     * Bramble Burst's 0.6s recharge (owner, 2026-11-18) holds for hits on a mob too, the quick path that only waits 2
     * ticks: a hit 4 ticks after a cast casts nothing, one 13 ticks after casts again.
     */
    @GameTest(maxTicks = 40)
    public void theStaffRechargeHoldsForHitsOnAMob(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        Mob zombie = still(helper, 1, 2, 3);
        int before = Bolts.liveFor(player.getUUID());
        Runnable hit = () -> net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker()
                .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, zombie, null);
        hit.run();
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), before + 1, "the first hit casts");
        helper.runAfterDelay(4, () -> {
            int now = Bolts.liveFor(player.getUUID());
            hit.run();
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), now, "a hit 4 ticks later cast through the recharge");
        });
        helper.runAfterDelay(13, () -> {
            int now = Bolts.liveFor(player.getUUID());
            hit.run();
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), now + 1, "a hit after the recharge casts again");
            helper.succeed();
        });
    }

    /**
     * A controller's crosshair sits on the ground or locks onto a mob, so a left click with a caster mostly lands on a block
     * or a mob, which the plain swing watch ignores. With a staff or wand in hand that attack is the cast, and only one.
     */
    @GameTest(maxTicks = 120)
    public void aStaffAttackOnAMobOrTheGroundCastsBrambleBurst(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        Mob zombie = still(helper, 1, 2, 3);
        int before = Bolts.liveFor(player.getUUID());
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker()
                .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, zombie, null);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), before + 1, "hitting a mob with the staff casts Bramble Burst");
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker()
                .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, zombie, null);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), before + 1, "a second hit in the same moment casts nothing more");
        helper.runAfterDelay(20, () -> {
            int now = Bolts.liveFor(player.getUUID());
            var ground = helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
            net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.invoker()
                    .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, ground, net.minecraft.core.Direction.UP);
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), now + 1, "a left click on the ground with the staff casts too");
            helper.succeed();
        });
    }

    /** A cast fizzles when the staff leaves the hand before it fires, as a drawn bow does. */
    @GameTest(maxTicks = 120)
    public void aBedrockCastFizzlesWhenTheStaffLeavesTheHand(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), true);
        item("kingdoms:faeloria_staff_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        helper.runAfterDelay(30, () -> {
            helper.assertFalse(player.hasEffect(MobEffects.INVISIBILITY), "the cast fizzled");
            foundry.core.Floodgate.treatAsBedrock(player.getUUID(), false);
            helper.succeed();
        });
    }

    /** Glamour is the staff's only right click since 2026-11-14 (owner: "glamour is right click brief charge up"): sneaking or not, a hold. */
    @GameTest(maxTicks = 60)
    public void aSneakingRightClickOnTheStaffHoldsForGlamourToo(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:faeloria_staff_1");
        player.setShiftKeyDown(true);
        helper.runAfterDelay(DRAW_SETTLES, () -> {
            item("kingdoms:faeloria_staff_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(player.isUsingItem(), "sneaking starts the same hold");
            helper.assertFalse(player.hasEffect(MobEffects.INVISIBILITY), "Glamour waits for the half second");
            player.stopUsingItem();
            helper.succeed();
        });
    }

    /**
     * Glamour hides everything (owner, 2026-11-11, "armour and weapon still show"): other players are sent empty gear for
     * all six slots, the race looks vanish, and the caster keeps their real gear and their own view. Hitting a player ends
     * it; taking a hit does not; milk does.
     */
    @GameTest(maxTicks = 40)
    public void glamourHidesAllSixSlotsAndBreaksOnAPlayerHit(GameTestHelper helper) {
        var fae = holder(helper, "kingdoms:faeloria_staff_1");
        TestPerms.grant(fae, "race:faeloria");
        fae.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
        fae.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
        fae.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS));
        fae.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(net.minecraft.world.item.Items.IRON_BOOTS));
        fae.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(net.minecraft.world.item.Items.SHIELD));
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Glamour", fae), "Glamour did not run");
        helper.assertTrue(foundry.mc.ArmourCloak.hidden(fae), "Glamour did not cloak");
        var sent = foundry.mc.ArmourCloak.equipment(fae, true);
        helper.assertValueEqual(sent.size(), 6, "slots sent");
        helper.assertTrue(sent.stream().allMatch(p -> p.getSecond().isEmpty()), "a slot still shows to others: " + sent);
        helper.assertTrue(sent.stream().map(com.mojang.datafixers.util.Pair::getFirst).toList().containsAll(java.util.List.of(
                net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.entity.EquipmentSlot.OFFHAND)), "the hands are not hidden");
        helper.assertTrue(fae.getMainHandItem().is(item("kingdoms:faeloria_staff_1")) && fae.getOffhandItem().is(net.minecraft.world.item.Items.SHIELD)
                && fae.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(net.minecraft.world.item.Items.IRON_HELMET),
                "the caster's real gear changed");
        var real = foundry.mc.ArmourCloak.equipment(fae, false);
        helper.assertTrue(real.stream().filter(p -> !p.getSecond().isEmpty()).count() == 6, "the real gear sent back is not all six: " + real);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(fae.isInvisible(), "the caster is not invisible");
            var look = foundry.core.WornPlacement.defaults().find("kingdoms:antler_circlet", "head/hat");
            if (look.isPresent()) {
                var m = foundry.mc.WornDisplays.transformFor(fae, look.get());
                helper.assertTrue(m.getScale(new org.joml.Vector3f()).length() < 1e-6, "the antlers still show while invisible");
            }
            // taking a player's hit does not break it; dealing one does
            var foe = holder(helper, "kingdoms:faeloria_staff_1");
            var level = helper.getLevel();
            foundry.mc.CombatFlight.hurt(fae, level.damageSources().playerAttack(foe));
            helper.assertTrue(foundry.mc.ArmourCloak.hidden(fae) && fae.hasEffect(MobEffects.INVISIBILITY), "taking a hit broke the Glamour");
            foundry.mc.CombatFlight.hurt(foe, level.damageSources().playerAttack(fae));
            helper.assertFalse(foundry.mc.ArmourCloak.hidden(fae), "hitting a player did not break the Glamour");
            helper.assertFalse(fae.hasEffect(MobEffects.INVISIBILITY) || fae.isInvisible(), "the Glamoured Fae stayed invisible after a hit");
            // cast again, then milk: the cloak ends on the next tick
            fae.setShiftKeyDown(true);
            foundry.mc.ArmourCloak.hide(fae, 200);
            fae.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.INVISIBILITY, 200));
            fae.removeAllEffects();
            fae.setInvisible(false);
        });
        helper.runAfterDelay(6, () -> {
            helper.assertFalse(foundry.mc.ArmourCloak.hidden(fae), "the cloak outlasted the milk");
            // a short cloak ends with its time
            fae.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.INVISIBILITY, 200));
            foundry.mc.ArmourCloak.hide(fae, 5);
        });
        helper.runAfterDelay(9, () -> helper.assertTrue(foundry.mc.ArmourCloak.hidden(fae), "the cloak ended early"));
        helper.runAfterDelay(16, () -> {
            helper.assertFalse(foundry.mc.ArmourCloak.hidden(fae), "the cloak outlasted its time");
            helper.succeed();
        });
    }

    /**
     * No flicker (owner, 2026-11-11, "the helm keep flickering due to the racial appearance"): while a Fae with the
     * antlers over a helmet is Glamoured, over more than two 2 s refresh cycles nothing sends their gear or the head look
     * to anyone; once the Glamour ends (milk), the head look is sent again.
     */
    @GameTest(maxTicks = 200)
    public void aCloakedPlayersHeadLookSendsNothingOverSeveralRefreshes(GameTestHelper helper) {
        var fae = holder(helper, "kingdoms:faeloria_staff_1");
        TestPerms.grant(fae, "race:faeloria");
        fae.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        fae.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        int[] before = new int[1];
        helper.runAfterDelay(30, () -> {
            helper.assertValueEqual(foundry.mc.WornDisplays.modeOf(fae.getUUID(), 0), "head_slot", "the antlers ride the head slot");
            helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Glamour", fae), "Glamour did not run");
            helper.assertTrue(foundry.mc.ArmourCloak.hidden(fae), "Glamour did not cloak");
            foundry.mc.ArmourCloak.resetLeaks(fae.getUUID());
            before[0] = foundry.mc.WornDisplays.headSends(fae.getUUID());
        });
        helper.runAfterDelay(30 + 100, () -> {
            helper.assertTrue(foundry.mc.ArmourCloak.hidden(fae), "the Glamour ended early");
            helper.assertValueEqual(foundry.mc.WornDisplays.headSends(fae.getUUID()), before[0], "head look refreshes while cloaked");
            helper.assertValueEqual(foundry.mc.WornDisplays.headLeaks(fae.getUUID()), 0, "head looks sent while cloaked");
            helper.assertValueEqual(foundry.mc.ArmourCloak.leaks(fae.getUUID()), 0, "real gear sent while cloaked");
            fae.removeAllEffects();
            fae.setInvisible(false);
        });
        helper.runAfterDelay(30 + 103, () -> {
            helper.assertFalse(foundry.mc.ArmourCloak.hidden(fae), "the Glamour outlasted the milk");
            helper.assertTrue(foundry.mc.WornDisplays.headSends(fae.getUUID()) > before[0], "the head look was not sent back");
            helper.succeed();
        });
    }

    /**
     * The invisibility our weapons give cloaks the player (the Glamour; the Shiv's Smoke Bomb was cut, owner 2026-11-14);
     * a potion's is vanilla's.
     */
    @GameTest(maxTicks = 20)
    public void aWeaponsInvisibilityCloaksAndAPotionsDoesNot(GameTestHelper helper) {
        var fae = holder(helper, "kingdoms:faeloria_staff_1");
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Glamour", fae), "Glamour did not run");
        helper.assertTrue(fae.hasEffect(MobEffects.INVISIBILITY) && foundry.mc.ArmourCloak.hidden(fae), "the Glamour did not cloak");
        // a potion's invisibility is vanilla's: no cloak
        var drinker = holder(helper, "kingdoms:faeloria_staff_1");
        drinker.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.INVISIBILITY, 200));
        helper.assertFalse(foundry.mc.ArmourCloak.hidden(drinker), "a potion's invisibility cloaked");
        helper.succeed();
    }

    /** How far a full draw arrow flies at its best angle from eye height: vanilla's 3 a tick, 1% drag and 0.05 drop a tick. */
    static double arrowReach() {
        double best = 0;
        for (int tenth = 0; tenth < 900; tenth += 5) {
            double a = Math.toRadians(tenth / 10.0), vx = 3 * Math.cos(a), vy = 3 * Math.sin(a), x = 0, y = 1.62;
            for (int t = 0; t < 2000 && y > 0; t++) {
                x += vx;
                y += vy;
                vx *= 0.99;
                vy = vy * 0.99 - 0.05;
            }
            best = Math.max(best, x);
        }
        return best;
    }

    /**
     * The Fae staff's and the Fairy wands' bolts fly as far as a full draw arrow (owner, 2026-11-12): every one of their
     * bolts reaches at least the arrow's best range, and a live sparkle bolt carries that range (it was 36).
     */
    @GameTest(maxTicks = 20)
    public void staffAndWandBoltsFlyAsFarAsAnArrow(GameTestHelper helper) {
        double arrow = arrowReach();
        helper.assertTrue(arrow > 115 && arrow < 120, "a full draw arrow reaches " + arrow);
        for (String id : java.util.List.of("kingdoms:faeloria_staff_1", "kingdoms:faeloria_staff_2", "kingdoms:faeloria_staff_3",
                "kingdoms:everdelle_wand_1", "kingdoms:everdelle_wand_2", "kingdoms:everdelle_wand_3")) {
            var def = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse(id));
            var ranges = def.mechanics().stream().flatMap(m -> m.actions().stream()).filter(a -> a.type().equals("launch_bolt"))
                    .map(a -> Double.parseDouble(a.param("range", "0"))).toList();
            // one bolt each since 2026-11-14: the staff's Bramble Burst, the wand's sparkle
            helper.assertTrue(ranges.size() == 1 && ranges.stream().allMatch(r -> r >= arrow && r <= arrow + 2),
                    id + " bolts reach " + ranges + ", an arrow " + arrow);
        }
        var player = holder(helper, "kingdoms:everdelle_wand_1");
        player.setXRot(-90f);
        player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        foundry.mc.Swings.observe(player, helper.getLevel().getServer().getTickCount());
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 1, "the sparkle bolt did not fly");
        // the live bolt carries the item's range: 120 blocks to go, less what it has flown since (1.4 a tick)
        double left = Bolts.remainingFor(player.getUUID());
        helper.assertTrue(left > 115 && left <= 120, "the live bolt has " + left + " blocks to fly, not about 120");
        helper.succeed();
    }

    @GameTest(maxTicks = 120)
    public void theTridentFliesOutSoaksWhatItHitsAndComesBack(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azurius_trident_1");
        Mob zombie = still(helper, 1, 2, 5);
        float before = zombie.getHealth();
        item("kingdoms:azurius_trident_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 1, "the throw launches the trident");
        // The trident is struck out and home within a handful of ticks, so watch every tick for the moment that matters:
        // the target has been hit and the trident is still flying, on its way back.
        boolean[] flewBack = {false};
        int[] alive = {0};
        helper.onEachTick(() -> {
            int live = Bolts.liveFor(player.getUUID());
            if (live > 0) alive[0]++;
            if (zombie.getHealth() < before && live == 1) flewBack[0] = true;
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(zombie.getHealth() < before, "the trident hurt the target on the way out");
            helper.assertTrue(zombie.hasEffect(MobEffects.SLOWNESS) && zombie.hasEffect(MobEffects.MINING_FATIGUE), "and soaked it");
            helper.assertTrue(flewBack[0], "the trident was still in flight after the hit, on its way back");
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 0, "and it has returned to the thrower");
            helper.assertTrue(alive[0] >= 4, "it spent time on the return leg, " + alive[0] + " ticks in all");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 120)
    public void aTridentThatMissesAlsoComesBack(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azurius_trident_1");
        item("kingdoms:azurius_trident_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        int[] alive = {0};
        helper.onEachTick(() -> {
            if (Bolts.liveFor(player.getUUID()) > 0) alive[0]++;
        });
        helper.runAfterDelay(70, () -> {
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 0, "a throw into empty air returns too");
            // Out and back takes longer than a one way bolt of the same speed would, which is gone in ten ticks at most.
            helper.assertTrue(alive[0] >= 8, "it flew out and back, " + alive[0] + " ticks in the air");
            helper.succeed();
        });
    }

    @GameTest
    public void theOathbladesThirdHitLandsInsideTheHitWindow(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:aurelia_oathblade_1");
        Mob zombie = still(helper, 1, 2, 3);
        for (int i = 0; i < 2; i++) {
            foundry.mc.Combo.attacking(player, 1f);
            item("kingdoms:aurelia_oathblade_1").hurtEnemy(player.getMainHandItem(), zombie, player);
        }
        zombie.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 3f);
        float after = zombie.getHealth();
        foundry.mc.Combo.attacking(player, 1f);
        item("kingdoms:aurelia_oathblade_1").hurtEnemy(player.getMainHandItem(), zombie, player);
        helper.assertTrue(after - zombie.getHealth() >= 5.9f, "the third hit's 6 lands inside the hit window, it did " + (after - zombie.getHealth()));
        helper.succeed();
    }

    /** The War Pick is a real tool, so its race lock has to cover mining too (audit FO-2), not just the hit. */
    @GameTest
    public void aNonDwarfCannotMineWithTheWarPick(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new net.minecraft.core.BlockPos(4, 2, 4));
        var other = outsider(helper, "kingdoms:azrak_pick_3");
        other.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var start = net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.invoker()
                .interact(other, level, InteractionHand.MAIN_HAND, pos, net.minecraft.core.Direction.UP);
        helper.assertTrue(start == net.minecraft.world.InteractionResult.FAIL, "starting a dig with a locked pick is refused: " + start);
        other.gameMode.destroyBlock(pos);
        helper.assertTrue(level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.STONE),
                "a player who is not a Dwarf breaks nothing with the War Pick");
        // a Dwarf still mines with it
        var dwarf = holder(helper, "kingdoms:azrak_pick_3");
        dwarf.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var dig = net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.invoker()
                .interact(dwarf, level, InteractionHand.MAIN_HAND, pos, net.minecraft.core.Direction.UP);
        helper.assertTrue(dig != net.minecraft.world.InteractionResult.FAIL, "a Dwarf may start a dig");
        dwarf.gameMode.destroyBlock(pos);
        helper.assertTrue(level.getBlockState(pos).isAir(), "and breaks the block");
        helper.succeed();
    }

    /** Ground Slam is an area attack: it must leave a keep's villagers and a tame pet alone (audit FO-4). */
    @GameTest
    public void groundSlamSparesVillagersAndTamedPets(GameTestHelper helper) {
        var dwarf = holder(helper, "kingdoms:azrak_pick_1");
        var villager = (LivingEntity) helper.spawn(EntityTypes.VILLAGER, 2, 2, 3);
        var wolf = (net.minecraft.world.entity.animal.wolf.Wolf) helper.spawn(EntityTypes.WOLF, 3, 2, 2);
        wolf.tame(dwarf);
        Mob zombie = still(helper, 2, 2, 1);
        float villagerBefore = villager.getHealth(), wolfBefore = wolf.getHealth(), zombieBefore = zombie.getHealth();
        item("kingdoms:azrak_pick_1").use(helper.getLevel(), dwarf, InteractionHand.MAIN_HAND);
        helper.assertTrue(zombie.getHealth() < zombieBefore, "the slam still hurts a zombie beside them");
        helper.assertTrue(villager.getHealth() == villagerBefore, "the villager is unhurt");
        helper.assertTrue(wolf.getHealth() == wolfBefore, "and so is the tamed wolf");
        helper.succeed();
    }

    /**
     * Two ability plan (owner, 2026-11-14): the War Pick's Ground Slam brings Stone Skin, Resistance II with no Slowness,
     * on any right click; the Oathblade's right click, sneaking or not, draws for Quickdraw and never parries.
     */
    @GameTest
    public void groundSlamBringsStoneSkinAndTheOathbladesRightClickDraws(GameTestHelper helper) {
        var lord = holder(helper, "kingdoms:aurelia_oathblade_1");
        var attacker = holder(helper, "kingdoms:azrak_pick_1");
        attacker.setShiftKeyDown(true);
        Mob near = still(helper, 2, 2, 3);
        float before = near.getHealth();
        item("kingdoms:azrak_pick_1").use(helper.getLevel(), attacker, InteractionHand.MAIN_HAND);
        helper.assertTrue(near.getHealth() < before, "a right click, sneaking or not, Ground Slams what stands within 3 blocks");
        helper.assertTrue(attacker.getHealth() == attacker.getMaxHealth(), "the slam does not hurt its caster");
        var skin = attacker.getEffect(MobEffects.RESISTANCE);
        helper.assertTrue(skin != null && skin.getAmplifier() == 1 && skin.getDuration() <= 60 && skin.getDuration() > 50,
                "and rank I gives 3s of Resistance II: " + skin);
        helper.assertFalse(attacker.hasEffect(MobEffects.SLOWNESS), "with no Slowness");
        helper.runAfterDelay(DRAW_SETTLES, () -> {
            item("kingdoms:aurelia_oathblade_1").use(helper.getLevel(), lord, InteractionHand.MAIN_HAND);
            helper.assertTrue(lord.isUsingItem() && !foundry.mc.Parry.open(lord.getUUID()),
                    "a right click on the Oathblade draws for Quickdraw, it does not parry");
            lord.stopUsingItem();
            helper.succeed();
        });
    }

    /**
     * The Tide Trident's pull (owner, 2026-11-14): after a throw hurts something, a new right click within 3s pulls the
     * thrower toward it, once. Without a hit, out of range or after the window, a right click does nothing.
     */
    @GameTest(maxTicks = 120)
    public void aRightClickAfterTheTridentHitsPullsTheThrowerOnce(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azurius_trident_1");
        var trident = item("kingdoms:azurius_trident_1");
        // off the throw's line, so the real trident misses and the test strikes for it
        Mob zombie = still(helper, 5, 2, 6);
        trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(foundry.mc.MechanicHost.strike("trident_out", player, zombie), "the throw's hit ran");
        helper.runAfterDelay(6, () -> {
            player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            var v = player.getDeltaMovement();
            var way = zombie.position().subtract(player.position());
            helper.assertTrue(v.horizontalDistance() > 0.5 && v.x * way.x + v.z * way.z > 0, "a new right click pulls toward the target: " + v);
            player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            helper.runAfterDelay(6, () -> {
                trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                helper.assertTrue(player.getDeltaMovement().horizontalDistance() < 1e-6, "a pull is once per throw");
                helper.succeed();
            });
        });
    }

    /** No pull after the 3s window, and none to a target more than 20 blocks off. */
    @GameTest(maxTicks = 160)
    public void theTridentPullHasAWindowAndAReach(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azurius_trident_1");
        var trident = item("kingdoms:azurius_trident_1");
        Mob zombie = still(helper, 5, 2, 6);
        trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        foundry.mc.MechanicHost.strike("trident_out", player, zombie);
        helper.runAfterDelay(65, () -> {
            player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(player.getDeltaMovement().horizontalDistance() < 1e-6, "no pull past 3s");
            Mob far = still(helper, 1, 2, 7);
            foundry.mc.MechanicHost.strike("trident_out", player, far);
            far.snapTo(far.getX(), far.getY(), far.getZ() + 25, 0f, 0f);
            helper.runAfterDelay(6, () -> {
                trident.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                helper.assertTrue(player.getDeltaMovement().horizontalDistance() < 1e-6, "no pull to a target 25 blocks off");
                far.discard();
                helper.succeed();
            });
        });
    }

    @GameTest
    public void aWeaponWorksOnlyForTheKingdomWhoseNodeThePlayerHolds(GameTestHelper helper) {
        var staff = item("kingdoms:faeloria_staff_1");
        var pick = item("kingdoms:azrak_pick_1");
        var member = holder(helper, "kingdoms:faeloria_staff_1");
        var stranger = outsider(helper, "kingdoms:faeloria_staff_1");
        helper.assertTrue(foundry.mc.Gate.allowed(member, foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:faeloria_staff_1"))),
                "the Fae can wield the staff");
        staff.use(helper.getLevel(), stranger, InteractionHand.MAIN_HAND);
        helper.assertTrue(!stranger.isUsingItem() && !foundry.mc.Charging.casting(stranger.getUUID()),
                "a stranger cannot even start charging the staff");
        staff.use(helper.getLevel(), member, InteractionHand.MAIN_HAND);
        helper.assertTrue(member.isUsingItem() || foundry.mc.Charging.casting(member.getUUID()), "a member can");
        member.stopUsingItem();

        // The node is per kingdom: the Fae cannot lift a dwarf's pick.
        var wrong = holder(helper, "kingdoms:faeloria_staff_1");
        wrong.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(pick));
        Mob zombie = still(helper, 1, 2, 3);
        float before = zombie.getHealth();
        pick.hurtEnemy(wrong.getMainHandItem(), zombie, wrong);
        helper.assertValueEqual(zombie.getHealth(), before, "the pick's armour piercing bonus does not fire for the wrong people");
        helper.succeed();
    }

    @GameTest
    public void aStrangersLeftClickIsRefusedBeforeItLands(GameTestHelper helper) {
        var stranger = outsider(helper, "kingdoms:azrak_pick_1");
        Mob zombie = still(helper, 1, 2, 3);
        var result = net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker()
                .interact(stranger, helper.getLevel(), InteractionHand.MAIN_HAND, zombie, null);
        helper.assertTrue(result == net.minecraft.world.InteractionResult.FAIL, "the attack is cancelled for a stranger");
        var member = holder(helper, "kingdoms:azrak_pick_1");
        var allowed = net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker()
                .interact(member, helper.getLevel(), InteractionHand.MAIN_HAND, zombie, null);
        helper.assertTrue(allowed != net.minecraft.world.InteractionResult.FAIL, "a member's attack goes ahead");
        helper.succeed();
    }

    @GameTest
    public void aWeaponStaysWithItsOwnerThroughADeath(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azrak_pick_1");
        player.getInventory().add(new ItemStack(Items.COBBLESTONE, 5));
        foundry.mc.Gate.setAside(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 0, "the weapon is lifted out before the drops");
        helper.assertTrue(player.getInventory().countItem(Items.COBBLESTONE) == 5, "ordinary items are left to the death");
        // the server stops while they are dead: the weapon waits in the file, not just in memory
        foundry.mc.Gate.restartForTest(helper.getLevel().getServer());
        helper.assertValueEqual(foundry.mc.Gate.waiting(player.getUUID()), 1, "a restart lost the waiting weapon");
        foundry.mc.Gate.handBack(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 1, "the weapon returns on respawn");
        foundry.mc.Gate.handBack(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 1, "handing back twice does not duplicate it");
        foundry.mc.Gate.restartForTest(helper.getLevel().getServer());
        helper.assertValueEqual(foundry.mc.Gate.waiting(player.getUUID()), 0, "the file still holds a handed back weapon");
        helper.succeed();
    }

    private static final java.util.Set<java.util.UUID> RESTORES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean restoring;

    /**
     * A mod that gives the whole old inventory back in COPY_FROM (Charter's spawn rule and executions do) no longer
     * wipes the rank weapon (2026-11-16): it is handed back after the respawn, so it is there whichever runs first.
     */
    @GameTest
    public void aWeaponSurvivesAnInventoryRestoreOnRespawn(GameTestHelper helper) {
        if (!restoring) {
            restoring = true;
            net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.COPY_FROM.register((old, fresh, alive) -> {
                if (RESTORES.remove(old.getUUID())) fresh.getInventory().replaceWith(old.getInventory());
            });
        }
        var player = holder(helper, "kingdoms:azrak_pick_1");
        player.getInventory().add(new ItemStack(Items.COBBLESTONE, 5));
        foundry.mc.Gate.setAside(player);
        RESTORES.add(player.getUUID());
        player.setHealth(0.0f);
        var fresh = helper.getLevel().getServer().getPlayerList().respawn(player, false,
                net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        helper.assertTrue(fresh.getInventory().countItem(Items.COBBLESTONE) == 5, "the restore did not run");
        helper.assertTrue(fresh.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 1,
                "the inventory restore wiped the rank weapon");
        helper.assertValueEqual(foundry.mc.Gate.waiting(fresh.getUUID()), 0, "the weapon is still waiting");
        helper.succeed();
    }

    /** A totem saves the player after the weapon was lifted out: it comes back at once, not at the next death. */
    @GameTest
    public void aTotemSaveGivesTheWeaponStraightBack(GameTestHelper helper) {
        var player = holder(helper, "kingdoms:azrak_pick_1");
        foundry.mc.Gate.setAside(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 0, "the weapon is lifted out first");
        player.setHealth(1.0f);
        foundry.mc.Gate.returnIfSaved(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 1, "a saved player gets the weapon back");
        foundry.mc.Gate.setAside(player);
        player.setHealth(0.0f);
        foundry.mc.Gate.returnIfSaved(player);
        helper.assertTrue(player.getInventory().countItem(item("kingdoms:azrak_pick_1")) == 0, "a player who really died waits for the respawn");
        foundry.mc.Gate.handBack(player);
        helper.succeed();
    }

    /** Bramble Burst roots and poisons every creature around where it lands; a Fae standing in it is spared. */
    @GameTest
    @SuppressWarnings("removal")
    public void aBrambleBurstRootsEveryEnemyAroundAndSparesTheFae(GameTestHelper helper) {
        var caster = holder(helper, "kingdoms:faeloria_staff_1");
        Mob struck = (Mob) helper.spawn(EntityTypes.PIG, 3, 2, 5);   // not undead: poison passes the undead by
        Mob beside = (Mob) helper.spawn(EntityTypes.PIG, 5, 2, 5);
        struck.setNoAi(true);
        beside.setNoAi(true);
        var fae = helper.makeMockServerPlayerInLevel();
        fae.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        fae.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(3.5, 2, 6.5));
        fae.snapTo(at.x, at.y, at.z, 0f, 0f);
        TestPerms.grant(fae, "race:faeloria");
        float struckBefore = struck.getHealth(), besideBefore = beside.getHealth(), faeBefore = fae.getHealth();
        helper.assertTrue(foundry.mc.MechanicHost.strike("bramble", caster, struck), "the burst ran");
        helper.assertTrue(struckBefore - struck.getHealth() >= 5.9f && besideBefore - beside.getHealth() >= 5.9f,
                "both pigs take the full 6, they lost " + (struckBefore - struck.getHealth()) + " and "
                        + (besideBefore - beside.getHealth()));
        for (Mob m : List.of(struck, beside)) {
            helper.assertTrue(m.hasEffect(MobEffects.POISON) && m.hasEffect(MobEffects.SLOWNESS)
                    && m.getEffect(MobEffects.SLOWNESS).getAmplifier() == 3, "both are poisoned and rooted");
        }
        helper.assertTrue(fae.getHealth() == faeBefore && !fae.hasEffect(MobEffects.SLOWNESS) && !fae.hasEffect(MobEffects.POISON),
                "the Fae in the burst is untouched");
        helper.assertTrue(!caster.hasEffect(MobEffects.SLOWNESS), "and so is the caster");
        helper.succeed();
    }
}
