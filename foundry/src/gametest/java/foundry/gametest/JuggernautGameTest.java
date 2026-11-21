package foundry.gametest;

import foundry.mc.FairyFlight;
import foundry.mc.Juggernaut;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The Juggernaut fights on foot (owner, 2026-11-21): while Charter's tag {@code charter.juggernaut} is on a player, a
 * Fairy or Fae gets no arming, no glide opened and no wingbeat, and a wing dash race gets no dash. An untagged player
 * beside them still does, so each test proves something.
 */
public final class JuggernautGameTest {
    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, String race, double x, boolean tagged) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(p, race);
        TestPerms.grant(p, race);
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        if (tagged) p.addTag(Juggernaut.TAG);
        return p;
    }

    private static void keys(ServerPlayer p, boolean jump, boolean sneak) {
        FairyBalanceGameTest.keys(p, jump, sneak);
    }

    private static void lift(GameTestHelper helper, ServerPlayer p, double x, double up) {
        var at = helper.absoluteVec(new Vec3(x, 2 + up, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        p.setOnGround(up <= 0);
        p.setDeltaMovement(Vec3.ZERO);
    }

    /**
     * Crouch, jump, then jump in the air: the untagged Fairy arms, takes off and beats; the tagged Fairy and Fae never
     * arm, no glide opens, and even in a glide forced open a press spends no beat.
     */
    @GameTest(maxTicks = 40)
    public void aJuggernautFairyOrFaeGetsNoWings(GameTestHelper helper) {
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 3; z++) {
                helper.setBlock(x, 1, z, Blocks.STONE);
                for (int y = 2; y < 12; y++) helper.setBlock(x, y, z, Blocks.AIR);
            }
        }
        double[] xs = {1.5, 3.5, 5.5};
        ServerPlayer free = player(helper, "race:everdelle", xs[0], false);
        ServerPlayer fairy = player(helper, "race:everdelle", xs[1], true);
        ServerPlayer fae = player(helper, "race:faeloria", xs[2], true);
        ServerPlayer[] all = {free, fairy, fae};
        for (int i = 0; i < 3; i++) lift(helper, all[i], xs[i], 0);
        helper.runAfterDelay(2, () -> { for (var p : all) keys(p, false, true); });
        helper.runAfterDelay(3, () -> { for (var p : all) keys(p, false, false); });
        helper.runAfterDelay(4, () -> { for (var p : all) keys(p, true, false); });
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(FairyFlight.armed(free), "crouch then jump did not arm the free Fairy, so the test proves nothing");
            helper.assertFalse(FairyFlight.armed(fairy), "a Juggernaut Fairy's wings armed");
            helper.assertFalse(FairyFlight.armed(fae), "a Juggernaut Fae's wings armed");
            for (int i = 0; i < 3; i++) {
                lift(helper, all[i], xs[i], 6);
                keys(all[i], false, false);
            }
        });
        helper.runAfterDelay(7, () -> {
            for (var p : all) {
                p.setOnGround(false);
                keys(p, true, false);
            }
            helper.assertTrue(free.tryToStartFallFlying() && free.isFallFlying(), "the free Fairy did not take off");
            helper.assertFalse(FairyFlight.mayOpen(fairy) || FairyFlight.mayOpen(fae), "a Juggernaut's wings may open");
            helper.assertFalse(fairy.tryToStartFallFlying(), "a Juggernaut Fairy took off");
            // as if a glide got open some other way: a press still beats nothing
            fairy.startFallFlying();
            fae.startFallFlying();
        });
        helper.runAfterDelay(8, () -> {
            helper.assertValueEqual(FairyFlight.beatsLeft(free), 2, "the free Fairy's press did not beat");
            helper.assertValueEqual(FairyFlight.beatsLeft(fairy), 3, "a Juggernaut Fairy beat her wings");
            helper.assertValueEqual(FairyFlight.beatsLeft(fae), 3, "a Juggernaut Fae beat their wings");
            helper.assertFalse(FairyFlight.flappedWithin(fairy, 5) || FairyFlight.flappedWithin(fae, 5), "a Juggernaut flapped");
            for (var p : all) keys(p, false, false);
        });
        helper.runAfterDelay(12, () -> { for (var p : all) { p.setOnGround(false); keys(p, true, false); } });
        helper.runAfterDelay(13, () -> {
            helper.assertValueEqual(FairyFlight.beatsLeft(fairy), 3, "a Juggernaut Fairy's second press beat");
            helper.assertValueEqual(FairyFlight.beatsLeft(fae), 3, "a Juggernaut Fae's second press beat");
            for (var p : all) p.removeTag(Juggernaut.TAG);
            helper.succeed();
        });
    }

    /** The wing dash: a tagged Shel'dorian's jump in the air fires no dash and has no slow fall; an untagged one dashes. */
    @GameTest(maxTicks = 80)
    public void aJuggernautGetsNoWingDash(GameTestHelper helper) {
        var jug = player(helper, "race:shel_dorian", 1.5, true);
        var free = player(helper, "race:shel_dorian", 4.5, false);
        int[] before = new int[2];
        helper.runAfterDelay(30, () -> {
            var a = foundry.mc.DoubleJump.dashOf(jug.getUUID());
            var b = foundry.mc.DoubleJump.dashOf(free.getUUID());
            helper.assertTrue(a != null && b != null, "the Shel'dorian have no wing dash");
            for (var p : new ServerPlayer[] {jug, free}) {
                var at = p.position();
                p.snapTo(at.x, at.y + 4, at.z, 0f, 0f);
                p.setOnGround(false);
                p.setDeltaMovement(0, -0.2, 0);
                p.fallDistance = 2;
                keys(p, false, false);
            }
            before[0] = a.charges();
            before[1] = b.charges();
        });
        helper.runAfterDelay(32, () -> { keys(jug, true, false); keys(free, true, false); });
        helper.runAfterDelay(34, () -> {
            keys(jug, false, false);
            keys(free, false, false);
            var a = foundry.mc.DoubleJump.dashOf(jug.getUUID());
            var b = foundry.mc.DoubleJump.dashOf(free.getUUID());
            helper.assertTrue(b.charges() < before[1], "the free player's jump fired no dash, so the test proves nothing");
            helper.assertValueEqual(a.charges(), before[0], "a Juggernaut's wing dash fired");
            helper.assertFalse(foundry.mc.DoubleJump.dashedWithin(jug, 5), "the Juggernaut dashed");
            helper.assertFalse(jug.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "a Juggernaut floats down");
            jug.removeTag(Juggernaut.TAG);
            helper.succeed();
        });
    }
}
