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
 * Duel terms and the record (owner, 2026-11-15: "words with record as well as results of the fight", "filter terms"). In
 * its own batch: the arena's state is shared with the other duel tests. Terms go through the chat filter when set and
 * again at the start, a change of terms clears both Agrees, the loser's terms stand on the record with both tallies and
 * a Chronicle line, staff strike them, and terms run out.
 */
public final class DuelTermsGameTest {

    private static final String BATCH = "charter-gametest:duel_terms";

    public static boolean noRude(String text) {
        return !text.contains("rude");
    }

    public static boolean noKills(String text) {
        return !text.contains("kills");
    }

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

    @GameTest(maxTicks = 200, environment = BATCH)
    public void termsAreFilteredAgreedRecordedStruckAndRunOut(GameTestHelper helper) throws Exception {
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
        ServerPlayer red = kit.faction("TermReds");
        ServerPlayer blue = kit.outsider();
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        for (ServerPlayer p : new ServerPlayer[] {red, blue}) loaded(p);
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        port.bank(new PlayerId(red.getUUID()), 64L * 20);
        port.bank(b, 64L * 20);
        int wonBefore = rt.state.history.of(charter.duel.DuelEvents.Won.class).size();
        int endedBefore = rt.state.history.of(charter.duel.DuelEvents.TermEnded.class).size();
        Runnable cleanup = () -> {
            Duels.testGuard(null);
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
        var noRude = DuelTermsGameTest.class.getMethod("noRude", String.class);
        var noKills = DuelTermsGameTest.class.getMethod("noKills", String.class);
        step(cleanup, () -> {
            Duels.testGuard(noRude);
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            // The filter refuses a line when it is set.
            Duels.testTerms(red, 10, "rude words", "7");
            helper.assertTrue(Duels.testTermsOf(red).isEmpty(), "A refused line was taken as terms");
            Duels.testTerms(red, 10, "no kills on Everdelle", "7");
            helper.assertTrue(Duels.testTermsOf(red).equals("no kills on Everdelle"), "Terms were not set: " + Duels.testTermsOf(red));
            // A bar typed in the terms stays in them; it never splits the form (owner, 2026-11-16).
            Duels.testTerms(red, 10, "no kills | no raids", "7");
            helper.assertTrue(Duels.testTermsOf(red).equals("no kills | no raids"), "A bar in the terms broke the form: " + Duels.testTermsOf(red));
            Duels.testTerms(red, 10, "no kills on Everdelle", "7");
            Duels.testStake(blue, 5);
            // A change of terms clears both Agrees.
            Duels.testAgree(red);
            Duels.testAgree(blue);
            helper.assertTrue(Duels.testAgreed(red) && Duels.testAgreed(blue), "The agrees did not take");
            Duels.testTerms(red, 10, "no kills on Everdelle for a week", "7");
            helper.assertTrue(!Duels.testAgreed(red) && !Duels.testAgreed(blue), "Changing terms did not clear the agrees");
            // Text review, 1: a form the bank refuses changes nothing, terms included, and clears nobody's Agree.
            Duels.testAgree(red);
            Duels.testAgree(blue);
            Duels.testTerms(red, 1_000_000, "", "1");
            helper.assertTrue(Duels.testTermsOf(red).equals("no kills on Everdelle for a week") && Duels.testAgreed(blue) && Duels.testAgreed(red),
                    "A refused stake changed the terms: " + Duels.testTermsOf(red));
            // The filter is asked again at the start: a word list that now refuses the line stops it.
            Duels.testGuard(noKills);
            Duels.testReady(red, blue);
            helper.assertTrue(!Duels.testCountingDown(), "A duel started with terms the filter now refuses");
            Duels.testGuard(null);
            Duels.testReady(red, blue);
            helper.assertTrue(Duels.testCountingDown(), "The duel did not start once the terms passed");
            Duels.testSkipCount();
        });
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The duel did not start");
            // Red, with terms, loses to blue's killing blow.
            // A race passive may dodge a melee hit by chance: swing until one lands.
            for (int i = 0; i < 20 && Duels.fighting(); i++) {
                red.setInvulnerableTime(0);
                red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 1000f);
            }
            helper.assertTrue(!Duels.fighting() && red.isAlive(), "The killing blow did not end the duel");
            Duels.testGuard(noRude);
            String[] newest = Duels.testNewest();
            helper.assertTrue(newest != null && newest[1].equals("STANDING") && newest[2].equals("kill"),
                    "The loser's terms are not standing on the record: " + java.util.Arrays.toString(newest));
            helper.assertTrue(newest[3].contains(", 7 days:**") && newest[3].contains(":** \"no kills on Everdelle for a week\""), "The stakes line is wrong: " + newest[3]);
            helper.assertTrue(newest[4].equals("true") && newest[5].equals("true"), "The duel is not waiting for the stakes list");
            int[] rt0 = Duels.testTally(red);
            int[] bt0 = Duels.testTally(blue);
            helper.assertTrue(rt0[1] >= 1 && bt0[0] >= 1, "The tallies did not count the duel");
            helper.assertTrue(rt.state.history.of(charter.duel.DuelEvents.Won.class).size() == wonBefore + 1, "No Chronicle line for the duel");
            var line = rt.state.history.of(charter.duel.DuelEvents.Won.class).get(wonBefore);
            helper.assertTrue(line.terms() && line.winner().value().equals(blue.getUUID()), "The Chronicle line is wrong: " + line);
            // Staff strike the terms.
            helper.assertTrue(DuelPages.strike(newest[0], "test") != null, "Staff could not strike the terms");
            helper.assertTrue(Duels.testNewest()[1].equals("STRUCK"), "The terms were not struck");
            // Text review, 2: struck terms are gone from the line players and Discord see.
            helper.assertTrue(Duels.testNewest()[3].contains(":** struck by staff") && !Duels.testNewest()[3].contains("Everdelle"),
                    "Struck terms still show: " + Duels.testNewest()[3]);
            helper.assertTrue(DuelPages.strike(newest[0], "test") == null, "Terms were struck twice");
            // A second duel's terms run out.
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testTerms(red, 0, "say sorry in chat", "1");
            Duels.testReady(red, blue);
            Duels.testSkipCount();
            helper.runAfterDelay(25, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The second duel did not start");
                for (int i = 0; i < 20 && Duels.fighting(); i++) {
                    red.setInvulnerableTime(0);
                    red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 1000f);
                }
                helper.assertTrue(Duels.testNewest()[1].equals("STANDING"), "The friendly duel's terms do not stand: " + java.util.Arrays.toString(Duels.testNewest()));
                Duels.testExpire(rt.clock.now() + 2L * 86_400_000L);
                helper.assertTrue(Duels.testNewest()[1].equals("ENDED"), "The terms did not run out");
                helper.assertTrue(rt.state.history.of(charter.duel.DuelEvents.TermEnded.class).size() == endedBefore + 1, "No Chronicle line when the terms ran out");
                helper.assertTrue(Duels.testNewest()[3].contains("(friendly)") && Duels.testNewest()[3].contains("Ended "),
                        "The stakes line for ended terms is wrong: " + Duels.testNewest()[3]);
                // Owner: "log that they backed down". Walking off in the count is a back down, on the record and the list.
                Duels.testGate(red, Duels.Side.RED);
                Duels.testGate(blue, Duels.Side.BLUE);
                Duels.testStake(red, 3);
                Duels.testStake(blue, 3);
                Duels.testReady(red, blue);
                helper.assertTrue(Duels.testCountingDown(), "The back down duel did not count");
                red.teleportTo(mid.getX() + 20.5, kit.y, mid.getZ() - 7.5);
                helper.runAfterDelay(2, () -> step(cleanup, () -> {
                    String[] back = Duels.testNewest();
                    helper.assertTrue(!Duels.underway() && back[2].equals("backdown") && back[5].equals("true"),
                            "Walking off in the count was not recorded as a back down: " + java.util.Arrays.toString(back));
                    helper.assertTrue(back[3].contains("backed down against") && back[3].contains("(walked off)") && back[3].contains("Stakes returned (") && back[3].contains(" each)"),
                            "The back down line is wrong: " + back[3]);
                    helper.assertTrue(Duels.testTally(red)[3] >= 1, "The back down was not counted");
                    helper.assertTrue(port.wallet(new PlayerId(red.getUUID())) == 64L * 20 - 64L * 10, "A back down moved coin");
                    // Owner, 2026-11-16: "the days should be optional too". A one off: the days box left empty.
                    Duels.testNoBackDownWait();
                    red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                    Duels.testGate(red, Duels.Side.RED);
                    Duels.testGate(blue, Duels.Side.BLUE);
                    Duels.testTerms(red, 0, "gives up the river plot", "");
                    helper.assertTrue(Duels.testTermsOf(red).equals("gives up the river plot"), "Empty days refused the terms: " + Duels.testTermsOf(red));
                    String screenLine = Duels.testTermsLine(red);
                    helper.assertTrue(screenLine.contains("loses: \"gives up the river plot\"") && !screenLine.contains("days"),
                            "The screen line for a one off is wrong: " + screenLine);
                    Duels.testAgree(red);
                    Duels.testAgree(blue);
                    helper.assertTrue(Duels.testAgreed(red) && Duels.testAgreed(blue), "A one off could not be agreed");
                    Duels.testReady(red, blue);
                    Duels.testSkipCount();
                    helper.runAfterDelay(25, () -> step(cleanup, () -> {
                        helper.assertTrue(Duels.fighting(), "The one off duel did not start");
                        for (int i = 0; i < 20 && Duels.fighting(); i++) {
                            red.setInvulnerableTime(0);
                            red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 1000f);
                        }
                        String[] once = Duels.testNewest();
                        helper.assertTrue(once[1].equals("STANDING"), "The one off does not stand: " + java.util.Arrays.toString(once));
                        helper.assertTrue(once[3].contains(":** \"gives up the river plot\"") && !once[3].contains(", 0 days") && !once[3].contains("Ends") && !once[3].contains("days"),
                                "The stakes post for a one off is wrong: " + once[3]);
                        String[] text = Duels.testNewestText();
                        helper.assertTrue(text[0].contains("owes") && text[0].contains(": \"gives up the river plot\"") && !text[0].contains("days"),
                                "The pit line for a one off is wrong: " + text[0]);
                        helper.assertTrue(text[1].contains("(one off)") && !text[1].contains("ends ") && !text[1].contains("days"),
                                "The book for a one off is wrong: " + text[1]);
                        helper.assertTrue(text[2].contains(", one off: \"gives up the river plot\"") && !text[2].contains("until"),
                                "The chat line for a one off is wrong: " + text[2]);
                        // It never runs out on a timer.
                        Duels.testExpire(rt.clock.now() + 400L * 86_400_000L);
                        helper.assertTrue(Duels.testNewest()[1].equals("STANDING"), "A one off ran out on the clock");
                        helper.succeed();
                        cleanup.run();
                    }));
                }));
            }));
        }));
    }
}
