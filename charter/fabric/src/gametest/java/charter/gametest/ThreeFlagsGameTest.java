package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.season.SeasonBook;
import charter.season.actions.HornOutpost;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Three Flags fixes on a real server (owner, 2026-11-12): who is home is counted from the players online, and the
 * war effort console line Charter Currency runs adds season points only while a season runs, up to the cap. The
 * rules (the long notice, the early gate, horns a day) are ThreeFlagsTest's. All in one tick, so no other test sees the
 * season flag set.
 */
public final class ThreeFlagsGameTest {

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest(maxTicks = 100)
    public void homeIsCountedOnlineAndWarEffortPays(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            ServerPlayer lord = kit.faction("FlagHome");
            OrgId home = kit.orgOf(lord);
            boolean enabledWas = rt.knobs.seasonEnabled;
            boolean runningWas = book.running;
            try {
                helper.assertTrue(book.inputs.online(home) == 1, "One member online is not counted as one: " + book.inputs.online(home));
                helper.assertTrue(HornOutpost.away(rt.state, rt.knobs, home), "One defender home does not give the long notice");
                ServerPlayer second = kit.outsider();
                rt.state.join(new PlayerId(second.getUUID()), home, rt.clock.now());
                helper.assertTrue(book.inputs.online(home) == 2, "Two members online are not counted as two");
                helper.assertTrue(!HornOutpost.away(rt.state, rt.knobs, home), "Two defenders home still give the long notice");

                String line = "charter admin season effort \"" + home + "\" 1 orders";
                helper.assertTrue(console(kit, line) == 0, "War effort was added with no season running");
                rt.knobs.seasonEnabled = true;
                book.running = true;
                helper.assertTrue(console(kit, line) == 1, "The war effort line did not add a point");
                helper.assertTrue(book.entry(home).effort == 1 && book.entry(home).points == 1, "The point is not on the table");
                book.entry(home).effort = rt.knobs.seasonEffortPointsCap;
                helper.assertTrue(console(kit, line) == 0, "War effort went past the cap");
                helper.assertTrue(console(kit, "charter admin season effort \"Nobody Such\" 1 orders") == 0, "An unknown kingdom got war effort");
            } finally {
                book.table.remove(home);
                rt.knobs.seasonEnabled = enabledWas;
                book.running = runningWas;
            }
        }
        helper.succeed();
    }
}
