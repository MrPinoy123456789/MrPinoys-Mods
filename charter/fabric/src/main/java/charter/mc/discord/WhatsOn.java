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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * The What's On card (owner, 2026-11-18: "The live card with a graph"): one message in {@code whatsOnChannelId},
 * posted once and edited in place, a pub chalkboard that never pings. Every two minutes it is rebuilt and sent with
 * the graph, which is redrawn every ten. The message id and the last 24 hours of player counts are kept in
 * {@code <world>/charter/whats-on.json}, so a restart edits the same message and keeps the graph; a card staff
 * deleted (404) is posted again.
 *
 * <p>Server Rounds come from Currency's own files, {@code config/chartercurrency/rounds_state.json} (written by
 * Currency at most 15 seconds behind) and {@code rounds.json} for the names, so Charter needs nothing of Currency's
 * code and shows no round when Currency is not there. Everything slow runs off the server thread.
 */
final class WhatsOn {

    static final int SAMPLE_TICKS = 20 * 60;
    static final int REFRESH_TICKS = 20 * 120;
    static final int FIRST_TICKS = 20 * 30;
    static final long GRAPH_MILLIS = 10 * 60_000L;
    static final String FILE = "whats-on.json";
    static final String REASON = "Charter What's On card";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What is saved. */
    static final class Saved {
        String channelId = "";
        String messageId = "";
        int posts;
        TreeMap<Long, Integer> online = new TreeMap<>();
    }

    private static Saved saved;
    private static Path file;
    private static boolean busy;
    private static long nextAt = FIRST_TICKS;
    private static byte[] graph;
    private static long graphAt;

    private WhatsOn() {
    }

    static void start(Path charterDir) {
        file = charterDir.resolve(FILE);
        saved = load(file);
        busy = false;
        nextAt = FIRST_TICKS;
        graph = null;
        graphAt = 0;
    }

    static void stop() {
        save();
        saved = null;
        file = null;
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
        if (!channel.equals(saved.channelId)) {
            // A new channel: the old card stays where it was, a new one is posted here.
            saved.channelId = channel;
            saved.messageId = "";
            save();
        }
        String messageId = saved.messageId;
        int posts = saved.posts;
        Map<Long, Integer> samples = new TreeMap<>(saved.online);
        boolean redraw = graph == null || now - graphAt >= GRAPH_MILLIS;
        CompletableFuture<JsonElement> events = guild.isEmpty() ? CompletableFuture.completedFuture(null) : rest.scheduledEvents(guild);
        events.thenCompose(ev -> {
            List<WhatsOnCard.Round> rounds = rounds();
            JsonObject body = WhatsOnCard.body(online, rounds, WhatsOnCard.nextEvent(ev), guild, join, now);
            if (messageId.isEmpty()) {
                // A post Discord took but whose answer was lost is not posted twice.
                body.addProperty("nonce", "whatson-" + posts);
                body.addProperty("enforce_nonce", true);
            }
            byte[] png = redraw ? WhatsOnGraph.png(samples, now) : graph;
            return rest.sendWithFile(channel, messageId, body, WhatsOnCard.GRAPH_FILE, png, REASON)
                    .thenApply(answer -> new Object[]{answer, png});
        }).whenComplete((result, error) -> server.execute(() -> {
            busy = false;
            if (saved == null) return;
            if (error != null || result == null) {
                CharterMod.LOG.warn("What's On card not sent: {}", error == null ? "no answer" : error.toString());
                return;
            }
            DiscordRest.Posted answer = (DiscordRest.Posted) result[0];
            if (redraw && answer.ok()) {
                graph = (byte[]) result[1];
                graphAt = now;
            }
            if (answer.status() == 404 && !messageId.isEmpty()) {
                // Deleted: post a fresh card on the next tick, with a fresh nonce.
                saved.messageId = "";
                saved.posts++;
                save();
                nextAt = 0;
                return;
            }
            if (answer.ok() && messageId.isEmpty() && answer.id() != null) {
                saved.messageId = answer.id();
                saved.posts++;
                save();
            }
        }));
    }

    /** Keeps the highest count seen in each ten minute slot, for the last 24 hours. Saved when a slot is new. */
    static void sample(long now, int online) {
        if (saved == null) return;
        long slot = WhatsOnGraph.slot(now);
        boolean fresh = !saved.online.containsKey(slot);
        saved.online.merge(slot, online, Math::max);
        saved.online.headMap(slot - WhatsOnGraph.SLOTS, true).clear();
        if (fresh) save();
    }

    private static List<WhatsOnCard.Round> rounds() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency");
        return WhatsOnCard.rounds(read(dir.resolve("rounds_state.json")), read(dir.resolve("rounds.json")));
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

    private static void save() {
        if (saved == null || file == null) return;
        try {
            Path tmp = file.resolveSibling(FILE + ".tmp");
            Files.createDirectories(file.getParent());
            Files.writeString(tmp, GSON.toJson(saved), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            CharterMod.LOG.warn("Could not save {}: {}", file, e.toString());
        }
    }
}
