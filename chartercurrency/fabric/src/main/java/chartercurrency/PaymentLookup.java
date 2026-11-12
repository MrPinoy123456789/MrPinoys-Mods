package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.PaymentHistory;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A player's last payments, newest first, read from the analytics event files ({@code analytics/events-*.jsonl}).
 * The files are read on a thread of their own, never the server thread, so a staff lookup or a Discord request
 * cannot stall a tick. History reaches back as far as analytics has been on, and at most {@link #MAX_DAYS} days.
 */
final class PaymentLookup {

    /** The most days a lookup reads back, today included. */
    static final int MAX_DAYS = 31;
    /** The most lines one lookup returns. */
    static final int MAX_LINES = 50;

    private static final ExecutorService READER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "chartercurrency-payments");
        t.setDaemon(true);
        return t;
    });

    private PaymentLookup() {}

    /** The lookup on the reader thread. Never fails: an unreadable file is skipped. */
    static CompletableFuture<List<PaymentHistory.Line>> lookup(Path analyticsDir, LocalDate today, UUID player,
                                                               int limit) {
        int n = Math.max(1, Math.min(MAX_LINES, limit));
        return CompletableFuture.supplyAsync(() -> read(analyticsDir, today, player, n), READER);
    }

    /** The same, done here and now: for tests and the reader thread. */
    static List<PaymentHistory.Line> read(Path analyticsDir, LocalDate today, UUID player, int limit) {
        List<PaymentHistory.Line> out = new ArrayList<>();
        if (analyticsDir == null || player == null || limit <= 0) return out;
        String id = player.toString();
        for (int back = 0; back < MAX_DAYS && out.size() < limit; back++) {
            Path file = analyticsDir.resolve(Analytics.eventFile(today.minusDays(back)));
            if (!Files.exists(file)) continue;
            List<PaymentHistory.Line> day = new ArrayList<>();
            try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.isBlank() || !line.contains(id)) continue;
                    try {
                        JsonElement parsed = JsonParser.parseString(line);
                        if (parsed.isJsonObject() && AnalyticsRecorder.plain(parsed) instanceof Map<?, ?> map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> event = (Map<String, Object>) map;
                            PaymentHistory.lineFor(event, id).ifPresent(day::add);
                        }
                    } catch (RuntimeException skip) {
                        // A torn line; the rest still count.
                    }
                }
            } catch (IOException e) {
                CharterCurrencyMod.LOG.warn("Could not read {} for a payment lookup", file, e);
                continue;
            }
            Collections.reverse(day);
            for (PaymentHistory.Line l : day) {
                if (out.size() >= limit) break;
                out.add(l);
            }
        }
        return out;
    }
}
