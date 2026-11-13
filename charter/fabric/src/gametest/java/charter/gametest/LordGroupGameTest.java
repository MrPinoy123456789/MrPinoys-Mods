package charter.gametest;

import charter.mc.moderation.LordGroup;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The Lord group mirror (owner, 2026-11-13): a new Lord is put in the LuckPerms group, a former Lord taken out, a plain
 * member never touched, a login heals a lost mark, and turning the mirror off takes everyone out. LuckPerms is not in
 * the test server, so the console lines are recorded instead of run. Runs in one tick; the knobs are put back.
 */
public final class LordGroupGameTest {

    private static boolean said(List<String> lines, String line) {
        return lines.contains(line);
    }

    @GameTest(maxTicks = 100)
    public void lordsGoInAndFormerLordsComeOut(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            MinecraftServer server = kit.server;
            List<String> lines = new ArrayList<>();
            BiConsumer<MinecraftServer, String> runWas = LordGroup.runner;
            Predicate<MinecraftServer> presentWas = LordGroup.present;
            boolean onWas = rt.knobs.lordGroupMirror;
            String nameWas = rt.knobs.lordGroupName;
            try {
                LordGroup.runner = (s, line) -> lines.add(line);
                LordGroup.present = s -> true;
                rt.knobs.lordGroupMirror = true;
                rt.knobs.lordGroupName = "lord";

                ServerPlayer ann = kit.faction("LgAnn");
                OrgId org = kit.orgOf(ann);
                ServerPlayer ben = kit.outsider();
                PlayerId annId = new PlayerId(ann.getUUID());
                PlayerId benId = new PlayerId(ben.getUUID());
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                        "charter admin faction add \"" + org + "\" " + ben.getUUID());
                helper.assertTrue(rt.state.isMember(benId, org), "Ben did not join");

                LordGroup.sweep(server);
                helper.assertTrue(said(lines, "lp user " + ann.getUUID() + " parent add lord"), "The Lord was not put in: " + lines);
                helper.assertTrue(!said(lines, "lp user " + ben.getUUID() + " parent add lord"), "A plain member was put in");
                helper.assertTrue(rt.state.knownPlayer(annId).orElseThrow().lordGroup, "The Lord is not marked");

                // Nothing changed: the next pass says nothing about Ann.
                lines.clear();
                LordGroup.sweep(server);
                helper.assertTrue(!said(lines, "lp user " + ann.getUUID() + " parent add lord"), "An unchanged Lord was put in again");

                // Staff make Ben the only Lord: Ann comes out, Ben goes in.
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                        "charter admin faction leader \"" + org + "\" " + ben.getUUID());
                helper.assertTrue(charter.moderation.LordRules.isLord(rt.state, benId) && !charter.moderation.LordRules.isLord(rt.state, annId),
                        "Ben is not the only Lord");
                lines.clear();
                LordGroup.sweep(server);
                helper.assertTrue(said(lines, "lp user " + ann.getUUID() + " parent remove lord"), "The former Lord stayed in: " + lines);
                helper.assertTrue(said(lines, "lp user " + ben.getUUID() + " parent add lord"), "The new Lord was not put in: " + lines);

                // A login heals: Ann, no longer Lord and unmarked, is taken out again anyway.
                lines.clear();
                LordGroup.login(server, annId);
                helper.assertTrue(said(lines, "lp user " + ann.getUUID() + " parent remove lord"), "A login did not take the former Lord out: " + lines);

                // Off: everyone Charter put in comes out.
                rt.knobs.lordGroupMirror = false;
                lines.clear();
                LordGroup.sweep(server);
                helper.assertTrue(said(lines, "lp user " + ben.getUUID() + " parent remove lord"), "Turning it off left the Lord in: " + lines);
                helper.assertTrue(!rt.state.knownPlayer(benId).orElseThrow().lordGroup, "Ben is still marked");

                // Without LuckPerms nothing runs.
                rt.knobs.lordGroupMirror = true;
                LordGroup.present = s -> false;
                lines.clear();
                LordGroup.sweep(server);
                helper.assertTrue(lines.isEmpty(), "Lines ran without LuckPerms: " + lines);
                helper.succeed();
            } finally {
                LordGroup.runner = runWas;
                LordGroup.present = presentWas;
                rt.knobs.lordGroupMirror = onWas;
                rt.knobs.lordGroupName = nameWas;
            }
        }
    }
}
