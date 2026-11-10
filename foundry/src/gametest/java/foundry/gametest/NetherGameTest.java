package foundry.gametest;

import foundry.mc.IncendiumSwap;
import foundry.mc.MechanicHost;
import foundry.mc.ShieldBlocks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;

/**
 * The nether arsenal (2026-11-07): ignite burns living things and never a block, chain jumps from the target struck,
 * the Wards block for real and answer a blocked hit, and (since 2026-11-08) these retired items go back to the
 * Incendium originals.
 */
public final class NetherGameTest {
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:" + id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer holder(GameTestHelper helper, String id) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        return player;
    }

    private static LivingEntity still(GameTestHelper helper, net.minecraft.world.entity.EntityType<? extends Mob> type, double x, double z) {
        Mob mob = helper.spawn(type, new net.minecraft.world.phys.Vec3(x, 2, z));
        mob.setNoAi(true);
        return mob;
    }

    private static boolean fireNear(GameTestHelper helper, int r) {
        for (int x = -r; x <= r + 3; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = -r; z <= r + 6; z++) {
                    if (helper.getBlockState(new BlockPos(x, y, z)).is(Blocks.FIRE)) return true;
                }
            }
        }
        return false;
    }

    @GameTest
    public void theEightItemsAreRegisteredAndTheWardsBlock(GameTestHelper helper) {
        for (String id : new String[]{"blight_ward", "grave_ward", "glimmer_ward", "emberfall_bow", "stormlatch",
                "sunburst_arbalest", "rimeedge", "gravewarden"}) {
            helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Identifier.parse("kingdoms:" + id)), id + " is registered");
        }
        for (String ward : new String[]{"blight_ward", "grave_ward", "glimmer_ward"}) {
            helper.assertTrue(new ItemStack(item(ward)).has(DataComponents.BLOCKS_ATTACKS), ward + " blocks like a shield");
        }
        helper.assertFalse(new ItemStack(item("emberfall_bow")).has(DataComponents.BLOCKS_ATTACKS), "a bow does not block");
        helper.succeed();
    }

    /** An ember shot burns what it hurt around the impact, spares a villager it may not hurt, and lights no block. */
    @GameTest
    public void anEmberShotBurnsCreaturesAndNeverTheGround(GameTestHelper helper) {
        var player = holder(helper, "emberfall_bow");
        LivingEntity husk = still(helper, EntityTypes.HUSK, 1.5, 5);
        LivingEntity villager = still(helper, EntityTypes.VILLAGER, 2.5, 5);
        float before = husk.getHealth(), villagerBefore = villager.getHealth();
        helper.assertTrue(MechanicHost.strike("ember", player, husk), "the bow is held");
        helper.assertTrue(husk.getHealth() <= before - 6.9f, "the husk took the burst: " + (before - husk.getHealth()));
        helper.assertTrue(husk.getRemainingFireTicks() > 0, "and burns");
        helper.assertTrue(villager.getHealth() == villagerBefore && villager.getRemainingFireTicks() <= 0,
                "the villager next to it is neither hurt nor set alight");
        helper.assertTrue(player.getRemainingFireTicks() <= 0, "the archer does not burn");
        helper.runAfterDelay(5, () -> {
            helper.assertFalse(fireNear(helper, 2), "no fire block anywhere near the impact");
            helper.succeed();
        });
    }

    /** A Stormlatch bolt hurts its target and the light jumps on to the next ones, weaker each time, never to the caster. */
    @GameTest
    public void aStormlatchBoltChainsToTheNearestOthers(GameTestHelper helper) {
        var player = holder(helper, "stormlatch");
        LivingEntity first = still(helper, EntityTypes.HUSK, 1.5, 1.5);
        LivingEntity second = still(helper, EntityTypes.HUSK, 1.5, 4.5);
        LivingEntity third = still(helper, EntityTypes.HUSK, 4.5, 4.5);
        LivingEntity far = still(helper, EntityTypes.HUSK, 1.5, 15.5);
        // Fresh mobs stay out of entity searches until their chunk's entity sections load, so the chain waits a few
        // ticks before it looks for the next targets (on a busy machine it found none on tick 0). The three it may reach stand
        // inside this test's own plot, so a neighbouring test's mobs are never closer than they are.
        helper.runAfterDelay(5, () -> {
            float a = first.getHealth(), b = second.getHealth(), c = third.getHealth(), d = far.getHealth(), mine = player.getHealth();
            helper.assertTrue(MechanicHost.strike("storm", player, first), "the crossbow is held");
            helper.assertTrue(first.getHealth() <= a - 5.9f, "the target took 6: " + (a - first.getHealth()));
            helper.assertTrue(second.getHealth() <= b - 4.9f, "the nearest took the first jump, 5: " + (b - second.getHealth()));
            helper.assertTrue(third.getHealth() < c && third.getHealth() > c - 4.9f, "the next took less: " + (c - third.getHealth()));
            helper.assertTrue(far.getHealth() == d, "one 11 blocks off is out of reach");
            helper.assertTrue(player.getHealth() == mine, "the caster is never chained");
            helper.succeed();
        });
    }

    /** A raised Blight Ward that blocks a hit hurts and poisons the attacker at the end of the tick. */
    @GameTest
    public void aBlightWardAnswersABlockedHit(GameTestHelper helper) {
        var player = holder(helper, "blight_ward");
        // a living attacker: the undead shrug off poison
        LivingEntity zombie = still(helper, EntityTypes.VINDICATOR, 1.5, 3);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        helper.assertTrue(player.isUsingItem(), "the ward is raised");
        float before = zombie.getHealth();
        ShieldBlocks.blocked(player, helper.getLevel().damageSources().mobAttack(zombie));
        helper.assertValueEqual(ShieldBlocks.pending(player.getUUID()), 1, "the block is queued for the end of the tick");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(zombie.getHealth() <= before - 1.9f, "the attacker took 2, lost " + (before - zombie.getHealth())
                    + ", pending " + ShieldBlocks.pending(player.getUUID()));
            helper.assertTrue(zombie.hasEffect(MobEffects.POISON), "and is poisoned");
            helper.assertFalse(player.hasEffect(MobEffects.POISON), "the shield bearer is not");
            helper.succeed();
        });
    }

    /** A hit with the shield down is not a block: nothing is queued. */
    @GameTest
    public void aWardThatIsNotRaisedDoesNothing(GameTestHelper helper) {
        var player = holder(helper, "grave_ward");
        LivingEntity zombie = still(helper, EntityTypes.HUSK, 1.5, 3);
        ShieldBlocks.blocked(player, helper.getLevel().damageSources().mobAttack(zombie));
        helper.assertValueEqual(ShieldBlocks.pending(player.getUUID()), 0, "nothing queued");
        helper.succeed();
    }

    private static ItemStack incendium(Item base, String name) {
        ItemStack stack = new ItemStack(base);
        CompoundTag inner = new CompoundTag();
        inner.putString("item", name);
        CompoundTag tag = new CompoundTag();
        tag.put("incendium", inner);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(name));
        return stack;
    }

    /**
     * The first batch goes back: each of our retired items becomes the Incendium original, rolled from its own loot
     * table (here a test stand in), keeping enchantments it can take, its wear and an anvil name. Real Incendium items
     * are left alone now.
     */
    @GameTest
    public void ourFirstBatchGoesBackToIncendium(GameTestHelper helper) {
        var player = holder(helper, "rimeedge");
        var lookup = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var unbreaking = lookup.getOrThrow(Enchantments.UNBREAKING);
        var sharpness = lookup.getOrThrow(Enchantments.SHARPNESS);
        var piercing = lookup.getOrThrow(Enchantments.PIERCING);
        ItemStack ward = new ItemStack(item("blight_ward"));
        ward.enchant(unbreaking, 3);
        ward.setDamageValue(ward.getMaxDamage() / 2);
        ItemStack blade = new ItemStack(item("rimeedge"));
        blade.enchant(sharpness, 4);
        blade.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Frosty"));
        ItemStack arbalest = new ItemStack(item("sunburst_arbalest"));
        ItemStack real = incendium(Items.NETHERITE_SWORD, "daybreaker");
        var inv = player.getInventory();
        inv.setItem(3, ward);
        inv.setItem(4, new ItemStack(item("emberfall_bow")));
        inv.setItem(5, blade);
        inv.setItem(6, arbalest);
        inv.setItem(7, real);
        int changed = IncendiumSwap.swapAll(player, inv);
        helper.assertValueEqual(changed, 5, "five first batch items went back (one is in the hand)");
        helper.assertTrue(inv.getItem(3).is(Items.SHIELD) && "radiation_shield".equals(foundry.mc.IncendiumLoot.name(inv.getItem(3))),
                "the Blight Ward is a Radiation Shield again");
        helper.assertValueEqual(inv.getItem(3).getHoverName().getString(), "Radiation Shield", "with Incendium's name");
        helper.assertValueEqual(level(inv.getItem(3), unbreaking), 3, "Unbreaking III came along");
        helper.assertTrue(Math.abs(inv.getItem(3).getDamageValue() - inv.getItem(3).getMaxDamage() / 2) <= 1, "half worn, as it was");
        helper.assertTrue("trailblazer".equals(foundry.mc.IncendiumLoot.name(inv.getItem(4))) && inv.getItem(4).is(Items.BOW),
                "the Emberfall Bow is a Trailblazer again");
        helper.assertTrue("chilling_blade".equals(foundry.mc.IncendiumLoot.name(inv.getItem(5))), "Rimeedge is a Chilling Blade again");
        helper.assertValueEqual(level(inv.getItem(5), sharpness), 4, "Sharpness IV came along");
        helper.assertValueEqual(inv.getItem(5).getHoverName().getString(), "Frosty", "a name given at an anvil stays");
        helper.assertTrue("sentrys_wrath".equals(foundry.mc.IncendiumLoot.name(inv.getItem(6))), "the Sunburst is Sentry's Wrath again");
        helper.assertValueEqual(level(inv.getItem(6), piercing), 6, "with Incendium's own Piercing VI");
        helper.assertTrue(inv.getItem(7) == real, "a real Incendium item is left alone");
        helper.assertValueEqual(IncendiumSwap.swapAll(player, inv), 0, "a second pass finds nothing");
        helper.succeed();
    }

    private static int goldBy(GameTestHelper helper, ServerPlayer p) {
        return helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, p.getBoundingBox().inflate(4),
                e -> e.isAlive() && (e.getItem().is(Items.GOLD_NUGGET) || e.getItem().is(Items.GOLD_INGOT))).size();
    }

    /**
     * Daybreaker gold is for player kills only (owner, 2026-11-09): Incendium's kill reward (here a stand in that always
     * drops a nugget) pays for a player killed with it, and the gold it summons for a mob is taken back at once.
     */
    @GameTest(maxTicks = 20)
    public void daybreakerGoldIsForPlayerKillsOnly(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = helper.makeMockServerPlayerInLevel();
        killer.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5));
        killer.snapTo(at.x, at.y, at.z, 0f, 0f);
        killer.setItemInHand(InteractionHand.MAIN_HAND, incendium(Items.NETHERITE_SWORD, "daybreaker"));
        Mob zombie = (Mob) helper.spawn(EntityTypes.ZOMBIE, new net.minecraft.world.phys.Vec3(3.5, 2, 2.5));
        zombie.setNoAi(true);
        zombie.hurtServer(level, level.damageSources().playerAttack(killer), 1000f);
        helper.assertTrue(zombie.isDeadOrDying(), "the zombie died");
        helper.assertValueEqual(goldBy(helper, killer), 0, "no gold for a mob kill");
        var victim = helper.makeMockServerPlayerInLevel();
        victim.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        // a player whose client has not loaded takes no damage
        victim.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        victim.snapTo(at.x + 1, at.y, at.z + 1, 0f, 0f);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1000f);
        helper.assertTrue(victim.isDeadOrDying(), "the player died");
        helper.assertValueEqual(goldBy(helper, killer), 1, "gold for a player kill");
        helper.succeed();
    }

    private static int level(ItemStack stack, net.minecraft.core.Holder<Enchantment> e) {
        return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(e, stack);
    }
}
