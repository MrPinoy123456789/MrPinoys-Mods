package chartercurrency;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.ChatFormatting;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Lifetime Valor under the name (owner, 2026-11-26): the below_name objective, a purple V, the number with commas in
 * purple; earning raises it, spending and admin removal do not; history seeds it.
 */
public final class LifetimeValorGameTest {

    @GameTest
    public void lifetimeValorShowsUnderTheNameAndNeverDrops(GameTestHelper helper) throws Exception {
        Services s = Services.current;
        var board = helper.getLevel().getServer().getScoreboard();
        Objective objective = board.getObjective(LifetimeValorTag.OBJECTIVE);
        helper.assertTrue(objective != null && board.getDisplayObjective(DisplaySlot.BELOW_NAME) == objective,
                "The lifetime Valor objective is not in the below_name slot");
        helper.assertTrue(objective.getDisplayName().getString().isEmpty(),
                "The objective's own name adds a word after the line: " + objective.getDisplayName());

        @SuppressWarnings("removal")
        net.minecraft.server.level.ServerPlayer mock = helper.makeMockServerPlayerInLevel();
        UUID id = mock.getUUID();
        String name = mock.getScoreboardName();
        long before = s.lifetimeValor.of(id);
        s.economy.deposit(id, s.valor(), 1240);
        s.economy.withdraw(id, s.valor(), 1000);
        s.economy.refund(id, java.util.Map.of(s.valor(), 200L));
        long total = s.lifetimeValor.of(id);
        helper.assertTrue(total == before + 1240, "Spending or a refund changed lifetime Valor: " + total);
        // Checked in one go on this tick: another test's mock player may share the name.
        s.valorTag.show(id);
        ReadOnlyScoreInfo info = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective);
        helper.assertTrue(info != null && info.value() == (int) total, "No score under the online player's name");
        var shown = info.formatValue(objective.numberFormatOrDefault(null));
        helper.assertTrue(shown.getString().equals("V " + chartercurrency.core.Wallet.shortNumber(total))
                        && TextColor.fromLegacyFormat(ChatFormatting.LIGHT_PURPLE).equals(shown.getSiblings().get(0).getStyle().getColor()),
                "The line is not a purple V and " + total + ": " + shown);

        // With a world rating (owner, 2026-12-01): one line, purple Valor, a gap, the red rating shortened past 9,999.
        Objective rating = board.getObjective(LifetimeValorTag.RATING);
        boolean made = rating == null;
        if (made) {
            rating = board.addObjective(LifetimeValorTag.RATING, net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,
                    net.minecraft.network.chat.Component.literal("Rating"),
                    net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER, false, null);
        }
        board.getOrCreatePlayerScore(mock, rating).set(15_340);
        s.valorTag.show(id);
        var both = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective).formatValue(objective.numberFormatOrDefault(null));
        helper.assertTrue(both.getString().equals("V " + chartercurrency.core.Wallet.shortNumber(total) + "  \u2694 15.3K")
                        && TextColor.fromLegacyFormat(ChatFormatting.RED).equals(both.getSiblings().get(2).getStyle().getColor()),
                "The line is not Valor then the red rating: " + both.getString());
        // A rating of 0 (Charter writes it for everyone on join) is no rating: only Valor shows.
        board.getOrCreatePlayerScore(mock, rating).set(0);
        s.valorTag.show(id);
        var zero = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective).formatValue(objective.numberFormatOrDefault(null));
        helper.assertTrue(zero.getString().equals("V " + chartercurrency.core.Wallet.shortNumber(total)),
                "A rating of 0 still shows: " + zero.getString());
        // No Valor and a rating of 0: nothing under the name.
        @SuppressWarnings("removal")
        net.minecraft.server.level.ServerPlayer fresh = helper.makeMockServerPlayerInLevel();
        board.getOrCreatePlayerScore(fresh, rating).set(0);
        s.valorTag.show(fresh.getUUID());
        helper.assertTrue(s.lifetimeValor.of(fresh.getUUID()) > 0
                        || board.getPlayerScoreInfo(ScoreHolder.forNameOnly(fresh.getScoreboardName()), objective) == null,
                "A player with no Valor and a 0 rating shows a line");
        if (made) board.removeObjective(rating);
        else {
            board.resetSinglePlayerScore(mock, rating);
            board.resetSinglePlayerScore(fresh, rating);
        }
        s.valorTag.left(mock);
        helper.assertTrue(board.getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective) == null,
                "Leaving did not clear the score");

        // An offline player holds no score, so nothing piles up in scoreboard.dat.
        UUID away = UUID.randomUUID();
        s.names.see(away, "LifeValAway");
        s.economy.deposit(away, s.valor(), 50);
        s.valorTag.show(away);
        helper.assertTrue(s.lifetimeValor.of(away) == 50
                        && board.getPlayerScoreInfo(ScoreHolder.forNameOnly("LifeValAway"), objective) == null,
                "An offline player got a score");

        // The analytics history: a seed pass over a folder of event lines.
        Path dir = Files.createTempDirectory("cc-lifetime");
        UUID old = UUID.randomUUID();
        Files.writeString(dir.resolve("events-2026-11-10.jsonl"),
                "{\"ts\":1,\"type\":\"valor_earn\",\"player\":\"" + old + "\",\"name\":\"Old\",\"currency\":\"valor\",\"amount\":70}\n"
                        + "not json valor_earn\n"
                        + "{\"ts\":2,\"type\":\"pay\",\"player\":\"" + old + "\",\"currency\":\"coin\",\"amount\":64}\n");
        Files.writeString(dir.resolve("events-2026-11-11.jsonl"),
                "{\"ts\":3,\"type\":\"shop_purchase\",\"player\":\"" + old + "\",\"currency\":\"valor\",\"amount\":50,\"price\":{\"valor\":50}}\n");
        chartercurrency.core.LifetimeValor.Backfill backfill = new chartercurrency.core.LifetimeValor.Backfill();
        int files = LifetimeValorTag.read(dir, backfill);
        helper.assertTrue(files == 2 && backfill.seeds(java.util.Map.of(old, 40L)).get(old) == 90L,
                "History did not seed: " + files + " files, " + backfill.seeds(java.util.Map.of(old, 40L)));

        Files.createDirectory(dir.resolve("events-2026-11-12.jsonl")); // a folder by that name cannot be read
        chartercurrency.core.LifetimeValor.Backfill torn = new chartercurrency.core.LifetimeValor.Backfill();
        LifetimeValorTag.read(dir, torn);
        helper.assertTrue(torn.unreadable == 1, "An unreadable history file was not noticed");
        helper.succeed();
    }
}
