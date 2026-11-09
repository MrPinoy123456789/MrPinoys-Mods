package foundry.gametest;

import foundry.mc.Bolts;
import foundry.mc.MechanicHost;
import foundry.mc.Parry;
import foundry.mc.ShieldBlocks;
import foundry.mc.ShieldBreak;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The PvP arms of 2026-11-09 (tools/gen_arms.py, docs/2026-11-09-pvp-survey-and-weapons.md), each against what it must
 * take away: a diver's fall, a hiding place, a golden apple, a raised shield, a dive onto a spearman, a doorway rush,
 * a flyer, a climb in a fight, and an enemy's share of a war drum.
 */
public final class ArmsGameTest {
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, String held) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        // a player whose client has not said it loaded the world cannot be hurt; this one has
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (held != null) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(held)));
        return player;
    }

    private static Mob still(GameTestHelper helper, double x, double y, double z) {
        // a husk: a zombie that does not burn in daylight, so its health moves only by what the test does
        Mob husk = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(x, y, z));
        husk.setNoAi(true);
        return husk;
    }

    /** Puts a raised item past its block delay, as a client holding right click for a moment would. */
    private static void raisedLongAgo(LivingEntity who) {
        try {
            var f = LivingEntity.class.getDeclaredField("useItemRemaining");
            f.setAccessible(true);
            f.setInt(who, f.getInt(who) - 20);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Windbreak ----

    /** A gust that hits a falling target takes its fall away (Slow Falling), lights it up, and does a poke of damage. */
    @GameTest(maxTicks = 40)
    public void aWindbreakGustTakesTheFallOutOfADiver(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        // in the air, falling: a NoAI mob still falls, it only stops thinking
        Mob diver = still(helper, 3.5, 9, 3.5);
        diver.fallDistance = 12;
        // it was struck a moment ago: the gust still lands
        diver.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1f);
        float before = diver.getHealth();
        helper.assertTrue(MechanicHost.strike("gust", caster, diver), "the Windbreak has a gust");
        helper.assertTrue(diver.hasEffect(MobEffects.SLOW_FALLING) && diver.getEffect(MobEffects.SLOW_FALLING).getDuration() == 20,
                "a second of Slow Falling");
        helper.assertTrue(diver.hasEffect(MobEffects.GLOWING) && diver.getEffect(MobEffects.GLOWING).getDuration() == 80, "4s of Glowing");
        helper.assertTrue(before - diver.getHealth() >= 1.9f, "and 2 damage, lost " + (before - diver.getHealth()));
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(diver.fallDistance < 1.5, "the fall a smash would read is gone: " + diver.fallDistance);
            helper.succeed();
        });
    }

    /** A gust that may not hurt its target (here a creative player) leaves it alone: no slow fall, no glow. */
    @GameTest(maxTicks = 20)
    public void aRefusedGustDoesNothing(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        var safe = player(helper, 3.5, 2, 3.5, null);
        safe.setGameMode(GameType.CREATIVE);
        MechanicHost.strike("gust", caster, safe);
        helper.assertFalse(safe.hasEffect(MobEffects.SLOW_FALLING) || safe.hasEffect(MobEffects.GLOWING),
                "what the gust could not hurt it does not touch");
        helper.succeed();
    }

    /** Right click launches the gust and starts the 5 second recharge. */
    @GameTest(maxTicks = 20)
    public void aWindbreakShootsOnRightClick(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        item("kingdoms:windbreak").use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(caster.getUUID()), 1, "one gust in the air");
        item("kingdoms:windbreak").use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(caster.getUUID()), 1, "the second press is on recharge");
        helper.succeed();
    }

    // ---- Tracker's Sling ----

    /** A stone does 3 damage and leaves the target glowing for 8 seconds. */
    @GameTest(maxTicks = 20)
    public void aSlingStoneMakesItsTargetGlow(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:trackers_sling");
        Mob target = still(helper, 3.5, 2, 3.5);
        float before = target.getHealth();
        helper.assertTrue(MechanicHost.strike("stone", caster, target), "the sling has a stone");
        helper.assertTrue(target.hasEffect(MobEffects.GLOWING) && target.getEffect(MobEffects.GLOWING).getDuration() == 160,
                "8s of Glowing");
        helper.assertTrue(before - target.getHealth() >= 2.9f, "and 3 damage, lost " + (before - target.getHealth()));
        helper.succeed();
    }

    // ---- Gutting Knife ----

    /** A cut strips Absorption (and its hearts) and Regeneration, then waits 8 seconds before it can again. */
    @GameTest(maxTicks = 20)
    public void aGuttingKnifeCutsThroughAGoldenApple(GameTestHelper helper) {
        var wielder = player(helper, 1.5, 2, 1.5, "kingdoms:gutting_knife");
        // a living target: the undead take no Regeneration
        Mob target = (Mob) helper.spawn(EntityTypes.VINDICATOR, new Vec3(2.5, 2, 1.5));
        target.setNoAi(true);
        target.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 2400, 1));
        target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        target.setAbsorptionAmount(8);
        helper.assertTrue(target.hasEffect(MobEffects.REGENERATION), "the target is healing");
        var knife = wielder.getMainHandItem();
        knife.getItem().hurtEnemy(knife, target, wielder);
        helper.assertFalse(target.hasEffect(MobEffects.ABSORPTION) || target.hasEffect(MobEffects.REGENERATION),
                "both effects are gone");
        helper.assertTrue(target.getAbsorptionAmount() == 0, "and the gold hearts with them: " + target.getAbsorptionAmount());
        target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        knife.getItem().hurtEnemy(knife, target, wielder);
        helper.assertTrue(target.hasEffect(MobEffects.REGENERATION), "a second cut inside 8s takes nothing");
        helper.succeed();
    }
}
