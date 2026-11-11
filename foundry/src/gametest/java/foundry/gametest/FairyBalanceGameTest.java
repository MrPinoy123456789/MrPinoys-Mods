package foundry.gametest;

import foundry.core.RaceTraits;
import foundry.core.WingDash;
import foundry.core.WingFlight;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The Fairy balance pass (owner, 2026-11-11): combat flight (a PvP hit pauses beat and dash refills), the gliding
 * spear cap, and two stronger wingbeats in race_traits.json. The rocket ban on every glide is in ElytraPurgeGameTest.
 */
public final class FairyBalanceGameTest {
    private static ServerPlayer player(GameTestHelper helper, String race, double x) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(x, 2, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(p, race);
        if (race != null) TestPerms.grant(p, race);
        return p;
    }

    /** A paused wingbeat refill gives nothing back in the air or on landing until the pause ends; the beats left still go. */
    @GameTest(maxTicks = 20)
    public void aPausedRefillGivesNoBeatsBack(GameTestHelper helper) {
        var f = new RaceTraits.Flight(1.05, 100, 3, 0.55, 0.3, 200, 1.2);
        var w = new WingFlight();
        long now = 1000;
        w.tick(false, false, false, true, now, f);
        w.tick(true, false, false, true, now + 1, f);          // a beat while gliding
        helper.assertValueEqual(w.charges(), 2, "beats after one");
        w.pauseRefill(now + 300);
        for (long t = now + 2; t < now + 290; t++) w.tick(false, false, t % 2 == 0, true, t, f);  // air and ground, past a refill
        helper.assertValueEqual(w.charges(), 2, "beats came back during the pause");
        helper.assertTrue(w.tick(true, false, false, true, now + 291, f) == WingFlight.Act.BEAT, "a beat left could not be spent");
        for (long t = now + 292; t < now + 320; t++) w.tick(false, false, true, false, t, f);    // landed after the pause
        helper.assertValueEqual(w.charges(), 3, "beats did not come back after the pause");
        var d = RaceTraits.Dash.DEFAULT;
        var dash = new WingDash();
        dash.tick(false, false, true, now, d);
        dash.hit(now, d);
        dash.tick(false, false, false, now + 1, d);
        dash.hit(now + 1, d);
        int left = dash.charges();
        dash.pauseRefill(now + 300);
        for (long t = now + 2; t < now + 290; t++) dash.tick(false, false, t % 3 == 0, t, d);
        helper.assertValueEqual(dash.charges(), left, "dash charges came back during the pause");
        helper.succeed();
    }

    /**
     * A PvP hit pauses both sides' refills; a mob's hit does not. Mock players cannot hurt each other in a gametest, so
     * the hit handler the damage event calls is driven directly.
     */
    @GameTest(maxTicks = 20)
    public void aPvpHitPausesBothSidesRefills(GameTestHelper helper) {
        var fairy = player(helper, "race:everdelle", 1.5);
        var foe = player(helper, "race:everdelle", 3.5);
        var level = helper.getLevel();
        long now = level.getServer().getTickCount();
        foundry.mc.FairyFlight.pauseRefill(fairy.getUUID(), now - 1);   // a state, not paused
        foundry.mc.FairyFlight.pauseRefill(foe.getUUID(), now - 1);
        var zombie = (net.minecraft.world.entity.Mob) helper.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new Vec3(5.5, 2, 1.5));
        zombie.setNoAi(true);
        foundry.mc.CombatFlight.hurt(fairy, level.damageSources().mobAttack(zombie));
        helper.assertFalse(foundry.mc.FairyFlight.refillPaused(fairy.getUUID(), now), "a zombie's hit paused the beats");
        foundry.mc.CombatFlight.hurt(fairy, level.damageSources().playerAttack(foe));
        helper.assertTrue(foundry.mc.FairyFlight.refillPaused(fairy.getUUID(), now), "the hurt Fairy's beats were not paused");
        helper.assertTrue(foundry.mc.FairyFlight.refillPaused(foe.getUUID(), now), "the attacker's beats were not paused");
        helper.assertTrue(foundry.mc.FairyFlight.refillPaused(fairy.getUUID(), now + 15 * 20 - 1), "the pause is shorter than 15 s");
        helper.assertFalse(foundry.mc.FairyFlight.refillPaused(fairy.getUUID(), now + 15 * 20 + 1), "the pause is longer than 15 s");
        helper.succeed();
    }

    /** A gliding spear charge counts no more than a sprint (5.6 blocks a second); on foot, or slower, it is unchanged. */
    @GameTest(maxTicks = 20)
    public void aGlidingSpearCountsASprintAtMost(GameTestHelper helper) {
        var glider = player(helper, "race:everdelle", 1.5);
        var fast = new Vec3(20, -6, 0);
        helper.assertTrue(foundry.mc.SpearCap.capped(glider, fast) == fast, "a spear on foot was capped");
        glider.startFallFlying();
        var capped = foundry.mc.SpearCap.capped(glider, fast);
        helper.assertTrue(Math.abs(capped.length() - 5.6) < 1e-6, "a gliding charge counted " + capped.length());
        helper.assertTrue(capped.normalize().distanceTo(fast.normalize()) < 1e-9, "the cap turned the charge");
        var slow = new Vec3(3, 0, 0);
        helper.assertTrue(foundry.mc.SpearCap.capped(glider, slow) == slow, "a slow glide was capped");
        helper.succeed();
    }

    /** Two stronger beats (the staged race_traits.json): 2 beats, each 25% stronger, and only two in the air. */
    @GameTest(maxTicks = 20)
    public void twoStrongerBeatsParseAndSpend(GameTestHelper helper) {
        var parsed = RaceTraits.parse("{\"race:everdelle\": {\"scale\": 0.7, \"flight\": {\"leap\": 1.05, \"leap_cooldown\": 100,"
                + " \"beats\": 2, \"beat_lift\": 0.6875, \"beat_push\": 0.375, \"refill\": 200, \"max_speed\": 1.2}},"
                + " \"combatBeatPauseSeconds\": 15, \"glideSpearSpeedCap\": 5.6, \"reachScaleStrength\": 0.5}");
        helper.assertTrue(parsed.problems().isEmpty(), "problems: " + parsed.problems());
        var f = parsed.traits().of("race:everdelle").flight();
        helper.assertTrue(f.beats() == 2 && Math.abs(f.beatLift() - 0.6875) < 1e-9 && Math.abs(f.beatPush() - 0.375) < 1e-9, "flight " + f);
        helper.assertTrue(parsed.traits().combatPauseSeconds() == 15 && parsed.traits().glideSpearSpeedCap() == 5.6, "the knobs did not read");
        var w = new WingFlight();
        w.tick(false, false, false, true, 0, f);
        int beats = 0;
        for (int t = 1; t < 20; t += 2) {
            if (w.tick(true, false, false, true, t, f) == WingFlight.Act.BEAT) beats++;
            w.tick(false, false, false, true, t + 1, f);
        }
        helper.assertValueEqual(beats, 2, "beats in one glide");
        helper.succeed();
    }
}
