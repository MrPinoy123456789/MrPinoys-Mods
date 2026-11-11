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
 * The Fairy balance pass (owner, 2026-11-11): combat flight (a PvP hit slows beat and dash refills), the gliding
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

    /**
     * A slowed refill (owner, 2026-11-11: "should just be slow recharge in combat"): wingbeats and dash charges still come
     * back, one at a time, at half speed, even on landing, and come back in full on landing once it ends.
     */
    @GameTest(maxTicks = 20)
    public void aSlowedRefillComesBackAtHalfSpeed(GameTestHelper helper) {
        var f = new RaceTraits.Flight(1.05, 100, 3, 0.55, 0.3, 200, 1.2);
        var w = new WingFlight();
        long now = 1000;
        w.tick(false, false, false, true, now, f);
        w.tick(true, false, false, true, now + 1, f);          // a beat while gliding
        w.tick(false, false, false, true, now + 2, f);
        w.tick(true, false, false, true, now + 3, f);          // and another
        helper.assertValueEqual(w.charges(), 1, "beats after two");
        w.slowRefill(now + 4, now + 2000, 0.5);
        long t = now + 4;
        for (; t < now + 4 + 390; t++) w.tick(false, false, false, true, t, f);   // under twice the refill: nothing yet
        helper.assertValueEqual(w.charges(), 1, "a beat came back faster than half speed");
        for (; t < now + 4 + 420; t++) w.tick(false, false, false, true, t, f);   // past twice the refill: one back
        helper.assertValueEqual(w.charges(), 2, "a beat did not come back at half speed");
        for (; t < now + 4 + 600; t++) w.tick(false, false, true, false, t, f);   // landed while slowed: still one at a time
        helper.assertValueEqual(w.charges(), 2, "landing while slowed gave every beat back");
        helper.assertTrue(w.tick(true, false, false, true, t, f) == WingFlight.Act.BEAT, "a beat left could not be spent");
        for (t = now + 2000; t < now + 2020; t++) w.tick(false, false, true, false, t, f);  // landed after it ends
        helper.assertValueEqual(w.charges(), 3, "beats did not come back in full after the slow time");
        var stopped = new WingFlight();
        stopped.tick(false, false, false, true, now, f);
        stopped.tick(true, false, false, true, now + 1, f);
        stopped.slowRefill(now + 2, now + 2000, 0);
        for (t = now + 2; t < now + 1000; t++) stopped.tick(false, false, t % 2 == 0, true, t, f);
        helper.assertValueEqual(stopped.charges(), 2, "a multiplier of 0 still refilled");

        var d = RaceTraits.Dash.DEFAULT;
        var dash = new WingDash();
        dash.tick(false, false, true, now, d);
        dash.tick(false, false, false, now + 1, d);
        dash.hit(now + 1, d);
        dash.hit(now + 1, d);
        int left = dash.charges();
        dash.slowRefill(now + 2, now + 2000, 0.5);
        for (t = now + 2; t < now + 2 + d.refill() * 2L - 5; t++) dash.tick(false, false, false, t, d);
        helper.assertValueEqual(dash.charges(), left, "a dash charge came back faster than half speed");
        for (; t < now + 2 + d.refill() * 2L + 10; t++) dash.tick(false, false, false, t, d);
        helper.assertValueEqual(dash.charges(), left + 1, "a dash charge did not come back at half speed");
        dash.tick(false, false, true, t, d);
        helper.assertValueEqual(dash.charges(), left + 1, "landing while slowed gave every dash charge back");
        helper.succeed();
    }

    /**
     * A PvP hit slows both sides' refills for 15 s; a mob's hit does not. Mock players cannot hurt each other in a
     * gametest, so the hit handler the damage event calls is driven directly.
     */
    @GameTest(maxTicks = 20)
    public void aPvpHitSlowsBothSidesRefills(GameTestHelper helper) {
        var fairy = player(helper, "race:everdelle", 1.5);
        var foe = player(helper, "race:faeloria", 3.5);
        var level = helper.getLevel();
        long now = level.getServer().getTickCount();
        foundry.mc.FairyFlight.slowRefill(fairy.getUUID(), now, now - 1, 0.5);   // a state, not slowed
        foundry.mc.FairyFlight.slowRefill(foe.getUUID(), now, now - 1, 0.5);
        var zombie = (net.minecraft.world.entity.Mob) helper.spawn(net.minecraft.world.entity.EntityTypes.ZOMBIE, new Vec3(5.5, 2, 1.5));
        zombie.setNoAi(true);
        foundry.mc.CombatFlight.hurt(fairy, level.damageSources().mobAttack(zombie));
        helper.assertFalse(foundry.mc.FairyFlight.refillSlowed(fairy.getUUID(), now), "a zombie's hit slowed the beats");
        foundry.mc.CombatFlight.hurt(fairy, level.damageSources().playerAttack(foe));
        helper.assertTrue(foundry.mc.FairyFlight.refillSlowed(fairy.getUUID(), now), "the hurt Fairy's beats were not slowed");
        helper.assertTrue(foundry.mc.FairyFlight.refillSlowed(foe.getUUID(), now), "the attacking Fae's beats were not slowed");
        helper.assertTrue(foundry.mc.FairyFlight.refillSlowed(fairy.getUUID(), now + 15 * 20 - 1), "the slow time is shorter than 15 s");
        helper.assertFalse(foundry.mc.FairyFlight.refillSlowed(fairy.getUUID(), now + 15 * 20 + 1), "the slow time is longer than 15 s");
        helper.succeed();
    }

    /** A gliding spear charge counts no more than 17 blocks a second (owner, 2026-11-11); on foot, or slower, it is unchanged. */
    @GameTest(maxTicks = 20)
    public void aGlidingSpearCountsASprintAtMost(GameTestHelper helper) {
        var glider = player(helper, "race:everdelle", 1.5);
        var fast = new Vec3(30, -6, 0);
        helper.assertTrue(foundry.mc.SpearCap.capped(glider, fast) == fast, "a spear on foot was capped");
        glider.startFallFlying();
        var capped = foundry.mc.SpearCap.capped(glider, fast);
        helper.assertTrue(Math.abs(capped.length() - 17) < 1e-6, "a gliding charge counted " + capped.length());
        helper.assertTrue(capped.normalize().distanceTo(fast.normalize()) < 1e-9, "the cap turned the charge");
        var slow = new Vec3(12, 0, 0);
        helper.assertTrue(foundry.mc.SpearCap.capped(glider, slow) == slow, "a slow glide was capped");
        helper.succeed();
    }

    /** The old three beats are back (owner, 2026-11-11): 3 beats at lift 0.55, push 0.3, and only three in the air. */
    @GameTest(maxTicks = 20)
    public void threeBeatsParseAndSpend(GameTestHelper helper) {
        var parsed = RaceTraits.parse("{\"race:everdelle\": {\"scale\": 0.7, \"flight\": {\"leap\": 1.05, \"leap_cooldown\": 100,"
                + " \"beats\": 3, \"beat_lift\": 0.55, \"beat_push\": 0.3, \"refill\": 200, \"max_speed\": 1.2}},"
                + " \"combatBeatPauseSeconds\": 15, \"combatRechargeMultiplier\": 0.5, \"glideSpearSpeedCap\": 17, \"reachScaleStrength\": 0.5}");
        helper.assertTrue(parsed.problems().isEmpty(), "problems: " + parsed.problems());
        var f = parsed.traits().of("race:everdelle").flight();
        helper.assertTrue(f.equals(RaceTraits.defaults().of("race:everdelle").flight())
                && f.equals(RaceTraits.defaults().of("race:faeloria").flight()), "the file's flight is not the Fairies' and Fae's default: " + f);
        helper.assertTrue(f.beats() == 3 && Math.abs(f.beatLift() - 0.55) < 1e-9 && Math.abs(f.beatPush() - 0.3) < 1e-9, "flight " + f);
        helper.assertTrue(parsed.traits().combatPauseSeconds() == 15 && parsed.traits().glideSpearSpeedCap() == 17
                && parsed.traits().combatRechargeMultiplier() == 0.5 && parsed.traits().rocketSeconds() == 30, "the knobs did not read");
        var rockets = RaceTraits.parse("{\"combatBeatPauseSeconds\": 20, \"rocketCombatSeconds\": 8}");
        helper.assertTrue(rockets.problems().isEmpty() && rockets.traits().rocketSeconds() == 8, "rocketCombatSeconds did not read");
        helper.assertTrue(RaceTraits.parse("{\"combatBeatPauseSeconds\": 20}").traits().rocketSeconds() == 30,
                "left out, the rocket limit is not its own 30 s");
        helper.assertTrue(RaceTraits.parse("{\"rocketCombatSeconds\": 0}").traits().rocketSeconds() == 0, "0 seconds did not read");
        helper.assertFalse(RaceTraits.parse("{\"combatRechargeMultiplier\": 2}").problems().isEmpty(), "a multiplier over 1 was not reported");
        var w = new WingFlight();
        w.tick(false, false, false, true, 0, f);
        int beats = 0;
        for (int t = 1; t < 20; t += 2) {
            if (w.tick(true, false, false, true, t, f) == WingFlight.Act.BEAT) beats++;
            w.tick(false, false, false, true, t + 1, f);
        }
        helper.assertValueEqual(beats, 3, "beats in one glide");
        helper.succeed();
    }
}
