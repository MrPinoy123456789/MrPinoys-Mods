package chartercurrency;

import chartercurrency.core.LifetimeValor;
import chartercurrency.core.Wallet;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.FixedFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Lifetime Valor under every player's name (owner, 2026-11-26): the vanilla {@code below_name} slot, the number then
 * a purple V ("1,240 V"). One objective, {@value #OBJECTIVE}, a dummy that only this class writes. It is created and
 * put in the slot once, the first time the server starts with it; after that the slot is left as staff set it, so
 * clearing the slot with {@code /scoreboard objectives setdisplay below_name} stays cleared. Removing the objective
 * instead brings it back at the next start. Charter's name tags are teams, which this does not touch.
 *
 * <p>The number is each score's fixed format (with thousands commas), purple; the V is the objective's name, purple.
 * Only online players hold a score: set on join, cleared on leave, so a renamed or reused name never shows someone
 * else's number and nothing piles up in scoreboard.dat. A player with no lifetime Valor has no score.
 */
final class LifetimeValorTag {

    static final String OBJECTIVE = "cc_lifetime_valor";

    private final Services s;
    private final LifetimeValor lifetime;
    private volatile MinecraftServer server;

    LifetimeValorTag(Services services, LifetimeValor lifetime) {
        this.s = services;
        this.lifetime = lifetime;
    }

    /** Server thread, at start: seed once from history, then make sure the objective exists. */
    void started(MinecraftServer server) {
        this.server = server;
        if (!lifetime.seeded()) {
            long t0 = System.currentTimeMillis();
            LifetimeValor.Backfill backfill = new LifetimeValor.Backfill();
            Path dir = s.analytics == null ? null : s.analytics.directory();
            int files = read(dir, backfill);
            boolean clean = backfill.unreadable == 0;
            int raised = lifetime.seed(backfill.seeds(s.economy.balances(s.valor())), clean);
            CharterCurrencyMod.LOG.info("Lifetime Valor seeded for {} players from {} event lines in {} files ({} ms)",
                    raised, backfill.lines, files, System.currentTimeMillis() - t0);
            if (!clean) {
                CharterCurrencyMod.LOG.warn("Lifetime Valor: {} history files could not be read; seeding runs again "
                        + "at the next start", backfill.unreadable);
            }
        }
        Scoreboard board = server.getScoreboard();
        if (board.getObjective(OBJECTIVE) == null) {
            Objective made = board.addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY,
                    Component.literal("V").withStyle(ChatFormatting.LIGHT_PURPLE), ObjectiveCriteria.RenderType.INTEGER,
                    false, new StyledFormat(Style.EMPTY.withColor(ChatFormatting.LIGHT_PURPLE)));
            Objective before = board.getDisplayObjective(DisplaySlot.BELOW_NAME);
            if (before != null) {
                CharterCurrencyMod.LOG.warn("Lifetime Valor took the below_name slot from objective {}", before.getName());
            }
            board.setDisplayObjective(DisplaySlot.BELOW_NAME, made);
        }
        // Scores left from before (an older build kept offline players' too): start from the players online.
        Objective objective = board.getObjective(OBJECTIVE);
        if (objective != null) {
            for (var entry : java.util.List.copyOf(board.listPlayerScores(objective))) {
                board.resetSinglePlayerScore(ScoreHolder.forNameOnly(entry.owner()), objective);
            }
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) show(p.getUUID());
    }

    /** On leave: the name's score goes, so it never sits in scoreboard.dat or shows for the next owner of the name. */
    void left(ServerPlayer player) {
        MinecraftServer at = server;
        if (at == null) return;
        Objective objective = at.getScoreboard().getObjective(OBJECTIVE);
        if (objective != null) at.getScoreboard().resetSinglePlayerScore(ScoreHolder.forNameOnly(player.getScoreboardName()), objective);
    }

    void stopping() {
        server = null;
    }

    /** After a change or a join: the score under that player's name. Any thread. */
    void changed(UUID player) {
        MinecraftServer at = server;
        if (at == null || player == null) return;
        at.execute(() -> show(player));
    }

    void show(UUID player) {
        MinecraftServer at = server;
        if (at == null) return;
        Objective objective = at.getScoreboard().getObjective(OBJECTIVE);
        if (objective == null) return;
        ServerPlayer online = at.getPlayerList().getPlayer(player);
        if (online == null) return; // offline players hold no score
        ScoreHolder holder = ScoreHolder.forNameOnly(online.getScoreboardName());
        long total = lifetime.of(player);
        if (total <= 0) {
            at.getScoreboard().resetSinglePlayerScore(holder, objective);
            return;
        }
        ScoreAccess score = at.getScoreboard().getOrCreatePlayerScore(holder, objective);
        score.set((int) Math.min(Integer.MAX_VALUE, total));
        score.numberFormatOverride(new FixedFormat(Component.literal(Wallet.format(total))
                .withStyle(ChatFormatting.LIGHT_PURPLE)));
    }

    /** Every analytics event file, oldest first. Unreadable lines and files are skipped. Returns files read. */
    static int read(Path dir, LifetimeValor.Backfill into) {
        if (dir == null || !Files.isDirectory(dir)) return 0;
        List<Path> files;
        try (Stream<Path> list = Files.list(dir)) {
            files = list.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("events-") && n.endsWith(".jsonl");
            }).sorted().toList();
        } catch (IOException e) {
            CharterCurrencyMod.LOG.warn("Could not list {} for lifetime Valor", dir, e);
            into.unreadable++;
            return 0;
        }
        int read = 0;
        for (Path file : files) {
            try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (!wanted(line)) continue;
                    try {
                        JsonElement parsed = JsonParser.parseString(line);
                        if (parsed.isJsonObject() && AnalyticsRecorder.plain(parsed) instanceof Map<?, ?> map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> event = (Map<String, Object>) map;
                            into.add(event);
                        }
                    } catch (RuntimeException torn) {
                        // A torn line; the rest still count.
                    }
                }
                read++;
            } catch (IOException e) {
                CharterCurrencyMod.LOG.warn("Could not read {} for lifetime Valor", file, e);
                into.unreadable++;
            }
        }
        return read;
    }

    private static boolean wanted(String line) {
        return line.contains("valor") && (line.contains("\"valor_earn\"") || line.contains("\"admin_balance\"")
                || line.contains("\"shop_purchase\"") || line.contains("\"valor_pledge\""));
    }
}
