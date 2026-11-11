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

    /**
     * Owner, 2026-11-11: staff define the field and start a beef war between two kingdoms by command, war week off. The
     * refusals, the muster and /battle, a fight to a win, a timeout draw and /charter admin battle end.
     */
    @GameTest(maxTicks = 100)
    public void staffStartABeefWarByCommand(GameTestHelper helper) {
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
                rt.knobs.weekScheduleEnabled = false;
                rt.knobs.beefMemberDays = 0;
                book.beefs.clear();
                ServerPlayer red = kit.faction("StaffReds");
                OrgId reds = kit.orgOf(red);
                ServerPlayer blue = kit.faction("StaffBlues");
                OrgId blues = kit.orgOf(blue);
                String redName = "\"" + rt.describe.org(reds) + "\"";
                String blueName = "\"" + rt.describe.org(blues) + "\"";
                var cmds = kit.server.getCommands();
                var op = kit.server.createCommandSourceStack();

                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " " + blueName);
                helper.assertTrue(book.beefs.isEmpty(), "A beef war started with no field marked");
                var mid = kit.pos(0, 0);
                Battles.setField(rt.state, charter.mc.land.Protection.dimension(kit.level), mid.getX(), mid.getZ(), 30);
                Battles.addCamp(rt.state, kit.pos(-8, 0).getX(), mid.getY(), mid.getZ());
                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " " + blueName);
                helper.assertTrue(book.beefs.isEmpty(), "A beef war started with one camp");
                Battles.addCamp(rt.state, kit.pos(8, 0).getX(), mid.getY(), mid.getZ());
                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " " + redName);
                helper.assertTrue(book.beefs.isEmpty(), "A kingdom started a beef war on itself");
                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " \"Nobody Here At All\"");
                helper.assertTrue(book.beefs.isEmpty(), "A beef war started against a name that is no kingdom");
                cmds.performPrefixedCommand(op, "charter admin battle start force");
                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " " + blueName);
                helper.assertTrue(book.beefs.isEmpty(), "A beef war started while a war hour held the field");
                cmds.performPrefixedCommand(op, "charter admin battle end");
                helper.assertTrue(!book.battle.running, "The war hour did not end");

                cmds.performPrefixedCommand(op, "charter admin battle beef " + redName + " " + blueName + " 5");
                helper.assertTrue(book.beefs.size() == 1, "The beef war did not start by command");
                SeasonBook.Beef b = book.beefs.getFirst();
                helper.assertTrue(b.admin && Beefs.MUSTER.equals(b.stage) && reds.equals(b.attacker) && blues.equals(b.defender),
                        "The staff beef war is not mustering, first kingdom first: " + b.stage);
                cmds.performPrefixedCommand(op, "charter admin battle start force");
                helper.assertTrue(!book.battle.running, "A war hour started while a beef war held the field");
                cmds.performPrefixedCommand(red.createCommandSourceStack(), "battle");
                cmds.performPrefixedCommand(blue.createCommandSourceStack(), "battle");
                SeasonBook.Camp camp1 = book.battle.camps.get(0);
                SeasonBook.Camp camp2 = book.battle.camps.get(1);
                helper.assertTrue(Math.abs(red.getX() - (camp1.x() + 0.5)) < 0.01, "/battle did not take the first kingdom to camp 1");
                helper.assertTrue(Math.abs(blue.getX() - (camp2.x() + 0.5)) < 0.01, "/battle did not take the second kingdom to camp 2");
                helper.assertTrue(b.fighters.size() == 2, "Both did not muster: " + b.fighters);
                blue.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                red.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(blue.isAlive(), "A hit landed in the staff beef war's muster");

                b.slotAt = rt.clock.now() - 1;
                BattleWorld.tendBeef(rt, List.of(red, blue));
                helper.assertTrue(Beefs.FIGHT.equals(b.stage), "The staff beef war's fight did not start with the week off: " + b.stage);
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(Beefs.DONE.equals(b.stage) && reds.equals(b.winner) && "won".equals(b.result),
                        "The last kingdom standing did not win the staff beef war: " + b.result);
                helper.assertTrue(reds.equals(Beefs.drumSide(rt.state, new PlayerId(red.getUUID()), rt.clock.now())), "The winners do not hold the War Drum");

                // A timeout draw: one each still standing when the time runs out.
                ServerPlayer red2 = kit.faction("StaffReds2");
                ServerPlayer blue2 = kit.faction("StaffBlues2");
                OrgId r2 = kit.orgOf(red2);
                OrgId b2 = kit.orgOf(blue2);
                cmds.performPrefixedCommand(op, "charter admin battle beef \"" + rt.describe.org(r2) + "\" \"" + rt.describe.org(b2) + "\"");
                SeasonBook.Beef d = book.beefs.getLast();
                helper.assertTrue(d != b && Beefs.MUSTER.equals(d.stage), "The second staff beef war did not start");
                cmds.performPrefixedCommand(red2.createCommandSourceStack(), "battle");
                cmds.performPrefixedCommand(blue2.createCommandSourceStack(), "battle");
                d.slotAt = rt.clock.now() - 1;
                BattleWorld.tendBeef(rt, List.of(red2, blue2));
                d.slotAt = rt.clock.now() - (rt.knobs.beefFightMinutes + 1) * 60_000L;
                BattleWorld.tendBeef(rt, List.of(red2, blue2));
                helper.assertTrue(Beefs.DONE.equals(d.stage) && "draw".equals(d.result) && d.winner == null, "Time ran out but it was no draw: " + d.result);

                // Staff end one early.
                cmds.performPrefixedCommand(op, "charter admin battle beef \"" + rt.describe.org(r2) + "\" \"" + rt.describe.org(b2) + "\"");
                SeasonBook.Beef e = book.beefs.getLast();
                helper.assertTrue(e != d && Beefs.MUSTER.equals(e.stage), "The third staff beef war did not start");
                cmds.performPrefixedCommand(op, "charter admin battle end");
                helper.assertTrue(Beefs.DONE.equals(e.stage) && "ended".equals(e.result) && Beefs.onField(rt.state).isEmpty(),
                        "/charter admin battle end did not stop the staff beef war: " + e.stage);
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
