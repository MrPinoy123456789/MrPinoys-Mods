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
        helper.assertTrue(objective.getDisplayName().getString().equals("V")
                        && TextColor.fromLegacyFormat(ChatFormatting.LIGHT_PURPLE).equals(objective.getDisplayName().getStyle().getColor()),
                "The objective is not a purple V: " + objective.getDisplayName());

        UUID id = UUID.randomUUID();
        String name = "LifeValGT";
        s.names.see(id, name);
        s.economy.deposit(id, s.valor(), 1240);
        s.economy.withdraw(id, s.valor(), 1000);
        s.economy.refund(id, java.util.Map.of(s.valor(), 200L));
        helper.assertTrue(s.lifetimeValor.of(id) == 1240, "Spending or a refund changed lifetime Valor: " + s.lifetimeValor.of(id));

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

        helper.succeedWhen(() -> {
            ReadOnlyScoreInfo info = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(name), objective);
            helper.assertTrue(info != null && info.value() == 1240, "No score under the name yet");
            var shown = info.formatValue(objective.numberFormatOrDefault(null));
            helper.assertTrue(shown.getString().equals("1,240")
                            && TextColor.fromLegacyFormat(ChatFormatting.LIGHT_PURPLE).equals(shown.getStyle().getColor()),
                    "The number is not 1,240 in purple: " + shown);
        });
    }
}
