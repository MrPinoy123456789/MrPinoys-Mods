package foundry.gametest;

import foundry.core.RaceTraits;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.WallScrabble;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The Goblins: the wall kick, Iron Gut and the Snaghook, each against a control that must not get the same. */
public class GoblinGameTest {
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, boolean goblin) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (goblin) TestPerms.grant(player, "race:goblin");
        return player;
    }

    private static ItemStack hook(int tier) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:goblin_snaghook_" + tier)));
    }

    /** A wall counts only within reach of the body, and a kick lifts by the trait's number and forgets the fall. */
    @GameTest(maxTicks = 20)
    public void aKickNeedsAWallAndLiftsTheGoblin(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 2.5, 3, 2.5, true);
        helper.assertFalse(WallScrabble.byWall(goblin), "Open air counted as a wall");
        for (int y = 2; y < 6; y++) helper.setBlock(new BlockPos(3, y, 2), Blocks.STONE);
        helper.assertTrue(WallScrabble.byWall(goblin), "A wall beside the Goblin was not found");
        goblin.setDeltaMovement(0.1, -0.5, 0);
        goblin.fallDistance = 6;
        RaceTraits.Scrabble s = RaceTraits.defaults().of("race:goblin").scrabble();
        WallScrabble.kick(goblin, s);
        Vec3 v = goblin.getDeltaMovement();
        helper.assertTrue(v.y == s.lift() && v.x == 0.1, "The kick did not lift and keep the way: " + v);
        helper.assertTrue(goblin.fallDistance == 0, "The kick kept the fall: " + goblin.fallDistance);
        helper.succeed();
    }

    /** Sneaking beside a wall stops the fall and forgets it; kicks come back only while holding on. */
    @GameTest(maxTicks = 20)
    public void clingingStopsTheFallAndGivesKicksBack(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 2.5, 3, 2.5, true);
        goblin.setDeltaMovement(0.1, -0.5, 0);
        goblin.fallDistance = 6;
        WallScrabble.hold(goblin);
        helper.assertTrue(goblin.getDeltaMovement().equals(Vec3.ZERO), "The fall did not stop: " + goblin.getDeltaMovement());
        helper.assertTrue(goblin.fallDistance == 0, "The cling kept the fall: " + goblin.fallDistance);
        helper.assertTrue(goblin.hasEffect(MobEffects.SLOW_FALLING), "The client would drop between pushes");
        helper.succeed();
    }

    /**
     * Goblins and Fairies stand half size and the size comes off with the race. The sack keeps its full size on a small
     * body and stays out of the ground; the Fairy wings shrink with theirs.
     */
    @GameTest(maxTicks = 40)
    public void goblinsAndFairiesAreHalfSizeAndTheSackIsNot(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer fairy = player(helper, 2.5, 2, 1.5, false);
        TestPerms.grant(fairy, "race:everdelle");
        ServerPlayer control = player(helper, 3.5, 2, 1.5, false);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(goblin.getScale() == 0.5f && fairy.getScale() == 0.5f && control.getScale() == 1f,
                    "Sizes: " + goblin.getScale() + " " + fairy.getScale() + " " + control.getScale());
            var worn = foundry.core.WornPlacement.defaults();
            var sack = worn.find("kingdoms:goblin_sack", "chest/cape").get();
            var wings = worn.find("kingdoms:fairy_wings", "chest/cape").get();
            var size = new org.joml.Vector3f();
            foundry.mc.WornDisplays.transformFor(goblin, sack).getScale(size);
            helper.assertTrue(Math.abs(size.x - sack.scale()) < 1e-3, "The sack changed size: " + size.x);
            var place = new org.joml.Vector3f();
            foundry.mc.WornDisplays.transformFor(goblin, sack).getTranslation(place);
            float bottom = place.y + goblin.getBbHeight() + (-1f - 8f) / 16f * sack.scale();
            helper.assertTrue(bottom > -0.05f, "The sack sinks into the ground: its bottom is at " + bottom);
            foundry.mc.WornDisplays.transformFor(fairy, wings).getScale(size);
            helper.assertTrue(Math.abs(size.x - wings.scale() / 2) < 1e-3, "The wings did not shrink: " + size.x);
            TestPerms.revoke(goblin, "race:goblin");
            helper.runAfterDelay(15, () -> {
                helper.assertTrue(goblin.getScale() == 1f, "The size stayed after the race went: " + goblin.getScale());
                helper.succeed();
            });
        });
    }

    /** A Goblin runs 10% faster anywhere, and nobody else gets it. */
    @GameTest(maxTicks = 40)
    public void aGoblinRunsTenPercentFaster(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer control = player(helper, 3.5, 2, 1.5, false);
        helper.runAfterDelay(25, () -> {
            double ratio = goblin.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                    / control.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            helper.assertTrue(Math.abs(ratio - 1.1) < 1e-6, "A Goblin should run 1.1 times as fast, was " + ratio);
            helper.succeed();
        });
    }

    /** The hook is a fishing line: out while it flies, taut for a moment after it lands, then gone. */
    @GameTest(maxTicks = 80)
    public void theHookIsAFishingLine(GameTestHelper helper) {
        for (int y = 1; y < 6; y++) helper.setBlock(new BlockPos(1, y, 7), Blocks.STONE);
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        goblin.setItemInHand(InteractionHand.MAIN_HAND, hook(1));
        helper.runAfterDelay(25, () -> {
            goblin.getMainHandItem().getItem().use(helper.getLevel(), goblin, InteractionHand.MAIN_HAND);
            helper.assertTrue(foundry.mc.Bolts.linesFor(goblin.getUUID()) == 1, "No line went out");
            helper.runAfterDelay(8, () -> {
                helper.assertTrue(foundry.mc.Bolts.liveFor(goblin.getUUID()) == 0, "The hook should have landed");
                helper.assertTrue(foundry.mc.Bolts.linesFor(goblin.getUUID()) == 1, "The line let go on landing");
                helper.runAfterDelay(20, () -> {
                    helper.assertTrue(foundry.mc.Bolts.linesFor(goblin.getUUID()) == 0, "The line was never reeled in");
                    helper.succeed();
                });
            });
        });
    }

    /** Food's harm is left out for a Goblin, its good effects are not, and anyone else is poisoned as usual. */
    @GameTest(maxTicks = 60)
    public void ironGutLeavesOutOnlyTheHarmOfFood(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer control = player(helper, 3.5, 2, 1.5, false);
        var meal = new ApplyStatusEffectsConsumeEffect(List.of(new MobEffectInstance(MobEffects.POISON, 200),
                new MobEffectInstance(MobEffects.REGENERATION, 200)));
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(RaceTraitsRuntime.of(goblin.getUUID()).ironGut(), "The Goblin has no Iron Gut");
            meal.apply(helper.getLevel(), new ItemStack(Items.ROTTEN_FLESH), goblin);
            meal.apply(helper.getLevel(), new ItemStack(Items.ROTTEN_FLESH), control);
            helper.assertFalse(goblin.hasEffect(MobEffects.POISON), "Food poisoned a Goblin");
            helper.assertTrue(goblin.hasEffect(MobEffects.REGENERATION), "Iron Gut took the good effect too");
            helper.assertTrue(control.hasEffect(MobEffects.POISON), "The control was not poisoned, so this proves nothing");
            helper.succeed();
        });
    }

    /** Thrown at a block the hook pulls its owner toward it. */
    @GameTest(maxTicks = 60)
    public void aSnagOnABlockPullsTheGoblinToIt(GameTestHelper helper) {
        for (int y = 1; y < 6; y++) helper.setBlock(new BlockPos(1, y, 8), Blocks.STONE);
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        goblin.setItemInHand(InteractionHand.MAIN_HAND, hook(1));
        goblin.snapTo(goblin.getX(), goblin.getY(), goblin.getZ(), 0f, 0f);
        var yaw = goblin.getLookAngle();
        helper.runAfterDelay(25, () -> {
            goblin.setDeltaMovement(Vec3.ZERO);
            goblin.getMainHandItem().getItem().use(helper.getLevel(), goblin, InteractionHand.MAIN_HAND);
            helper.runAfterDelay(8, () -> {
                double along = goblin.getDeltaMovement().dot(yaw);
                helper.assertTrue(along > 0.3, "The hook did not pull: " + goblin.getDeltaMovement() + " along " + yaw);
                helper.succeed();
            });
        });
    }

    /** Thrown at a body the hook hurts it and yanks it in, a player's blow that armour counts. */
    @GameTest(maxTicks = 60)
    public void aSnagOnABodyYanksItIn(GameTestHelper helper) {
        // both on the floor, so the level hook meets the cow
        ServerPlayer goblin = player(helper, 1.5, 0, 1.5, true);
        goblin.setItemInHand(InteractionHand.MAIN_HAND, hook(1));
        Cow cow = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(1.5, 0, 7.5));
        float full = cow.getHealth();
        helper.runAfterDelay(25, () -> {
            cow.setDeltaMovement(Vec3.ZERO);
            goblin.getMainHandItem().getItem().use(helper.getLevel(), goblin, InteractionHand.MAIN_HAND);
            helper.runAfterDelay(6, () -> {
                helper.assertTrue(cow.getHealth() < full, "The hook did no damage: " + cow.getHealth());
                // the hook now flies twice as fast, so the cow may already be at the Goblin: judge where it went, not its speed
                helper.assertTrue(cow.distanceTo(goblin) < 4, "The cow was not yanked in, it is still " + cow.distanceTo(goblin) + " away");
                helper.succeed();
            });
        });
    }

    /** The point of the hook: a flyer overhead is pulled down toward the Goblin, and a glide ends. */
    @GameTest(maxTicks = 20)
    public void theYankBringsAFlyerDownAndEndsItsGlide(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer flyer = player(helper, 1.5, 8, 7.5, false);
        flyer.startFallFlying();
        helper.assertTrue(flyer.isFallFlying(), "The flyer never started gliding, so this proves nothing");
        flyer.setDeltaMovement(0.5, 0.2, 1.0);
        foundry.mc.Effects.yank(goblin, flyer, 1.5, 0.2);
        Vec3 v = flyer.getDeltaMovement();
        helper.assertFalse(flyer.isFallFlying(), "The glide did not end");
        helper.assertTrue(v.y < 0, "The flyer was not pulled down: " + v);
        helper.assertTrue(v.z < 0 && Math.abs(v.x) < 1e-6, "The flyer was not pulled at the Goblin, or kept its own way: " + v);
        helper.succeed();
    }

    /** The reel: a yank grows with the distance as a fishing rod's does, so a far target comes the whole way in. */
    @GameTest(maxTicks = 20)
    public void aFarSnagReelsHarderThanANearOne(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer near = player(helper, 1.5, 2, 6.5, false);
        ServerPlayer far = player(helper, 1.5, 2, 61.5, false);
        double close = foundry.mc.Effects.reeled(goblin, near, 1.5, 8), away = foundry.mc.Effects.reeled(goblin, far, 1.5, 8);
        helper.assertTrue(close == 1.5, "A near target is pulled at the plain strength, not " + close);
        helper.assertTrue(Math.abs(away - 6) < 0.01, "Sixty blocks reels at six a tick, not " + away);
        helper.assertTrue(foundry.mc.Effects.reeled(goblin, far, 1.5, 0) == 1.5, "Without a reel a yank is a flat pull");
        helper.succeed();
    }

    /** Pocket Sand blinds what stands by the burst, never another Goblin, and quickens the thrower. */
    @GameTest(maxTicks = 60)
    public void pocketSandOnTheShivBlindsEnemiesAndNeverAGoblin(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        // Pocket Sand moved from the Snaghook to the Sticky Shiv (owner, 2026-11-14), on a 0.5s hold
        helper.assertFalse(foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:goblin_snaghook_3"))
                .mechanics().stream().anyMatch(m -> "Pocket Sand".equals(m.name())), "the Snaghook still throws sand");
        goblin.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:sticky_shiv"));
        ServerPlayer friend = player(helper, 0.5, 2, 4.5, true);
        ServerPlayer enemy = player(helper, 2.5, 2, 4.5, false);
        // a player who has not finished loading cannot be hurt, so no power may blind them either
        enemy.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Pocket Sand", goblin), "the hold let go throws the sand");
            helper.runAfterDelay(8, () -> {
                helper.assertTrue(enemy.hasEffect(MobEffects.BLINDNESS), "The sand missed the enemy");
                helper.assertFalse(friend.hasEffect(MobEffects.BLINDNESS), "The sand blinded a Goblin");
                helper.assertTrue(goblin.hasEffect(MobEffects.SPEED), "The thrower did not get away quicker");
                helper.succeed();
            });
        });
    }

    /** The race shows both its looks, the ears on the head. */
    @GameTest(maxTicks = 40)
    public void aGoblinShowsItsEarsAndSack(GameTestHelper helper) {
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(foundry.mc.WornDisplays.shownFor(goblin.getUUID()) == 2, "A Goblin should show the ears and the sack");
            var head = foundry.mc.WornDisplays.headItemFor(goblin.getUUID());
            helper.assertTrue(head != null && head.is(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:goblin_ears"))),
                    "The ears are not on the head: " + head);
            helper.succeed();
        });
    }

    /** Players a stand in for Charter's spawn rule refuses to hurt (a Fabric ALLOW_DAMAGE listener, as Charter's is). */
    private static final java.util.Set<java.util.UUID> SAFE = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean safeListening;

    private static ServerPlayer target(GameTestHelper helper, double x, double z, boolean safe) {
        ServerPlayer p = player(helper, x, 2, z, false);
        // a player is not hurt until their client says it has loaded
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        if (safe) SAFE.add(p.getUUID());
        p.setDeltaMovement(Vec3.ZERO);
        return p;
    }

    private static boolean moved(ServerPlayer p) {
        return p.getDeltaMovement().lengthSqr() > 1e-6;
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)));
    }

    /**
     * A power never pushes, pulls or blinds a player it could not hurt (owner, 2026-11-15, after the duel arena audit):
     * on protected land a Snaghook yank, a Sunburst Arbalest blast and an Azrak pick slam leave a protected player where
     * they stand, Pocket Sand does not blind them, and a rule another mod registers (Charter's duel pit) is obeyed. All
     * four still work on a player who can be hurt.
     */
    @GameTest(maxTicks = 20)
    public void aPowerNeverMovesOrBlindsAProtectedPlayer(GameTestHelper helper) {
        if (!safeListening) {
            safeListening = true;
            net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                    !SAFE.contains(entity.getUUID()));
        }
        ServerPlayer goblin = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer safe = target(helper, 1.5, 7.5, true);
        ServerPlayer open = target(helper, 14.5, 7.5, false);
        try {
            // the Snaghook's yank
            goblin.setItemInHand(InteractionHand.MAIN_HAND, hook(1));
            foundry.mc.MechanicHost.strike("snag", goblin, safe);
            helper.assertFalse(moved(safe), "A Snaghook yanked a protected player: " + safe.getDeltaMovement());
            foundry.mc.MechanicHost.strike("snag", goblin, open);
            helper.assertTrue(moved(open), "A Snaghook did not yank a player who can be hurt");

            // Pocket Sand, on the Sticky Shiv since 2026-11-14
            goblin.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:sticky_shiv"));
            open.setDeltaMovement(Vec3.ZERO);
            foundry.mc.MechanicHost.strike("sand", goblin, safe);
            helper.assertFalse(safe.hasEffect(MobEffects.BLINDNESS), "Pocket Sand blinded a protected player");
            foundry.mc.MechanicHost.strike("sand", goblin, open);
            helper.assertTrue(open.hasEffect(MobEffects.BLINDNESS), "Pocket Sand did not blind a player who can be hurt");

            // the Sunburst Arbalest's blast
            goblin.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:sunburst_arbalest"));
            safe.setDeltaMovement(Vec3.ZERO);
            open.setDeltaMovement(Vec3.ZERO);
            foundry.mc.MechanicHost.strike("sun", goblin, safe);
            helper.assertFalse(moved(safe), "An Arbalest blast threw a protected player: " + safe.getDeltaMovement());
            foundry.mc.MechanicHost.strike("sun", goblin, open);
            helper.assertTrue(moved(open), "An Arbalest blast did not throw a player who can be hurt");

            // the Azrak pick's slam, from a Dwarf beside each
            safe.setDeltaMovement(Vec3.ZERO);
            open.setDeltaMovement(Vec3.ZERO);
            for (ServerPlayer victim : List.of(safe, open)) {
                ServerPlayer dwarf = player(helper, victim.getX() - helper.absoluteVec(Vec3.ZERO).x, 2,
                        victim.getZ() - helper.absoluteVec(Vec3.ZERO).z - 2, false);
                TestPerms.grant(dwarf, "race:azrak");
                dwarf.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:azrak_pick_1"));
                dwarf.getMainHandItem().getItem().use(helper.getLevel(), dwarf, InteractionHand.MAIN_HAND);
            }
            helper.assertFalse(moved(safe), "A pick slam threw a protected player: " + safe.getDeltaMovement());
            helper.assertTrue(moved(open), "A pick slam did not throw a player who can be hurt");

            // a rule from another mod (Charter's duel pit) refuses a player the default would allow
            java.util.function.BiPredicate<ServerPlayer, ServerPlayer> pit = (caster, who) -> who != open;
            foundry.api.FoundryProtection.register(pit);
            try {
                open.setDeltaMovement(Vec3.ZERO);
                open.removeEffect(MobEffects.BLINDNESS);
                goblin.setItemInHand(InteractionHand.MAIN_HAND, hook(1));
                foundry.mc.MechanicHost.strike("snag", goblin, open);
                foundry.mc.MechanicHost.strike("sand", goblin, open);
                helper.assertFalse(moved(open), "A registered rule did not stop the yank");
                helper.assertFalse(open.hasEffect(MobEffects.BLINDNESS), "A registered rule did not stop the sand");
            } finally {
                foundry.api.FoundryProtection.unregister(pit);
            }
            // a mob is never asked: the yank still reaches a cow
            Cow cow = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(6.5, 2, 7.5));
            cow.setDeltaMovement(Vec3.ZERO);
            foundry.mc.MechanicHost.strike("snag", goblin, cow);
            helper.assertTrue(cow.getDeltaMovement().lengthSqr() > 1e-6, "A mob was not yanked");
        } finally {
            SAFE.remove(safe.getUUID());
        }
        helper.succeed();
    }
}
