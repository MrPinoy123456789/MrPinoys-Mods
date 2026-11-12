package charter.gametest;

import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.StandPages;
import charter.season.Roster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The war roster on a real server (owner, 2026-11-12): a new member waits, staff allow, deny and clear by command, and
 * the book says where each stands.
 */
public final class RosterGameTest {

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest(maxTicks = 100)
    public void staffAllowDenyAndClearANewMember(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            int was = kit.rt.knobs.warMemberDays;
            kit.rt.knobs.warMemberDays = 7;
            ServerPlayer king = kit.faction("RosterKing");
            PlayerId id = new PlayerId(king.getUUID());
            String who = king.getUUID().toString();
            try {
                long now = kit.rt.clock.now();
                helper.assertTrue(!Roster.mayFight(kit.rt.state, kit.rt.knobs, now, id), "A kingdom founded now fights at once");
                String wait = Roster.shortTime(Roster.left(kit.rt.state, kit.rt.knobs, now, id));
                helper.assertTrue(wait.startsWith("6d") || wait.startsWith("7d"), "A new member does not wait about 7 days: " + wait);
                helper.assertTrue(StandPages.rosterLine(kit.rt, id, now).equals(Text.get("book.stand.roster_wait", "time", wait)),
                        "The book does not show the wait: " + StandPages.rosterLine(kit.rt, id, now));

                helper.assertTrue(console(kit, "charter admin roster allow " + who) == 1, "/charter admin roster allow failed");
                helper.assertTrue(Roster.mayFight(kit.rt.state, kit.rt.knobs, now, id), "An allowed member still waits");
                helper.assertTrue(StandPages.rosterLine(kit.rt, id, now).equals(Text.get("book.stand.roster_fights")), "The book does not say they fight");

                helper.assertTrue(console(kit, "charter admin roster deny " + who) == 1, "/charter admin roster deny failed");
                helper.assertTrue(!kit.rt.state.season.rosterAllow.contains(id), "A deny left the allow in place");
                helper.assertTrue(Roster.refusal(kit.rt.state, kit.rt.knobs, now, id) == Roster.BENCHED, "A denied member is not benched");
                helper.assertTrue(StandPages.rosterLine(kit.rt, id, now).equals(Text.get("book.stand.roster_benched")), "The book does not say benched");

                helper.assertTrue(console(kit, "charter admin roster clear " + who) == 1, "/charter admin roster clear failed");
                helper.assertTrue(!kit.rt.state.season.rosterDeny.contains(id), "Clear left the deny");
                helper.assertTrue(!Roster.mayFight(kit.rt.state, kit.rt.knobs, now, id), "Clear did not bring back the wait");
                helper.assertTrue(console(kit, "charter admin roster check " + who) == 1, "/charter admin roster check failed");
                helper.assertTrue(console(kit, "charter admin roster") == 1, "/charter admin roster failed");
                helper.assertTrue(Roster.newKingdomRefusal(kit.rt.state, kit.rt.knobs, now, kit.orgOf(king)) != null,
                        "A kingdom founded now can be attacked");
                helper.succeed();
            } finally {
                kit.rt.state.season.rosterAllow.remove(id);
                kit.rt.state.season.rosterDeny.remove(id);
                kit.rt.knobs.warMemberDays = was;
            }
        }
    }
}
