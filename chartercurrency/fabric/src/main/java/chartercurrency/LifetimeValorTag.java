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
 * {@code /scoreboard objectives setdisplay below_name} turns it off for good. Charter's name tags are teams, which
 * this does not touch.
 *
 * <p>The number is each score's fixed format (with thousands commas), purple; the V is the objective's name, purple.
 * A player with no lifetime Valor has no score, so nothing shows.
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
            int raised = lifetime.seed(backfill.seeds(s.economy.balances(s.valor())));
            CharterCurrencyMod.LOG.info("Lifetime Valor seeded for {} players from {} event lines in {} files ({} ms)",
                    raised, backfill.lines, files, System.currentTimeMillis() - t0);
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
        for (ServerPlayer p : server.getPlayerList().getPlayers()) show(p.getUUID());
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

    private void show(UUID player) {
        MinecraftServer at = server;
        if (at == null) return;
        Objective objective = at.getScoreboard().getObjective(OBJECTIVE);
        if (objective == null) return;
        long total = lifetime.of(player);
        if (total <= 0) return;
        ServerPlayer online = at.getPlayerList().getPlayer(player);
        // An offline player the server never saw has no name to put a score on (the fallback is a UUID prefix).
        if (online == null && !s.names.knows(player)) return;
        String name = online != null ? online.getScoreboardName() : s.names.nameOf(player);
        if (name == null || name.isBlank()) return;
        ScoreAccess score = at.getScoreboard().getOrCreatePlayerScore(ScoreHolder.forNameOnly(name), objective);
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
            }
        }
        return read;
    }

    private static boolean wanted(String line) {
        return line.contains("valor") && (line.contains("\"valor_earn\"") || line.contains("\"admin_balance\"")
                || line.contains("\"shop_purchase\"") || line.contains("\"valor_pledge\""));
    }
}
