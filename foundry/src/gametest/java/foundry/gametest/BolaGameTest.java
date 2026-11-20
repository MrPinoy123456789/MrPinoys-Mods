package foundry.gametest;

import foundry.mc.Bola;
import foundry.mc.Bolts;
import foundry.mc.MechanicHost;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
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
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The bola (owner, 2026-11-20: "build the bola but as a consumable, it also slows", then "all defaults"): a hit shuts a
 * flyer's wings for 5s (no glide, wingbeat, wing dash or double jump, an elytra too) with no Slow Falling, slows for 3s
 * (Slowness II) on the ground too, does 1 damage, and then the wings cannot be shut again for 8s. A raised shield stops
 * it; it never lands on a Shel'dorian (the PvE line); a mob is only slowed. Each throw uses one up, a second apart.
 */
public final class BolaGameTest {
    /** Players can be hurt once their first 60 ticks are over. */
    private static final int HURTABLE = 70;

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, String race) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (race != null) {
            foundry.mc.RaceTraitsRuntime.assignNode(p, race);
            TestPerms.grant(p, race);
        }
        return p;
    }

    private static ServerPlayer thrower(GameTestHelper helper, double x) {
        var p = player(helper, x, 2, 1.5, null);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:bola"), 3));
        return p;
    }

    private static void keys(ServerPlayer p, boolean jump) {
        p.connection.handlePlayerInput(new net.minecraft.network.protocol.game.ServerboundPlayerInputPacket(
                new net.minecraft.world.entity.player.Input(false, false, false, false, jump, false, false)));
    }

    private static boolean canGlide(LivingEntity e) {
        try {
            var m = LivingEntity.class.getDeclaredMethod("canGlide");
            m.setAccessible(true);
            return (boolean) m.invoke(e);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean slowedTwo(LivingEntity e) {
        var s = e.getEffect(MobEffects.SLOWNESS);
        return s != null && s.getAmplifier() == 1 && s.getDuration() > 50 && s.getDuration() <= 60;
    }

    /**
     * A Fairy gliding on an elytra is struck: the glide stops at once, no new one opens (nor a glide the server opens),
     * there is no Slow Falling, Slowness II for 3s, and 1 damage. After 5s the wings open, and for 8s a second bola slows
     * but does not shut them; after that it shuts them again.
     */
    @GameTest(maxTicks = 400)
    public void aBolaDropsAGliderThenCannotChainGroundThem(GameTestHelper helper) {
        var thrower = thrower(helper, 1.5);
        var fairy = player(helper, 4.5, 8, 4.5, "race:everdelle");
        fairy.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        long[] hitAt = new long[1];
        helper.runAfterDelay(HURTABLE, () -> {
            fairy.setOnGround(false);
            fairy.startFallFlying();
            helper.assertTrue(fairy.isFallFlying() && canGlide(fairy), "the Fairy is not gliding before the bola");
            float before = fairy.getHealth();
            helper.assertTrue(MechanicHost.strike("bola", thrower, fairy), "the bola has a hit");
            hitAt[0] = helper.getLevel().getServer().getTickCount();
            helper.assertFalse(fairy.isFallFlying(), "the glide did not stop");
            helper.assertTrue(Bola.shut(fairy), "the wings are not shut");
            helper.assertFalse(fairy.tryToStartFallFlying(), "a glide opens with the wings shut");
            // a glide under way is never refused by the crouch rule, so only the bola can refuse this one
            fairy.startFallFlying();
            helper.assertFalse(canGlide(fairy), "a glide under way carries on with the wings shut");
            fairy.stopFallFlying();
            helper.assertFalse(foundry.mc.FairyFlight.mayOpen(fairy), "the server would open the wings itself");
            helper.assertFalse(fairy.hasEffect(MobEffects.SLOW_FALLING), "a bola drops them, no Slow Falling");
            helper.assertTrue(slowedTwo(fairy), "not Slowness II for 3s: " + fairy.getEffect(MobEffects.SLOWNESS));
            float lost = before - fairy.getHealth();
            helper.assertTrue(lost > 0.9f && lost < 1.1f, "1 damage, lost " + lost);
        });
        helper.runAfterDelay(HURTABLE + 5 * 20 + 2, () -> {
            helper.assertFalse(Bola.shut(fairy), "the wings stayed shut past 5s");
            fairy.setOnGround(false);
            fairy.startFallFlying();
            helper.assertTrue(canGlide(fairy), "a glide is still refused after 5s");
            fairy.stopFallFlying();
            helper.assertTrue(Bola.immune(fairy), "no window after the wings open");
            fairy.removeAllEffects();
            fairy.damageCooldownTime = 0;
            MechanicHost.strike("bola", thrower, fairy);
            helper.assertFalse(Bola.shut(fairy), "a bola in the 8s window shut the wings again");
            helper.assertTrue(slowedTwo(fairy), "a bola in the window still slows");
        });
        helper.runAfterDelay(HURTABLE + 13 * 20 + 4, () -> {
            helper.assertFalse(Bola.immune(fairy), "the window lasted past 8s");
            MechanicHost.strike("bola", thrower, fairy);
            helper.assertTrue(Bola.shut(fairy), "after the window a bola shuts the wings again");
            helper.succeed();
        });
    }

    /**
     * While shut, a jump in the air fires no wing dash (a free player beside them does) and the slow fall between dashes
     * is off.
     */
    @GameTest(maxTicks = 120)
    public void shutWingsFireNoWingDash(GameTestHelper helper) {
        var shut = player(helper, 1.5, 6, 1.5, "race:shel_dorian");
        var free = player(helper, 4.5, 6, 1.5, "race:shel_dorian");
        int[] before = new int[2];
        helper.runAfterDelay(30, () -> {
            var a = foundry.mc.DoubleJump.dashOf(shut.getUUID());
            var b = foundry.mc.DoubleJump.dashOf(free.getUUID());
            helper.assertTrue(a != null && b != null, "the Shel'dorian have no wing dash");
            helper.assertTrue(Bola.shutWings(shut, 100, 160), "the wings did not shut");
            for (var p : new ServerPlayer[] {shut, free}) {
                p.setOnGround(false);
                p.setDeltaMovement(0, -0.2, 0);
                p.fallDistance = 2;
            }
            before[0] = a.charges();
            before[1] = b.charges();
            keys(shut, false);
            keys(free, false);
        });
        helper.runAfterDelay(32, () -> {
            keys(shut, true);
            keys(free, true);
        });
        helper.runAfterDelay(34, () -> {
            keys(shut, false);
            keys(free, false);
            var a = foundry.mc.DoubleJump.dashOf(shut.getUUID());
            var b = foundry.mc.DoubleJump.dashOf(free.getUUID());
            helper.assertTrue(b.charges() < before[1], "the free player's jump fired no dash, so the test proves nothing");
            helper.assertValueEqual(a.charges(), before[0], "a wing dash fired with the wings shut");
            helper.assertFalse(foundry.mc.DoubleJump.dashedWithin(shut, 5), "the shut player dashed");
            helper.succeed();
        });
    }

    /** A shield raised toward the thrower stops the whole bola: no damage, no slow, the wings stay open. */
    @GameTest(maxTicks = 120)
    public void aRaisedShieldStopsTheBola(GameTestHelper helper) {
        var thrower = thrower(helper, 1.5);
        var guard = player(helper, 1.5, 2, 5.5, "race:everdelle");
        helper.runAfterDelay(HURTABLE, () -> {
            guard.setYRot(180f);
            guard.setYHeadRot(180f);
            guard.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            guard.startUsingItem(InteractionHand.OFF_HAND);
            try {
                var f = LivingEntity.class.getDeclaredField("useItemRemaining");
                f.setAccessible(true);
                f.setInt(guard, f.getInt(guard) - 20);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            helper.assertTrue(guard.isBlocking(), "the shield is not raised");
            float before = guard.getHealth();
            MechanicHost.strike("bola", thrower, guard);
            helper.assertFalse(Bola.shut(guard), "the wings shut through a shield");
            helper.assertFalse(guard.hasEffect(MobEffects.SLOWNESS), "slowed through a shield");
            helper.assertTrue(guard.getHealth() >= before, "hurt through a shield");
            helper.succeed();
        });
    }

    /** Each throw uses one bola and the next waits a second; a creative player keeps theirs. */
    @GameTest(maxTicks = 60)
    public void aThrowUsesOneUpAndWaitsASecond(GameTestHelper helper) {
        var level = helper.getLevel();
        var thrower = thrower(helper, 1.5);
        var bola = item("kingdoms:bola");
        bola.use(level, thrower, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(thrower.getUUID()), 1, "one bola in the air");
        helper.assertValueEqual(thrower.getMainHandItem().getCount(), 2, "one bola used up");
        bola.use(level, thrower, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(thrower.getMainHandItem().getCount(), 2, "a second throw inside the second");
        helper.assertValueEqual(bola.getDefaultMaxStackSize(), 16, "a bola stack is not 16");
        var builder = thrower(helper, 4.5);
        builder.setGameMode(GameType.CREATIVE);
        bola.use(level, builder, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(builder.getMainHandItem().getCount(), 3, "a creative player used one up");
        helper.runAfterDelay(22, () -> {
            bola.use(level, thrower, InteractionHand.MAIN_HAND);
            helper.assertValueEqual(thrower.getMainHandItem().getCount(), 1, "a throw a second later was refused");
            helper.succeed();
        });
    }

    /** Across the PvE line nothing lands: a Shel'dorian is not hurt, slowed or grounded. */
    @GameTest(maxTicks = 120)
    public void aBolaNeverLandsOnAShelDorian(GameTestHelper helper) {
        var thrower = thrower(helper, 1.5);
        var farmer = player(helper, 1.5, 2, 4.5, null);
        helper.runAfterDelay(HURTABLE, () -> {
            // set just before the throw: the race lookup every half second would put it back
            foundry.mc.RaceTraitsRuntime.assign(farmer, PveGameTest.pveTrait());
            helper.assertTrue(foundry.mc.Pve.apart(thrower, farmer), "the farmer is not across the PvE line");
            float before = farmer.getHealth();
            MechanicHost.strike("bola", thrower, farmer);
            helper.assertFalse(Bola.shut(farmer), "a Shel'dorian's wings shut");
            helper.assertFalse(farmer.hasEffect(MobEffects.SLOWNESS), "a Shel'dorian was slowed");
            helper.assertTrue(farmer.getHealth() >= before, "a Shel'dorian was hurt");
            foundry.mc.RaceTraitsRuntime.assign(farmer, null);
            helper.succeed();
        });
    }

    /** A mob is slowed (Slowness II, 3s) and takes its 1 damage less armour; nothing else. */
    @GameTest(maxTicks = 20)
    public void aMobIsOnlySlowed(GameTestHelper helper) {
        var thrower = thrower(helper, 1.5);
        Mob husk = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(1.5, 2, 4.5));
        husk.setNoAi(true);
        float before = husk.getHealth();
        MechanicHost.strike("bola", thrower, husk);
        helper.assertTrue(slowedTwo(husk), "the mob is not Slowness II for 3s");
        float lost = before - husk.getHealth();
        helper.assertTrue(lost > 0.8f && lost <= 1f, "about 1 damage, lost " + lost);
        helper.assertFalse(husk.hasEffect(MobEffects.SLOW_FALLING), "a mob got Slow Falling");
        helper.succeed();
    }
}
