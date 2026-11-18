package chartercurrency.core;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Server rounds (owner, 2026-11-14): a player buys a round in the Valor shop and everyone online gets its effect for a
 * while. Different rounds run side by side; a round that is still running cannot be bought again until it ends (no
 * extensions, no queue). The clock only runs while the server does, so a restart resumes a round with the time it had
 * left. What each round does lives in the Fabric module; this class only keeps who bought what and how long is left.
 */
public final class Rounds {

    /** The rounds the owner chose (looter and prospector added 2026-11-17). The key is what a shop listing names. */
    public static final List<String> KEYS = List.of("miner", "scholar", "harvest", "angler", "feast", "lantern", "skies",
            "looter", "prospector", "happy");

    /** Who a Happy Hour the server starts is credited to, on the bar line and in /chartercurrency round list. */
    public static final String SERVER = "the server";

    /**
     * The Looting levels added to every player's mob kill while the looter round runs (owner, 2026-11-17: "looting I
     * and have it stack onto whatever each player has", over the cap too). Looting III becomes IV.
     */
    public static final int DEFAULT_LOOTING = 1;

    /**
     * The Fortune levels added to every player's block break while the prospector round runs (owner, 2026-11-18:
     * stacks "with existing fortune", over the cap too). Fortune III becomes IV.
     */
    public static final int DEFAULT_FORTUNE = 1;

    /**
     * One round's settings. {@code name} is the fun name players see, {@code effect} the plain meaning always shown
     * beside it, {@code minutes} how long it runs (Clear Skies: how long the clear weather is held, which is also how
     * long it cannot be bought again).
     */
    public record Kind(String key, String name, String effect, int minutes, boolean enabled) {
        public Kind {
            minutes = Math.max(1, minutes);
            if (name == null || name.isBlank()) name = key;
            if (effect == null) effect = "";
        }
    }

    /**
     * {@code dungeonDimensions}: dimension ids rounds never reach. {@code lootingBonus}: Looting levels added on top of
     * the killing blow's own while the looter round runs. {@code fortuneBonus}: Fortune levels added on top of the
     * tool's own while the prospector round runs.
     */
    public record Settings(List<Kind> kinds, List<String> dungeonDimensions, int lootingBonus, int fortuneBonus,
                           HappyHour happyHour) {
        public Settings {
            kinds = kinds == null ? List.of() : List.copyOf(kinds);
            dungeonDimensions = dungeonDimensions == null ? List.of() : List.copyOf(dungeonDimensions);
            lootingBonus = Math.max(0, Math.min(10, lootingBonus));
            fortuneBonus = Math.max(0, Math.min(10, fortuneBonus));
            if (happyHour == null) happyHour = HappyHour.defaults();
        }

        public Settings(List<Kind> kinds, List<String> dungeonDimensions, int lootingBonus, int fortuneBonus) {
            this(kinds, dungeonDimensions, lootingBonus, fortuneBonus, HappyHour.defaults());
        }

        public Settings(List<Kind> kinds, List<String> dungeonDimensions) {
            this(kinds, dungeonDimensions, DEFAULT_LOOTING, DEFAULT_FORTUNE);
        }

        public static Settings defaults() {
            return new Settings(List.of(
                    new Kind("miner", "Rock and Stone!", "Haste", 30, true),
                    new Kind("scholar", "Big Brain Time", "Double XP", 30, true),
                    new Kind("harvest", "Honest Work", "Double crops", 30, true),
                    new Kind("angler", "Bigger Boat", "Better fishing", 30, true),
                    new Kind("feast", "Second Breakfast", "Everyone fed", 10, true),
                    new Kind("lantern", "Lumos", "Night Vision", 30, true),
                    new Kind("skies", "Rise and Shine", "Clear skies, all day", 30, true),
                    new Kind("looter", "Finders Keepers", "+1 Looting", 30, true),
                    new Kind("prospector", "Strike It Rich", "+1 Fortune", 30, true),
                    new Kind("happy", "Happy Hour", "Haste, double XP, double crops", 30, true)),
                    List.of("pocketdungeons:void"));
        }

        public Kind kind(String key) {
            for (Kind k : kinds) if (k.key().equals(key)) return k;
            return null;
        }
    }

    /**
     * Happy Hour (owner, 2026-11-18: "just make a special happy hour mix not a random round"): one round the server
     * starts, never sold, that runs the rounds in {@code mix} at once. It starts once a night (UTC) between
     * {@code fromHour} and {@code toHour} once {@code minPlayers} to {@code maxPlayers} players have been online for
     * {@code quietMinutes} in a row. A window that crosses midnight (22 to 2) counts as the night it started.
     */
    public record HappyHour(List<String> mix, int fromHour, int toHour, int minPlayers, int maxPlayers,
                            int quietMinutes) {
        public HappyHour {
            List<String> ok = new ArrayList<>();
            if (mix != null) for (String k : mix) if (KEYS.contains(k) && !"happy".equals(k) && !ok.contains(k)) ok.add(k);
            mix = List.copyOf(ok);
            fromHour = Math.floorMod(fromHour, 24);
            toHour = Math.floorMod(toHour, 24);
            minPlayers = Math.max(0, minPlayers);
            maxPlayers = Math.max(minPlayers, maxPlayers);
            quietMinutes = Math.max(0, quietMinutes);
        }

        public static HappyHour defaults() {
            return new HappyHour(List.of("miner", "scholar", "harvest"), 18, 23, 1, 5, 10);
        }

        /** The night an hour belongs to: the date the window opened on, or null outside the window. */
        public java.time.LocalDate night(LocalDateTime utc) {
            int h = utc.getHour();
            if (fromHour < toHour) return h >= fromHour && h < toHour ? utc.toLocalDate() : null;
            if (fromHour == toHour) return null;
            if (h >= fromHour) return utc.toLocalDate();
            return h < toHour ? utc.toLocalDate().minusDays(1) : null;
        }
    }

    /** A running round. */
    public static final class Running {
        public String buyer;
        public long secondsLeft;
        public long secondsTotal;
    }

    /** What is saved: running rounds by key. */
    public static final class State {
        public Map<String, Running> running = new LinkedHashMap<>();
        /** The night (UTC date) Happy Hour last started by itself, so it runs once a night across restarts. */
        public String happyNight;
    }

    public enum Status { STARTED, RUNNING, UNKNOWN, OFF }

    /** {@code secondsLeft} is the round's time left: all of it when started, what remains when refused as running. */
    public record Result(Status status, Kind kind, long secondsLeft) {
        public boolean started() {
            return status == Status.STARTED;
        }
    }

    private final State state;
    /** Seconds the player count has stayed in Happy Hour's range inside its window. Not saved. */
    private long quietSeconds;
    private final Runnable dirty;
    private volatile Settings settings;

    public Rounds(State loaded, Settings settings, Runnable dirty) {
        this.state = loaded == null ? new State() : loaded;
        if (this.state.running == null) this.state.running = new LinkedHashMap<>();
        // A hand-edited or broken entry is dropped, never run.
        this.state.running.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null
                || e.getValue().secondsLeft <= 0 || !KEYS.contains(e.getKey()));
        this.settings = settings == null ? Settings.defaults() : settings;
        this.dirty = dirty == null ? () -> { } : dirty;
    }

    public Settings settings() {
        return settings;
    }

    public void configure(Settings next) {
        this.settings = next == null ? Settings.defaults() : next;
    }

    /** Starts a round, or says why not. A refusal changes nothing, so the shop's refund makes it free. */
    public synchronized Result start(String key, String buyer) {
        Kind kind = settings.kind(key);
        if (kind == null || !KEYS.contains(key)) return new Result(Status.UNKNOWN, kind, 0);
        Running now = state.running.get(key);
        if (now != null && now.secondsLeft > 0) return new Result(Status.RUNNING, kind, now.secondsLeft);
        if (!kind.enabled()) return new Result(Status.OFF, kind, 0);
        Running r = new Running();
        r.buyer = buyer;
        r.secondsTotal = kind.minutes() * 60L;
        r.secondsLeft = r.secondsTotal;
        state.running.put(key, r);
        dirty.run();
        return new Result(Status.STARTED, kind, r.secondsLeft);
    }

    /** Takes {@code seconds} off every running round and returns the keys of the ones that ended. */
    public synchronized List<String> tick(long seconds) {
        List<String> ended = new ArrayList<>();
        if (state.running.isEmpty() || seconds <= 0) return ended;
        for (var it = state.running.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            e.getValue().secondsLeft -= seconds;
            if (e.getValue().secondsLeft <= 0) {
                ended.add(e.getKey());
                it.remove();
            }
        }
        dirty.run();
        return ended;
    }

    /** Ends a round now (staff). No refund. */
    public synchronized boolean stop(String key) {
        boolean was = state.running.remove(key) != null;
        if (was) dirty.run();
        return was;
    }

    /** Seconds left on a round, 0 when it is not running. */
    public synchronized long left(String key) {
        Running r = state.running.get(key);
        return r == null ? 0 : Math.max(0, r.secondsLeft);
    }

    public boolean running(String key) {
        return left(key) > 0;
    }

    /**
     * Seconds left on what a round does: its own time, or Happy Hour's when the mix has it, whichever is longer. Two
     * of the same effect never stack (double XP stays double).
     */
    public synchronized long activeLeft(String key) {
        long own = left(key);
        if (!"happy".equals(key) && settings.happyHour().mix().contains(key)) own = Math.max(own, left("happy"));
        return own;
    }

    /** True while a round's effect is on, bought or through Happy Hour. */
    public boolean active(String key) {
        return activeLeft(key) > 0;
    }

    /**
     * Called every {@code seconds} with the UTC time and the players online. Starts Happy Hour and returns its result
     * once the night's window, the player range and the quiet minutes all line up; null otherwise.
     */
    public synchronized Result autoHappy(LocalDateTime utc, int online, long seconds) {
        HappyHour h = settings.happyHour();
        Kind kind = settings.kind("happy");
        java.time.LocalDate night = h.night(utc);
        if (kind == null || !kind.enabled() || night == null || night.toString().equals(state.happyNight)
                || running("happy") || online < h.minPlayers() || online > h.maxPlayers()) {
            quietSeconds = 0;
            return null;
        }
        quietSeconds += Math.max(0, seconds);
        if (quietSeconds < h.quietMinutes() * 60L) return null;
        quietSeconds = 0;
        Result r = start("happy", SERVER);
        if (r.started()) {
            state.happyNight = night.toString();
            dirty.run();
        }
        return r;
    }

    /** A copy of the running rounds, in the order they were bought. */
    public synchronized Map<String, Running> running() {
        Map<String, Running> out = new LinkedHashMap<>();
        for (var e : state.running.entrySet()) {
            Running c = new Running();
            c.buyer = e.getValue().buyer;
            c.secondsLeft = e.getValue().secondsLeft;
            c.secondsTotal = e.getValue().secondsTotal;
            out.put(e.getKey(), c);
        }
        return out;
    }

    public synchronized String locked(Function<Object, String> write) {
        return write.apply(state);
    }

    public boolean dungeon(String dimension) {
        return dimension != null && settings.dungeonDimensions().contains(dimension);
    }

    /** Ticks in a Minecraft day, and noon within it. */
    public static final long DAY_TICKS = 24000L, NOON_TICKS = 6000L;

    /**
     * Rise and Shine keeps it day for the whole round (owner, 2026-11-18: "keep it day"). Once the sun passes noon the
     * clock goes back to noon of the same day, so the sun holds there until the round ends. Before noon it is left alone.
     */
    public static long heldDay(long totalTicks) {
        long time = Math.floorMod(totalTicks, DAY_TICKS);
        return time > NOON_TICKS ? totalTicks - (time - NOON_TICKS) : totalTicks;
    }

    /** "24 min" from a minute up, rounded up so a round never shows 0 min while it runs; "40 s" below. */
    public static String clock(long seconds) {
        if (seconds < 60) return Math.max(0, seconds) + " s";
        return ((seconds + 59) / 60) + " min";
    }
}
