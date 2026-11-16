package foundry.gametest;

import foundry.mc.ElytraSmash;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Elytra height is no mace smash (owner, 2026-11-09): glide, take the elytra off in the air and dive, and the blow is
 * a plain mace blow; land, and a fall smashes as before. A sword's critical hit is left alone.
 */
public final class ElytraSmashGameTest {
    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setOnGround(false);
        return player;
    }

    private static LivingEntity target(GameTestHelper helper, double x, double z) {
        var zombie = (net.minecraft.world.entity.Mob) helper.spawn(EntityTypes.ZOMBIE, new Vec3(x, 2, z));
        zombie.setNoAi(true);
        return zombie;
    }

    /** What one blow took off the target, from a fall of {@code fall} blocks. */
    private static float blow(ServerPlayer player, LivingEntity target, double fall) {
        player.fallDistance = fall;
        float before = target.getHealth();
        player.attack(target);
        return before - target.getHealth();
    }

    @GameTest(maxTicks = 40)
    public void elytraHeightIsNoSmashUntilTheyLand(GameTestHelper helper) {
        var diver = player(helper, 1.5, 1.5);
        var control = player(helper, 6.5, 1.5);
        var first = target(helper, 2.5, 3.5);
        var plain = target(helper, 7.5, 3.5);
        var smashed = target(helper, 4.5, 5.5);
        var afterLanding = target(helper, 2.5, 6.5);
        // the diver glides on an elytra, then swaps it for a chestplate in the air and pulls out a mace
        diver.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        diver.startFallFlying();
        ElytraSmash.observe(diver);
        helper.assertTrue(ElytraSmash.glided(diver), "a glide marks the diver");
        diver.stopFallFlying();
        diver.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        diver.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MACE));
        ElytraSmash.observe(diver);
        helper.assertTrue(ElytraSmash.glided(diver), "taking the elytra off in the air keeps the mark");
        control.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MACE));

        float dive = blow(diver, first, 10);
        float still = blow(control, plain, 0);
        float fall = blow(control, smashed, 10);
        helper.assertTrue(Math.abs(dive - still) < 0.01f, "the dive smashed: " + dive + " against a plain blow's " + still);
        helper.assertTrue(fall > still + 3, "a plain fall should smash: " + fall + " against " + still);
        helper.assertValueEqual(diver.fallDistance, 10.0, "the fall is given back, so the landing still hurts");

        // landed: the mark is gone, and a fall from a ledge smashes again
        diver.setOnGround(true);
        ElytraSmash.observe(diver);
        helper.assertFalse(ElytraSmash.glided(diver), "landing clears the mark");
        diver.setOnGround(false);
        ElytraSmash.observe(diver);
        float ledge = blow(diver, afterLanding, 3);
        helper.assertTrue(ledge > still + 3, "after landing a 3 block fall should smash: " + ledge + " against " + still);
        helper.succeed();
    }

    /** Only a mace is judged: a glided player's sword keeps the fall, so its critical hit is untouched. */
    @GameTest(maxTicks = 20)
    public void aSwordsCriticalHitIsLeftAlone(GameTestHelper helper) {
        var diver = player(helper, 1.5, 1.5);
        diver.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        diver.startFallFlying();
        ElytraSmash.observe(diver);
        diver.stopFallFlying();
        diver.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        diver.fallDistance = 4;
        helper.assertTrue(Double.isNaN(ElytraSmash.begin(diver)), "a sword blow was judged");
        helper.assertValueEqual(diver.fallDistance, 4.0, "the sword kept its fall");
        diver.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MACE));
        double held = ElytraSmash.begin(diver);
        helper.assertValueEqual(diver.fallDistance, 0.0, "a mace blow reads no fall");
        ElytraSmash.end(diver, held);
        helper.assertValueEqual(diver.fallDistance, 4.0, "and the fall comes back after it");
        helper.succeed();
    }

    /** Glides through vanilla's own glide tick, where the refusal of a glide under way happens. */
    private static void glideTick(ServerPlayer player) {
        try {
            var m = LivingEntity.class.getDeclaredMethod("updateFallFlying");
            m.setAccessible(true);
            m.invoke(player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Elytras fly for the Fairies only: a Dwarf and a player of no race cannot start a glide; a Fairy can. */
    @GameTest(maxTicks = 20)
    public void onlyFairiesFlyElytras(GameTestHelper helper) {
        var dwarf = player(helper, 1.5, 1.5);
        var nobody = player(helper, 3.5, 1.5);
        var fairy = player(helper, 5.5, 1.5);
        foundry.mc.RaceTraitsRuntime.assignNode(dwarf, "race:azrak");
        foundry.mc.RaceTraitsRuntime.assignNode(fairy, "race:everdelle");
        // the race scan clears a node the player has no permission for, and the glide check below waits two ticks
        TestPerms.grant(dwarf, "race:azrak");
        TestPerms.grant(fairy, "race:everdelle");
        for (var p : new ServerPlayer[] {dwarf, nobody, fairy}) p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        // a Fairy's wings open only after a crouch just before (owner, 2026-11-15)
        fairy.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        FairyBalanceGameTest.keys(fairy, false, true);
        helper.runAfterDelay(2, () -> {
        helper.assertFalse(dwarf.tryToStartFallFlying() || dwarf.isFallFlying(), "a Dwarf glided on an elytra");
        helper.assertFalse(nobody.tryToStartFallFlying() || nobody.isFallFlying(), "a player of no race glided on an elytra");
        helper.assertTrue(foundry.mc.ElytraRaces.mayGlide(fairy), "a Fairy may fly an elytra");
        helper.assertTrue(fairy.tryToStartFallFlying() && fairy.isFallFlying(), "a Fairy glides on an elytra");
        helper.assertTrue(dwarf.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the Dwarf still wears the elytra");
        // a Fairy's elytra height is no smash either
        ElytraSmash.observe(fairy);
        helper.assertTrue(ElytraSmash.glided(fairy), "a Fairy's elytra glide marks them for the smash rule");
        helper.succeed();
        });
    }

    /** A glide under way when the rule takes hold stops at the next glide tick, and the player floats down safely. */
    @GameTest(maxTicks = 20)
    public void aGlideUnderWayStopsSafely(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5);
        foundry.mc.RaceTraitsRuntime.assignNode(human, "race:aurelia");
        human.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        human.startFallFlying();
        human.fallDistance = 30;
        glideTick(human);
        helper.assertFalse(human.isFallFlying(), "the glide went on");
        helper.assertTrue(foundry.mc.ElytraRaces.floating(human), "the stopped glider is not being let down");
        helper.assertTrue(human.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "no Slow Falling after the stop");
        helper.assertTrue(human.fallDistance == 0, "the height still counts for a fall: " + human.fallDistance);
        helper.succeed();
    }
}
