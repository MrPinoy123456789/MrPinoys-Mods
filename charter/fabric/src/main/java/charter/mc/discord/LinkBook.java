package charter.mc.discord;

import charter.id.PlayerId;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/**
 * Which Discord account speaks for which player. A player proves both sides by
 * asking for a code in game (only they see it) and giving it to the bot from their
 * Discord account (only they can send as it). One Discord account per player and
 * one player per Discord account; a new link replaces the old one on either side.
 *
 * <p>Codes live in memory only: a restart forgets them, and a player asks again.
 * The links are saved in the world's {@code charter/} folder, beside the state.
 * Everything here runs on the server thread.
 */
public final class LinkBook {

    public static final String FILE_NAME = "discord-links.json";

    /** No 0, O, 1 or I: a code is read off a screen and typed by hand. */
    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final int CODE_LENGTH = 6;
    /** Wrong codes a Discord account may send in one window before it must wait. */
    static final int MAX_WRONG = 5;
    static final long WRONG_WINDOW_MILLIS = 15 * 60_000L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum Redeemed { LINKED, NO_SUCH_CODE, EXPIRED, SLOW_DOWN }

    /** What redeeming a code did, and for which player when it linked or ran out (null otherwise). */
    public record Result(Redeemed kind, PlayerId player) {
    }

    private record Pending(PlayerId player, long expiresAt) {
    }

    private record Wrong(int count, long since) {
    }

    private final Map<PlayerId, String> discordOf = new LinkedHashMap<>();
    private final Map<String, PlayerId> playerOf = new HashMap<>();
    private final Map<String, Pending> codes = new HashMap<>();
    private final Map<String, Wrong> wrong = new HashMap<>();
    private final RandomGenerator random;
    private final long codeLifetimeMillis;

    private java.util.function.BiConsumer<PlayerId, String> unlinked = (p, u) -> {
    };

    /** Told of every link that ends, by unlinking or by a new link replacing it: the player and the old Discord account. */
    public void onUnlinked(java.util.function.BiConsumer<PlayerId, String> listener) {
        this.unlinked = listener;
    }

    /** Every link, as a copy. */
    public Map<PlayerId, String> all() {
        return new LinkedHashMap<>(discordOf);
    }

    public LinkBook(RandomGenerator random, long codeLifetimeMillis) {
        this.random = random;
        this.codeLifetimeMillis = codeLifetimeMillis;
    }

    // ---- the links ----

    public Optional<String> discordOf(PlayerId player) {
        return Optional.ofNullable(discordOf.get(player));
    }

    public Optional<PlayerId> playerOf(String discordUser) {
        return Optional.ofNullable(playerOf.get(discordUser));
    }

    public int size() {
        return discordOf.size();
    }

    /** Links the two, dropping any older link either of them had. */
    public void link(PlayerId player, String discordUser) {
        unlink(player);
        unlinkDiscord(discordUser);
        discordOf.put(player, discordUser);
        playerOf.put(discordUser, player);
    }

    // ---- the reward for linking: once per Minecraft player and once per Discord account ----

    private final java.util.Set<String> paidPlayers = new java.util.LinkedHashSet<>();
    private final java.util.Set<String> paidDiscord = new java.util.LinkedHashSet<>();

    /** True when this player is linked now and neither they nor their Discord account was ever paid for linking. */
    public boolean owed(PlayerId player) {
        String user = discordOf.get(player);
        return user != null && !paidPlayers.contains(player.value().toString()) && !paidDiscord.contains(user);
    }

    /** The reward for this link was paid: never again for this player or this Discord account. */
    public void paid(PlayerId player) {
        paidPlayers.add(player.value().toString());
        String user = discordOf.get(player);
        if (user != null) paidDiscord.add(user);
    }

    /** True if the player had a link. */
    public boolean unlink(PlayerId player) {
        String user = discordOf.remove(player);
        if (user == null) return false;
        playerOf.remove(user);
        unlinked.accept(player, user);
        return true;
    }

    /** True if the Discord account had a link. */
    public boolean unlinkDiscord(String discordUser) {
        PlayerId player = playerOf.remove(discordUser);
        if (player == null) return false;
        discordOf.remove(player);
        unlinked.accept(player, discordUser);
        return true;
    }

    // ---- codes ----

    /**
     * A brand new code for the player; any code they held stops working. For an explicit ask (/charter discord link,
     * the book's Link button), so a player whose code leaked can cancel it.
     */
    public String issue(PlayerId player, long now) {
        codes.values().removeIf(p -> p.player().equals(player) || p.expiresAt() <= now);
        return fresh(player, now);
    }

    /**
     * The player's live code with its life pushed out to a full lifetime from now, else a new one. For the passive
     * paths (login steps, a refused join, /discord), so a code a player read keeps working.
     */
    public String codeFor(PlayerId player, long now) {
        codes.values().removeIf(p -> p.expiresAt() <= now);
        for (var e : codes.entrySet()) {
            if (e.getValue().player().equals(player)) {
                e.setValue(new Pending(player, now + codeLifetimeMillis));
                return e.getKey();
            }
        }
        return fresh(player, now);
    }

    private String fresh(PlayerId player, long now) {
        String code;
        do {
            StringBuilder b = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) b.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            code = b.toString();
        } while (codes.containsKey(code));
        codes.put(code, new Pending(player, now + codeLifetimeMillis));
        return code;
    }

    /** True when the player holds a code that has not run out: asking again gives that same code back. */
    public boolean hasCode(PlayerId player, long now) {
        for (Pending p : codes.values()) if (p.player().equals(player) && p.expiresAt() > now) return true;
        return false;
    }

    /** The Discord account sends a code. A code works once. */
    public Result redeem(String discordUser, String typed, long now) {
        Wrong w = wrong.get(discordUser);
        if (w != null && now - w.since() >= WRONG_WINDOW_MILLIS) {
            wrong.remove(discordUser);
            w = null;
        }
        if (w != null && w.count() >= MAX_WRONG) return new Result(Redeemed.SLOW_DOWN, null);

        String code = normalise(typed);
        Pending pending = codes.get(code);
        if (pending == null) {
            wrong.put(discordUser, w == null ? new Wrong(1, now) : new Wrong(w.count() + 1, w.since()));
            return new Result(Redeemed.NO_SUCH_CODE, null);
        }
        codes.remove(code);
        if (pending.expiresAt() <= now) return new Result(Redeemed.EXPIRED, pending.player());
        wrong.remove(discordUser);
        link(pending.player(), discordUser);
        return new Result(Redeemed.LINKED, pending.player());
    }

    /**
     * A Discord user id as staff paste it: the bare number, or a mention ({@code <@123>}, {@code <@!123>}). Null when it
     * is not one.
     */
    public static String discordId(String typed) {
        if (typed == null) return null;
        String s = typed.strip();
        if (s.startsWith("<@") && s.endsWith(">")) s = s.substring(s.startsWith("<@!") ? 3 : 2, s.length() - 1);
        return s.matches("\\d{17,20}") ? s : null;
    }

    /** A Discord username as staff type it (an {@code @} in front is fine), lower case; null when it cannot be one. */
    public static String discordUsername(String typed) {
        if (typed == null) return null;
        String s = typed.strip();
        if (s.startsWith("@")) s = s.substring(1);
        s = s.toLowerCase(Locale.ROOT);
        return s.matches("[a-z0-9_.]{2,32}") ? s : null;
    }

    /**
     * The user ids in a member search result whose username is exactly {@code username}. Nicknames and display names
     * never count: anyone can set those to look like someone else.
     */
    public static java.util.List<String> exactUsername(JsonElement found, String username) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (found == null || !found.isJsonArray()) return out;
        for (JsonElement e : found.getAsJsonArray()) {
            if (!e.isJsonObject() || !e.getAsJsonObject().has("user")) continue;
            JsonObject user = e.getAsJsonObject().getAsJsonObject("user");
            if (user.has("username") && user.has("id") && user.get("username").getAsString().equalsIgnoreCase(username)) {
                out.add(user.get("id").getAsString());
            }
        }
        return out;
    }

    /** Upper case, with spaces and dashes a player might add taken out. */
    static String normalise(String typed) {
        if (typed == null) return "";
        return typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    // ---- the file ----

    public void load(Path dir, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) return;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            for (JsonElement e : root.getAsJsonObject().getAsJsonArray("links")) {
                JsonObject o = e.getAsJsonObject();
                link(new PlayerId(UUID.fromString(o.get("player").getAsString())), o.get("discord").getAsString());
            }
            if (root.getAsJsonObject().has("paid")) {
                for (JsonElement e : root.getAsJsonObject().getAsJsonArray("paid")) {
                    JsonObject o = e.getAsJsonObject();
                    if (o.has("player")) paidPlayers.add(o.get("player").getAsString());
                    if (o.has("discord")) paidDiscord.add(o.get("discord").getAsString());
                }
            }
        } catch (IOException | RuntimeException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); Discord links start empty. The file was left as it is.");
            discordOf.clear();
            playerOf.clear();
            paidPlayers.clear();
            paidDiscord.clear();
        }
    }

    public void save(Path dir, Consumer<String> warn) {
        JsonArray links = new JsonArray();
        for (Map.Entry<PlayerId, String> e : discordOf.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("player", e.getKey().value().toString());
            o.addProperty("discord", e.getValue());
            links.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("links", links);
        // Paid rewards: each entry a player or a Discord account (or both) that was paid for linking.
        JsonArray paid = new JsonArray();
        for (String p : paidPlayers) {
            JsonObject o = new JsonObject();
            o.addProperty("player", p);
            paid.add(o);
        }
        for (String d : paidDiscord) {
            JsonObject o = new JsonObject();
            o.addProperty("discord", d);
            paid.add(o);
        }
        root.add("paid", paid);
        Path file = dir.resolve(FILE_NAME);
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(FILE_NAME + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            warn.accept("Could not save " + file + ": " + e);
        }
    }
}
