package charter.gametest;

import charter.config.Knobs;
import charter.mc.CharterServer;
import charter.mc.cmd.ReloadCommands;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Owner, 2026-11-15: "knobs that allow us to tweak the server live without needing to restart". The reload reads a
 * folder of its own here (never the server's config), and every knob it touches is put back before the call returns.
 */
public final class ReloadGameTest {

    private static final Gson GSON = new Gson();

    private static Path folder(GameTestHelper helper) throws Exception {
        Path dir = CharterServer.charterDir(helper.getLevel().getServer()).resolve("reload-test-" + System.nanoTime());
        Files.createDirectories(dir);
        return dir;
    }

    private static void write(Path dir, JsonObject json) throws Exception {
        Files.writeString(dir.resolve("charter.json"), GSON.toJson(json), StandardCharsets.UTF_8);
    }

    @GameTest(maxTicks = 20)
    public void aReloadAppliesChangedKnobsAtOnceAndRefusesABadFileWhole(GameTestHelper helper) throws Exception {
        Knobs live = CharterServer.runtime().knobs;
        int minutes = live.duelMinutes;
        boolean glow = live.keepBorderGlow;
        String profile = live.profile;
        Path dir = folder(helper);
        try {
            // A good file: two knobs change at once; the profile waits for a restart.
            JsonObject json = GSON.toJsonTree(live).getAsJsonObject();
            json.addProperty("duelMinutes", minutes + 1);
            json.addProperty("keepBorderGlow", !glow);
            json.addProperty("profile", "test".equals(profile) ? "shipped" : "test");
            write(dir, json);
            ReloadCommands.Result done = ReloadCommands.run(dir, live);
            helper.assertTrue(!done.refused(), "A good file was refused: " + done.lines());
            helper.assertTrue(live.duelMinutes == minutes + 1 && live.keepBorderGlow == !glow, "The knobs did not change at once: " + done.lines());
            helper.assertTrue(done.lines().contains("duelMinutes: " + minutes + " to " + (minutes + 1)), "The change was not listed: " + done.lines());
            helper.assertTrue(profile.equals(live.profile) && done.lines().stream().anyMatch(l -> l.contains("restart") && l.contains("profile")),
                    "The profile changed live, or was not listed for a restart: " + done.lines());

            // A value of the wrong kind: refused whole, nothing changes.
            json.addProperty("duelMinutes", minutes + 2);
            json.addProperty("keepBorderGlow", glow);
            json.addProperty("bountyCompassGridBlocks", "lots");
            write(dir, json);
            ReloadCommands.Result bad = ReloadCommands.run(dir, live);
            helper.assertTrue(bad.refused() && live.duelMinutes == minutes + 1 && live.keepBorderGlow == !glow,
                    "A file with a bad value changed something: " + bad.lines());
            helper.assertTrue(bad.lines().stream().anyMatch(l -> l.contains("bountyCompassGridBlocks")), "The refusal did not say what was wrong: " + bad.lines());

            // A value that breaks a rule: refused the same way.
            json.addProperty("bountyCompassGridBlocks", 0);
            write(dir, json);
            helper.assertTrue(ReloadCommands.run(dir, live).refused() && live.duelMinutes == minutes + 1, "A file breaking a rule was taken");

            // A file that does not parse.
            Files.writeString(dir.resolve("charter.json"), "{ not json", StandardCharsets.UTF_8);
            helper.assertTrue(ReloadCommands.run(dir, live).refused() && live.duelMinutes == minutes + 1, "A broken file was taken");
            helper.succeed();
        } finally {
            live.duelMinutes = minutes;
            live.keepBorderGlow = glow;
            live.profile = profile;
        }
    }
}
