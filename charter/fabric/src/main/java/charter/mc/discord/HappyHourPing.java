package charter.mc.discord;

import charter.mc.CharterMod;
import charter.mc.Text;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;

/**
 * The Happy Hour ping (owner, 2026-11-19: "Build it"): one short post in {@code happyHourPingChannelId} when a Happy
 * Hour round starts, pinging only the opt-in role {@code happyHourPingRoleId}. No user, everyone or here mention can
 * get through: the post's {@code allowed_mentions} lists that one role and nothing else.
 *
 * <p>Happy Hour is Currency's round {@code happy}, read from {@code config/chartercurrency/rounds_state.json} every 20
 * seconds off the server thread, as the What's On card does. One post per round: {@code <world>/charter/happy-hour-ping.json}
 * says this round was posted while it runs, so a reload or a restart mid round never posts again, and clears when the
 * round ends. A post whose answer was lost carries a nonce, so Discord does not take it twice. Failures back off as the
 * card does: two at the normal pace, then double up to an hour, said once per problem.
 */
final class HappyHourPing {

    static final int CHECK_TICKS = 20 * 20;
    static final String FILE = "happy-hour-ping.json";
    static final String REASON = "Charter Happy Hour ping";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What is saved. */
    static final class Saved {
        /** True from a good post until the round it was for ends. */
        boolean posted;
        /** Counts finished rounds, for the nonce. */
        int rounds;
        /** The id of Gord's last Happy Hour post, deleted when the next round posts. Blank: none kept. */
        String lastId = "";
    }

    /**
     * A new round's post went through with this id: keep it, and hand back the previous post's id to delete (owner,
     * 2026-11-23: "every time a new happy hour starts, it should delete the old message"). Null when there is none.
     * Callers hold the class lock.
     */
    static String posted(Saved s, String newId) {
        String old = s.lastId == null ? "" : s.lastId.strip();
        s.posted = true;
        s.lastId = newId == null ? "" : newId;
        return old.isEmpty() || old.equals(s.lastId) ? null : old;
    }

    /** What to do after a look at Currency's files. */
    record Step(boolean post, boolean clear, String line) {
        static final Step NOTHING = new Step(false, false, "");
    }

    private static Saved saved;
    private static Path file;
    private static boolean busy;
    private static long nextAt;
    private static WhatsOn.Backoff backoff = new WhatsOn.Backoff("Happy Hour ping");

    private HappyHourPing() {
    }

    static synchronized void start(Path charterDir) {
        file = charterDir.resolve(FILE);
        saved = load(file);
        busy = false;
        nextAt = CHECK_TICKS;
        backoff = new WhatsOn.Backoff("Happy Hour ping");
    }

    static synchronized void stop() {
        save(saved, file);
        saved = null;
        file = null;
    }

    /** After a reload that touched the ping's keys: look at once, with the backoff cleared. Server thread. */
    static void retrySoon() {
        nextAt = 0;
        backoff = new WhatsOn.Backoff("Happy Hour ping");
    }

    /**
     * What one look at Currency's files means. Happy Hour running and not yet posted: post, with the time it has left
     * and what it gives (its {@code effect} in rounds.json, Currency's default when left out). Not running and posted:
     * clear, so the next round posts. Anything else, or a state file that does not read: nothing.
     */
    static Step decide(String stateJson, String roundsJson, boolean posted, String roleId) {
        if (stateJson == null) return posted ? new Step(false, true, "") : Step.NOTHING;
        java.util.List<WhatsOnCard.Round> rounds;
        try {
            com.google.gson.JsonParser.parseString(stateJson).getAsJsonObject();
            rounds = WhatsOnCard.rounds(stateJson, roundsJson);
        } catch (RuntimeException unreadable) {
            return Step.NOTHING; // half written or broken: wait for the next look
        }
        WhatsOnCard.Round happy = null;
        for (WhatsOnCard.Round r : rounds) if (r.key().equals("happy")) happy = r;
        if (happy == null) return posted ? new Step(false, true, "") : Step.NOTHING;
        if (posted) return Step.NOTHING;
        String effect = happy.effect().isBlank() ? WhatsOnCard.ROUND_NAMES.get("happy")[1] : happy.effect();
        return new Step(true, false, Text.get("discord.happyhour.ping", "role", "<@&" + roleId.strip() + ">",
                "effect", WhatsOnCard.clean(effect), "left", WhatsOnCard.clock(happy.secondsLeft())));
    }

    /** The post: the line, pinging only {@code roleId}. */
    static JsonObject body(String line, String roleId, int round) {
        JsonObject o = new JsonObject();
        o.addProperty("content", line);
        JsonObject mentions = new JsonObject();
        JsonArray roles = new JsonArray();
        roles.add(roleId.strip());
        mentions.add("roles", roles);
        o.add("allowed_mentions", mentions);
        o.addProperty("flags", 4); // no link previews
        o.addProperty("nonce", "happyhour-" + round);
        o.addProperty("enforce_nonce", true);
        return o;
    }

    /** Each tick while the bot runs: every 20 seconds, while the ping is on, looks at Currency's round file. */
    static void tick(MinecraftServer server, long ticks, DiscordRest rest, DiscordConfig config) {
        if (saved == null || busy || ticks < nextAt || rest == null || !config.happyHourPing) return;
        String role = config.happyHourPingRoleId == null ? "" : config.happyHourPingRoleId.strip();
        String channel = config.happyHourPingChannelId == null ? "" : config.happyHourPingChannelId.strip();
        if (role.isEmpty() || channel.isEmpty()) return;
        nextAt = ticks + CHECK_TICKS;
        busy = true;
        Saved s = saved;
        Path f = file;
        boolean posted;
        int round;
        synchronized (HappyHourPing.class) {
            posted = s.posted;
            round = s.rounds;
        }
        CompletableFuture.supplyAsync(() -> {
            Path dir = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency");
            return decide(read(dir.resolve("rounds_state.json")), read(dir.resolve("rounds.json")), posted, role);
        }).thenCompose(step -> {
            if (step.clear()) {
                synchronized (HappyHourPing.class) {
                    s.posted = false;
                    s.rounds++;
                    save(s, f);
                }
            }
            if (!step.post()) return CompletableFuture.completedFuture((DiscordRest.Posted) null);
            return rest.postMessageQuietly(channel, body(step.line(), role, round), REASON).thenApply(answer -> {
                // On the answering thread, so a stop mid post still keeps it.
                if (answer.ok()) {
                    String old;
                    synchronized (HappyHourPing.class) {
                        old = posted(s, answer.id());
                        save(s, f);
                    }
                    // Only Gord's own last post, by its saved id. A delete that fails (gone already) is just forgotten.
                    if (old != null) rest.deleteOwnMessage(channel, old, REASON);
                }
                return answer;
            });
        }).whenComplete((answer, error) -> server.execute(() -> {
            busy = false;
            if (saved != s) return;
            if (error != null) {
                nextAt = ticks + backoff.failed(error.toString(), CharterMod.LOG::warn);
                return;
            }
            if (answer == null) return;
            if (answer.ok()) {
                backoff.ok(CharterMod.LOG::info);
                CharterMod.LOG.info("Happy Hour ping posted.");
                return;
            }
            String why = answer.status() == 0 ? answer.detail() : answer.status() + " " + answer.detail();
            nextAt = ticks + backoff.failed(why, CharterMod.LOG::warn);
        }));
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
            if (p != null && Files.exists(p)) {
                Saved s = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Saved.class);
                if (s != null) {
                    if (s.lastId == null) s.lastId = "";
                    return s;
                }
            }
        } catch (Exception e) {
            CharterMod.LOG.warn("Could not read {} ({}); the Happy Hour ping starts fresh.", p, e.toString());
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
