package charter.gametest;

import charter.engine.Actor;
import charter.grant.Grant;
import charter.grant.GrantEvents;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The one-time staff clean-up (owner, 2026-11-11): /charter admin grants orphans lists live grants whose named holder
 * left the kingdom before grants ended with membership, and "clear" revokes them with a Revoked each.
 */
public final class GrantOrphansGameTest {

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest(maxTicks = 100)
    public void leftoverGrantsAreListedThenCleared(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            ServerPlayer lord = kit.faction("Orphans");
            OrgId org = kit.orgOf(lord);
            ServerPlayer bob = kit.outsider();
            PlayerId b = new PlayerId(bob.getUUID());
            kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(),
                    "charter admin faction add \"" + rt.describe.org(org) + "\" " + bob.getUUID());
            helper.assertTrue(rt.engine.run(new Actor.Player(new PlayerId(lord.getUUID())),
                    new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(b), GrantScope.ANY, false, 0)).done(), "No grant to Bob");
            Grant grant = rt.state.grants().stream().filter(g -> !g.revoked() && g.recipient.equals(new Holder.OfPlayer(b))).findFirst().orElseThrow();
            ServerPlayer gil = kit.outsider();
            PlayerId gl = new PlayerId(gil.getUUID());
            kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(),
                    "charter admin faction add \"" + rt.describe.org(org) + "\" " + gil.getUUID());
            helper.assertTrue(rt.engine.run(new Actor.Player(new PlayerId(lord.getUUID())),
                    new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(gl), GrantScope.ANY, false, 0)).done(), "No grant to Gil");
            Grant kept = rt.state.grants().stream().filter(g -> !g.revoked() && g.recipient.equals(new Holder.OfPlayer(gl))).findFirst().orElseThrow();

            // The old way: the membership goes and the grant stays, as before grants ended with membership.
            rt.state.leave(b);
            helper.assertTrue(!grant.revoked(), "The test could not make a leftover grant");

            int listed = console(kit, "charter admin grants orphans");
            helper.assertTrue(listed >= 1, "The leftover grant was not listed: " + listed);
            helper.assertTrue(!grant.revoked(), "Listing revoked the grant");

            int before = rt.state.history.of(GrantEvents.Revoked.class).size();
            int cleared = console(kit, "charter admin grants orphans clear");
            helper.assertTrue(cleared >= 1 && grant.revoked(), "Clear did not revoke the leftover grant: " + cleared);
            helper.assertTrue(rt.state.history.of(GrantEvents.Revoked.class).size() >= before + 1, "No Revoked was recorded");
            helper.assertTrue(!kept.revoked(), "A grant whose holder is still a member was revoked");
            helper.assertTrue(console(kit, "charter admin grants orphans") == 0, "Leftovers remain after clear");
            helper.succeed();
        }
    }
}
