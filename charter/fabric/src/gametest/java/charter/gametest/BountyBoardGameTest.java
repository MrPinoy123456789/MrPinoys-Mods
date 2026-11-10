package charter.gametest;

import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.FormValues;
import charter.mc.bounty.BountyBoard;
import charter.mc.bounty.BountyBoards;
import charter.mc.cmd.CharterCommands;
import charter.mc.terminal.TerminalBook;
import charter.mc.terminal.Terminals;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The Bounty Board (owner, 2026-11-09): only an operator places one; a right-click opens Wanted for anyone; a post goes
 * through the menu's three steps and charges only at Yes; a bounty's page hands out a Hunter's Compass; a closed board
 * says so.
 */
public final class BountyBoardGameTest {

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static void press(GameTestHelper helper, ServerPlayer player, String label) {
        var tokens = CharterCommands.tokens();
        String token = tokens.newest(player.getUUID(), label).orElse(null);
        helper.assertTrue(token != null, "No [" + label + "] button was shown to the player");
        tokens.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow().accept(player);
    }

    private static void submit(GameTestHelper helper, ServerPlayer player, String label, String raw) {
        var forms = CharterCommands.forms();
        String token = forms.newest(player.getUUID(), label).orElse(null);
        helper.assertTrue(token != null, "No form button [" + label + "] was shown to the player");
        forms.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow().accept(new CharterCommands.Form(player, raw));
    }

    private static BookScreen screen(GameTestHelper helper, ServerPlayer player) {
        BookScreen shown = BookDialogs.LAST.get(player.getUUID());
        helper.assertTrue(shown != null && shown.violations().isEmpty(), "The screen breaks the rules: " + (shown == null ? null : shown.violations()));
        return shown;
    }

    @GameTest(maxTicks = 200)
    public void theBountyBoardPostsAndHandsOutACompass(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            GamePort port = GamePort.of(rt);
            boolean enabled = rt.knobs.bountyEnabled;
            int known = rt.knobs.bountyMinKnownHours;
            rt.knobs.bountyEnabled = true;
            rt.knobs.bountyMinKnownHours = 0;
            TerminalBook.Spot spot = null;
            ServerPlayer target = null;
            try {
                ServerPlayer poster = kit.outsider();
                target = kit.outsider();
                ServerPlayer hunter = kit.outsider();
                for (ServerPlayer p : new ServerPlayer[] {poster, target, hunter}) {
                    rt.state.touch(id(p), "", rt.clock.now());
                    port.bank(id(p), 0);
                }
                port.bank(id(poster), 64L * 100);
                port.bank(id(target), 64L * 40);

                // Placing: a stranger cannot, an operator can.
                BlockPos at = kit.pos(-4, 2);
                kit.placeOn(hunter, BountyBoards.item(), at);
                helper.assertTrue(kit.level.getBlockState(at).isAir(), "A stranger placed a Bounty Board");
                ServerPlayer op = kit.outsider();
                kit.server.getPlayerList().op(op.nameAndId(), java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
                kit.placeOn(op, BountyBoards.item(), at);
                kit.server.getPlayerList().deop(op.nameAndId());
                helper.assertTrue(kit.level.getBlockState(at).is(Blocks.LECTERN), "The operator's board did not go down");
                spot = Terminals.spot(kit.level, at);
                helper.assertTrue(BountyBoards.book().at(spot) != null, "The board is not in the registry");

                // Opening it: Wanted, with nobody on it yet.
                poster.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                TerminalGameTest.click(kit, poster, at);
                helper.assertTrue(screen(helper, poster).title().equals(Text.get("bounty.menu.title")), "The board did not open Wanted");

                // Posting through the menu: pick, amount, confirm. Nothing is paid before Yes.
                press(helper, poster, Text.get("bounty.menu.post"));
                submit(helper, poster, Text.get("bounty.menu.form_next"), FormValues.join(List.of(target.getUUID().toString(), "")));
                String most = String.join(" ", screen(helper, poster).bodyText());
                helper.assertTrue(most.contains("10 Sovereigns"), "The amount page does not say the most: " + most);
                submit(helper, poster, Text.get("bounty.menu.form_next"), FormValues.join(List.of("10")));
                helper.assertTrue(rt.state.bounties.on(id(target)).isEmpty(), "The amount alone posted a bounty");
                helper.assertTrue(port.wallet(id(poster)) == 64L * 100, "Money moved before Yes");
                press(helper, poster, Text.get("bounty.menu.post_yes"));
                var b = rt.state.bounties.on(id(target)).orElse(null);
                helper.assertTrue(b != null && b.marks == 640, "The menu did not post 10 Sovereigns");
                helper.assertTrue(port.wallet(id(poster)) == 64L * 100 - 640 - 64, "The poster did not pay the bounty and the fee");

                // Wanted now lists it; its page gives the hunter a compass.
                BountyBoards.forget(kit.server, hunter.getUUID());
                hunter.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                TerminalGameTest.click(kit, hunter, at);
                String row = charter.mc.book.BookDialogs.clip(Text.get("bounty.menu.row", "player",
                        charter.mc.book.BookDialogs.clip(rt.describe.player(id(target)), 14), "amount", "10 Sovereigns"), BookScreen.MAX_LABEL);
                press(helper, hunter, row);
                press(helper, hunter, Text.get("bounty.menu.compass"));
                boolean hasCompass = false;
                for (int i = 0; i < hunter.getInventory().getContainerSize(); i++) {
                    if (BountyBoard.COMPASS_KIND.equals(charter.mc.land.LandItems.kindOf(hunter.getInventory().getItem(i)))) hasCompass = true;
                }
                helper.assertTrue(hasCompass, "The menu gave no Hunter's Compass");

                // Closed, the board says so.
                rt.knobs.bountyEnabled = false;
                BountyBoards.forget(kit.server, hunter.getUUID());
                TerminalGameTest.click(kit, hunter, at);
                helper.assertTrue(String.join(" ", screen(helper, hunter).bodyText()).contains(Text.get("bounty.shut")), "A closed board does not say so");
                helper.succeed();
            } finally {
                if (target != null) {
                    PlayerId t = id(target);
                    rt.state.bounties.on(t).ifPresent(x -> rt.engine.recordSystem(charter.bounty.Bounties.cancel(rt.state, x, rt.clock.now())));
                    rt.state.bounties.claimedAt.remove(t);
                }
                rt.knobs.bountyEnabled = enabled;
                rt.knobs.bountyMinKnownHours = known;
                if (spot != null) BountyBoards.remove(spot);
            }
        }
    }

    /** The War page carries the Bounty Board while bounties are on, so a hunter far from spawn can read Wanted. */
    @GameTest(maxTicks = 200)
    public void theWarPageOpensTheBountyBoard(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            boolean enabled = rt.knobs.bountyEnabled;
            try {
                ServerPlayer lord = kit.faction("Hunters");
                String label = Text.get("book.war.bounties");
                rt.knobs.bountyEnabled = true;
                charter.mc.book.WarPages.page(lord, null);
                helper.assertTrue(BookDialogs.buttons(screen(helper, lord)).stream().anyMatch(b -> b.label().equals(label)),
                        "War has no Bounty Board button while bounties are on");
                press(helper, lord, label);
                helper.assertTrue(screen(helper, lord).title().equals(Text.get("bounty.menu.title")), "The button did not open Wanted");
                rt.knobs.bountyEnabled = false;
                charter.mc.book.WarPages.page(lord, null);
                helper.assertTrue(BookDialogs.buttons(screen(helper, lord)).stream().noneMatch(b -> b.label().equals(label)),
                        "War shows the Bounty Board while bounties are off");
                helper.succeed();
            } finally {
                rt.knobs.bountyEnabled = enabled;
            }
        }
    }
}
