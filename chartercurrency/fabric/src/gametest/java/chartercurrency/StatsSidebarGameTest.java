package chartercurrency;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import chartercurrency.core.StatsBoard;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.ArrayList;
import java.util.List;

/**
 * The stats sidebar (owner, 2026-11-30): per player packets, the owner's lines, blank numbers, only changed lines
 * resent, the world PvP rating from {@code world_rating}, a step aside for any other sidebar, and {@code /stats} turning it off and on.
 */
public final class StatsSidebarGameTest {

    @GameTest
    public void theStatsSidebarShowsStepsAsideAndToggles(GameTestHelper helper) {
        Services s = Services.current;
        StatsSidebar stats = s.stats;
        Scoreboard board = helper.getLevel().getServer().getScoreboard();
        @SuppressWarnings("removal")
        ServerPlayer mock = helper.makeMockServerPlayerInLevel();
        List<Packet<?>> got = new ArrayList<>();
        var before = stats.send;
        stats.send = (p, packet) -> {
            if (p == mock) got.add(packet);
        };
        Objective other = null;
        Objective elo = null;
        try {
            helper.assertTrue(statsOn(s, mock), "The sidebar is not on by default");
            stats.joined(mock);
            helper.assertTrue(got.size() == 8
                            && got.get(0) instanceof ClientboundSetObjectivePacket add
                            && add.getMethod() == ClientboundSetObjectivePacket.METHOD_ADD
                            && add.getObjectiveName().equals(StatsSidebar.OBJECTIVE)
                            && add.getDisplayName().getString().equals("Stats")
                            && got.get(1) instanceof ClientboundSetDisplayObjectivePacket show
                            && show.getSlot() == DisplaySlot.SIDEBAR,
                    "A join did not add and show the objective with six lines: " + got);
            List<String> lines = stats.shownTo(mock.getUUID());
            long ever = s.lifetimeValor.of(mock.getUUID());
            helper.assertTrue(lines.equals(List.of("------", "Sovereigns 0", "Valor 0/" + ever, "Renown -", "World PvP rating -", "--------")),
                    "The lines are not the owner's layout: " + lines);
            for (Packet<?> p : got.subList(2, 8)) {
                helper.assertTrue(p instanceof ClientboundSetScorePacket score
                                && score.numberFormat().orElse(null) == BlankFormat.INSTANCE
                                && score.display().map(Component::getString).orElse("").equals(score.owner()),
                        "A line is not blank numbered or its text differs from its name: " + p);
            }

            // Icons: on for a Java player when the pack has them, in the stats font and white; never for Bedrock.
            StatsBoard.Line coinLine = StatsBoard.lines(64, 0, 0, null, null).get(1);
            Component java = StatsSidebar.render(coinLine, true);
            helper.assertTrue(java.getString().equals(StatsBoard.COIN + " Sovereigns 1")
                            && java.getSiblings().get(0).getStyle().getFont() instanceof FontDescription.Resource font
                            && font.id().toString().equals(StatsBoard.FONT),
                    "The Java line has no icon in the stats font: " + java);
            helper.assertTrue(StatsSidebar.render(coinLine, false).getString().equals("Sovereigns 1"),
                    "A line without icons still has one");
            helper.assertTrue(StatsSidebar.bedrock(new java.util.UUID(0, 2535412345678901L))
                            && !StatsSidebar.bedrock(mock.getUUID()),
                    "A Floodgate UUID is not told apart from a Java one");
            boolean iconsBefore = stats.icons;
            stats.icons = true;
            stats.joined(mock);
            boolean sawIcon = false;
            for (Packet<?> p : got) {
                if (p instanceof ClientboundSetScorePacket score && score.owner().startsWith("Sovereigns")) {
                    sawIcon = score.display().map(c -> c.getString().indexOf(StatsBoard.COIN) == 0).orElse(false);
                }
            }
            stats.icons = iconsBefore;
            helper.assertTrue(sawIcon, "With the pack on, a Java player got no icon");
            stats.joined(mock);

            // Valor: left over all ever earned.
            got.clear();
            s.economy.deposit(mock.getUUID(), s.valor(), 500);
            s.economy.withdraw(mock.getUUID(), s.valor(), 285);
            stats.refresh(mock, false);
            helper.assertTrue(stats.shownTo(mock.getUUID()).get(2).equals("Valor 215/" + (ever + 500)),
                    "Valor is not left over ever earned: " + stats.shownTo(mock.getUUID()));

            // A change resends only that line: the old name goes, the new one comes.
            got.clear();
            s.economy.deposit(mock.getUUID(), s.coin(), 64L * 1500);
            stats.refresh(mock, false);
            helper.assertTrue(got.size() == 2
                            && got.get(0) instanceof ClientboundResetScorePacket reset && reset.owner().equals("Sovereigns 0")
                            && got.get(1) instanceof ClientboundSetScorePacket set && set.owner().equals("Sovereigns 1,500"),
                    "A balance change did not resend just its line: " + got);
            got.clear();
            stats.refresh(mock, false);
            helper.assertTrue(got.isEmpty(), "Nothing changed but packets went: " + got);

            // The rating from Charter's objective.
            elo = board.getObjective(StatsSidebar.ELO_OBJECTIVE);
            if (elo == null) {
                elo = board.addObjective(StatsSidebar.ELO_OBJECTIVE, ObjectiveCriteria.DUMMY, Component.literal("ELO"),
                        ObjectiveCriteria.RenderType.INTEGER, false, null);
            } else {
                elo = null; // the server has a real one; leave it alone and skip this part
            }
            if (elo != null) {
                board.getOrCreatePlayerScore(mock, elo).set(1337);
                stats.refresh(mock, false);
                helper.assertTrue(stats.shownTo(mock.getUUID()).get(4).equals("World PvP rating 1,337"),
                        "the rating did not read world_rating: " + stats.shownTo(mock.getUUID()));
            }

            // Another sidebar takes the slot: ours goes, and comes back when the slot is free.
            other = board.addObjective("cc_test_event_side", ObjectiveCriteria.DUMMY, Component.literal("Event"),
                    ObjectiveCriteria.RenderType.INTEGER, false, null);
            board.setDisplayObjective(DisplaySlot.SIDEBAR, other);
            got.clear();
            stats.refresh(mock, true);
            helper.assertTrue(stats.shownTo(mock.getUUID()) == null && got.size() == 1
                            && got.get(0) instanceof ClientboundSetObjectivePacket gone
                            && gone.getMethod() == ClientboundSetObjectivePacket.METHOD_REMOVE,
                    "Ours did not step aside for another sidebar: " + got);
            board.setDisplayObjective(DisplaySlot.SIDEBAR, null);
            got.clear();
            stats.refresh(mock, true);
            helper.assertTrue(stats.shownTo(mock.getUUID()) != null && got.size() == 8,
                    "Ours did not come back when the slot was free: " + got);

            // Wild's packet sidebar: the pd.sidebar tag steps ours aside at once, and its removal brings a fresh add.
            mock.addTag(StatsSidebar.OTHER_SIDEBAR_TAG);
            got.clear();
            stats.tick(helper.getLevel().getServer());
            helper.assertTrue(stats.shownTo(mock.getUUID()) == null && got.size() == 1
                            && got.get(0) instanceof ClientboundSetObjectivePacket aside
                            && aside.getMethod() == ClientboundSetObjectivePacket.METHOD_REMOVE,
                    "The pd.sidebar tag did not step ours aside: " + got);
            got.clear();
            stats.refresh(mock, true);
            helper.assertTrue(got.isEmpty(), "Ours came back while the tag was on: " + got);
            mock.removeTag(StatsSidebar.OTHER_SIDEBAR_TAG);
            stats.tick(helper.getLevel().getServer());
            helper.assertTrue(stats.shownTo(mock.getUUID()) != null && got.size() == 8
                            && got.get(0) instanceof ClientboundSetObjectivePacket back
                            && back.getMethod() == ClientboundSetObjectivePacket.METHOD_ADD,
                    "Clearing the tag did not bring a fresh add: " + got);

            // Back to configuration: the client drops its scoreboard, so the next refresh adds afresh.
            StatsSidebar.reconfiguring(mock.connection);
            got.clear();
            stats.refresh(mock, false);
            helper.assertTrue(got.size() == 8, "After reconfiguring, ours was not added afresh: " + got);

            // /stats off, then on.
            var source = mock.createCommandSourceStack();
            got.clear();
            helper.getLevel().getServer().getCommands().performPrefixedCommand(source, "stats");
            helper.assertTrue(!statsOn(s, mock) && stats.shownTo(mock.getUUID()) == null && got.size() == 1,
                    "/stats did not turn it off: " + got);
            got.clear();
            helper.getLevel().getServer().getCommands().performPrefixedCommand(source, "stats");
            helper.assertTrue(statsOn(s, mock) && stats.shownTo(mock.getUUID()) != null && got.size() == 8,
                    "/stats did not turn it back on: " + got);
        } finally {
            stats.send = before;
            if (other != null) board.removeObjective(other);
            if (elo != null) board.removeObjective(elo);
            stats.left(mock);
        }
        helper.succeed();
    }

    private static boolean statsOn(Services s, ServerPlayer p) {
        return s.stats.prefs().shown(p.getUUID());
    }
}
