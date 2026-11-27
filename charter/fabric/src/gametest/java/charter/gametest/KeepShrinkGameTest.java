package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.land.Core;
import charter.land.LandGraph;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/** {@code /charter admin faction shrink}: a dry run changes nothing, apply gives up the edge and the land map follows. */
public final class KeepShrinkGameTest {

    private static int run(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException(command + ": " + e.getMessage(), e);
        }
    }

    @GameTest(maxTicks = 100)
    public void anOperatorShrinksOneKeepByCommand(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Shrink");
            kit.keep(lord);
            OrgId org = kit.orgOf(lord);
            String name = kit.rt.state.org(org).orElseThrow().name();
            Core keep = kit.rt.state.coresOf(org).stream().filter(Core::isKeep).findFirst().orElseThrow();
            // Lay the keep out to 5 by 5 by hand, as a larger keepRadiusChunks once did, without touching anyone's land.
            kit.rt.state.org(org).orElseThrow().keepRadius = 2;
            ChunkKey edge = null;
            for (ChunkKey chunk : new LandGraph(kit.rt.state, kit.rt.knobs).footprint(keep.center, 2)) {
                if (kit.rt.state.claimAt(chunk).isPresent()) continue;
                kit.rt.state.addClaim(new Claim(kit.rt.state.ids.claim(), chunk, org, ClaimKind.KEEP_RING, keep.id, 0, kit.rt.clock.now()));
                edge = chunk;
            }
            kit.rt.claims.rebuild();
            helper.assertTrue(edge != null, "setup: no room to lay the keep out");
            long before = kit.rt.state.claimsOf(org).stream().filter(Claim::fixed).count();

            helper.assertTrue(run(kit, "charter admin faction shrink \"" + name + "\" 1") == 1, "the dry run failed");
            helper.assertTrue(kit.rt.state.claimsOf(org).stream().filter(Claim::fixed).count() == before, "the dry run changed the keep");

            helper.assertTrue(run(kit, "charter admin faction shrink \"" + name + "\" 1 apply") == 1, "apply failed");
            for (Claim c : kit.rt.state.claimsOf(org)) {
                if (!c.fixed() || !keep.id.equals(c.core())) continue;
                helper.assertTrue(Math.abs(c.chunk.x() - keep.center.x()) <= 1 && Math.abs(c.chunk.z() - keep.center.z()) <= 1,
                        "a keep chunk outside 3 by 3 stayed: " + c.chunk);
            }
            helper.assertTrue(kit.rt.state.claimAt(edge).isEmpty(), "the edge is still claimed");
            helper.assertTrue(kit.rt.claims.at(edge) == null, "the land map still shows the edge");
            helper.assertTrue(new LandGraph(kit.rt.state, kit.rt.knobs).radiusOf(org) == 1, "the kingdom did not keep the radius");
            helper.assertTrue(run(kit, "charter admin faction shrink \"" + name + "\" 1") == 0, "the same size was not refused");
            helper.succeed();
        }
    }
}
