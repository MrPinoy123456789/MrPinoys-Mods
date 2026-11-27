package charter.mc.discord;

import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Gord's kingdom tags in {@code tagsChannelId}: a header, then each kingdom's members with race, rank and Discord
 * mention, from the state of the game ({@link TagsBoard} works out what to send). Every 30 seconds the board is rendered
 * and only the messages whose text moved are edited, one call after another, so the header stays on top and a busy
 * minute is a single edit. Mentions never ping: every post and edit sends {@code allowed_mentions} with nothing allowed.
 *
 * <p>Gord only touches its own messages, by the ids kept in {@code <world>/charter/tags-board.json}; hand posts in the
 * channel are left alone. A message staff deleted (404) is posted again, at the bottom of the channel. Kingdoms left out
 * are those the role book leaves out: admin, race only and NPC kingdoms.
 *
 * <p>After the kingdoms come two more sections, always shown (owner, 2026-11-26: "needs to keep track of [Neutral]s and
 * [Mercenary]s as well"): Neutral and Mercenary, the players with a race and no kingdom, split the way {@code Tags} splits
 * those two tags. Same lines, with no rank.
 */
final class TagsChannel {

    static final int REFRESH_TICKS = 20 * 30;
    static final String FILE = "tags-board.json";
    static final String REASON = "Charter kingdom tags";

    /** The slot names of the two sections after the kingdoms; a kingdom's slot is its UUID, so they never meet. */
    static final String NEUTRAL = "neutral";
    static final String MERCENARY = "mercenary";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What is saved: the channel, each slot's message id, and the text last sent to it. */
    static final class Saved {
        String channelId = "";
        Map<String, String> ids = new LinkedHashMap<>();
        Map<String, String> sent = new LinkedHashMap<>();
    }

    private static Saved saved;
    private static Path file;
    private static boolean busy;
    private static long nextAt = REFRESH_TICKS;
    private static WhatsOn.Backoff backoff = new WhatsOn.Backoff("Kingdom tags");
    /** Bumped by every start and stop: a chain from before only carries on while its generation is the current one. */
    private static int generation;

    private TagsChannel() {
    }

    /** What an edit's answer means for its slot. */
    enum After { SENT, FORGET, PROBLEM }

    /**
     * An edit's answer: sent; forgotten, so the next look posts it again (the message is gone, or Discord refuses it for
     * good, 403 or 400, which would freeze the board); or a problem worth waiting on (rate limit, Discord down, no answer).
     */
    static After afterEdit(int status) {
        if (status / 100 == 2) return After.SENT;
        if (status / 100 == 4 && status != 429) return After.FORGET;
        return After.PROBLEM;
    }

    static synchronized boolean current(int gen) {
        return gen == generation;
    }

    static synchronized void start(Path charterDir) {
        generation++;
        file = charterDir.resolve(FILE);
        saved = load(file);
        busy = false;
        nextAt = REFRESH_TICKS;
        backoff = new WhatsOn.Backoff("Kingdom tags");
    }

    static synchronized void stop() {
        generation++;
        save(saved, file);
        saved = null;
        file = null;
    }

    /** After a reload that changed the channel: look at once. */
    static void retrySoon() {
        nextAt = 0;
        backoff = new WhatsOn.Backoff("Kingdom tags");
    }

    /** Whether a look is due: every {@link #REFRESH_TICKS}, never while the last one is still sending. */
    static boolean due(long ticks, long nextAt, boolean busy) {
        return !busy && ticks >= nextAt;
    }

    /** A post or edit: the text, with every mention shown and none pinging, and no link previews. */
    static JsonObject body(String content) {
        JsonObject o = new JsonObject();
        o.addProperty("content", content);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        o.add("allowed_mentions", mentions);
        o.addProperty("flags", 4);
        return o;
    }

    /** The kingdoms as the board shows them, on the server thread. */
    static List<TagsBoard.Kingdom> kingdoms(CharterRuntime rt, LinkBook links) {
        var st = rt.state;
        List<TagsBoard.Kingdom> out = new ArrayList<>();
        for (var org : st.orgs()) {
            if (!org.isTopLevel() || !org.exists() || org.npc || org.adminKingdom || org.raceOnly) continue;
            List<charter.org.Ranks.Rank> ladder = st.ranks.ladder(org.id);
            List<PlayerId> members = new ArrayList<>(charter.mc.raid.RaidWorld.members(rt, org.id));
            Map<PlayerId, Integer> step = new LinkedHashMap<>();
            for (PlayerId p : members) {
                String rank = st.ranks.rankOf(st, p).map(charter.org.Ranks.Rank::id).orElse("");
                int i = 0;
                while (i < ladder.size() && !ladder.get(i).id().equals(rank)) i++;
                step.put(p, i);
            }
            members.sort(Comparator.<PlayerId>comparingInt(step::get).thenComparing(p -> rt.describe.player(p).toLowerCase(java.util.Locale.ROOT)));
            List<TagsBoard.Member> rows = new ArrayList<>();
            for (PlayerId p : members) {
                String race = st.raceOf(p).flatMap(st::org).map(o -> o.raceLabel()).orElse("");
                String rank = st.ranks.rankOf(st, p).map(charter.org.Ranks.Rank::name).orElse("");
                rows.add(new TagsBoard.Member(rt.describe.player(p), race, rank, links.discordOf(p).orElse("")));
            }
            out.add(new TagsBoard.Kingdom(org.id.value().toString(), org.name(), rows));
        }
        out.addAll(unattached(st, rt.describe::player, p -> links.discordOf(p).orElse(""),
                Text.get("discord.tags.neutral"), Text.get("discord.tags.mercenary")));
        return out;
    }

    /**
     * Neutral then Mercenary: everyone with a race and no kingdom, by the same test as their tag over the head
     * ({@link charter.guild.Guild#showsMercenary}: a mercenary, or a Neutral who picked the Mercenary tag; the rest
     * neutral). Each in name order, with race and Discord, no rank.
     */
    static List<TagsBoard.Kingdom> unattached(CharterState st, Function<PlayerId, String> name, Function<PlayerId, String> discord,
                                              String neutralName, String mercenaryName) {
        List<PlayerId> neutral = new ArrayList<>();
        List<PlayerId> mercenary = new ArrayList<>();
        for (var record : st.allPlayers()) {
            PlayerId p = record.id;
            if (st.membership(p).isPresent() || st.raceOf(p).isEmpty()) continue;
            (charter.guild.Guild.showsMercenary(st, p) ? mercenary : neutral).add(p);
        }
        return List.of(section(st, NEUTRAL, neutralName, neutral, name, discord), section(st, MERCENARY, mercenaryName, mercenary, name, discord));
    }

    private static TagsBoard.Kingdom section(CharterState st, String slot, String title, List<PlayerId> players,
                                             Function<PlayerId, String> name, Function<PlayerId, String> discord) {
        List<TagsBoard.Member> rows = new ArrayList<>();
        for (PlayerId p : players) {
            String race = st.raceOf(p).flatMap(st::org).map(o -> o.raceLabel()).orElse("");
            rows.add(new TagsBoard.Member(name.apply(p), race, "", discord.apply(p)));
        }
        rows.sort(Comparator.comparing(m -> m.name().toLowerCase(java.util.Locale.ROOT)));
        return new TagsBoard.Kingdom(slot, title, rows);
    }

    /** Each tick while the bot runs. */
    static void tick(MinecraftServer server, long ticks, DiscordRest rest, DiscordConfig config, LinkBook links) {
        if (saved == null || rest == null || links == null || !due(ticks, nextAt, busy) || !CharterServer.running()) return;
        String channel = config.tagsChannelId == null ? "" : config.tagsChannelId.strip();
        if (channel.isEmpty()) return;
        nextAt = ticks + REFRESH_TICKS;
        Saved s = saved;
        Path f = file;
        int gen;
        List<TagsBoard.Op> ops;
        synchronized (TagsChannel.class) {
            gen = generation;
            if (!channel.equals(s.channelId)) {
                // A new channel: the old messages stay where they were, a new set is posted here.
                s.channelId = channel;
                s.ids.clear();
                s.sent.clear();
                save(s, f);
            }
            var want = TagsBoard.render(Text.get("discord.tags.header"), Text.get("discord.tags.title"), Text.get("discord.tags.more"),
                    Text.get("discord.tags.empty"), kingdoms(CharterServer.runtime(), links));
            ops = TagsBoard.plan(new LinkedHashMap<>(s.ids), new LinkedHashMap<>(s.sent), want);
        }
        if (ops.isEmpty()) return;
        busy = true;
        CompletableFuture<String> chain = CompletableFuture.completedFuture(null);
        for (TagsBoard.Op op : ops) {
            chain = chain.thenCompose(problem -> problem != null ? CompletableFuture.completedFuture(problem)
                    : !current(gen) ? CompletableFuture.completedFuture(STOPPED) : send(rest, channel, op, s, f, gen));
        }
        chain.whenComplete((problem, error) -> server.execute(() -> {
            if (!current(gen) || saved != s) return; // restarted in between: the new board owns busy
            busy = false;
            String why = error != null ? error.toString() : problem;
            if (why != null) nextAt = ticks + backoff.failed(why, CharterMod.LOG::warn);
            else backoff.ok(CharterMod.LOG::info);
        }));
    }

    static final String STOPPED = "the board restarted";

    /** One call. Null when it went through (or the message was gone, which the next look posts again); else why not. */
    private static CompletableFuture<String> send(DiscordRest rest, String channel, TagsBoard.Op op, Saved s, Path f, int gen) {
        return switch (op.kind()) {
            case POST -> rest.postMessageQuietly(channel, body(op.content()), REASON).thenApply(answer -> {
                if (!answer.ok() || answer.id() == null) return why(answer);
                synchronized (TagsChannel.class) {
                    if (gen != generation) return STOPPED;
                    s.ids.put(op.slot(), answer.id());
                    s.sent.put(op.slot(), op.content());
                    save(s, f);
                }
                return null;
            });
            case EDIT -> rest.editMessage(channel, op.messageId(), body(op.content()), REASON).thenApply(answer -> {
                synchronized (TagsChannel.class) {
                    if (gen != generation) return STOPPED;
                    switch (afterEdit(answer.status())) {
                        case SENT -> s.sent.put(op.slot(), op.content());
                        case FORGET -> forget(s, op);
                        case PROBLEM -> {
                            return why(answer);
                        }
                    }
                    save(s, f);
                }
                return null;
            });
            case DELETE -> rest.deleteOwnMessage(channel, op.messageId(), REASON).thenApply(status -> {
                synchronized (TagsChannel.class) {
                    if (gen != generation) return STOPPED;
                    // Someone else's message (NOT_OURS) is left in the channel and simply forgotten.
                    if (status / 100 != 2 && status != 404 && status != DiscordRest.NOT_OURS) return "delete answered " + status;
                    forget(s, op);
                    save(s, f);
                }
                return null;
            });
        };
    }

    private static void forget(Saved s, TagsBoard.Op op) {
        if (op.messageId().equals(s.ids.get(op.slot()))) {
            s.ids.remove(op.slot());
            s.sent.remove(op.slot());
        }
    }

    private static String why(DiscordRest.Posted answer) {
        return answer.status() == 0 ? answer.detail() : answer.status() + " " + answer.detail();
    }

    static Saved load(Path p) {
        try {
            if (p != null && Files.exists(p)) {
                Saved s = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Saved.class);
                if (s != null) {
                    if (s.channelId == null) s.channelId = "";
                    if (s.ids == null) s.ids = new LinkedHashMap<>();
                    if (s.sent == null) s.sent = new LinkedHashMap<>();
                    return s;
                }
            }
        } catch (Exception e) {
            CharterMod.LOG.warn("Could not read {} ({}); the kingdom tags start fresh and post new messages.", p, e.toString());
        }
        return new Saved();
    }

    /** Callers hold the class lock. */
    static void save(Saved s, Path f) {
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
