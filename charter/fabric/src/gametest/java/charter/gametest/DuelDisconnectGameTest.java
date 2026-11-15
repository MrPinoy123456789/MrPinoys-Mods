package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.book.BookDialogs;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * Disconnects in a duel (owner, 2026-11-15: "have a warning about disconnects", "countdown disconnect is a draw, tidy the
 * rejoin"). In its own batch, since the arena's state is shared. The duel screen warns before Agree and Ready; a
 * disconnect in the count calls the duel off with stakes back; one in the fight is a loss, and the player is put out of
 * the pit and restored to no better than their start when they come back.
 */
public final class DuelDisconnectGameTest {

    private static final String BATCH = "charter-gametest:duel_disconnect";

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

    /** A healing splash potion owned by {@code owner}, flying in the middle of the pit. */
    private static net.minecraft.world.entity.Entity splash(LandKit kit, ServerPlayer owner, BlockPos mid) {
        var potion = net.minecraft.world.entity.EntityTypes.SPLASH_POTION.create(kit.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        potion.setOwner(owner);
        potion.setPos(mid.getX() + 0.5, kit.y + 3, mid.getZ() + 0.5);
        kit.level.addFreshEntity(potion);
        return potion;
    }

    private static boolean in(ServerPlayer p) {
        return Duels.inPit(p.level(), p.getX(), p.getY(), p.getZ());
    }

    @GameTest(maxTicks = 200, environment = BATCH)
    public void aDisconnectIsWarnedCalledOffInTheCountLostInTheFightAndTidiedOnReturn(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        var k = rt.knobs;
        int[] pitWas = k.duelPit, redGateWas = k.duelRedGate, redStartWas = k.duelRedStart, blueGateWas = k.duelBlueGate,
                blueStartWas = k.duelBlueStart;
        String dimWas = k.duelDimension;
        boolean onWas = k.duelsEnabled;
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
        Duels.testClear();
        ServerPlayer red = kit.faction("GoneReds");
        ServerPlayer blue = kit.outsider();
        ServerPlayer third = kit.outsider();
        ServerPlayer moss = kit.faction("GoneMoss");
        var mossOrg = rt.state.org(rt.state.root(kit.orgOf(moss))).orElseThrow();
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
            mossOrg.adminKingdom = false;
            Duels.testGone(null);
            Duels.testClear();
            red.removeAllEffects();
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            kit.close();
        };
        step(cleanup, () -> {
            String warn = Text.get("duel.disconnect_warn", "seconds", k.duelRejoinSeconds);
            helper.assertTrue(!warn.equals("duel.disconnect_warn") && !Text.get("duel.disconnect_count").equals("duel.disconnect_count")
                    && !warn.contains("{seconds}"),
                    "The disconnect lines are missing");
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            // The warning is on the screen that carries Agree and Ready.
            var shown = BookDialogs.LAST.get(red.getUUID());
            helper.assertTrue(shown != null && shown.body().stream().anyMatch(c -> c.getString().startsWith(warn)),
                    "The duel screen does not warn about disconnects");
            // A disconnect in the count calls it off, stakes back.
            Duels.testReady(red, blue);
            helper.assertTrue(Duels.testCountingDown() && port.wallet(r) == full - 64L * 10, "The count did not start");
            Duels.testLeft(red);
            helper.assertTrue(!Duels.underway() && port.wallet(r) == full && port.wallet(b) == full,
                    "A disconnect in the count was not called off with stakes back: red " + port.wallet(r) + ", blue " + port.wallet(b));
            // A disconnect in the fight is a loss.
            Duels.testNoBackDownWait();
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            Duels.testReady(red, blue);
            Duels.testSkipCount();
        });
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting() && in(red), "The fight did not start");
            red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 6f);
            red.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
            red.igniteForSeconds(5);
            float hurt = red.getHealth();
            helper.assertTrue(hurt < red.getMaxHealth(), "The hit did not land");
            // With the rejoin grace off a drop is a loss at once (the grace has its own test).
            int graceWas = k.duelRejoinSeconds;
            k.duelRejoinSeconds = 0;
            Duels.testGone(red);
            Duels.testLeft(red);
            k.duelRejoinSeconds = graceWas;
            helper.assertTrue(!Duels.underway(), "A disconnect in the fight did not end it");
            helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full + 64L * 10,
                    "A disconnect in the fight was not a loss: red " + port.wallet(r) + ", blue " + port.wallet(b));
            // Offline at the end: not moved and not restored yet.
            helper.assertTrue(in(red) && red.getHealth() == hurt, "An offline loser was moved or healed at the end");
            // Back: out of the pit, health back to their start (full), the duel's poison and fire gone.
            Duels.testGone(null);
            Duels.testJoined(red);
            helper.assertTrue(!in(red), "The returning loser was left in the pit");
            helper.assertTrue(red.getHealth() == red.getMaxHealth(), "The returning loser was not restored: " + red.getHealth());
            helper.assertTrue(!red.hasEffect(MobEffects.POISON) && !red.isOnFire(), "The duel's poison or fire stayed on the returning loser");
            // A second join does nothing more.
            red.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
            Duels.testJoined(red);
            helper.assertTrue(red.hasEffect(MobEffects.POISON), "A second join cleansed the player");
            red.removeAllEffects();

            // Owner: "block non moss/op from throwing things". Between duels an outsider's healing splash in the pit goes
            // before it can burst; a Moss member's throw stays.
            mossOrg.adminKingdom = true;
            var outsiderSplash = splash(kit, third, mid);
            var mossSplash = splash(kit, moss, mid);
            Duels.testSweep(kit.level);
            helper.assertTrue(outsiderSplash.isRemoved(), "An outsider's splash in the pit was not stopped");
            helper.assertTrue(!mossSplash.isRemoved(), "A Moss member's throw was stopped between duels");
            mossSplash.discard();
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testReady(red, blue);
            Duels.testSkipCount();
            helper.runAfterDelay(3, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The sweep duel did not start");
                // In a fight only the two throw: the opponent's splash stays, an outsider's and staff's go.
                var blueSplash = splash(kit, blue, mid);
                var thirdSplash = splash(kit, third, mid);
                var staffSplash = splash(kit, moss, mid);
                Duels.testSweep(kit.level);
                helper.assertTrue(!blueSplash.isRemoved(), "The opponent's splash was stopped in the fight");
                helper.assertTrue(thirdSplash.isRemoved() && staffSplash.isRemoved(), "A throw from outside the duel landed in the fight");
                blueSplash.discard();
                helper.succeed();
                cleanup.run();
            }));
        }));
    }
}
