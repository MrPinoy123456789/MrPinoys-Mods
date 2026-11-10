package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.season.battle.BattleWorld;
import charter.season.SeasonBook;
import charter.season.battle.Battles;
import charter.season.battle.Beefs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * A Saturday beef war on the war hour field (owner, 2026-11-10): /battle takes each side to its camp in the muster, no
 * hits land in the muster, a stranger is walked off the field, and the last kingdom standing wins. One tick, so the
 * war week knob is never seen by another test. Mock players are not on the server's player list, so the field's tick is
 * given them by hand.
 */
public final class BeefWarGameTest {

    @GameTest(maxTicks = 100)
    public void lastKingdomStandingOnTheField(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            SeasonBook.Battle was = book.battle;
            List<SeasonBook.Beef> beefsWas = new ArrayList<>(book.beefs);
            boolean weekWas = rt.knobs.weekScheduleEnabled;
            int daysWas = rt.knobs.beefMemberDays;
            OrgId drumWas = book.drumWinner;
            long drumUntilWas = book.drumUntil;
            book.battle = new SeasonBook.Battle();
            try {
                rt.knobs.weekScheduleEnabled = true;
                rt.knobs.beefMemberDays = 0;
                ServerPlayer red = kit.faction("BeefReds");
                OrgId reds = kit.orgOf(red);
                ServerPlayer blue = kit.faction("BeefBlues");
                OrgId blues = kit.orgOf(blue);
                ServerPlayer stranger = kit.outsider();
                var mid = kit.pos(0, 0);
                Battles.setField(rt.state, charter.mc.land.Protection.dimension(kit.level), mid.getX(), mid.getZ(), 30);
                Battles.addCamp(rt.state, kit.pos(-8, 0).getX(), mid.getY(), mid.getZ());
                Battles.addCamp(rt.state, kit.pos(8, 0).getX(), mid.getY(), mid.getZ());

                book.beefs.clear();
                SeasonBook.Beef b = new SeasonBook.Beef();
                b.id = 9000 + kit.rx;
                b.attacker = reds;
                b.defender = blues;
                b.stage = Beefs.MUSTER;
                b.slotAt = rt.clock.now() + 5 * 60_000L;
                b.answerBy = b.slotAt;
                book.beefs.add(b);

                var cmds = kit.server.getCommands();
                cmds.performPrefixedCommand(red.createCommandSourceStack(), "battle");
                cmds.performPrefixedCommand(blue.createCommandSourceStack(), "battle");
                helper.assertTrue(BattleWorld.drawBorder(rt, List.of(red)) > 0, "The battlefield's edge sent no particles in the muster");
                SeasonBook.Camp redCamp = book.battle.camps.get(0);
                helper.assertTrue(Math.abs(red.getX() - (redCamp.x() + 0.5)) < 0.01, "/battle did not take the attackers to the first camp");
                helper.assertTrue(b.fighters.size() == 2, "Both did not muster: " + b.fighters);

                blue.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                red.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(blue.isAlive(), "A hit landed in the muster");

                stranger.teleportTo(kit.level, mid.getX() + 0.5, mid.getY(), mid.getZ() + 0.5, java.util.Set.of(), 0, 0, false);
                String seen = "spectator " + stranger.isSpectator() + " creative " + stranger.isCreative() + " onField "
                        + BattleWorld.onField(rt, stranger) + " mayStand " + Beefs.mayStand(rt.state, new PlayerId(stranger.getUUID()))
                        + " at " + stranger.getX() + "," + stranger.getZ() + " field " + book.battle.x + "," + book.battle.z + " r " + book.battle.radius
                        + " dim " + book.battle.dimension + " / " + charter.mc.land.Protection.dimension(stranger.level());
                int walked = BattleWorld.tendBeef(rt, List.of(red, blue, stranger));
                helper.assertTrue(walked == 1, "The field walked off " + walked + " players, not the stranger alone: " + seen);
                helper.assertTrue(!Battles.onField(rt.state, charter.mc.land.Protection.dimension(kit.level), stranger.getX(), stranger.getZ()),
                        "A stranger stayed on the beef war's field: at " + stranger.blockPosition() + " mid " + mid + " level " + stranger.level().dimension()
                                + " mayStand " + Beefs.mayStand(rt.state, new PlayerId(stranger.getUUID())) + " beef " + Beefs.onField(rt.state).map(x -> x.stage)
                                + " mode " + stranger.gameMode.getGameModeForPlayer());

                b.slotAt = rt.clock.now() - 1;
                BattleWorld.tendBeef(rt, List.of(red, blue, stranger));
                helper.assertTrue(Beefs.FIGHT.equals(b.stage), "The fight did not start: " + b.stage);
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(!blue.isAlive(), "Blue did not die in the fight");
                helper.assertTrue(Beefs.DONE.equals(b.stage) && reds.equals(b.winner), "The last kingdom standing did not win: " + b.result);
                boolean idleWas = rt.knobs.battleBorderIdle;
                rt.knobs.battleBorderIdle = false;
                helper.assertTrue(BattleWorld.drawBorder(rt, List.of(red)) == 0, "The idle battlefield's edge glows");
                rt.knobs.battleBorderIdle = idleWas;
                helper.assertTrue(reds.equals(Beefs.drumSide(rt.state, new PlayerId(red.getUUID()), rt.clock.now())), "The winners do not hold the War Drum");
                helper.succeed();
            } finally {
                book.battle = was;
                book.beefs.clear();
                book.beefs.addAll(beefsWas);
                book.drumWinner = drumWas;
                book.drumUntil = drumUntilWas;
                rt.knobs.weekScheduleEnabled = weekWas;
                rt.knobs.beefMemberDays = daysWas;
            }
        }
    }
}
