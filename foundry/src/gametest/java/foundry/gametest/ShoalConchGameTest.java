package foundry.gametest;

import foundry.mc.MechanicHost;
import foundry.mc.Pve;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.ShoalConch;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The Shoal Conch (Merfolk, owner 2026-11-25 "As proposed"): blown in water it calls up to 6 wild fish within 16 blocks
 * for 30 seconds; they bite what the Merfolk hits or what hits them, 1 a fish on a mob and 0.5 on a player, as the
 * Merfolk's own hit, and a pufferfish poisons. Out of the water the call ends. No fish, no recharge.
 *
 * <p>Every case is in a water tank, x 0 to 7, y 1 to 3, z 0 to 7, on a glass floor.
 */
public final class ShoalConchGameTest {
    private static void tank(GameTestHelper helper) {
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.GLASS);
                for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.WATER);
            }
        }
    }

    /** Whether the game counts this entity as standing in water (a mock player does not tick to find out itself). */
    private static void wet(net.minecraft.world.entity.Entity e, boolean wet) {
        try {
            var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            f.setAccessible(true);
            f.setBoolean(e, wet);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Lifts a player out of the tank into the air above it. */
    private static void up(GameTestHelper helper, ServerPlayer p) {
        p.snapTo(p.getX(), p.getY() + 6, p.getZ(), 0f, 0f);
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String held) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 1, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, held == null ? ItemStack.EMPTY
                : new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(held))));
        wet(player, true);
        return player;
    }

    private static AbstractFish fish(GameTestHelper helper, EntityType<? extends AbstractFish> type, double x, double z) {
        AbstractFish f = helper.spawn(type, new Vec3(x, 1.5, z));
        f.setNoAi(true);
        wet(f, true);
        return f;
    }

    private static Mob still(GameTestHelper helper, EntityType<? extends Mob> type, double x, double z) {
        Mob m = helper.spawn(type, new Vec3(x, 1, z));
        m.setNoAi(true);
        wet(m, true);
        return m;
    }

    /** Up to the count, nearest first; named fish and fish from a bucket stay; a second caller gets the rest. */
    @GameTest(maxTicks = 20)
    public void theConchCallsUpToSixWildFish(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        var b = player(helper, 6.5, 6.5, null);
        try {
            for (int i = 0; i < 8; i++) fish(helper, i % 2 == 0 ? EntityTypes.COD : EntityTypes.SALMON, 1.5 + (i % 4), 2.5 + i / 4);
            var named = fish(helper, EntityTypes.COD, 2.5, 1.5);
            named.setCustomName(Component.literal("Gill"));
            var bucket = fish(helper, EntityTypes.TROPICAL_FISH, 3.5, 1.5);
            bucket.setFromBucket(true);
            helper.assertValueEqual(ShoalConch.call(a, 6, 4, 600), 6, "fish that came");
            var came = ShoalConch.fishOf(a.getUUID());
            helper.assertFalse(came.contains(named) || came.contains(bucket), "a named fish or one from a bucket came");
            helper.assertValueEqual(ShoalConch.call(b, 6, 5, 600), 2, "fish left for a second caller");
            helper.assertFalse(ShoalConch.fishOf(b.getUUID()).stream().anyMatch(came::contains), "a fish followed two callers");
        } finally {
            ShoalConch.dismiss(a.getUUID());
            ShoalConch.dismiss(b.getUUID());
        }
        helper.succeed();
    }

    /** The fish go for what the caller hits, and for what hits the caller. */
    @GameTest(maxTicks = 20)
    public void theFishGoForWhatTheCallerHitsOrWhatHitsThem(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        var level = helper.getLevel();
        try {
            fish(helper, EntityTypes.COD, 2.5, 2.5);
            helper.assertValueEqual(ShoalConch.call(a, 6, 3, 600), 1, "fish that came");
            Mob husk = still(helper, EntityTypes.HUSK, 5.5, 5.5);
            husk.hurtServer(level, level.damageSources().playerAttack(a), 1);
            helper.assertTrue(ShoalConch.targetOf(a.getUUID()) == husk, "the fish are not after what the caller hit");
            Mob zombie = still(helper, EntityTypes.ZOMBIE, 5.5, 2.5);
            a.damageCooldownTime = 0;
            a.hurtServer(level, level.damageSources().mobAttack(zombie), 1);
            helper.assertTrue(ShoalConch.targetOf(a.getUUID()) == zombie, "the fish are not after what hit the caller");
        } finally {
            ShoalConch.dismiss(a.getUUID());
        }
        helper.succeed();
    }

    /** 1 a fish on a mob, 0.5 on a player, a pufferfish poisons; only the fish close by bite; the PvE line holds. */
    @GameTest(maxTicks = 20)
    public void aBiteIsTheCallersHit(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        var victim = player(helper, 5.5, 5.5, null);
        try {
            Mob golem = still(helper, EntityTypes.IRON_GOLEM, 5.5, 2.5);
            List<AbstractFish> three = List.of(fish(helper, EntityTypes.COD, 5.5, 3.5), fish(helper, EntityTypes.SALMON, 4.5, 2.5),
                    fish(helper, EntityTypes.COD, 6.5, 2.5));
            AbstractFish far = fish(helper, EntityTypes.COD, 0.5, 6.5);
            var biters = new java.util.ArrayList<>(three);
            biters.add(far);
            float before = golem.getHealth();
            helper.assertTrue(ShoalConch.bite(a, biters, golem), "the fish did not bite a mob");
            helper.assertTrue(Math.abs(before - golem.getHealth() - 3 * ShoalConch.MOB_BITE) < 0.01f,
                    "three close fish should bite a mob for 3, did " + (before - golem.getHealth()));
            helper.assertFalse(golem.hasEffect(MobEffects.POISON), "no pufferfish, yet poison");

            AbstractFish puffer = fish(helper, EntityTypes.PUFFERFISH, 5.5, 4.5);
            victim.setHealth(victim.getMaxHealth());
            before = victim.getHealth();
            helper.assertTrue(ShoalConch.bite(a, List.of(puffer, three.get(0)), victim), "the fish did not bite a player");
            float lost = before - victim.getHealth();
            helper.assertTrue(lost > 0 && lost <= 2 * ShoalConch.PLAYER_BITE + 0.01f, "two fish should bite a player for 1, did " + lost);
            helper.assertTrue(victim.hasEffect(MobEffects.POISON), "a pufferfish did not poison");

            // a Shel'dorian is out of reach, as of the caller's own hand
            victim.removeAllEffects();
            victim.damageCooldownTime = 0;
            RaceTraitsRuntime.assign(victim, PveGameTest.pveTrait());
            helper.assertTrue(Pve.is(victim), "the victim is PvE");
            helper.assertFalse(ShoalConch.bite(a, List.of(puffer, three.get(0)), victim), "the fish bit a Shel'dorian");
            helper.assertFalse(victim.hasEffect(MobEffects.POISON), "a pufferfish poisoned a Shel'dorian");
        } finally {
            RaceTraitsRuntime.assign(victim, null);
        }
        helper.succeed();
    }

    /**
     * With its own swimming left on (a live fish flees players and wanders), a called fish still comes to the caller,
     * chases what the caller hits and bites it, and swims on its own again once the call is over.
     */
    @GameTest(maxTicks = 200)
    public void aLiveFishChasesAndBites(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        AbstractFish cod = helper.spawn(EntityTypes.COD, new Vec3(6.5, 1.5, 6.5));
        wet(cod, true);
        Mob husk = still(helper, EntityTypes.HUSK, 1.5, 6.5);
        var level = helper.getLevel();
        helper.assertValueEqual(ShoalConch.call(a, 6, 7.5, 600), 1, "fish that came");
        helper.runAfterDelay(2, () -> {
            husk.hurtServer(level, level.damageSources().playerAttack(a), 0.5f);
            float hit = husk.getHealth();
            helper.runAfterDelay(120, () -> {
                wet(a, true);
                helper.assertTrue(cod.distanceTo(husk) < 3.5, "the cod did not reach the husk, " + cod.distanceTo(husk) + " away");
                helper.assertTrue(husk.getHealth() < hit, "the cod never bit the husk");
                ShoalConch.dismiss(a.getUUID());
                helper.succeed();
            });
        });
    }

    /** Leaving the water for over a second ends the call (a leap does not); the fish swim on as before. */
    @GameTest(maxTicks = 60)
    public void leavingTheWaterEndsTheCall(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        fish(helper, EntityTypes.COD, 2.5, 2.5);
        helper.assertValueEqual(ShoalConch.call(a, 6, 3, 600), 1, "fish that came");
        helper.runAfterDelay(3, () -> {
            helper.assertValueEqual(ShoalConch.fishOf(a.getUUID()).size(), 1, "the fish left a caller still in water");
            up(helper, a);
            wet(a, false);
            helper.runAfterDelay(5, () -> {
                helper.assertValueEqual(ShoalConch.fishOf(a.getUUID()).size(), 1, "a moment out of the water ended the call");
                helper.runAfterDelay(20, () -> {
                    helper.assertTrue(ShoalConch.fishOf(a.getUUID()).isEmpty(), "the call outlived leaving the water");
                    helper.succeed();
                });
            });
        });
    }

    /**
     * A pufferfish in the shoal stings nobody by touch (it poisons only through the bite, the caller's own hit), and a
     * shoal fish's own swimming stays paused past the game's turn every 5 ticks; both come back when the call ends.
     */
    @GameTest(maxTicks = 40)
    public void aShoalPufferStingsNobodyAndShoalFishStayPaused(GameTestHelper helper) {
        tank(helper);
        var a = player(helper, 1.5, 1.5, null);
        var friend = player(helper, 2.5, 1.5, null);
        var puffer = (net.minecraft.world.entity.animal.fish.Pufferfish) fish(helper, EntityTypes.PUFFERFISH, 1.5, 2.5);
        var wild = (net.minecraft.world.entity.animal.fish.Pufferfish) fish(helper, EntityTypes.PUFFERFISH, 6.5, 6.5);
        helper.assertValueEqual(ShoalConch.call(a, 6, 2, 600), 1, "fish that came");
        helper.assertTrue(ShoalConch.inShoal(puffer) && !ShoalConch.inShoal(wild), "only the called puffer is in the shoal");
        puffer.setPuffState(2);
        float health = friend.getHealth();
        for (var p : List.of(a, friend)) puffer.playerTouch(p);
        helper.assertFalse(a.hasEffect(MobEffects.POISON) || friend.hasEffect(MobEffects.POISON), "a shoal puffer stung by touch");
        helper.assertValueEqual(friend.getHealth(), health, "health after a shoal puffer's touch");
        // the same touch from a puffer outside any shoal still stings, as in the game
        wild.setPuffState(2);
        wild.playerTouch(friend);
        helper.assertTrue(friend.hasEffect(MobEffects.POISON), "a wild puffer no longer stings");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(moveOff(puffer), "a shoal fish swims on its own again within a few ticks");
            ShoalConch.dismiss(a.getUUID());
            helper.assertFalse(moveOff(puffer) || ShoalConch.inShoal(puffer), "a fish stayed paused after the call");
            helper.succeed();
        });
    }

    /** Whether the fish's MOVE goals are switched off now. */
    @SuppressWarnings("unchecked")
    private static boolean moveOff(AbstractFish f) {
        try {
            var goals = ((foundry.mixin.MobGoals) f).foundry$goals();
            var field = net.minecraft.world.entity.ai.goal.GoalSelector.class.getDeclaredField("disabledFlags");
            field.setAccessible(true);
            return ((java.util.Set<net.minecraft.world.entity.ai.goal.Goal.Flag>) field.get(goals))
                    .contains(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The item: Merfolk only, kept on death, one to a stack, from its own recipe; blown in water it calls and recharges
     * 90 seconds; with no fish near the blow is free; out of the water it does nothing.
     */
    @GameTest(maxTicks = 20)
    public void theConchItemCallsInWaterAndIsFreeWithNoFish(GameTestHelper helper) {
        tank(helper);
        var set = foundry.mc.FoundryMod.loaded();
        var def = set.items().get(foundry.core.Ident.parse("kingdoms:shoal_conch"));
        helper.assertTrue(def != null, "the Shoal Conch is not loaded");
        helper.assertValueEqual(def.requirePermission(), "race:azurius", "who may blow it");
        helper.assertTrue(def.keepOnDeath(), "it is not kept on death");
        var item = BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:shoal_conch"));
        helper.assertValueEqual(new ItemStack(item).getMaxStackSize(), 1, "stack size");
        helper.assertTrue(set.recipes().values().stream().anyMatch(r -> r.result().toString().equals("kingdoms:shoal_conch")),
                "no recipe makes the conch");

        // high above the tank, still counted as in water, with no fish for 16 blocks
        var lonely = player(helper, 1.5, 1.5, "kingdoms:shoal_conch");
        TestPerms.grant(lonely, "race:azurius");
        // the client's copy is a goat horn with no instrument: it plays no horn and starts no cooldown of its own
        var client = net.fabricmc.fabric.api.networking.v1.context.PacketContext.supplyWithContext(lonely.connection,
                () -> eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(lonely.getMainHandItem(),
                        net.fabricmc.fabric.api.networking.v1.context.PacketContext.get(), lonely.registryAccess()));
        helper.assertTrue(client.is(net.minecraft.world.item.Items.GOAT_HORN), "the client does not see a goat horn");
        helper.assertFalse(client.has(net.minecraft.core.component.DataComponents.INSTRUMENT), "the client's horn still has an instrument");
        var sky = helper.absoluteVec(new Vec3(1.5, 120, 1.5));
        lonely.snapTo(sky.x, sky.y, sky.z, 0f, 0f);
        wet(lonely, true);
        helper.assertTrue(MechanicHost.fireNamed("Shoal Conch", lonely), "the conch was not blown");
        helper.assertValueEqual(MechanicHost.heldCooldownLeft(lonely, 0), 0L, "a blow no fish answered should be free");

        var caller = player(helper, 6.5, 6.5, "kingdoms:shoal_conch");
        TestPerms.grant(caller, "race:azurius");
        fish(helper, EntityTypes.COD, 6.5, 5.5);
        try {
            helper.assertTrue(MechanicHost.fireNamed("Shoal Conch", caller), "the conch was not blown");
            helper.assertFalse(ShoalConch.fishOf(caller.getUUID()).isEmpty(), "no fish came");
            helper.assertValueEqual(MechanicHost.heldCooldownLeft(caller, 0), 1800L, "the recharge");

            var dry = player(helper, 3.5, 3.5, "kingdoms:shoal_conch");
            TestPerms.grant(dry, "race:azurius");
            up(helper, dry);
            wet(dry, false);
            helper.assertFalse(MechanicHost.fireNamed("Shoal Conch", dry), "the conch was blown out of the water");
            helper.assertTrue(ShoalConch.fishOf(dry.getUUID()).isEmpty(), "fish came to a dry caller");
        } finally {
            ShoalConch.dismiss(caller.getUUID());
        }
        helper.succeed();
    }
}
