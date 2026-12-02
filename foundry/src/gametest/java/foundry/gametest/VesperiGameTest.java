package foundry.gametest;

import foundry.mc.MechanicHost;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.Vesperi;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/**
 * The Vesperi (owner, 2026-12-02; foundry/docs/VESPERI.md sections 1 to 3): the low light flag at its light and food
 * boundaries, Night Sight beside a potion's Night Vision, Night Stalker, the kill feed and Hunger Sense, each against a
 * control that must not get the same.
 */
public final class VesperiGameTest {
    private static final Identifier STALKER = Identifier.fromNamespaceAndPath("foundry", "race_vesperi_stalker");

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, boolean vesperi) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        p.getFoodData().setFoodLevel(20);
        if (vesperi) {
            RaceTraitsRuntime.assignNode(p, "race:vesperi");
            TestPerms.grant(p, "race:vesperi");
        }
        return p;
    }

    /** A closed stone room around (2, 2, 2) to (2, 3, 2), with a light block of this level where the eye is. */
    private static void darkRoom(GameTestHelper helper, int light) {
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 1; z <= 3; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
            }
        }
        helper.setBlock(new BlockPos(2, 2, 2), Blocks.AIR);
        helper.setBlock(new BlockPos(2, 3, 2), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, light));
    }

    /** A light 15 block at the eye of a player standing at (x, 1, z): full light whatever the time of day. */
    private static void bright(GameTestHelper helper, int x, int z) {
        helper.setBlock(new BlockPos(x, 2, z), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15));
    }

    private static boolean stalking(ServerPlayer p) {
        var m = p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(STALKER);
        return m != null && m.amount() == 0.10;
    }

    /** Light 8 at the eye is not low light: no Night Sight, no Night Stalker. */
    @GameTest(maxTicks = 100)
    public void light8AtTheEyeIsNotLow(GameTestHelper helper) {
        darkRoom(helper, 8);
        ServerPlayer v = player(helper, 2.5, 2, 2.5, true);
        helper.succeedWhen(() -> {
            helper.assertTrue(Vesperi.effectiveLight(v) == 8, "The eye light is " + Vesperi.effectiveLight(v) + ", not 8 yet");
            helper.assertTrue(!Vesperi.apply(v), "Light 8 set the low light flag");
            helper.assertTrue(!v.hasEffect(MobEffects.NIGHT_VISION) && !stalking(v), "Light 8 gave Night Sight or Night Stalker");
        });
    }

    /** Light 7 at the eye is low light: racial Night Vision (hidden, no icon) and Night Stalker; a control gets neither. */
    @GameTest(maxTicks = 100)
    public void light7AtTheEyeIsLow(GameTestHelper helper) {
        darkRoom(helper, 7);
        ServerPlayer v = player(helper, 2.5, 2, 2.5, true);
        ServerPlayer control = player(helper, 2.5, 2, 2.5, false);
        helper.succeedWhen(() -> {
            helper.assertTrue(Vesperi.effectiveLight(v) == 7, "The eye light is " + Vesperi.effectiveLight(v) + ", not 7 yet");
            helper.assertTrue(Vesperi.apply(v), "Light 7 did not set the low light flag");
            var nv = v.getEffect(MobEffects.NIGHT_VISION);
            helper.assertTrue(nv != null && !nv.isVisible() && !nv.showIcon(), "Night Sight is missing or shows: " + nv);
            helper.assertTrue(stalking(v), "Night Stalker is not on in low light");
            helper.assertTrue(!Vesperi.apply(control) && !control.hasEffect(MobEffects.NIGHT_VISION) && !stalking(control),
                    "A player of no race got the Vesperi passives");
        });
    }

    /** Food 9 is hungry and sets the flag in full light; food 10 does not; fed again, Night Sight and Night Stalker go. */
    @GameTest(maxTicks = 100)
    public void food9IsLowFood10IsNot(GameTestHelper helper) {
        bright(helper, 1, 1);
        ServerPlayer v = player(helper, 1.5, 1, 1.5, true);
        helper.succeedWhen(() -> {
            helper.assertTrue(Vesperi.effectiveLight(v) >= 14, "Not bright yet: " + Vesperi.effectiveLight(v));
            v.getFoodData().setFoodLevel(10);
            helper.assertTrue(!Vesperi.apply(v) && !stalking(v) && !v.hasEffect(MobEffects.NIGHT_VISION), "Food 10 set the flag");
            v.getFoodData().setFoodLevel(9);
            helper.assertTrue(Vesperi.apply(v) && stalking(v) && v.hasEffect(MobEffects.NIGHT_VISION), "Food 9 did not set the flag");
            v.getFoodData().setFoodLevel(20);
            helper.assertTrue(!Vesperi.apply(v) && !stalking(v) && !v.hasEffect(MobEffects.NIGHT_VISION),
                    "Night Sight or Night Stalker stayed after eating");
        });
    }

    /** A Night Vision potion neither sets the flag nor is taken off or replaced by Night Sight. */
    @GameTest(maxTicks = 100)
    public void potionNightVisionStaysApart(GameTestHelper helper) {
        bright(helper, 1, 1);
        ServerPlayer v = player(helper, 1.5, 1, 1.5, true);
        helper.succeedWhen(() -> {
            helper.assertTrue(Vesperi.effectiveLight(v) >= 14, "Not bright yet: " + Vesperi.effectiveLight(v));
            v.removeEffect(MobEffects.NIGHT_VISION);
            v.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 3600));
            helper.assertTrue(!Vesperi.isLowLight(v) && !Vesperi.apply(v) && !stalking(v), "A potion's Night Vision set the flag");
            var nv = v.getEffect(MobEffects.NIGHT_VISION);
            helper.assertTrue(nv != null && nv.isVisible() && nv.getDuration() > 3000, "The potion's Night Vision was taken off: " + nv);
            v.getFoodData().setFoodLevel(9);
            helper.assertTrue(Vesperi.apply(v), "Food 9 did not set the flag");
            nv = v.getEffect(MobEffects.NIGHT_VISION);
            helper.assertTrue(nv != null && nv.isVisible() && nv.getDuration() > 3000, "Night Sight replaced the potion: " + nv);
            v.getFoodData().setFoodLevel(20);
            Vesperi.apply(v);
            nv = v.getEffect(MobEffects.NIGHT_VISION);
            helper.assertTrue(nv != null && nv.isVisible() && nv.getDuration() > 3000, "Leaving low light took the potion off: " + nv);
        });
    }

    private static <T extends Mob> T mob(GameTestHelper helper, net.minecraft.world.entity.EntityType<T> type, double x, double z) {
        T m = helper.spawn(type, new Vec3(x, 1, z));
        m.setNoAi(true);
        m.setPersistenceRequired();
        return m;
    }

    private static void kill(GameTestHelper helper, LivingEntity e, ServerPlayer by) {
        var level = helper.getLevel();
        e.hurtServer(level, by == null ? level.damageSources().generic() : level.damageSources().playerAttack(by), 1000f);
    }

    /** Only a Vesperi's own kill of a prey mob feeds: 2 food, capped at 20; never an animal, a stand, a player or a stray death. */
    @GameTest(maxTicks = 40)
    public void killFeedIsForPlayerKillsOfPrey(GameTestHelper helper) {
        ServerPlayer v = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 6.5, 1, 1.5, false);
        v.getFoodData().setFoodLevel(10);
        control.getFoodData().setFoodLevel(10);
        var zombie = mob(helper, EntityTypes.ZOMBIE, 2.5, 4.5);
        kill(helper, zombie, v);
        helper.assertTrue(!zombie.isAlive() && v.getFoodData().getFoodLevel() == 12, "A zombie kill gave " + v.getFoodData().getFoodLevel());
        kill(helper, mob(helper, EntityTypes.COW, 3.5, 4.5), v);
        kill(helper, mob(helper, EntityTypes.SKELETON, 4.5, 4.5), null);
        var stand = helper.spawn(EntityTypes.ARMOR_STAND, new Vec3(5.5, 1, 4.5));
        kill(helper, stand, v);
        helper.assertTrue(v.getFoodData().getFoodLevel() == 12, "A cow, a stand or a death by no player fed: " + v.getFoodData().getFoodLevel());
        helper.assertTrue(!Vesperi.feed(v, control) && !Vesperi.isPrey(control), "A player counted as prey");
        var wolf = mob(helper, EntityTypes.WOLF, 6.5, 4.5);
        wolf.tame(control);
        helper.assertTrue(!Vesperi.feed(v, wolf), "A tamed wolf counted as prey");
        kill(helper, mob(helper, EntityTypes.ZOMBIE, 7.5, 4.5), control);
        helper.assertTrue(control.getFoodData().getFoodLevel() == 10, "A player of no race was fed by a kill");
        v.getFoodData().setFoodLevel(19);
        kill(helper, mob(helper, EntityTypes.SPIDER, 2.5, 6.5), v);
        helper.assertTrue(v.getFoodData().getFoodLevel() == 20, "The kill feed went past 20: " + v.getFoodData().getFoodLevel());
        helper.succeed();
    }

    /** The food bar's hidden exhaustion; FoodData has no getter for it. */
    private static float exhaustion(ServerPlayer p) {
        try {
            var f = net.minecraft.world.food.FoodData.class.getDeclaredField("exhaustionLevel");
            f.setAccessible(true);
            return f.getFloat(p.getFoodData());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Blood Hunger: the same exhaustion drains a Vesperi 1.2 times as fast. */
    @GameTest(maxTicks = 20)
    public void bloodHungerDrainsFaster(GameTestHelper helper) {
        ServerPlayer v = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 3.5, 1, 1.5, false);
        float before = exhaustion(v);
        float beforeControl = exhaustion(control);
        v.causeFoodExhaustion(1f);
        control.causeFoodExhaustion(1f);
        float drained = exhaustion(v) - before;
        float controlDrained = exhaustion(control) - beforeControl;
        helper.assertTrue(Math.abs(drained - 1.2f) < 1e-4 && Math.abs(controlDrained - 1f) < 1e-4,
                "Exhaustion was " + drained + " for a Vesperi and " + controlDrained + " for a control");
        // natural healing on a full, saturated bar adds its exhaustion straight to the food bar
        for (ServerPlayer p : new ServerPlayer[] {v, control}) {
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(20);
            p.setHealth(10);
        }
        float healBefore = exhaustion(v);
        float healBeforeControl = exhaustion(control);
        for (int i = 0; i < 10; i++) {
            v.getFoodData().tick(v);
            control.getFoodData().tick(control);
        }
        float healed = exhaustion(v) - healBefore;
        float healedControl = exhaustion(control) - healBeforeControl;
        helper.assertTrue(healedControl > 0 && Math.abs(healed - healedControl * 1.2f) < 1e-3,
                "Healing cost " + healed + " for a Vesperi and " + healedControl + " for a control");
        helper.succeed();
    }

    /** Hunger Sense points at the nearest prey only while hungry, and at a player only when Charter would let them fight. */
    @GameTest(maxTicks = 20)
    public void hungerSensePointsAtPreyWhenHungry(GameTestHelper helper) {
        ServerPlayer v = player(helper, 1.5, 1, 1.5, true);
        var cow = mob(helper, EntityTypes.COW, 2.5, 1.5);
        var zombie = mob(helper, EntityTypes.ZOMBIE, 1.5, 7.5);
        ServerPlayer other = player(helper, 4.5, 1, 1.5, false);
        var kingdomOf = MechanicHost.kingdomOf;
        try {
            MechanicHost.kingdomOf = p -> java.util.Optional.of("Same");
            v.getFoodData().setFoodLevel(10);
            helper.assertTrue(Vesperi.sense(v) == null, "Hunger Sense pointed while fed");
            v.getFoodData().setFoodLevel(9);
            var found = Vesperi.sense(v);
            helper.assertTrue(found == zombie, "Hunger Sense pointed at " + found + ", not the zombie past the cow and an ally");
            helper.assertTrue(zombie.getUUID().equals(Vesperi.sensed(v.getUUID())), "The sensed target was not kept");
            helper.assertTrue(!zombie.hasGlowingTag() && !zombie.isCurrentlyGlowing(), "Hunger Sense revealed the zombie");
            MechanicHost.kingdomOf = p -> java.util.Optional.of(p == v ? "Mine" : "Theirs");
            found = Vesperi.sense(v);
            helper.assertTrue(found == other, "Hunger Sense did not point at an attackable player: " + found);
            var board = helper.getLevel().getScoreboard();
            var team = board.addPlayerTeam("vesperi_test_" + Math.abs(v.getUUID().hashCode()));
            team.setAllowFriendlyFire(false);
            board.addPlayerToTeam(v.getScoreboardName(), team);
            board.addPlayerToTeam(other.getScoreboardName(), team);
            found = Vesperi.sense(v);
            board.removePlayerTeam(team);
            helper.assertTrue(found == zombie, "Hunger Sense pointed at a teammate vanilla will not let them hurt: " + found);
            other.setGameMode(GameType.CREATIVE);
            found = Vesperi.sense(v);
            helper.assertTrue(found == zombie, "Hunger Sense pointed at a player who cannot be hurt: " + found);
            helper.assertTrue(cow.isAlive(), "The cow is gone");
        } finally {
            MechanicHost.kingdomOf = kingdomOf;
        }
        helper.succeed();
    }
}
