package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.combat.CombatLog;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * The duel audit of 2026-11-15, both parts. In its own batch, since the arena is one and its state is shared with
 * {@link DuelGameTest}.
 *
 * <p>Part one: a stale Agree is not taken; a side in creative cannot start a duel, and one who goes creative in the count
 * calls it off with stakes back and nobody moved; every stake charge is flushed to the bank at once and names the duel
 * and the opponent; duel hits tag nobody, the killing blow included; only the opponent may reel or affect a duellist,
 * and a mob cannot hurt one; a server stop leaves the refunds owed in the file, paid at the next start.
 *
 * <p>Part two: a pet is cleared from the pit and its bite is no duel hit; staff godmode gives way to the opponent's hit;
 * both gates are shut when the fight starts; a duellist out of the pit is put back, not lost; a lethal hit that is not
 * the opponent's is a draw; walking off in the count calls it off; an idle side is given up.
 */
public final class DuelAuditGameTest {

    private static final String BATCH = "charter-gametest:duel_alone";

    private static int[] at(BlockPos p, int dy) {
        return new int[] {p.getX(), p.getY() + dy, p.getZ()};
    }

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    private static List<String> since(GamePort port, int from) {
        return List.copyOf(port.events.subList(from, port.events.size()));
    }

    /** Whether every charge in these events is followed at once by a flush. */
    private static boolean chargesFlushed(List<String> events) {
        boolean any = false;
        for (int i = 0; i < events.size(); i++) {
            if (!events.get(i).startsWith("charge ")) continue;
            any = true;
            if (i + 1 >= events.size() || !events.get(i + 1).equals("flush")) return false;
        }
        return any;
    }

    private static boolean in(ServerPlayer p) {
        return Duels.inPit(p.level(), p.getX(), p.getY(), p.getZ());
    }

    /** Both take their sides with these stakes, agree and ready; the count is skipped. */
    private static void duel(ServerPlayer red, ServerPlayer blue, int redStake, int blueStake) {
        Duels.testGate(red, Duels.Side.RED);
        Duels.testGate(blue, Duels.Side.BLUE);
        Duels.testStake(red, redStake);
        Duels.testStake(blue, blueStake);
        Duels.testReady(red, blue);
        Duels.testSkipCount();
    }

    /** Runs a step, cleaning up and failing the test if it throws. */
    private static void step(Runnable cleanup, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    @GameTest(maxTicks = 300, environment = BATCH)
    public void theDuelAuditFixesHold(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        var k = rt.knobs;
        int[] pitWas = k.duelPit, redGateWas = k.duelRedGate, redStartWas = k.duelRedStart, blueGateWas = k.duelBlueGate,
                blueStartWas = k.duelBlueStart;
        String dimWas = k.duelDimension;
        boolean onWas = k.duelsEnabled;
        boolean godWas = k.adminKingdomGodmode;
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
        k.adminKingdomGodmode = true;
        Duels.testClear();
        BlockPos redGate = mid.offset(0, 1, -6);

        ServerPlayer red = kit.faction("AuditReds");
        ServerPlayer blue = kit.outsider();
        ServerPlayer third = kit.outsider();
        PlayerId r = new PlayerId(red.getUUID());
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        var redOrg = rt.state.org(rt.state.root(kit.orgOf(red))).orElseThrow();
        for (ServerPlayer p : new ServerPlayer[] {red, blue, third}) loaded(p);
        // A side is held only from near its own gate.
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        long full = 64L * 20;
        port.bank(r, full);
        port.bank(b, full);
        Runnable cleanup = () -> {
            Duels.testClear();
            red.setGameMode(GameType.SURVIVAL);
            blue.setGameMode(GameType.SURVIVAL);
            redOrg.adminKingdom = false;
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            k.adminKingdomGodmode = godWas;
            kit.close();
        };
        step(cleanup, () -> {
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            // Part one, 8: an Agree from a screen drawn before the last change is not taken.
            Duels.testAgreeStale(red);
            helper.assertTrue(!Duels.testAgreed(red), "A stale Agree was taken");
            // Part one, 3: a side that went creative after the gate cannot start the duel, and nothing is charged.
            red.setGameMode(GameType.CREATIVE);
            Duels.testReady(red, blue);
            helper.assertTrue(!Duels.testCountingDown() && port.wallet(r) == full && port.wallet(b) == full,
                    "A duel started with a side in creative");
            red.setGameMode(GameType.SURVIVAL);
            // Part one, 1 and 9: each charge is flushed to the bank at once and names the duel and the opponent.
            int mark = port.events.size();
            Duels.testReady(red, blue);
            helper.assertTrue(Duels.testCountingDown(), "Both ready did not start the count");
            List<String> events = since(port, mark);
            helper.assertTrue(chargesFlushed(events), "A stake charge was not flushed at once: " + events);
            helper.assertTrue(events.stream().anyMatch(e -> e.startsWith("charge duel stake, duel ") && e.endsWith(", vs " + blue.getPlainTextName())),
                    "Red's bank line does not name the duel and blue: " + events);
            helper.assertTrue(red.entityTags().contains(Duels.TAG) && red.entityTags().contains(Duels.TAG_VS + blue.getUUID()),
                    "Red was not tagged for the count: " + red.entityTags());
            // Part one, 3: going creative in the count calls the duel off.
            blue.setGameMode(GameType.CREATIVE);
            Duels.testSkipCount();
        });
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(!Duels.underway(), "A side in creative did not call the duel off");
            helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full, "Calling off did not give the stakes back: red "
                    + port.wallet(r) + ", blue " + port.wallet(b));
            helper.assertTrue(!in(blue) && !in(red), "A called off duel moved someone into the pit");
            helper.assertTrue(!red.entityTags().contains(Duels.TAG), "The duel tag stayed after the duel");
            blue.setGameMode(GameType.SURVIVAL);
            // Part two, 1: a pet in the pit goes out when the count starts. Part two, 4: an open gate is shut at the fight.
            var wolf = EntityTypes.WOLF.create(kit.level, EntitySpawnReason.COMMAND);
            wolf.tame(blue);
            wolf.setPos(mid.getX() + 0.5, kit.y, mid.getZ() + 0.5);
            kit.level.addFreshEntity(wolf);
            kit.level.setBlock(redGate, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(BlockStateProperties.OPEN, true), 3);
            // Part two, 2: the reds are staff with godmode on.
            redOrg.adminKingdom = true;
            duel(red, blue, 10, 5);
            helper.assertTrue(Duels.testCountingDown(), "A staff duellist could not start a duel");
            helper.assertTrue(!Duels.inPit(wolf.level(), wolf.getX(), wolf.getY(), wolf.getZ()), "A pet stayed in the pit at the count");
            helper.runAfterDelay(3, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The second duel did not start");
                helper.assertTrue(!kit.level.getBlockState(redGate).getValue(BlockStateProperties.OPEN), "The gate was not shut when the fight started");
                // Part two, 1: a pet's bite is no duel hit.
                helper.assertTrue(!Duels.duelHit(red, wolf), "A pet's bite counted as a duel hit");
                // Part two, 2: godmode gives way to the opponent's hit.
                helper.assertTrue(charter.mc.AdminGodmode.protectedPlayer(red), "Red is not under godmode for the test");
                float was = red.getHealth();
                red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 2f);
                helper.assertTrue(red.getHealth() < was, "Godmode stopped the opponent's hit");
                red.setInvulnerableTime(0);
                // Part one, 4: a duel hit tags neither side.
                helper.assertTrue(!CombatLog.tagged(red) && !CombatLog.tagged(blue), "A duel hit combat tagged a duellist");
                // Part one, 5 and part two, 3: only the opponent reels or affects a duellist; a mob does not hurt one.
                helper.assertTrue(Duels.pullRefused(red, third) && !Duels.pullRefused(red, blue), "The rod rule is wrong");
                helper.assertTrue(!Duels.mayAffect(third, red) && Duels.mayAffect(blue, red), "The affect hook is wrong");
                Zombie zombie = EntityTypes.ZOMBIE.create(kit.level, EntitySpawnReason.COMMAND);
                zombie.setPos(red.getX(), red.getY(), red.getZ());
                helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(red, kit.level.damageSources().mobAttack(zombie), 4f),
                        "A mob could hurt a duellist");
                // Part two, 3 and 6: thrown out of the pit is no loss; a second later they are back on their start.
                red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 12.5);
                helper.runAfterDelay(25, () -> step(cleanup, () -> {
                    helper.assertTrue(Duels.fighting() && in(red), "A duellist out of the pit was not put back, or lost");
                    redOrg.adminKingdom = false;
                    // Part two, 8: a lethal hit that is not the opponent's is a draw, and nobody dies.
                    red.hurtServer(kit.level, kit.level.damageSources().generic(), 1000f);
                    helper.assertTrue(!Duels.underway() && red.isAlive(), "A lethal hit from nobody did not end the duel as a draw");
                    helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full, "The draw did not give the stakes back");
                    duel(red, blue, 10, 5);
                    helper.runAfterDelay(3, () -> step(cleanup, () -> {
                        helper.assertTrue(Duels.fighting(), "The third duel did not start");
                        // Part one, 2: a stop settles but pays nothing; the refunds wait in the file for the next start.
                        Duels.testStop();
                        helper.assertTrue(!Duels.underway(), "The stop did not end the duel");
                        helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full - 64L * 5,
                                "The stop paid coin while the bank may be closing: red " + port.wallet(r) + ", blue " + port.wallet(b));
                        helper.assertTrue(Duels.testOwed() == 64L * 15, "The stop did not keep the refunds owed: " + Duels.testOwed());
                        int before = port.events.size();
                        Duels.testPayOwed();
                        List<String> paid = since(port, before);
                        helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full && Duels.testOwed() == 0, "The next start did not pay the refunds");
                        helper.assertTrue(!paid.isEmpty() && paid.get(paid.size() - 1).equals("flush"), "The refunds were not flushed: " + paid);
                        duel(red, blue, 10, 5);
                        helper.runAfterDelay(3, () -> step(cleanup, () -> {
                            helper.assertTrue(Duels.fighting(), "The fourth duel did not start");
                            int mark = port.events.size();
                            blue.setInvulnerableTime(0);
                            blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                            helper.assertTrue(!Duels.fighting() && blue.isAlive(), "The killing blow did not end the duel");
                            helper.assertTrue(!CombatLog.tagged(red) && !CombatLog.tagged(blue), "The killing blow combat tagged a duellist");
                            List<String> won = since(port, mark);
                            helper.assertTrue(won.stream().anyMatch(e -> e.startsWith("credit duel winnings, duel ") && e.endsWith(", beat " + blue.getPlainTextName())),
                                    "The winnings line does not name the duel and the loser: " + won);
                            helper.assertTrue(port.wallet(r) == full + 64L * 5 && port.wallet(b) == full - 64L * 5,
                                    "The winner did not take both stakes: red " + port.wallet(r) + ", blue " + port.wallet(b));
                            // Part two, 5: walking off from your gate in the count calls it off.
                            Duels.testGate(red, Duels.Side.RED);
                            Duels.testGate(blue, Duels.Side.BLUE);
                            Duels.testReady(red, blue);
                            helper.assertTrue(Duels.testCountingDown(), "The fifth duel did not count");
                            red.teleportTo(mid.getX() + 20.5, kit.y, mid.getZ() - 7.5);
                            helper.runAfterDelay(2, () -> step(cleanup, () -> {
                                helper.assertTrue(!Duels.underway(), "Walking off in the count did not call the duel off");
                                red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                                // Part two, 9: an idle side is given up.
                                Duels.testGate(red, Duels.Side.RED);
                                helper.assertTrue(Duels.testSideAt(red) == Duels.Side.RED, "Red could not take a side again");
                                Duels.testIdle(red);
                                helper.runAfterDelay(22, () -> {
                                    try {
                                        helper.assertTrue(Duels.testSideAt(red) == null, "An idle side was not given up");
                                        helper.succeed();
                                    } finally {
                                        cleanup.run();
                                    }
                                });
                            }));
                        }));
                    }));
                }));
            }));
        }));
    }
}
