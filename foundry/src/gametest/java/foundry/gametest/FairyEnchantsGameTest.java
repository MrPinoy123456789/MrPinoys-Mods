package foundry.gametest;

import foundry.mc.FairyEnchants;
import foundry.mc.MechanicHost;
import foundry.mc.PierceGuard;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Fairy enchantments (owner, 2026-11-20): Hexward blunts weapon magic 5% a level a piece, with Runesteel up to 60%,
 * and leaves the pierce side alone; Elusive shrugs off a hit's debuffs 3% a level a piece, one roll per hit; Glimmer
 * doubles a glittering block's plain drop 15% a level, never on diamonds or gold, never with Silk Touch, and never a
 * second roll where a Fairy's Fairy Dust rolled. The books are Fairy recipes, go on at the anvil (and the Forge), and are
 * in no enchanting table, trade or loot.
 */
public final class FairyEnchantsGameTest {
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Item[] IRON = {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};
    private static final String[] RUNESTEEL = {"kingdoms:runesteel_helmet", "kingdoms:runesteel_chestplate",
            "kingdoms:runesteel_leggings", "kingdoms:runesteel_boots"};

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static ItemStack enchanted(GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> key, int level) {
        stack.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
        return stack;
    }

    private static void dress(GameTestHelper helper, LivingEntity e, Item[] pieces, ResourceKey<Enchantment> key, int level) {
        for (int i = 0; i < 4; i++) {
            var stack = new ItemStack(pieces[i]);
            e.setItemSlot(ARMOUR[i], key == null ? stack : enchanted(helper, stack, key, level));
        }
    }

    private static Mob husk(GameTestHelper helper, double x, double z) {
        Mob m = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String race) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (race != null) {
            foundry.mc.RaceTraitsRuntime.assignNode(p, race);
            TestPerms.grant(p, race);
        }
        return p;
    }

    /** A wand III bolt (7 magic): 7 on bare iron, 4.2 through Hexward II on all four, 2.8 with Runesteel too (the cap). */
    @GameTest(maxTicks = 20)
    public void hexwardBluntsWeaponMagicUpToTheCap(GameTestHelper helper) {
        var caster = player(helper, 1.5, 1.5, "race:everdelle");
        caster.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:everdelle_wand_3")));
        Mob bare = husk(helper, 1.5, 4.5);
        Mob warded = husk(helper, 3.5, 4.5);
        Mob both = husk(helper, 5.5, 4.5);
        dress(helper, bare, IRON, null, 0);
        dress(helper, warded, IRON, FairyEnchants.HEXWARD, 2);
        Item[] rune = new Item[4];
        for (int i = 0; i < 4; i++) rune[i] = item(RUNESTEEL[i]);
        dress(helper, both, rune, FairyEnchants.HEXWARD, 2);
        helper.assertTrue(Math.abs(PierceGuard.magic(warded) - 0.4) < 1e-9, "Hexward II on four is not 40%: " + PierceGuard.magic(warded));
        helper.assertTrue(Math.abs(PierceGuard.magic(both) - 0.6) < 1e-9, "Runesteel and Hexward are not held at 60%: " + PierceGuard.magic(both));
        helper.assertTrue(Math.abs(PierceGuard.of(both) - 0.4) < 1e-9 && PierceGuard.of(warded) == 0,
                "Hexward changed the pierce side");
        float[] lost = new float[3];
        Mob[] targets = {bare, warded, both};
        for (int i = 0; i < 3; i++) {
            float before = targets[i].getHealth();
            MechanicHost.strike("sparkle", caster, targets[i]);
            lost[i] = before - targets[i].getHealth();
        }
        helper.assertTrue(Math.abs(lost[0] - 7f) < 0.05f, "bare iron took " + lost[0] + ", want 7");
        helper.assertTrue(Math.abs(lost[1] - 4.2f) < 0.05f, "Hexward II took " + lost[1] + ", want 4.2");
        helper.assertTrue(Math.abs(lost[2] - 2.8f) < 0.05f, "Runesteel and Hexward took " + lost[2] + ", want 2.8");
        helper.succeed();
    }

    /**
     * Elusive II on all four is a 24% chance. A roll under it shrugs off a hit's slow and its wing lock together (one roll);
     * a roll over lets both land. The wearer's own effects and effects with no source always land.
     */
    @GameTest(maxTicks = 200)
    public void elusiveShrugsOffAHitsDebuffsOnOneRoll(GameTestHelper helper) {
        var thrower = player(helper, 1.5, 1.5, null);
        thrower.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:bola"), 4));
        var fairy = player(helper, 3.5, 4.5, "race:everdelle");
        dress(helper, fairy, IRON, FairyEnchants.ELUSIVE, 2);
        helper.runAfterDelay(70, () -> {
            try {
                helper.assertTrue(Math.abs(FairyEnchants.elusiveChance(fairy) - 0.24) < 1e-9,
                        "Elusive II on four is not 24%: " + FairyEnchants.elusiveChance(fairy));
                FairyEnchants.fixRollForTest(0.2);
                MechanicHost.strike("bola", thrower, fairy);
                helper.assertFalse(fairy.hasEffect(MobEffects.SLOWNESS), "a roll under 24% did not shrug off the slow");
                helper.assertFalse(foundry.mc.Bola.shut(fairy), "a roll under 24% did not shrug off the wing lock");
                fairy.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40), fairy);
                helper.assertTrue(fairy.hasEffect(MobEffects.SLOWNESS), "the wearer's own effect was shrugged off");
                fairy.removeAllEffects();
                fairy.addEffect(new MobEffectInstance(MobEffects.POISON, 40));
                helper.assertTrue(fairy.hasEffect(MobEffects.POISON), "an effect with no source was shrugged off");
                fairy.removeAllEffects();
                FairyEnchants.fixRollForTest(0.3);
                fairy.damageCooldownTime = 0;
                // a new tick: the roll before was for the last hit
                helper.runAfterDelay(1, () -> {
                    try {
                        MechanicHost.strike("bola", thrower, fairy);
                        helper.assertTrue(fairy.hasEffect(MobEffects.SLOWNESS), "a roll over 24% shrugged off the slow");
                        helper.assertTrue(foundry.mc.Bola.shut(fairy), "a roll over 24% shrugged off the wing lock");
                        helper.succeed();
                    } finally {
                        FairyEnchants.fixRollForTest(null);
                    }
                });
            } catch (RuntimeException e) {
                FairyEnchants.fixRollForTest(null);
                throw e;
            }
        });
    }

    private static int dropped(GameTestHelper helper, BlockPos at, Item item) {
        var abs = helper.absolutePos(at);
        int n = 0;
        for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(2))) {
            if (e.getItem().is(item)) n += e.getItem().getCount();
        }
        return n;
    }

    private static void clearDrops(GameTestHelper helper, BlockPos at) {
        for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(at)).inflate(2))) e.discard();
    }

    private static void breakWith(GameTestHelper helper, ServerPlayer p, BlockPos at, Block block, ItemStack tool) {
        clearDrops(helper, at);
        helper.setBlock(at, block);
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        p.gameMode.destroyBlock(helper.absolutePos(at));
    }

    /**
     * Glimmer II, its dice fixed to win: redstone ore drops twice its plain 4 to 5; a diamond and gold ore drop as
     * usual; Silk Touch drops the block alone; and a Fairy, whose Fairy Dust rolls on redstone, gets no Glimmer roll there.
     */
    @GameTest(maxTicks = 40)
    public void glimmerDoublesGlitteringBlocksOnly(GameTestHelper helper) {
        var miner = player(helper, 1.5, 1.5, null);
        var fairy = player(helper, 5.5, 1.5, "race:everdelle");
        FairyEnchants.fixGlimmerForTest(0.0);
        try {
            BlockPos at = new BlockPos(1, 2, 4);
            breakWith(helper, miner, at, Blocks.REDSTONE_ORE, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2));
            int redstone = dropped(helper, at, Items.REDSTONE);
            helper.assertTrue(redstone >= 8 && redstone <= 10, "Glimmer did not double redstone: " + redstone);
            helper.assertTrue(Boolean.TRUE.equals(FairyEnchants.glimmerRolled(miner.getUUID())), "Glimmer did not roll for a miner");
            breakWith(helper, miner, at, Blocks.DIAMOND_ORE, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2));
            helper.assertValueEqual(dropped(helper, at, Items.DIAMOND), 1, "Glimmer touched a diamond");
            breakWith(helper, miner, at, Blocks.GOLD_ORE, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2));
            helper.assertValueEqual(dropped(helper, at, Items.RAW_GOLD), 1, "Glimmer touched gold");
            var silk = enchanted(helper, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2),
                    net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH, 1);
            breakWith(helper, miner, at, Blocks.LAPIS_ORE, silk);
            helper.assertValueEqual(dropped(helper, at, Items.LAPIS_ORE), 1, "Silk Touch with Glimmer dropped more than the block");
            helper.assertValueEqual(dropped(helper, at, Items.LAPIS_LAZULI), 0, "Silk Touch with Glimmer dropped lapis");
            BlockPos fairyAt = new BlockPos(5, 2, 4);
            breakWith(helper, fairy, fairyAt, Blocks.REDSTONE_ORE, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2));
            helper.assertTrue(Boolean.FALSE.equals(FairyEnchants.glimmerRolled(fairy.getUUID())),
                    "a Fairy got a Glimmer roll on top of Fairy Dust: " + FairyEnchants.glimmerRolled(fairy.getUUID()));
            breakWith(helper, fairy, fairyAt, Blocks.LAPIS_ORE, enchanted(helper, new ItemStack(Items.IRON_PICKAXE), FairyEnchants.GLIMMER, 2));
            helper.assertTrue(Boolean.TRUE.equals(FairyEnchants.glimmerRolled(fairy.getUUID())), "a Fairy got no Glimmer roll on lapis");
            helper.succeed();
        } finally {
            FairyEnchants.fixGlimmerForTest(null);
        }
    }

    /**
     * The books: each is a Fairy recipe making a level I book with its lore; a book goes on its gear at the anvil the
     * Forge uses, two I books make II, and none is in the enchanting table, trades or loot.
     */
    @GameTest(maxTicks = 20)
    public void theBooksAreFairyRecipesAndGoOnAtTheAnvil(GameTestHelper helper) {
        var level = helper.getLevel();
        var enchants = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var smith = player(helper, 1.5, 1.5, null);
        String[] names = {"hexward", "elusive", "glimmer"};
        Item[] gear = {Items.IRON_CHESTPLATE, Items.IRON_BOOTS, Items.IRON_PICKAXE};
        for (int i = 0; i < 3; i++) {
            var key = ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse("foundry:" + names[i]));
            var holder = enchants.getOrThrow(key);
            helper.assertFalse(holder.is(EnchantmentTags.IN_ENCHANTING_TABLE) || holder.is(EnchantmentTags.TRADEABLE)
                    || holder.is(EnchantmentTags.ON_RANDOM_LOOT), names[i] + " is in the table, trades or loot");
            var recipeId = Identifier.parse("kingdoms:" + names[i] + "_book");
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(recipeId), "race:everdelle", names[i] + " is not a Fairy recipe");
            var recipe = level.getServer().getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, recipeId)).orElse(null);
            helper.assertTrue(recipe != null && recipe.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe,
                    names[i] + " book recipe is missing");
            var book = ((net.minecraft.world.item.crafting.CraftingRecipe) recipe.value())
                    .assemble(net.minecraft.world.item.crafting.CraftingInput.EMPTY);
            helper.assertTrue(book.is(Items.ENCHANTED_BOOK)
                    && EnchantmentHelper.getEnchantmentsForCrafting(book).getLevel(holder) == 1
                    && book.has(DataComponents.LORE), names[i] + " book is not a level I book with lore: " + book);
            var on = foundry.mc.ForgeRules.preview(smith, new ItemStack(gear[i]), book);
            helper.assertTrue(EnchantmentHelper.getItemEnchantmentLevel(holder, on.result()) == 1,
                    names[i] + " does not go on " + gear[i] + " at the anvil: " + on.problem());
            var two = foundry.mc.ForgeRules.preview(smith, book.copy(), book.copy());
            helper.assertTrue(EnchantmentHelper.getEnchantmentsForCrafting(two.result()).getLevel(holder) == 2,
                    "two " + names[i] + " I books do not make II: " + two.problem());
        }
        helper.succeed();
    }
}
