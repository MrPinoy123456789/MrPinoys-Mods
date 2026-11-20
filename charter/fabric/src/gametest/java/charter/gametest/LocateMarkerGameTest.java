package charter.gametest;

import charter.mc.LocateMarker;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The locator bar marker Wild Dungeons' locator items draw (owner, 2026-11-20): started from the console, shown in the
 * player's world, one at a time, ended on arrival within reach, and 1 or 0 as the command's answer.
 */
public final class LocateMarkerGameTest {

    @GameTest(maxTicks = 100)
    public void aMarkerShowsAndEndsOnArrival(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            LocateMarker.clear(kit.server);
            try {
                ServerPlayer p = kit.outsider();
                int px = kit.border - 20;
                String cmd = "charter admin locate pos " + p.getUUID() + " " + px + " " + kit.y + " " + kit.zc + " 10 8 Deep Quarry L7";
                helper.assertTrue(console(kit, cmd) == 1 && LocateMarker.has(p.getUUID()) && LocateMarker.shown(p.getUUID()),
                        "The marker did not start and show");
                helper.assertTrue(console(kit, cmd) == 0, "A second marker was not refused");
                helper.assertTrue(console(kit, "charter admin locate pos 00000000-0000-0000-0000-000000000001 1 2 3 10 8 x") == 0,
                        "An offline buyer was not refused");
                LocateMarker.tick(kit.server, 1);
                helper.assertTrue(LocateMarker.shown(p.getUUID()), "The marker went away while far off");
                p.teleportTo(px + 3.5, kit.y, kit.zc + 0.5);
                LocateMarker.tick(kit.server, 1);
                helper.assertTrue(!LocateMarker.has(p.getUUID()) && !LocateMarker.shown(p.getUUID()),
                        "Arriving within 8 blocks did not end the marker");

                // Out of time ends it too; reach 0 never ends early.
                helper.assertTrue(console(kit, "charter admin locate pos " + p.getUUID() + " " + (px + 3) + " " + kit.y + " "
                        + kit.zc + " 1 0 the Hollow L9") == 1, "A reach 0 marker did not start");
                LocateMarker.tick(kit.server, 1);
                helper.assertTrue(LocateMarker.has(p.getUUID()), "Reach 0 ended on arrival");
                LocateMarker.tick(kit.server, 60);
                helper.assertTrue(!LocateMarker.has(p.getUUID()), "The marker outlived its minutes");
            } finally {
                LocateMarker.clear(kit.server);
            }
        }
        helper.succeed();
    }

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command,
                    kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }
}
