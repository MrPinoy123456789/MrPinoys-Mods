package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * The rejoin grace (owner, 2026-11-15: "grace to rejoin"). In its own batch, since the arena's state is shared. A drop mid
 * fight pauses it: nobody heals, ticks down or is hurt while it waits; coming back in time resumes it with everything as
 * it was; a second drop is a loss at once; not coming back is a loss.
 */
public final class DuelGraceGameTest {

    private static final String BATCH = "charter-gametest:duel_grace";

    private static int[] at(BlockPos p, int dy) {
        return new int[] {p.getX(), p.getY() + dy, p.getZ()};
    }

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    private static void step(Runnable cleanup, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    private static void duel(ServerPlayer red, ServerPlayer blue) {
        Duels.testGate(red, Duels.Side.RED);
        Duels.testGate(blue, Duels.Side.BLUE);
        Duels.testStake(red, 10);
        Duels.testStake(blue, 5);
        Duels.testReady(red, blue);
        Duels.testSkipCount();
    }

    @GameTest(maxTicks = 300, environment = BATCH)
    public void aDropPausesTheFightAndAReturnResumesIt(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        var k = rt.knobs;
        int[] pitWas = k.duelPit, redGateWas = k.duelRedGate, redStartWas = k.duelRedStart, blueGateWas = k.duelBlueGate,
                blueStartWas = k.duelBlueStart;
        String dimWas = k.duelDimension;
        boolean onWas = k.duelsEnabled;
        int graceWas = k.duelRejoinSeconds;
        BlockPos mid = kit.pos(0, 0);
        BlockPos lo = mid.offset(-6, 0, -6);
        BlockPos hi = mid.offset(6, 0, 6);
        k.duelPit = new int[] {lo.getX(), kit.y - 1, lo.getZ(), hi.getX(), kit.y + 20, hi.getZ()};
        k.duelRedGate = at(mid.offset(0, 0, -6), 1);
        k.duelRedStart = at(mid.offset(2, 0, -3), -1);
        k.duelBlueGate = at(mid.offset(0, 0, 6), 1);
        k.duelBlueStart = at(mid.offset(2, 0, 3), -1);
        k.duelDimension = charter.mc.land.Protection.dimension(kit.level);
        k.duelsEnabled = true;
        k.duelRejoinSeconds = 30;
        Duels.testClear();
        ServerPlayer red = kit.faction("GraceReds");
        ServerPlayer blue = kit.outsider();
        PlayerId r = new PlayerId(red.getUUID());
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        for (ServerPlayer p : new ServerPlayer[] {red, blue}) loaded(p);
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        long full = 64L * 20;
        port.bank(r, full);
        port.bank(b, full);
        Runnable cleanup = () -> {
            Duels.testGone(null);
            Duels.testClear();
            blue.removeAllEffects();
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            k.duelRejoinSeconds = graceWas;
            kit.close();
        };
        step(cleanup, () -> duel(red, blue));
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The fight did not start");
            red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 4f);
            red.setInvulnerableTime(0);
            blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 6f);
            blue.setInvulnerableTime(0);
            blue.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 600, 2));
            float redHealth = red.getHealth();
            float blueHealth = blue.getHealth();
            // Red drops: the fight pauses rather than ends.
            Duels.testGone(red);
            Duels.testLeft(red);
            helper.assertTrue(Duels.fighting() && Duels.paused(), "A drop mid fight did not pause it");
            int regen = blue.getEffect(MobEffects.REGENERATION).getDuration();
            helper.runAfterDelay(30, () -> step(cleanup, () -> {
                // Nothing heals, ticks down or hurts during the pause.
                helper.assertTrue(blue.getHealth() == blueHealth, "The waiting duellist healed in the pause: " + blue.getHealth() + " from " + blueHealth);
                helper.assertTrue(blue.getEffect(MobEffects.REGENERATION) != null && blue.getEffect(MobEffects.REGENERATION).getDuration() == regen,
                        "An effect ran down in the pause");
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 5f);
                helper.assertTrue(blue.getHealth() == blueHealth, "A duellist was hurt in the pause");
                // Red is back inside the grace: a three second count, then the fight goes on as it was.
                Duels.testGone(null);
                Duels.testJoined(red);
                helper.assertTrue(Duels.paused(), "The fight resumed without a count");
                helper.runAfterDelay(65, () -> step(cleanup, () -> {
                    helper.assertTrue(Duels.fighting() && !Duels.paused(), "The fight did not resume after the count");
                    helper.assertTrue(red.getHealth() == redHealth, "The returning duellist's health changed: " + red.getHealth() + " from " + redHealth);
                    // A second drop by the same player is a loss at once.
                    Duels.testGone(red);
                    Duels.testLeft(red);
                    helper.assertTrue(!Duels.underway() && port.wallet(r) == full - 64L * 10 && port.wallet(b) == full + 64L * 10,
                            "A second drop was not a loss: red " + port.wallet(r) + ", blue " + port.wallet(b));
                    Duels.testGone(null);
                    port.bank(r, full);
                    port.bank(b, full);
                    red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                    blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
                    duel(red, blue);
                    helper.runAfterDelay(3, () -> step(cleanup, () -> {
                        helper.assertTrue(Duels.fighting(), "The last duel did not start");
                        // Not back in time: a loss.
                        Duels.testGone(red);
                        Duels.testLeft(red);
                        helper.assertTrue(Duels.paused(), "The drop did not pause");
                        Duels.testGraceRunsOut();
                        helper.runAfterDelay(2, () -> step(cleanup, () -> {
                            helper.assertTrue(!Duels.underway() && port.wallet(r) == full - 64L * 10,
                                    "Not coming back in time was not a loss: red " + port.wallet(r));
                            helper.succeed();
                            cleanup.run();
                        }));
                    }));
                }));
            }));
        }));
    }
}
