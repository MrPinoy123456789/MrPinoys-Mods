package charter.gametest;

import charter.engine.Actor;
import charter.guild.Assignment;
import charter.guild.Guild;
import charter.guild.GuildEvents;
import charter.guild.HireContract;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.CampPhase;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.FormValues;
import charter.mc.cmd.CharterCommands;
import charter.mc.guild.GuildBoards;
import charter.mc.land.LandItems;
import charter.mc.terminal.TerminalBook;
import charter.mc.terminal.Terminals;
import charter.mc.war.SiegeWorld;
import charter.org.actions.ChooseMercenaryRace;
import charter.siege.WarBook;
import charter.siege.actions.DeclareWar;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The Mercenary Guild through the board: a Lord posts through the form and its confirm, a mercenary signs, and a real
 * capture and a real death pay them out of escrow. The clock is shared with every other test, so nothing here moves it by
 * more than a minute: the goal's times are set by hand.
 */
public final class GuildGameTest {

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

    /**
     * A player cannot be hurt until their client says it has loaded, or 60 ticks pass. Waiting would hold the shared knobs
     * open across other tests, so the mock says it now.
     */
    private static void clientLoaded(ServerPlayer player) {
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
    }

    private static Core outpost(CharterRuntime rt, OrgId org) {
        return rt.state.coresOf(org).stream().filter(c -> !c.isKeep()).findFirst().orElseThrow();
    }

    /** Two funded kingdoms at war over two raised outposts, the Guild open, and a mercenary with a race. */
    private static final class Stage implements AutoCloseable {
        final LandKit kit;
        final CharterRuntime rt;
        final GamePort port;
        final ServerPlayer lord;
        final ServerPlayer defender;
        final ServerPlayer merc;
        final OrgId hawk;
        final OrgId dove;
        final Core theirs;
        final BlockPos banner;
        final WarBook.Goal goal;
        private final boolean enabled;
        private final int seconds;
        private final int presence;
        private final int minHours;

        Stage(GameTestHelper helper) {
            kit = new LandKit(helper);
            rt = kit.rt;
            port = GamePort.of(rt);
            enabled = rt.knobs.guildEnabled;
            seconds = rt.knobs.presenceMinMemberSeconds;
            presence = rt.knobs.guildCapturePresencePercent;
            minHours = rt.knobs.guildMinMercHours;
            rt.knobs.guildEnabled = true;
            rt.knobs.presenceMinMemberSeconds = 0;
            rt.knobs.guildMinMercHours = 0;
            // One sim minute in the banner chunk is enough, so the shared clock is left alone.
            rt.knobs.guildCapturePresencePercent = 1;
            lord = kit.faction("Hawk");
            defender = kit.faction("Dove");
            hawk = kit.orgOf(lord);
            dove = kit.orgOf(defender);
            kit.placeOn(lord, kit.hold(lord, LandItems.WAR_BANNER), kit.pos(-8, 0));
            banner = kit.pos(-20, 0);
            kit.placeOn(defender, kit.hold(defender, LandItems.WAR_BANNER), banner);
            Core mine = outpost(rt, hawk);
            theirs = outpost(rt, dove);
            mine.setPhase(CampPhase.ACTIVE, 0);
            theirs.setPhase(CampPhase.ACTIVE, 0);
            port.fund(hawk, 10_000);
            helper.assertTrue(rt.engine.run(new Actor.Player(id(lord)), new DeclareWar(hawk, theirs.id, mine.id)).done(), "The war was not declared");
            goal = rt.state.wars.against(theirs.id).orElseThrow();
            merc = kit.outsider();
            rt.state.touch(id(merc), "merc", rt.clock.now());
            helper.assertTrue(rt.engine.run(new Actor.Player(id(merc)), new ChooseMercenaryRace(id(merc), hawk)).done(), "No race was chosen");
            rt.state.touch(id(merc), "merc", rt.clock.now());
        }

        @Override
        public void close() {
            rt.knobs.guildEnabled = enabled;
            rt.knobs.presenceMinMemberSeconds = seconds;
            rt.knobs.guildCapturePresencePercent = presence;
            rt.knobs.guildMinMercHours = minHours;
            kit.close();
        }

        /** Through the board: the form, the confirm, the post. 3 Sovereigns for each of 2 mercenaries. */
        HireContract post(GameTestHelper helper) {
            charter.mc.book.GuildPages.board(lord, null);
            press(helper, lord, Text.get("book.guild.post"));
            screen(helper, lord);
            submit(helper, lord, Text.get("book.guild.form_next"), FormValues.join(List.of(dove.toString(), "3", "2", "24")));
            String cost = String.join(" ", screen(helper, lord).bodyText());
            helper.assertTrue(cost.contains("6 Sovereigns"), "The confirm does not say what leaves the treasury: " + cost);
            helper.assertTrue(rt.state.guild.contracts.isEmpty() || rt.state.guild.contracts.stream().noneMatch(c -> c.kingdom.equals(hawk)),
                    "The form alone posted a contract");
            press(helper, lord, Text.get("book.guild.post_yes"));
            return rt.state.guild.contracts.stream().filter(c -> c.kingdom.equals(hawk)).findFirst().orElseThrow();
        }

        void sign(GameTestHelper helper, HireContract c) {
            charter.mc.book.GuildPages.board(merc, null);
            screen(helper, merc);
            press(helper, merc, charter.mc.book.GuildPages.rowLabel(c));
            String about = String.join(" ", screen(helper, merc).bodyText());
            helper.assertTrue(about.contains("3 Sovereigns each") && about.contains("0 of 2"), "The contract page reads wrong: " + about);
            press(helper, merc, Text.get("book.guild.accept"));
            helper.assertTrue(rt.state.guild.activeFor(id(merc)).contains(c), "The mercenary was not signed");
        }
    }

    @GameTest(maxTicks = 200)
    public void aContractIsPostedSignedAndPaidForACapture(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            long before = s.port.marks(s.hawk);
            HireContract c = s.post(helper);
            helper.assertTrue(s.port.marks(s.hawk) == before - 384, "The treasury did not pay the whole contract up front");
            helper.assertTrue(c.escrow == 384, "Escrow does not hold the coin");
            s.sign(helper, c);

            // The notice is over; the Lord and the mercenary stand in the banner chunk with nobody defending.
            s.goal.opensAt = rt.state.siegeClock.now();
            s.lord.teleportTo(s.banner.getX() + 0.5, s.kit.y, s.banner.getZ() + 3.5);
            s.merc.teleportTo(s.banner.getX() + 1.5, s.kit.y, s.banner.getZ() + 3.5);
            SiegeWorld.beforeStep(s.kit.server, rt);
            rt.sim.advance(Durations.MINUTE);
            Assignment a = c.assignment(id(s.merc)).orElseThrow();
            helper.assertTrue(a.held.getOrDefault(s.goal.id, 0L) > 0, "The mercenary's time in the banner chunk was not counted");

            s.goal.progress = Durations.minutes(rt.knobs.outpostCaptureMinutes) - Durations.MINUTE / 2;
            SiegeWorld.beforeStep(s.kit.server, rt);
            rt.sim.advance(Durations.MINUTE);
            helper.assertTrue(rt.state.core(s.theirs.id).isEmpty(), "The outpost did not fall");
            helper.assertTrue(s.port.wallet(id(s.merc)) == 192, "The capture did not pay the share: " + s.port.wallet(id(s.merc)));
            helper.assertTrue(rt.state.player(id(s.merc)).honour == 1, "No Honour for an honoured contract");
            helper.assertTrue(rt.state.history.has(GuildEvents.ContractPaid.class), "The payment is not in the history");
            helper.assertTrue(rt.state.guild.contract(c.id).isEmpty(), "The war is over and the contract is still on the book");
            helper.assertTrue(Guild.balanced(rt.state.guild), "The ledger does not add up");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aRealDeathAtAMercenarysHandPays(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            HireContract c = s.post(helper);
            s.sign(helper, c);
            s.goal.opensAt = rt.state.siegeClock.now();
            rt.sim.advance(Durations.MINUTE);
            helper.assertTrue(s.goal.opened, "The goal did not open");
            clientLoaded(s.defender);
            s.defender.hurtServer(s.kit.level, s.kit.level.damageSources().playerAttack(s.merc), 1000f);
            helper.assertTrue(s.port.wallet(id(s.merc)) == 38, "A kill did not pay a fifth of the share: " + s.port.wallet(id(s.merc)));
            s.defender.setHealth(20f);
            helper.assertTrue(c.escrow == 384 - 38, "The pay did not come out of escrow");
            helper.assertTrue(rt.engine.run(new Actor.Player(id(s.lord)), new charter.guild.actions.CancelContract(s.hawk, c.id)).done(), "The Lord could not cancel");
            helper.assertTrue(Guild.balanced(rt.state.guild), "The ledger does not add up");
            rt.engine.run(new Actor.Admin("gametest"), new charter.land.actions.LoseCore(s.theirs.id));
            rt.sim.advance(Durations.MINUTE);
            helper.assertTrue(rt.state.guild.contract(c.id).isEmpty(), "The contract outlived its war");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void onlyAnOperatorPlacesABoardAndEveryoneCanReadIt(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            boolean enabled = kit.rt.knobs.guildEnabled;
            kit.rt.knobs.guildEnabled = true;
            TerminalBook.Spot spot = null;
            try {
                ServerPlayer stranger = kit.outsider();
                BlockPos at = kit.pos(-4, 2);
                kit.placeOn(stranger, GuildBoards.item(), at);
                helper.assertTrue(kit.level.getBlockState(at).isAir(), "A stranger placed a Guild board");

                ServerPlayer op = kit.outsider();
                kit.server.getPlayerList().op(op.nameAndId(), java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
                kit.placeOn(op, GuildBoards.item(), at);
                kit.server.getPlayerList().deop(op.nameAndId());
                helper.assertTrue(kit.level.getBlockState(at).is(Blocks.LECTERN), "The operator's board did not go down");
                spot = Terminals.spot(kit.level, at);
                helper.assertTrue(GuildBoards.book().at(spot) != null, "The board is not in the registry");

                stranger.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                TerminalGameTest.click(kit, stranger, at);
                helper.assertTrue(screen(helper, stranger).title().equals(Text.get("book.guild.title")), "The board did not open the Guild's page");
                kit.rt.knobs.guildEnabled = false;
                GuildBoards.forget(kit.server, stranger.getUUID());
                TerminalGameTest.click(kit, stranger, at);
                helper.assertTrue(String.join(" ", screen(helper, stranger).bodyText()).contains("shut"), "A closed Guild does not say so");
                helper.succeed();
            } finally {
                kit.rt.knobs.guildEnabled = enabled;
                if (spot != null) GuildBoards.remove(spot);
            }
        }
    }
}
