package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The duel arena (owner, 2026-11-14). One arena, so one test runs every case in turn: the gates, a staked duel won by a
 * killing blow between two members of one kingdom with friendly fire off (it lands, the loser lives, keeps their totem,
 * and the winner takes both stakes), a stranger walked out and unable to hurt a duellist, the gates shut to clicks mid fight, a friendly duel lost by
 * yielding at your own gate, and a draw when the time runs out.
 */
public final class DuelGameTest {

    private record Arena(int[] pit, int[] redGate, int[] redStart, int[] blueGate, int[] blueStart, String dimension, boolean on,
                         boolean fire) {
        static Arena of(CharterRuntime rt) {
            var k = rt.knobs;
            return new Arena(k.duelPit, k.duelRedGate, k.duelRedStart, k.duelBlueGate, k.duelBlueStart, k.duelDimension, k.duelsEnabled,
                    k.kingdomFriendlyFire);
        }

        void restore(CharterRuntime rt) {
            var k = rt.knobs;
            k.duelPit = pit;
            k.duelRedGate = redGate;
            k.duelRedStart = redStart;
            k.duelBlueGate = blueGate;
            k.duelBlueStart = blueStart;
            k.duelDimension = dimension;
            k.duelsEnabled = on;
            k.kingdomFriendlyFire = fire;
        }
    }

    private static int[] at(BlockPos p, int dy) {
        return new int[] {p.getX(), p.getY() + dy, p.getZ()};
    }

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    @GameTest(maxTicks = 200)
    public void aDuelFromTheGatesToTheWinnersStakes(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        Arena was = Arena.of(rt);
        // As on live: the pit stands on an admin kingdom's keep, so it is spawn land (no PvP), and the duellists are not staff.
        ServerPlayer staff = kit.faction("DuelSpawn");
        kit.keep(staff);
        var spawnOrg = rt.state.org(rt.state.root(kit.orgOf(staff))).orElseThrow();
        boolean rulesWas = rt.knobs.spawnRulesEnabled;
        BlockPos mid = kit.nexusPos();
        BlockPos lo = mid.offset(-6, 0, -6);
        BlockPos hi = mid.offset(6, 0, 6);
        rt.knobs.duelPit = new int[] {lo.getX(), kit.y - 1, lo.getZ(), hi.getX(), kit.y + 20, hi.getZ()};
        rt.knobs.duelRedGate = at(mid.offset(0, 0, -6), 1);
        rt.knobs.duelRedStart = at(mid.offset(2, 0, -3), -1);
        rt.knobs.duelBlueGate = at(mid.offset(0, 0, 6), 1);
        rt.knobs.duelBlueStart = at(mid.offset(2, 0, 3), -1);
        rt.knobs.duelDimension = charter.mc.land.Protection.dimension(kit.level);
        rt.knobs.duelsEnabled = true;
        rt.knobs.kingdomFriendlyFire = false;
        Duels.testClear();

        ServerPlayer red = kit.faction("DuelReds");
        ServerPlayer blue = kit.outsider();
        ServerPlayer third = kit.outsider();
        PlayerId r = new PlayerId(red.getUUID());
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        // Kingdom mates, with friendly fire off: only the duel lets them hurt each other.
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        for (ServerPlayer p : new ServerPlayer[] {red, blue, third}) loaded(p);
        // A side is held only from near its own gate.
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        port.bank(r, 64L * 20);
        port.bank(b, 64L * 20);
        spawnOrg.adminKingdom = true;
        rt.knobs.spawnRulesEnabled = true;
        charter.mc.land.SpawnRules.refresh();
        Runnable cleanup = () -> {
            Duels.testClear();
            was.restore(rt);
            spawnOrg.adminKingdom = false;
            rt.knobs.spawnRulesEnabled = rulesWas;
            charter.mc.land.SpawnRules.refresh();
            kit.close();
        };
        try {
            helper.assertTrue(charter.mc.land.SpawnRules.inSpawn(kit.level, mid.offset(2, 1, 0)), "The test pit is not spawn land");
            // The gates: red, then red again is taken, then blue pairs them.
            Duels.testGate(red, Duels.Side.RED);
            helper.assertTrue(Duels.testSideAt(red) == Duels.Side.RED, "Red's sneaking click did not take red");
            Duels.testGate(blue, Duels.Side.RED);
            helper.assertTrue(Duels.testSideAt(blue) == null, "Blue took a side red holds");
            Duels.testGate(blue, Duels.Side.BLUE);
            helper.assertTrue(Duels.testSideAt(blue) == Duels.Side.BLUE, "Blue's sneaking click did not take blue");
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            Duels.testStake(red, 1000);
            helper.assertTrue(port.wallet(r) == 64L * 20, "A stake past the bank moved coin");
            Duels.testStake(red, 10);
            Duels.testReady(red, blue);
            helper.assertTrue(Duels.testCountingDown(), "Both ready did not start the count");
            helper.assertTrue(port.wallet(r) == 64L * 10 && port.wallet(b) == 64L * 15, "The stakes did not go into escrow: red "
                    + port.wallet(r) + ", blue " + port.wallet(b));
            Duels.testSkipCount();
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(Duels.fighting(), "The fight did not start after the count");
                helper.assertTrue(Duels.inPit(red.level(), red.getX(), red.getY(), red.getZ())
                        && Duels.inPit(blue.level(), blue.getX(), blue.getY(), blue.getZ()), "The duellists were not put in the pit");
                // A stranger in the pit is walked out, and cannot hurt a duellist.
                third.teleportTo(red.getX(), red.getY(), red.getZ() + 1);
                helper.assertTrue(Duels.walkOut(third, kit.level) && !Duels.inPit(third.level(), third.getX(), third.getY(), third.getZ()),
                        "A stranger stayed in the pit");
                helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(red, kit.level.damageSources().playerAttack(third), 5f),
                        "A stranger could hurt a duellist");
                // In spawn land a duel swing passes the attack check, and a duel hit lands; a stranger's swing does not.
                var attack = net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.invoker();
                helper.assertTrue(attack.interact(red, kit.level, InteractionHand.MAIN_HAND, blue, null) == net.minecraft.world.InteractionResult.PASS,
                        "A duel swing was refused in spawn land");
                helper.assertTrue(attack.interact(third, kit.level, InteractionHand.MAIN_HAND, red, null) != net.minecraft.world.InteractionResult.PASS,
                        "A stranger's swing at a duellist was let through");
                float full = blue.getHealth();
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 2f);
                helper.assertTrue(blue.getHealth() < full, "A duel hit did not land in spawn land");
                blue.setInvulnerableTime(0);
                // The killing blow: a kingdom mate's hit lands in the duel, the loser lives and keeps the totem.
                blue.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(blue.isAlive() && !Duels.fighting(), "The killing blow did not end the duel with the loser alive");
                helper.assertTrue(blue.getHealth() == blue.getMaxHealth(), "The loser was not healed: " + blue.getHealth());
                helper.assertTrue(blue.getItemInHand(InteractionHand.OFF_HAND).is(Items.TOTEM_OF_UNDYING), "The loser's totem was used up");
                helper.assertTrue(!Duels.inPit(blue.level(), blue.getX(), blue.getY(), blue.getZ()), "The loser was not put outside");
                helper.assertTrue(port.wallet(r) == 64L * 10 + 64L * 15 && port.wallet(b) == 64L * 15,
                        "The winner did not take both stakes: red " + port.wallet(r) + ", blue " + port.wallet(b));

                // A friendly duel, lost by yielding at your own gate.
                Duels.testGate(red, Duels.Side.RED);
                Duels.testGate(blue, Duels.Side.BLUE);
                Duels.testReady(red, blue);
                Duels.testSkipCount();
            } catch (RuntimeException | Error e) {
                cleanup.run();
                throw e;
            }
            helper.runAfterDelay(3, () -> {
                try {
                    helper.assertTrue(Duels.fighting(), "The friendly duel did not start");
                    long before = port.wallet(r);
                    // Mid fight nobody opens a gate, not a stranger and not a duellist at the other gate.
                    helper.assertTrue(Duels.testClickGate(third, Duels.Side.BLUE, false) == net.minecraft.world.InteractionResult.FAIL,
                            "A stranger's click on a gate was let through mid fight");
                    helper.assertTrue(Duels.testClickGate(red, Duels.Side.BLUE, true) == net.minecraft.world.InteractionResult.FAIL && Duels.fighting(),
                            "A click on the opponent's gate did something");
                    // Yielding is two sneaking clicks with an empty hand.
                    red.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    Duels.testClickGate(red, Duels.Side.RED, true);
                    helper.assertTrue(Duels.fighting(), "One click on your own gate yielded");
                    Duels.testClickGate(red, Duels.Side.RED, true);
                    helper.runAfterDelay(2, () -> {
                        try {
                            helper.assertTrue(!Duels.fighting() && port.wallet(r) == before, "Yielding at your own gate did not end a friendly duel");

                            // A draw when the time runs out.
                            Duels.testGate(red, Duels.Side.RED);
                            Duels.testGate(blue, Duels.Side.BLUE);
                            Duels.testReady(red, blue);
                            Duels.testSkipCount();
                        } catch (RuntimeException | Error e) {
                            cleanup.run();
                            throw e;
                        }
                        helper.runAfterDelay(3, () -> {
                            try {
                                helper.assertTrue(Duels.fighting(), "The third duel did not start");
                                Duels.testRunOut();
                                helper.runAfterDelay(2, () -> {
                                    try {
                                        helper.assertTrue(!Duels.fighting(), "Time running out did not end the duel");
                                        helper.assertTrue(!Duels.inPit(red.level(), red.getX(), red.getY(), red.getZ())
                                                && !Duels.inPit(blue.level(), blue.getX(), blue.getY(), blue.getZ()), "A draw left someone in the pit");
                                        helper.succeed();
                                    } finally {
                                        cleanup.run();
                                    }
                                });
                            } catch (RuntimeException | Error e) {
                                cleanup.run();
                                throw e;
                            }
                        });
                    });
                } catch (RuntimeException | Error e) {
                    cleanup.run();
                    throw e;
                }
            });
        });
    }
}
