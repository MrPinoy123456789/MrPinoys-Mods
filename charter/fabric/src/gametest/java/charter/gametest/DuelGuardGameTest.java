package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.combat.CombatLog;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;

/**
 * The second duel audit of 2026-11-15, the ways to force a result from outside the pit. In its own batch, since the
 * arena's state is shared. While a duel is underway a Lord cannot kick, suspend or expel a duellist and a duellist cannot
 * leave their kingdom; nobody leads or handles a duellist; a duellist starts no teleport; going creative in the fight is
 * that duellist's loss; and a lag spike alone never excuses a leave.
 */
public final class DuelGuardGameTest {

    private static final String BATCH = "charter-gametest:duel_guard";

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
    public void nothingFromOutsideThePitForcesAResult(GameTestHelper helper) {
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
        ServerPlayer lord = kit.faction("GuardLords");
        ServerPlayer red = kit.outsider();
        ServerPlayer blue = kit.outsider();
        ServerPlayer officer = kit.outsider();
        PlayerId lordId = new PlayerId(lord.getUUID());
        PlayerId r = new PlayerId(red.getUUID());
        PlayerId b = new PlayerId(blue.getUUID());
        var org = kit.orgOf(lord);
        for (ServerPlayer p : new ServerPlayer[] {red, blue, officer}) {
            rt.state.touch(new PlayerId(p.getUUID()), p.getPlainTextName(), rt.clock.now());
            helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(org, new PlayerId(p.getUUID()))).done(), "A player did not join");
            loaded(p);
        }
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        long full = 64L * 20;
        port.bank(r, full);
        port.bank(b, full);
        Runnable cleanup = () -> {
            red.setGameMode(GameType.SURVIVAL);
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
        step(cleanup, () -> {
            // Second audit, 5: a lag spike alone never excuses a leave from a duel; a kick or the stop does.
            helper.assertTrue(!CombatLog.excusesDuelLeave(false, false, true), "A lag spike excused a duel leave");
            helper.assertTrue(CombatLog.excusesDuelLeave(true, false, false) && CombatLog.excusesDuelLeave(false, true, false),
                    "A staff kick or the stop did not excuse a duel leave");
            // Between duels the guard says nothing.
            helper.assertTrue(Duels.testRefuses(new Actor.Player(lordId), new charter.moderation.actions.LordKick(r, "x")) == null,
                    "The guard refused a kick with no duel on");
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            Duels.testReady(red, blue);
            Duels.testSkipCount();
        });
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The duel did not start");
            // Second audit, 1 and 4: no Lord kick, suspend or expel of a duellist, and a duellist does not leave.
            helper.assertTrue("in_duel".equals(Duels.testRefuses(new Actor.Player(lordId), new charter.moderation.actions.LordKick(r, "x"))),
                    "A Lord could kick a duellist mid fight");
            helper.assertTrue("in_duel".equals(Duels.testRefuses(new Actor.Player(lordId), new charter.moderation.actions.LordSuspend(b, 60_000L, "x"))),
                    "A Lord could suspend a duellist mid fight");
            // Third audit, 2: expelling or leaving keeps the race, so it is no shelter: it goes through.
            helper.assertTrue(Duels.testRefuses(new Actor.Player(lordId), new charter.org.actions.Expel(org, r)) == null,
                    "A Lord's expel of a duellist was refused");
            // Third audit, 1: a vote settling on its timer is never refused by a duel.
            helper.assertTrue(Duels.testRefuses(new Actor.Vote(new charter.id.VoteId(java.util.UUID.randomUUID())),
                    new charter.moderation.actions.LordKick(r, "x")) == null, "A vote was refused by a duel");
            // Third audit, 3: a trident is never stopped; snowballs are; a pearl only once it is inside the pit in a duel.
            var trident = EntityTypes.TRIDENT.create(kit.level, EntitySpawnReason.COMMAND);
            trident.setOwner(officer);
            trident.setPos(mid.getX() + 0.5, kit.y + 1, mid.getZ() + 0.5);
            helper.assertTrue(!Duels.testStops(trident), "A trident would be deleted");
            var snowball = EntityTypes.SNOWBALL.create(kit.level, EntitySpawnReason.COMMAND);
            snowball.setOwner(officer);
            snowball.setPos(mid.getX() + 0.5, kit.y + 1, mid.getZ() + 0.5);
            helper.assertTrue(Duels.testStops(snowball), "A bystander's snowball in the pit was let through");
            var pearlIn = EntityTypes.ENDER_PEARL.create(kit.level, EntitySpawnReason.COMMAND);
            pearlIn.setOwner(officer);
            pearlIn.setPos(mid.getX() + 0.5, kit.y + 1, mid.getZ() + 0.5);
            helper.assertTrue(Duels.testStops(pearlIn), "A bystander's pearl inside the pit in a fight was let through");
            var pearlRoad = EntityTypes.ENDER_PEARL.create(kit.level, EntitySpawnReason.COMMAND);
            pearlRoad.setOwner(officer);
            pearlRoad.setPos(mid.getX() + 0.5, kit.y + 1, mid.getZ() + 11.5);
            helper.assertTrue(!Duels.testStops(pearlRoad), "A bystander's pearl on the road beside the pit was stopped");
            var kick = rt.engine.run(new Actor.Player(lordId), new charter.moderation.actions.LordKick(r, "x"));
            helper.assertTrue(!kick.done(), "The engine ran a Lord's kick of a duellist");
            helper.assertTrue(Duels.testRefuses(new Actor.Admin("staff"), new charter.moderation.actions.LordKick(r, "x")) == null,
                    "Staff were refused");
            // Second audit, 3: nobody leads or handles a duellist, and a duellist handles nobody.
            officer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
            var use = UseEntityCallback.EVENT.invoker();
            helper.assertTrue(use.interact(officer, kit.level, InteractionHand.MAIN_HAND, red, null) == InteractionResult.FAIL,
                    "An officer could lead a duellist mid fight");
            helper.assertTrue(use.interact(red, kit.level, InteractionHand.MAIN_HAND, officer, null) == InteractionResult.FAIL,
                    "A duellist could handle a bystander mid fight");
            // No teleports in a duel.
            helper.assertTrue(charter.mc.cmd.Teleports.start(red, charter.mc.cmd.Teleports.Kind.SPAWN) != null, "A duellist started a teleport");
            // Second audit, A: the put back spot is one block inside the walls, on the floor, never in the air.
            red.teleportTo(mid.getX() + 0.5, kit.y + 30, mid.getZ() - 12.5);
            var spot = Duels.testPutBack(red, kit.level);
            helper.assertTrue(spot != null && Math.abs(spot.y - kit.y) < 0.01 && Math.abs(spot.z - (lo.getZ() + 1.5)) < 0.01
                    && Duels.inPit(kit.level, spot.x, spot.y, spot.z), "The put back spot is in a wall or the air: " + spot);
            red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 2.5);
            // Second audit, C: yielding needs an empty hand and a second click.
            red.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
            Duels.testYieldClick(red);
            Duels.testYieldClick(red);
            helper.assertTrue(Duels.fighting(), "A click with a shield in hand yielded");
            red.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            Duels.testYieldClick(red);
            helper.assertTrue(Duels.fighting(), "One click yielded");
            Duels.testYieldClick(red);
            helper.assertTrue(!Duels.underway() && port.wallet(r) == full - 64L * 10, "Two empty handed clicks did not yield");
            port.bank(r, full);
            port.bank(b, full);
            red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            Duels.testReady(red, blue);
            Duels.testSkipCount();
            helper.runAfterDelay(3, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The wind duel did not start");
                // Second audit, B: the opponent's wind charge push counts, so being blown out is a fair ring out.
                var arrow = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
                arrow.setOwner(blue);
                helper.assertTrue(Duels.duelPush(red, arrow), "The opponent's push did not count");
                red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 12.5);
                helper.runAfterDelay(25, () -> step(cleanup, () -> {
                    helper.assertTrue(!Duels.underway() && port.wallet(r) == full - 64L * 10,
                            "Being blown out by the opponent was not a ring out: red " + port.wallet(r));
                    port.bank(r, full);
                    port.bank(b, full);
                    red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                    Duels.testGate(red, Duels.Side.RED);
                    Duels.testGate(blue, Duels.Side.BLUE);
                    Duels.testStake(red, 10);
                    Duels.testStake(blue, 5);
                    Duels.testReady(red, blue);
                    Duels.testSkipCount();
                    helper.runAfterDelay(3, () -> step(cleanup, () -> {
                        helper.assertTrue(Duels.fighting(), "The creative duel did not start");
                        // Second audit, 3 and H: going creative in the fight is that duellist's loss.
                        red.setGameMode(GameType.CREATIVE);
                        helper.runAfterDelay(2, () -> step(cleanup, () -> {
                            helper.assertTrue(!Duels.underway(), "Going creative did not end the duel");
                            helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full + 64L * 10,
                                    "Going creative was not the duellist's loss: red " + port.wallet(r) + ", blue " + port.wallet(b));
                            helper.succeed();
                            cleanup.run();
                        }));
                    }));
                }));
            }));
        }));
    }
}
