package charter.mc.discord;

import charter.id.PlayerId;
import charter.mc.Text;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * One click linking, the pure part: the short web link a player opens, what Charter tells the link page, and what the
 * page hands back once the player signed in with Discord. The page is the Worker in {@code tools/linkweb}.
 *
 * <p>A token is 8 characters from {@link LinkBook#ALPHABET}, so a Bedrock player can type the link off the screen.
 * Like a code, a token with half its life left is shown again rather than replaced, so the link a player read at
 * login still works at a refused join. Tokens live in memory and on the page; the page decides when one ran out.
 * Server thread only.
 */
public final class WebLink {

    static final int TOKEN_LENGTH = 8;
    /**
     * A finished link handled here is not handled again for this long, even if the page shows it once more or the server
     * restarted (the list is saved). The page keeps a finished link a day, so two days covers every replay.
     */
    static final long HANDLED_MILLIS = 2 * 24 * 60 * 60_000L;
    /** How long a player has to confirm a web link that would replace the Discord they already have. */
    static final long SWAP_MILLIS = 10 * 60_000L;
    public static final String FILE_NAME = "discord-weblink.json";
    /** After a token runs out, keep asking the page this long: a sign in started just before may still finish. */
    static final long GRACE_MILLIS = 10 * 60_000L;
    /** The page keeps a token at most an hour, whatever linkCodeMinutes says. */
    static final long MAX_LIFETIME_MILLIS = 60 * 60_000L;

    /** A token given out: whose, and until when. */
    public record Pending(String token, PlayerId player, String name, long expiresAt) {
    }

    /** A link the page finished: the token, the player it was for, the Discord account that signed in and its username. */
    public record Done(String token, PlayerId player, String discord, String username) {
    }

    /** A web link waiting for the player to allow it to replace their linked Discord. */
    public record Swap(PlayerId player, String discord, String username, long until) {
    }

    private final Map<PlayerId, Swap> swaps = new HashMap<>();

    /** Holds a replacing link until the player confirms in game; a newer one for the same player replaces it. */
    public void holdSwap(PlayerId player, String discord, String username, long now) {
        swaps.put(player, new Swap(player, discord, username, now + SWAP_MILLIS));
    }

    /** The player's waiting swap if it has time left, taken off the list. Null when there is none. */
    public Swap takeSwap(PlayerId player, long now) {
        Swap s = swaps.remove(player);
        return s != null && s.until() > now ? s : null;
    }

    /** The player's waiting swap if it has time left, kept on the list. */
    public Swap swapFor(PlayerId player, long now) {
        Swap s = swaps.get(player);
        return s != null && s.until() > now ? s : null;
    }

    private final RandomGenerator random;
    private final long lifetimeMillis;
    /** Each player's newest token, the one shown. */
    private final Map<PlayerId, Pending> byPlayer = new LinkedHashMap<>();
    /** Every token given out and not run out, older ones too: a player may still open a link they read earlier. */
    private final Map<String, Pending> live = new LinkedHashMap<>();
    private final Map<String, Long> handled = new HashMap<>();

    public WebLink(RandomGenerator random, long lifetimeMillis) {
        this.random = random;
        this.lifetimeMillis = Math.min(lifetimeMillis, MAX_LIFETIME_MILLIS);
    }

    /** What {@link #tokenFor} gave: the token, and whether it is new and so must be registered with the page. */
    public record Issued(Pending pending, boolean fresh) {
    }

    /** The player's live token when it has half its life left, else a new one (the old one stops being shown). */
    public Issued tokenFor(PlayerId player, String name, long now) {
        Pending p = byPlayer.get(player);
        if (p != null && p.expiresAt() - now >= lifetimeMillis / 2) return new Issued(p, false);
        String token;
        do {
            StringBuilder b = new StringBuilder(TOKEN_LENGTH);
            for (int i = 0; i < TOKEN_LENGTH; i++) b.append(LinkBook.ALPHABET.charAt(random.nextInt(LinkBook.ALPHABET.length())));
            token = b.toString();
        } while (taken(token));
        Pending fresh = new Pending(token, player, name, now + lifetimeMillis);
        byPlayer.put(player, fresh);
        live.put(token, fresh);
        return new Issued(fresh, true);
    }

    private boolean taken(String token) {
        return live.containsKey(token) || handled.containsKey(token);
    }

    /** The tokens worth asking the page about: live ones and those just past their end. Drops the rest. */
    public List<String> outstanding(long now) {
        byPlayer.values().removeIf(p -> p.expiresAt() + GRACE_MILLIS <= now);
        live.values().removeIf(p -> p.expiresAt() + GRACE_MILLIS <= now);
        handled.values().removeIf(at -> at + HANDLED_MILLIS <= now);
        // Newest first: the page reads at most 50, and a fresh link matters more than one about to run out.
        List<String> out = new ArrayList<>(live.keySet());
        java.util.Collections.reverse(out);
        return out;
    }

    /** The page did not take this token: stop showing it, so the next ask makes a new one. */
    public void forget(String token) {
        Pending p = live.remove(token);
        if (p != null && byPlayer.get(p.player()) == p) byPlayer.remove(p.player());
    }

    private final java.util.Set<String> unacked = new java.util.LinkedHashSet<>();

    /** Finished links handled here that the page has not confirmed forgetting; sent again until it does. */
    public void toAck(List<String> tokens) {
        unacked.addAll(tokens);
    }

    /** At most 50, the most the page takes at once; the rest go with later polls. */
    public List<String> unacked() {
        return new ArrayList<>(unacked).subList(0, Math.min(50, unacked.size()));
    }

    public void acked(List<String> tokens) {
        tokens.forEach(unacked::remove);
    }

    /**
     * The finished links not handled yet, each marked handled, and each player's token forgotten so the next link they
     * ask for is new. A finished link with a token this server never gave out (after a restart, say) still counts: the
     * page only takes tokens from Charter, behind the shared secret.
     */
    public List<Done> take(List<Done> done, long now) {
        List<Done> out = new ArrayList<>();
        for (Done d : done) {
            if (handled.containsKey(d.token())) continue;
            handled.put(d.token(), now);
            // Linked: none of this player's tokens is worth showing or asking about again.
            byPlayer.remove(d.player());
            live.values().removeIf(p -> p.player().equals(d.player()));
            out.add(d);
        }
        return out;
    }

    // ---- what survives a restart: handled tokens and unconfirmed acks ----

    public void load(java.nio.file.Path dir, java.util.function.Consumer<String> warn, long now) {
        java.nio.file.Path file = dir.resolve(FILE_NAME);
        if (!java.nio.file.Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("handled")) {
                for (var e : root.getAsJsonObject("handled").entrySet()) {
                    long at = e.getValue().getAsLong();
                    if (at + HANDLED_MILLIS > now) handled.put(e.getKey(), at);
                }
            }
            if (root.has("unacked")) for (JsonElement e : root.getAsJsonArray("unacked")) unacked.add(e.getAsString());
        } catch (java.io.IOException | RuntimeException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); web links finished before this start may be shown again.");
        }
    }

    public void save(java.nio.file.Path dir, java.util.function.Consumer<String> warn) {
        JsonObject handledJson = new JsonObject();
        for (var e : handled.entrySet()) handledJson.addProperty(e.getKey(), e.getValue());
        JsonArray unackedJson = new JsonArray();
        for (String t : unacked) unackedJson.add(t);
        JsonObject root = new JsonObject();
        root.add("handled", handledJson);
        root.add("unacked", unackedJson);
        java.nio.file.Path file = dir.resolve(FILE_NAME);
        try {
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Path tmp = dir.resolve(FILE_NAME + ".tmp");
            java.nio.file.Files.writeString(tmp, root + "\n", java.nio.charset.StandardCharsets.UTF_8);
            java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.io.IOException e) {
            warn.accept("Could not save " + file + ": " + e);
        }
    }

    /**
     * The players those tokens belong to: the page also answers by player, so a link finished before a restart is found
     * once that player has a new token out.
     */
    public List<String> outstandingPlayers() {
        List<String> out = new ArrayList<>();
        for (Pending p : live.values()) {
            String u = p.player().value().toString();
            if (!out.contains(u)) out.add(u);
        }
        return out;
    }

    public int pendingCount() {
        return live.size();
    }

    // ---- the words and the wire ----

    /** The link a player opens, such as {@code https://link.example.com/K7QM3XPA}. */
    public static String url(String base, String token) {
        String b = base == null ? "" : base.strip();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        return b + "/" + token;
    }

    /** What Charter sends the page to make a token live. */
    /** A lifetime, not a time of day, so the game server's clock being off does not matter. 60 seconds at least. */
    public static JsonObject registerBody(Pending p, long now) {
        JsonObject o = new JsonObject();
        o.addProperty("token", p.token());
        o.addProperty("uuid", p.player().value().toString());
        o.addProperty("name", p.name());
        o.addProperty("ttlSeconds", Math.max(60L, Math.min(3600L, (p.expiresAt() - now + 999) / 1000)));
        return o;
    }

    /** {@code {"tokens": [...], "uuids": [...]}}: which of these finished, by token or by player; or all of them. */
    public static JsonObject doneBody(List<String> tokens, List<String> uuids, boolean all) {
        JsonObject o = tokensBody(tokens);
        JsonArray a = new JsonArray();
        for (String u : uuids) a.add(u);
        o.add("uuids", a);
        // The first poll after a start: every finished link waiting, so none finished during a restart is left behind.
        if (all) o.addProperty("all", true);
        return o;
    }

    /** {@code {"tokens": [...]}}, for acknowledging finished links. */
    public static JsonObject tokensBody(List<String> tokens) {
        JsonArray a = new JsonArray();
        for (String t : tokens) a.add(t);
        JsonObject o = new JsonObject();
        o.add("tokens", a);
        return o;
    }

    /**
     * The page's answer to "which of these finished?", {@code {"done": [{"token", "uuid", "discord"}, ...]}}. An entry
     * that is not well formed is left out; an answer that is not JSON is no links.
     */
    public static List<Done> parseDone(String body) {
        List<Done> out = new ArrayList<>();
        JsonElement root;
        try {
            root = JsonParser.parseString(body == null ? "" : body);
        } catch (RuntimeException notJson) {
            return out;
        }
        if (!root.isJsonObject() || !root.getAsJsonObject().has("done") || !root.getAsJsonObject().get("done").isJsonArray()) return out;
        for (Iterator<JsonElement> it = root.getAsJsonObject().getAsJsonArray("done").iterator(); it.hasNext(); ) {
            JsonElement e = it.next();
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String token = string(o, "token").toUpperCase(Locale.ROOT);
            String discord = string(o, "discord");
            if (token.length() != TOKEN_LENGTH || !token.chars().allMatch(c -> LinkBook.ALPHABET.indexOf(c) >= 0)) continue;
            if (!discord.matches("\\d{17,20}")) continue;
            String username = string(o, "username").toLowerCase(Locale.ROOT);
            if (!username.matches("[a-z0-9_.]{2,32}")) username = "";
            try {
                out.add(new Done(token, new PlayerId(UUID.fromString(string(o, "uuid"))), discord, username));
            } catch (IllegalArgumentException badUuid) {
                // left out
            }
        }
        return out;
    }

    /** The page's answer to an ack: the tokens it really forgot. Anything else is none. */
    public static List<String> parseAcked(String body) {
        List<String> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(body == null ? "" : body);
            if (root.isJsonObject() && root.getAsJsonObject().has("acked") && root.getAsJsonObject().get("acked").isJsonArray()) {
                for (JsonElement e : root.getAsJsonObject().getAsJsonArray("acked")) if (e.isJsonPrimitive()) out.add(e.getAsString());
            }
        } catch (RuntimeException notJson) {
            // none
        }
        return out;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString().strip() : "";
    }

    /**
     * The DM after a web link. The Valor clause only when the reward really paid ({@code valorPaid > 0}); the next
     * step only for a player in no kingdom; the tickets line only when the channel is set.
     */
    public static String dmText(String player, int valorPaid, boolean member, String ticketsChannelId) {
        List<String> parts = new ArrayList<>();
        parts.add(valorPaid > 0 ? Text.get("discord.web.dm.linked_paid", "player", player, "valor", valorPaid)
                : Text.get("discord.web.dm.linked", "player", player));
        if (!member) parts.add(Text.get("discord.web.dm.next"));
        parts.add(Text.get("discord.web.dm.safe"));
        String tickets = ticketsChannelId == null ? "" : ticketsChannelId.strip();
        if (!tickets.isEmpty()) parts.add(Text.get("discord.web.dm.tickets", "channel", "<#" + tickets + ">"));
        return String.join(" ", parts);
    }
}
