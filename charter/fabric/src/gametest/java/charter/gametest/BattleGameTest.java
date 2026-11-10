package charter.gametest;

import charter.id.OrgId;
import charter.mc.CharterRuntime;
import charter.mc.land.Protection;
import charter.mc.season.battle.BattleWorld;
import charter.season.SeasonBook;
import charter.season.battle.Battles;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The war hour (owner, 2026-11-09): an operator marks a field and two camps and starts it; /battle takes each kingdom
 * to its own camp; a kill on the field scores for the killer's kingdom; the end names the winner and the bar goes.
 */
public final class BattleGameTest {

    @GameTest(maxTicks = 100)
    public void aWarHourOnTheField(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            SeasonBook.Battle was = book.battle;
            book.battle = new SeasonBook.Battle();
            try {
                ServerPlayer red = kit.faction("Reds");
                OrgId reds = kit.orgOf(red);
                ServerPlayer blue = kit.faction("Blues");
                var server = kit.server;
                var cmds = server.getCommands();
                var op = server.createCommandSourceStack();

                var mid = kit.pos(0, 0);
                cmds.performPrefixedCommand(op.withPosition(net.minecraft.world.phys.Vec3.atBottomCenterOf(mid)).withLevel(kit.level),
                        "charter admin battle field 40");
                helper.assertTrue(book.battle.radius == 40 && Protection.dimension(kit.level).equals(book.battle.dimension), "The field was not set");
                cmds.performPrefixedCommand(op.withPosition(net.minecraft.world.phys.Vec3.atBottomCenterOf(kit.pos(-10, 0))).withLevel(kit.level),
                        "charter admin battle camp add");
                cmds.performPrefixedCommand(op.withPosition(net.minecraft.world.phys.Vec3.atBottomCenterOf(kit.pos(10, 0))).withLevel(kit.level),
                        "charter admin battle camp add");
                helper.assertTrue(book.battle.camps.size() == 2, "The camps were not added");

                cmds.performPrefixedCommand(red.createCommandSourceStack(), "battle");
                helper.assertTrue(!Battles.onField(rt.state, Protection.dimension(kit.level), red.getX() + 1000, red.getZ()),
                        "Sanity: far away is off the field");
                cmds.performPrefixedCommand(op, "charter admin battle start 30");
                helper.assertTrue(book.battle.running, "The war hour did not start");
                helper.assertTrue(BattleWorld.bar() != null, "No war hour bar");

                cmds.performPrefixedCommand(red.createCommandSourceStack(), "battle");
                cmds.performPrefixedCommand(blue.createCommandSourceStack(), "battle");
                SeasonBook.Camp redCamp = book.battle.camps.get(book.battle.sides.get(reds));
                helper.assertTrue(Math.abs(red.getX() - (redCamp.x() + 0.5)) < 0.01 && Math.abs(red.getZ() - (redCamp.z() + 0.5)) < 0.01,
                        "/battle did not take the Reds to their camp");
                helper.assertTrue(book.battle.sides.size() == 2 && !book.battle.sides.get(reds).equals(book.battle.sides.get(kit.orgOf(blue))),
                        "The two kingdoms share a camp");

                // A mock player takes no hit until its client says it has loaded (as in BountyGameTest).
                blue.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(!blue.isAlive(), "Blue did not die");
                helper.assertTrue(book.battle.kills.getOrDefault(reds, 0) == 1, "The kill on the field did not score");
                helper.assertTrue(reds.equals(Battles.leader(rt.state)), "The Reds do not lead");

                cmds.performPrefixedCommand(op, "charter admin battle end");
                helper.assertTrue(!book.battle.running, "The war hour did not end");
                BattleWorld.tend(server);
                helper.assertTrue(BattleWorld.bar() == null, "The bar stayed after the end");
                helper.succeed();
            } finally {
                book.battle = was;
                BattleWorld.tend(kit.server);
            }
        }
    }
}
