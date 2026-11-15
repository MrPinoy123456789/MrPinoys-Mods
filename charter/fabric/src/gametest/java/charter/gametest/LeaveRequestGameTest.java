package charter.gametest;

import charter.contract.Justice;
import charter.engine.Actor;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.MorePages;
import charter.mc.book.Needs;
import charter.mc.cmd.CharterCommands;
import charter.org.actions.AnswerLeave;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Asking to leave (owner, 2026-11-12): a member sees "Ask to leave" under More, the request waits in the Lord's Needs,
 * and Release lets them out. Staff set bonded status and clear it by command. Synchronous; knobs are restored.
 */
public final class LeaveRequestGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest(maxTicks = 100)
    public void aMemberAsksAndTheLordReleases(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean leaveWas = rt.knobs.membersCanLeave;
            boolean expelWas = rt.knobs.expelLordsOnly;
            try {
                rt.knobs.membersCanLeave = false;
                rt.knobs.expelLordsOnly = true;
                ServerPlayer lord = kit.faction("AskOut");
                OrgId org = kit.orgOf(lord);
                ServerPlayer bob = kit.outsider();
                console(kit, "charter admin faction add \"" + rt.describe.org(org) + "\" " + bob.getUUID());
                helper.assertTrue(rt.state.isMember(id(bob), org), "faction add did not take Bob in");

                MorePages.page(bob, null);
                var ask = CharterCommands.tokens().newest(bob.getUUID(), Text.get("book.leave.ask"));
                helper.assertTrue(ask.isPresent(), "A member was not shown Ask to leave");
                CharterCommands.tokens().take(ask.get(), bob.getUUID(), System.currentTimeMillis()).orElseThrow().accept(bob);
                var yes = CharterCommands.tokens().newest(bob.getUUID(), Text.get("book.leave.ask_yes"));
                helper.assertTrue(yes.isPresent(), "No Ask button on the confirm");
                CharterCommands.tokens().take(yes.get(), bob.getUUID(), System.currentTimeMillis()).orElseThrow().accept(bob);
                helper.assertTrue(rt.state.leaveRequestOf(id(bob)).isPresent(), "Asking left no request");

                boolean listed = Needs.of(lord).stream().anyMatch(n -> n.kind() == Needs.Kind.LEAVE);
                helper.assertTrue(listed, "The Lord's Needs do not show the request to leave");
                helper.assertTrue(rt.engine.run(new Actor.Player(id(lord)), new AnswerLeave(org, id(bob), true)).done(), "The Lord could not release Bob");
                helper.assertTrue(!rt.state.isMember(id(bob), org) && rt.state.leaveRequestOf(id(bob)).isEmpty(), "Release did not let Bob out");
                helper.succeed();
            } finally {
                rt.knobs.membersCanLeave = leaveWas;
                rt.knobs.expelLordsOnly = expelWas;
            }
        }
    }

    @GameTest(maxTicks = 100)
    public void staffSetAndClearBondedStatus(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean labourWas = rt.knobs.labourTerms;
            try {
                rt.knobs.labourTerms = true;
                ServerPlayer lord = kit.faction("Bonders");
                OrgId org = kit.orgOf(lord);
                kit.keep(lord);
                ServerPlayer held = kit.outsider();
                rt.state.touch(id(held), "held", rt.clock.now());
                String k = "\"" + rt.describe.org(org) + "\"";
                helper.assertTrue(console(kit, "charter admin justice bond " + held.getUUID() + " \"No Such Kingdom\" 2h") == 0, "An unknown kingdom was not refused");
                helper.assertTrue(console(kit, "charter admin justice bond " + held.getUUID() + " " + k + " soon") == 0, "A bad time was not refused");
                helper.assertTrue(console(kit, "charter admin justice bond " + held.getUUID() + " " + k + " 2h") == 1, "Staff could not bond the player");
                helper.assertTrue(Justice.holding(rt.state, rt.knobs, id(held), rt.clock.now()).isPresent(), "The player is not held");
                helper.assertTrue(console(kit, "charter admin justice prisoner " + held.getUUID() + " " + k + " \"Nope\" 1h") == 0, "An unknown cell was not refused");
                helper.assertTrue(console(kit, "charter admin justice free " + held.getUUID()) == 1, "Staff could not free the player");
                helper.assertTrue(Justice.holding(rt.state, rt.knobs, id(held), rt.clock.now()).isEmpty(), "The player is still held");
                // Not held any more: the free still goes through and sends them on (owner, 2026-11-15).
                helper.assertTrue(console(kit, "charter admin justice free " + held.getUUID()) == 1, "A free of someone not held was refused");
                helper.succeed();
            } finally {
                rt.knobs.labourTerms = labourWas;
            }
        }
    }

    /**
     * Owner, 2026-11-15 ("have the pardon take him to ./hub"): a staff free sends the player to the hub, the admin
     * kingdom's Nexus that /hub goes to, whether they were held or not (a false escape left one in a sealed cell).
     */
    @GameTest(maxTicks = 100)
    public void aStaffFreeSendsThePlayerToTheHubHeldOrNot(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean labourWas = rt.knobs.labourTerms;
            ServerPlayer staff = kit.faction("HubStaff");
            kit.keep(staff);
            var hubOrg = rt.state.org(rt.state.root(kit.orgOf(staff))).orElseThrow();
            try {
                rt.knobs.labourTerms = true;
                hubOrg.adminKingdom = true;

                String k = "\"" + rt.describe.org(hubOrg.id) + "\"";
                ServerPlayer held = kit.outsider();
                rt.state.touch(id(held), "held", rt.clock.now());
                net.minecraft.core.BlockPos hub = kit.nexusPos();
                java.util.function.BooleanSupplier atHub = () -> Math.abs(held.getX() - (hub.getX() + 0.5)) < 3 && Math.abs(held.getZ() - (hub.getZ() + 0.5)) < 3;

                // Not held at all, standing somewhere: the free sends them to the hub.
                helper.assertTrue(!atHub.getAsBoolean(), "The player started at the hub");
                helper.assertTrue(console(kit, "charter admin justice free " + held.getUUID()) == 1, "A free of someone not held was refused");
                helper.assertTrue(atHub.getAsBoolean(), "A free of someone not held did not send them to the hub: " + held.position());

                // Held, then freed: the hold ends and they go to the hub too.
                held.teleportTo(kit.pos(-3, 0).getX(), kit.y, kit.pos(-3, 0).getZ());
                helper.assertTrue(console(kit, "charter admin justice bond " + held.getUUID() + " " + k + " 2h") == 1, "Staff could not bond the player");
                helper.assertTrue(console(kit, "charter admin justice free " + held.getUUID()) == 1, "Staff could not free the player");
                helper.assertTrue(Justice.holding(rt.state, rt.knobs, id(held), rt.clock.now()).isEmpty(), "The player is still held");
                helper.assertTrue(atHub.getAsBoolean(), "A freed player was not sent to the hub: " + held.position());
                helper.succeed();
            } finally {
                hubOrg.adminKingdom = false;
                rt.knobs.labourTerms = labourWas;
            }
        }
    }
}
