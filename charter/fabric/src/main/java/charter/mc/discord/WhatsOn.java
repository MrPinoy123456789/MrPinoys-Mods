package charter.mc.discord;

import charter.mc.CharterMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The What's On card (owner, 2026-11-18: "The live card with a graph"): one message in {@code whatsOnChannelId},
 * posted once and edited in place, a pub chalkboard that never pings. Every two minutes it is rebuilt and sent with
 * the graph, which is redrawn every ten. The message id and the last 24 hours of player counts are kept in
 * {@code <world>/charter/whats-on.json}, so a restart edits the same message and keeps the graph; a card staff
 * deleted (404) is posted again.
 *
 * <p>Server Rounds come from Currency's own files, {@code config/chartercurrency/rounds_state.json} (written by
 * Currency at most 15 seconds behind) and {@code rounds.json} (names, Happy Hour's window); the Hollow bonus from Wild
 * Dungeons' {@code config/wilddungeons.json}. Charter needs nothing of either mod's code. Everything slow runs off the
 * server thread.
 *
 * <p>Failures back off: after two in a row the wait doubles each time, up to an hour, and a problem is logged once
 * when it starts or changes, then once when it clears. The card and Discord's events back off apart, so a failing
 * events read never holds up the card (it keeps the last events it had).
 */
final class WhatsOn {

    static final int SAMPLE_TICKS = 20 * 60;
    static final int REFRESH_TICKS = 20 * 120;
    static final int FIRST_TICKS = 20 * 30;
    static final int MAX_WAIT_TICKS = 20 * 3600;
    static final long GRAPH_MILLIS = 10 * 60_000L;
    /** How long a server stop waits for a first post still in flight, so its message id is kept. */
    static final long STOP_WAIT_SECONDS = 5;
    static final String FILE = "whats-on.json";
    static final String REASON = "Charter What's On card";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What is saved. Changed and written only while holding the class lock. */
    static final class Saved {
        String channelId = "";
        String messageId = "";
        int posts;
        TreeMap<Long, Integer> online = new TreeMap<>();
    }

    /**
     * Retry pacing for one kind of call: the normal pace for the first two failures in a row, then double the wait each
     * time up to {@link #MAX_WAIT_TICKS}. Says a problem once when it starts or changes, and once when it clears.
     */
    static final class Backoff {
        final String what;
        int fails;
        String problem;

        Backoff(String what) {
            this.what = what;
        }

        /** Ticks to wait before the next try after a failure. */
        long failed(String now, Consumer<String> warn) {
            fails++;
            if (!now.equals(problem)) {
                warn.accept(what + " failing: " + now + (fails > 1 ? " (" + fails + " in a row)" : "") + "; trying again with a longer wait");
                problem = now;
            }
            return waitTicks(fails);
        }

        void ok(Consumer<String> info) {
            if (problem != null) info.accept(what + " working again after " + fails + " failure(s).");
            fails = 0;
            problem = null;
        }

        static long waitTicks(int fails) {
            if (fails <= 2) return REFRESH_TICKS;
            return Math.min(MAX_WAIT_TICKS, (long) REFRESH_TICKS << Math.min(20, fails - 2));
        }
    }

    private static Saved saved;
    private static Path file;
    private static boolean busy;
    private static long nextAt = FIRST_TICKS;
    private static long eventsNextAt;
    private static JsonElement lastEvents;
    private static byte[] graph;
    private static long graphAt;
    private static Backoff card = new Backoff("What's On card");
    private static Backoff events = new Backoff("What's On events read");
    /** The first post of a card while it is in flight, so a stop can wait for its id. */
    private static volatile CompletableFuture<?> posting;

    private WhatsOn() {
    }

    static synchronized void start(Path charterDir) {
        file = charterDir.resolve(FILE);
        saved = load(file);
        busy = false;
        nextAt = FIRST_TICKS;
        eventsNextAt = 0;
        lastEvents = null;
        graph = null;
        graphAt = 0;
        card = new Backoff("What's On card");
        events = new Backoff("What's On events read");
    }

    /**
     * Server stop: waits a few seconds for a first post still in flight, whose answer keeps the message id (written to
     * disk on the answering thread), so the restart edits that card instead of posting a second. A post that does not
     * answer in time carries a nonce, which Discord matches for a few minutes, so a quick restart gets the same card.
     */
    static void stop() {
        CompletableFuture<?> p = posting;
        if (p != null) {
            try {
                p.get(STOP_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                CharterMod.LOG.warn("What's On card: the first post had not answered by the stop; the restart may post it again");
            }
        }
        synchronized (WhatsOn.class) {
            save(saved, file);
            saved = null;
            file = null;
            posting = null;
        }
    }

    /** Each tick while the bot runs: takes a sample a minute, and sends the card when it is due. */
    static void tick(MinecraftServer server, long ticks, DiscordRest rest, DiscordConfig config) {
        if (saved == null) return;
        long now = System.currentTimeMillis();
        if (ticks % SAMPLE_TICKS == 0) sample(now, server.getPlayerCount());
        if (busy || ticks < nextAt || rest == null || !config.whatsOn) return;
        String channel = config.whatsOnChannelId == null ? "" : config.whatsOnChannelId.strip();
        if (channel.isEmpty()) return;
        nextAt = ticks + REFRESH_TICKS;
        busy = true;
        int online = server.getPlayerCount();
        sample(now, online);
        String guild = config.guildId == null ? "" : config.guildId.strip();
        String join = config.whatsOnJoinChannelId;
        Saved s;
        Path f;
        String messageId;
        int posts;
        Map<Long, Integer> samples;
        synchronized (WhatsOn.class) {
            s = saved;
            f = file;
            if (!channel.equals(s.channelId)) {
                // A new channel: the old card stays where it was, a new one is posted here.
                s.channelId = channel;
                s.messageId = "";
                save(s, f);
            }
            messageId = s.messageId;
            posts = s.posts;
            samples = new TreeMap<>(s.online);
        }
        boolean redraw = graph == null || now - graphAt >= GRAPH_MILLIS;
        byte[] lastGraph = graph;
        boolean readEvents = !guild.isEmpty() && ticks >= eventsNextAt;
        JsonElement keptEvents = lastEvents;
        CompletableFuture<DiscordRest.Read> eventsCall = readEvents ? rest.scheduledEvents(guild) : CompletableFuture.completedFuture(null);
        CompletableFuture<Object[]> run = eventsCall.thenComposeAsync(read -> {
            // Off the server thread, whether or not the events call ran: files, text and the PNG.
            JsonElement ev = read != null && read.ok() ? read.body() : keptEvents;
            Path cfg = FabricLoader.getInstance().getConfigDir();
            String roundsJson = read(cfg.resolve("chartercurrency").resolve("rounds.json"));
            WhatsOnCard.Facts facts = new WhatsOnCard.Facts(online,
                    WhatsOnCard.rounds(read(cfg.resolve("chartercurrency").resolve("rounds_state.json")), roundsJson),
                    WhatsOnCard.happyHourOpens(roundsJson, now), WhatsOnCard.nextEvent(ev, now),
                    WhatsOnCard.hollowLine(read(cfg.resolve("wilddungeons.json"))));
            JsonObject body = WhatsOnCard.body(facts, guild, join, now);
            if (messageId.isEmpty()) {
                // A post Discord took but whose answer was lost is not posted twice.
                body.addProperty("nonce", "whatson-" + posts);
                body.addProperty("enforce_nonce", true);
            }
            byte[] png = redraw || lastGraph == null ? WhatsOnGraph.png(samples, now) : lastGraph;
            return rest.sendWithFile(channel, messageId, body, WhatsOnCard.GRAPH_FILE, png, REASON).thenApply(answer -> {
                // On the answering thread, so the id is kept even when the server is stopping.
                if (answer.ok() && messageId.isEmpty() && answer.id() != null) {
                    synchronized (WhatsOn.class) {
                        s.messageId = answer.id();
                        s.posts++;
                        save(s, f);
                    }
                }
                return new Object[]{answer, png, read, ev};
            });
        });
        if (messageId.isEmpty()) posting = run;
        run.whenComplete((result, error) -> server.execute(() -> {
            busy = false;
            if (saved != s) return; // stopped, or restarted, in between
            if (error != null || result == null) {
                nextAt = ticks + card.failed(error == null ? "no answer" : error.toString(), CharterMod.LOG::warn);
                return;
            }
            if (readEvents) {
                DiscordRest.Read read = result == null ? null : (DiscordRest.Read) result[2];
                if (read != null && read.ok()) {
                    events.ok(CharterMod.LOG::info);
                    lastEvents = read.body();
                    eventsNextAt = 0;
                } else {
                    String why = read == null ? "no answer" : read.status() == 0 ? read.detail() : read.status() + " " + read.detail();
                    eventsNextAt = ticks + events.failed(why, CharterMod.LOG::warn);
                }
            }
            DiscordRest.Posted answer = (DiscordRest.Posted) result[0];
            if (answer.status() == 404 && !messageId.isEmpty()) {
                // Deleted: post a fresh card on the next tick, with a fresh nonce. Not a failure.
                synchronized (WhatsOn.class) {
                    if (s.messageId.equals(messageId)) {
                        s.messageId = "";
                        s.posts++;
                        save(s, f);
                    }
                }
                nextAt = 0;
                return;
            }
            if (!answer.ok()) {
                String why = answer.status() == 0 ? answer.detail() : answer.status() + " " + answer.detail();
                nextAt = ticks + card.failed(why, CharterMod.LOG::warn);
                return;
            }
            card.ok(CharterMod.LOG::info);
            if (redraw || graph == null) {
                graph = (byte[]) result[1];
                graphAt = now;
            }
        }));
    }

    /** After a reload that touched the card's settings: try at once, with the backoff cleared. Server thread. */
    static void retrySoon() {
        nextAt = 0;
        eventsNextAt = 0;
        card = new Backoff("What's On card");
        events = new Backoff("What's On events read");
    }

    /** Keeps the highest count seen in each ten minute slot, for the last 24 hours. Saved when a slot is new. */
    static synchronized void sample(long now, int online) {
        if (saved == null) return;
        long slot = WhatsOnGraph.slot(now);
        boolean fresh = !saved.online.containsKey(slot);
        saved.online.merge(slot, online, Math::max);
        saved.online.headMap(slot - WhatsOnGraph.SLOTS, true).clear();
        if (fresh) save(saved, file);
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }

    static Saved load(Path p) {
        try {
            if (Files.exists(p)) {
                Saved s = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Saved.class);
                if (s != null) {
                    if (s.channelId == null) s.channelId = "";
                    if (s.messageId == null) s.messageId = "";
                    if (s.online == null) s.online = new TreeMap<>();
                    return s;
                }
            }
        } catch (Exception e) {
            CharterMod.LOG.warn("Could not read {} ({}); the What's On card starts fresh and posts a new message.", p, e.toString());
        }
        return new Saved();
    }

    /** Callers hold the class lock. */
    private static void save(Saved s, Path f) {
        if (s == null || f == null) return;
        try {
            Path tmp = f.resolveSibling(FILE + ".tmp");
            Files.createDirectories(f.getParent());
            Files.writeString(tmp, GSON.toJson(s), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            CharterMod.LOG.warn("Could not save {}: {}", f, e.toString());
        }
    }
}
