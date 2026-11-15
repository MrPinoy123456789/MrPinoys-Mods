package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.duel.DuelPages;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Staff reverse a duel (owner, 2026-11-15: "staff can reverse"). In its own batch, since the arena's state is shared. A
 * reverse gives each their own stake back; a second is refused; a winner who spent the coin stops it with nothing moved;
 * a draw has nothing to reverse.
 */
public final class DuelReverseGameTest {

    private static final String BATCH = "charter-gametest:duel_reverse";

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

    /** Red's killing blow on blue (an outsider, so no race dodges it). */
    private static void kill(LandKit kit, ServerPlayer red, ServerPlayer blue) {
        for (int i = 0; i < 20 && Duels.fighting(); i++) blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
    }

    @GameTest(maxTicks = 200, environment = BATCH)
    public void staffReverseADuelOnceAndNeverMint(GameTestHelper helper) {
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
        ServerPlayer red = kit.faction("RevReds");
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
            Duels.testClear();
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            kit.close();
        };
        step(cleanup, () -> duel(red, blue));
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The fight did not start");
            kill(kit, red, blue);
            helper.assertTrue(!Duels.fighting() && port.wallet(r) == full + 64L * 5 && port.wallet(b) == full - 64L * 5, "Red did not win");
            String id = Duels.testNewest()[0];
            int[] wonBefore = Duels.testTally(red);
            // A reverse gives each their own stake back, and takes the duel off both tallies.
            var done = DuelPages.reverse(id, "test");
            helper.assertTrue(done.done() && port.wallet(r) == full && port.wallet(b) == full,
                    "The reverse did not give the stakes back: " + done.line() + ", red " + port.wallet(r) + ", blue " + port.wallet(b));
            helper.assertTrue(Duels.testTally(red)[0] == wonBefore[0] - 1, "The reversed win stayed on the tally");
            helper.assertTrue(Duels.testNewest()[3].contains("Reversed by staff"), "The stakes line does not say reversed: " + Duels.testNewest()[3]);
            // Once only.
            var again = DuelPages.reverse(id, "test");
            helper.assertTrue(!again.done() && port.wallet(r) == full && port.wallet(b) == full, "A second reverse was not refused");
            red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
            blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
            duel(red, blue);
        }));
        // 26.3 keeps a hurt cooldown on blue from the first killing blow: wait it out.
        helper.runAfterDelay(30, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The second fight did not start");
            kill(kit, red, blue);
            helper.assertTrue(!Duels.fighting() && port.wallet(r) == full + 64L * 5, "Red did not win the second");
            String id = Duels.testNewest()[0];
            // Text review, 6: a reverse the server stopped in the middle is refused, until staff mark it done by hand.
            DuelPages.testInterrupt(id);
            var interrupted = DuelPages.reverse(id, "test");
            helper.assertTrue(!interrupted.done() && interrupted.line().contains("reversed when the server stopped") && port.wallet(r) == full + 64L * 5,
                    "An interrupted reverse ran again: " + interrupted.line());
            helper.assertTrue(DuelPages.finish(id, "test") && !DuelPages.finish(id, "test"), "An interrupted reverse could not be finished, or finished twice");
            helper.assertTrue(!DuelPages.reverse(id, "test").done(), "A finished reverse could be reversed again");
            port.bank(r, full);
            port.bank(b, full);
            red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
            blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
            duel(red, blue);
        }));
        helper.runAfterDelay(60, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The spent coin fight did not start");
            kill(kit, red, blue);
            helper.assertTrue(!Duels.fighting() && port.wallet(r) == full + 64L * 5, "Red did not win the spent coin duel");
            String id = Duels.testNewest()[0];
            // The winner spent it: nothing moves, and the missing amount is said.
            port.bank(r, 64L);
            var spent = DuelPages.reverse(id, "test");
            helper.assertTrue(!spent.done() && port.wallet(r) == 64L && port.wallet(b) == full - 64L * 5,
                    "A reverse paid out coin the winner did not have: " + spent.line() + ", red " + port.wallet(r) + ", blue " + port.wallet(b));
            port.bank(r, full);
            port.bank(b, full);
            duel(red, blue);
        }));
        helper.runAfterDelay(64, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The third fight did not start");
            Duels.testRunOut();
        }));
        helper.runAfterDelay(67, () -> step(cleanup, () -> {
            helper.assertTrue(!Duels.underway(), "The third duel did not end in a draw");
            var draw = DuelPages.reverse(Duels.testNewest()[0], "test");
            helper.assertTrue(!draw.done() && port.wallet(r) == full && port.wallet(b) == full, "A draw was reversed: " + draw.line());
            helper.succeed();
            cleanup.run();
        }));
    }
}
