package foundry.gametest;

import foundry.mc.GliderView;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * A Fae or Fairy's own client is shown their wings without the glider while unarmed (owner, 2026-11-18: "the elytra is
 * stopping the crit by activating the wings"), so a jump in the air during a crit hop never starts a glide. Armed by a
 * crouch, the glider is back before the jump; a jump that beats it is opened by the server.
 */
public final class GliderViewGameTest {
    @SuppressWarnings("removal")
    private static ServerPlayer fae(GameTestHelper helper, double x) {
        return winged(helper, x, "race:faeloria");
    }

    /** A Fairy: the default elytra rules (elytra.json missing in the test world) let only Fairies glide. */
    private static ServerPlayer fairy(GameTestHelper helper, double x) {
        return winged(helper, x, "race:everdelle");
    }

    @SuppressWarnings("removal")
    private static ServerPlayer winged(GameTestHelper helper, double x, String race) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(p, race);
        TestPerms.grant(p, race);
        foundry.mc.Wings.wingedForTest(p.getUUID(), true);
        foundry.mc.WingArmour.dress(p);
        // the fix is behind race_traits.json "hide_glider_unarmed", off by default: on for these players
        GliderView.forceForTest(p.getUUID(), true);
        return p;
    }

    private static void keys(ServerPlayer p, boolean jump, boolean sneak) {
        p.connection.handlePlayerInput(new net.minecraft.network.protocol.game.ServerboundPlayerInputPacket(
                new net.minecraft.world.entity.player.Input(false, false, false, false, jump, sneak, false)));
    }

    private static void lift(GameTestHelper helper, ServerPlayer p, double x, double up) {
        var at = helper.absoluteVec(new Vec3(x, 2 + up, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        p.setOnGround(up <= 0);
        p.setDeltaMovement(Vec3.ZERO);
    }

    /**
     * Unarmed: the wings are served to their own client without the glider (the server's stack keeps it), and a jump in
     * the air then a full strength sword hit is a crit through the real attack path, 1.5 times the blow.
     */
    @GameTest(maxTicks = 40)
    public void anUnarmedHopKeepsItsCrit(GameTestHelper helper) {
        var p = fae(helper, 1.5);
        Mob golem = (Mob) helper.spawn(EntityTypes.IRON_GOLEM, new Vec3(1.5, 2, 3.5));
        golem.setNoAi(true);
        helper.runAfterDelay(2, () -> {
            var chest = p.getItemBySlot(EquipmentSlot.CHEST);
            helper.assertTrue(chest.has(DataComponents.GLIDER), "the Fae has no wings with a glider on the server: " + chest);
            helper.assertTrue(GliderView.stripped(p.getUUID()) && GliderView.strips(p, chest),
                    "the unarmed Fae's own client is still shown a glider");
            lift(helper, p, 1.5, 1.2);
            keys(p, true, false);
        });
        helper.runAfterDelay(3, () -> {
            helper.assertFalse(p.isFallFlying(), "an unarmed jump in the air opened the wings");
            p.setOnGround(false);
            p.fallDistance = 0.8;
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            RaceArmsGameTest.ready(p);
            float before = golem.getHealth();
            p.attack(golem);
            float lost = before - golem.getHealth();
            helper.assertTrue(Math.abs(lost - 9f) < 0.01f, "the hop's hit is no crit: the 6 sword took " + lost + ", want 9");
            helper.succeed();
        });
    }

    /**
     * What the stripped player's own client is sent for armoured wings made from an enchanted, trimmed, named, worn
     * netherite chestplate: the same stack in every component but the glider and the served copy mark (custom data), and
     * the mark makes CreativeSlotGuard refuse it if a creative client sends it back. The server's stack is untouched.
     */
    @GameTest(maxTicks = 20)
    public void theServedWingsDifferOnlyInTheGlider(GameTestHelper helper) {
        var p = fae(helper, 5.5);
        var level = helper.getLevel();
        var plate = new ItemStack(Items.NETHERITE_CHESTPLATE);
        plate.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION), 4);
        plate.set(DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(
                level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL)
                        .getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD),
                level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN)
                        .getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.COAST)));
        plate.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Wingplate"));
        plate.setDamageValue(37);
        p.setItemSlot(EquipmentSlot.CHEST, plate);
        foundry.mc.WingArmour.dress(p);
        GliderView.update(p, level.getServer().getTickCount());
        var real = p.getItemBySlot(EquipmentSlot.CHEST);
        helper.assertTrue(real.is(Items.ELYTRA) && real.has(DataComponents.GLIDER) && GliderView.stripped(p.getUUID()),
                "the chestplate did not become stripped armoured wings: " + real);
        var served = GliderView.view(p, real);
        helper.assertTrue(served.is(Items.ELYTRA), "the client is sent another item: " + served);
        helper.assertFalse(served.has(DataComponents.GLIDER), "the client is still sent the glider");
        for (var type : real.getComponents().keySet()) {
            if (type == DataComponents.GLIDER || type == DataComponents.CUSTOM_DATA) continue;
            helper.assertTrue(java.util.Objects.equals(real.get(type), served.get(type)),
                    "the served wings differ in " + type + ": " + real.get(type) + " against " + served.get(type));
        }
        for (var type : served.getComponents().keySet()) {
            if (type == DataComponents.CUSTOM_DATA) continue;
            helper.assertTrue(real.has(type), "the served wings gained " + type + ": " + served.get(type));
        }
        helper.assertTrue(foundry.mc.HeadVisual.isMarked(served), "the served copy is not marked, so a creative client could keep it");
        helper.assertTrue(real.has(DataComponents.GLIDER) && !foundry.mc.HeadVisual.isMarked(real), "the server's own wings changed");
        helper.succeed();
    }

    /**
     * The switch: off (the default, and what is live) changes nothing, the wings keep their glider; turned on at runtime it
     * takes effect within a tick, and off again gives the glider back. The file key is read.
     */
    @GameTest(maxTicks = 20)
    public void theSwitchIsOffByDefaultAndTogglesAtRuntime(GameTestHelper helper) {
        var off = fae(helper, 7.5);
        GliderView.forceForTest(off.getUUID(), null);
        helper.assertFalse(foundry.mc.RaceTraitsRuntime.of(off.getUUID()).flight().hideGliderUnarmed(), "the fix is on by default");
        var parsed = foundry.core.RaceTraits.parse("{\"race:faeloria\": {\"flight\": {\"beats\": 3, \"beat_lift\": 0.55, "
                + "\"beat_push\": 0.3, \"max_speed\": 1.2, \"hide_glider_unarmed\": true}}}");
        helper.assertTrue(parsed.problems().isEmpty() && parsed.traits().of("race:faeloria").flight().hideGliderUnarmed(),
                "the file key is not read: " + parsed.problems());
        helper.runAfterDelay(2, () -> {
            helper.assertFalse(GliderView.stripped(off.getUUID()), "with the switch off the wings lost their glider");
            GliderView.forceForTest(off.getUUID(), true);
        });
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(GliderView.stripped(off.getUUID()), "turning the switch on did not take effect");
            GliderView.forceForTest(off.getUUID(), false);
        });
        helper.runAfterDelay(6, () -> {
            helper.assertFalse(GliderView.stripped(off.getUUID()), "turning the switch off did not give the glider back");
            GliderView.forceForTest(off.getUUID(), null);
            helper.succeed();
        });
    }

    /**
     * Armed: a crouch gives the glider back at once (before the jump), and a jump in the air that the client could not
     * turn into a glide yet is opened by the server; landing takes the glider away again.
     */
    @GameTest(maxTicks = 60)
    public void aCrouchGivesTheGliderBackAndTheServerOpensABeatenJump(GameTestHelper helper) {
        var p = fairy(helper, 3.5);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(GliderView.stripped(p.getUUID()), "not stripped before the crouch");
            lift(helper, p, 3.5, 0);
            keys(p, false, true);
        });
        helper.runAfterDelay(3, () -> keys(p, false, false));
        helper.runAfterDelay(4, () -> {
            helper.assertFalse(GliderView.stripped(p.getUUID()), "the crouch did not give the glider back");
            helper.assertFalse(GliderView.strips(p, p.getItemBySlot(EquipmentSlot.CHEST)), "the armed wings are served without a glider");
            // in the air, a jump the client did not turn into a glide (no START_FALL_FLYING): the server opens the wings
            lift(helper, p, 3.5, 2);
            keys(p, true, false);
        });
        helper.runAfterDelay(6, () -> helper.assertTrue(p.isFallFlying(), "the server did not open the wings for a beaten jump"));
        helper.runAfterDelay(7, () -> {
            keys(p, false, false);
            p.stopFallFlying();
            lift(helper, p, 3.5, 0);
        });
        // after landing and the crouch's 30 tick window (arm_ticks), the glider goes again
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(GliderView.stripped(p.getUUID()), "landing did not take the glider away again");
            helper.succeed();
        });
    }
}
