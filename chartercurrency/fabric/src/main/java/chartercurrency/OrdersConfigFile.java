package chartercurrency;

import chartercurrency.core.Orders;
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
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@code orders.json}: Weekly Kingdom Orders settings and the pool boards draw from. Written with the shipped
 * values (switched off) when missing. A pool entry that breaks a rule (gold, an unknown kind) is left out with a
 * warning, never loaded.
 */
final class OrdersConfigFile {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** The game side's own settings: when the week starts, and where Charter writes its outposts. */
    /**
     * {@code onFilledCommand}: a console line run once when an order fills (season points; owner, 2026-11-12),
     * with %kingdom% (org id), %kingdom_name%, %order% and %player%. Empty runs nothing and hides the board's
     * effort line. {@code effortLabel} names that line.
     */
    record Timing(DayOfWeek resetDay, ZoneId resetZone, String outpostsFile, String onFilledCommand, String effortLabel,
                  Set<String> boardBlocks, Sign sign, boolean keepOldWeekPoints) {
        /** Foundry's Order Board. Any block listed in {@code boardBlocks} is a board for every kingdom. */
        static final Set<String> DEFAULT_BOARDS = Set.of("kingdoms:order_board");

        Timing {
            boardBlocks = boardBlocks == null ? DEFAULT_BOARDS : Set.copyOf(boardBlocks);
            sign = sign == null ? Sign.DEFAULT : sign;
        }

        /**
         * {@code keepOldWeekPoints}: a week written before per-player orders keeps the points the old rule gave for
         * goods already brought (review A2, 2026-11-13). On unless orders.json says false.
         */
        Timing(DayOfWeek resetDay, ZoneId resetZone, String outpostsFile, String onFilledCommand, String effortLabel,
               Set<String> boardBlocks, Sign sign) {
            this(resetDay, resetZone, outpostsFile, onFilledCommand, effortLabel, boardBlocks, sign, true);
        }

        Timing(DayOfWeek resetDay, ZoneId resetZone, String outpostsFile, String onFilledCommand, String effortLabel) {
            this(resetDay, resetZone, outpostsFile, onFilledCommand, effortLabel, DEFAULT_BOARDS, Sign.DEFAULT);
        }

        Timing(DayOfWeek resetDay, ZoneId resetZone, String outpostsFile, String onFilledCommand, String effortLabel,
               Set<String> boardBlocks) {
            this(resetDay, resetZone, outpostsFile, onFilledCommand, effortLabel, boardBlocks, Sign.DEFAULT);
        }

        Timing withSign(Sign s) {
            return new Timing(resetDay, resetZone, outpostsFile, onFilledCommand, effortLabel, boardBlocks, s,
                    keepOldWeekPoints);
        }

        static Timing defaults() {
            return new Timing(DayOfWeek.MONDAY, ZoneId.of("UTC"), "charter/outposts.json", "", "War effort");
        }

        Timing withBoardBlocks(Set<String> blocks) {
            return new Timing(resetDay, resetZone, outpostsFile, onFilledCommand, effortLabel, blocks, sign,
                    keepOldWeekPoints);
        }

        boolean effortOn() {
            return onFilledCommand != null && !onFilledCommand.isBlank();
        }
    }

    /**
     * Where the sign sits on a board that faces a way (Foundry's board keeps the way it was placed): {@code out}
     * blocks off the front face, its bottom {@code height} blocks above the board's foot, at {@code scale} (Java
     * only; Bedrock draws a name tag of its own size). orders.json keys {@code signOut}, {@code signHeight},
     * {@code signScale}.
     */
    record Sign(double out, double height, double scale) {
        static final Sign DEFAULT = new Sign(0.05, 0.2, 1.0);

        Sign {
            out = Math.max(0.01, Math.min(1.0, out));
            height = Math.max(-1.0, Math.min(2.0, height));
            scale = Math.max(0.1, Math.min(2.0, scale));
        }
    }

    record Loaded(Orders.Settings settings, List<Orders.PoolEntry> pool, Timing timing) {}

    private OrdersConfigFile() {}

    static Loaded load(Path dir) {
        return load(dir, false);
    }

    /** As {@link #load}, but a file that cannot be read throws instead of turning Orders off. For a live reload. */
    static Loaded read(Path dir) {
        return load(dir, true);
    }

    private static Loaded load(Path dir, boolean strict) {
        Path file = dir.resolve("orders.json");
        Loaded defaults = new Loaded(Orders.Settings.defaults(), Orders.defaultPool(), Timing.defaults());
        if (!Files.exists(file)) {
            write(file, defaults);
            return defaults;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            Orders.Settings d = defaults.settings();
            JsonObject s = root.has("settings") ? root.getAsJsonObject("settings") : new JsonObject();
            List<String> slots = new ArrayList<>();
            if (s.has("slots")) for (JsonElement e : s.getAsJsonArray("slots")) slots.add(e.getAsString());
            Orders.Settings settings = new Orders.Settings(
                    bool(s, "enabled", d.enabled()),
                    (int) num(s, "activeDays", d.activeDays()),
                    (int) num(s, "minDaysInKingdom", d.minDaysInKingdom()),
                    (int) num(s, "minActive", d.minActive()),
                    (int) num(s, "maxActive", d.maxActive()),
                    num(s, "renownPerOrder", d.renownPerOrder()),
                    num(s, "renownBoardBonus", d.renownBoardBonus()),
                    num(s, "valorWeeklyCap", d.valorWeeklyCap()),
                    s.has("maxShareOfOrder") ? s.get("maxShareOfOrder").getAsDouble() : d.maxShareOfOrder(),
                    (int) num(s, "crateMax", d.crateMax()),
                    bool(s, "shoutOut", d.shoutOut()),
                    bool(s, "dungeonDeeds", d.dungeonDeeds()),
                    slots.isEmpty() ? d.slots() : slots);
            if (s.has("renownPerPoint")) {
                CharterCurrencyMod.LOG.info("orders.json: renownPerPoint is no longer used; each kingdom point is 1 Renown");
            }
            Timing t = defaults.timing();
            DayOfWeek day = t.resetDay();
            ZoneId zone = t.resetZone();
            try {
                if (s.has("resetDay")) day = DayOfWeek.valueOf(s.get("resetDay").getAsString().trim().toUpperCase(Locale.ROOT));
                if (s.has("resetZone")) zone = ZoneId.of(s.get("resetZone").getAsString().trim());
            } catch (RuntimeException bad) {
                CharterCurrencyMod.LOG.warn("orders.json: resetDay or resetZone is not understood; using Monday UTC");
                day = t.resetDay();
                zone = t.resetZone();
            }
            String outposts = s.has("outpostsFile") ? s.get("outpostsFile").getAsString() : t.outpostsFile();
            String onFilled = s.has("onFilledCommand") && !s.get("onFilledCommand").isJsonNull()
                    ? s.get("onFilledCommand").getAsString().trim() : t.onFilledCommand();
            if (onFilled.startsWith("/")) onFilled = onFilled.substring(1);
            String effortLabel = s.has("effortLabel") ? s.get("effortLabel").getAsString() : t.effortLabel();
            Set<String> boardBlocks = new LinkedHashSet<>();
            if (s.has("boardBlocks") && s.get("boardBlocks").isJsonArray()) {
                for (JsonElement e : s.getAsJsonArray("boardBlocks")) boardBlocks.add(e.getAsString().trim());
            }
            if (boardBlocks.isEmpty()) boardBlocks = t.boardBlocks();
            Sign d0 = Sign.DEFAULT;
            Sign sign = new Sign(dbl(s, "signOut", d0.out()), dbl(s, "signHeight", d0.height()),
                    dbl(s, "signScale", d0.scale()));

            List<Orders.PoolEntry> pool = new ArrayList<>();
            if (root.has("pool")) {
                for (JsonElement el : root.getAsJsonArray("pool")) {
                    JsonObject o = el.getAsJsonObject();
                    Orders.PoolEntry e = new Orders.PoolEntry(str(o, "key"), str(o, "slot"), str(o, "kind"),
                            str(o, "target"), str(o, "potion"), (int) num(o, "perMember", 1), num(o, "share", 20),
                            (int) num(o, "minLevel", 0), str(o, "label"), (int) num(o, "weight", 1),
                            num(o, "points", -1));
                    String why = Orders.refusal(e);
                    if (why != null) {
                        CharterCurrencyMod.LOG.warn("orders.json: pool entry '{}' {}; left out", e.key(), why);
                        continue;
                    }
                    pool.add(e);
                }
            } else {
                pool = defaults.pool();
            }
            boolean keepOld = !s.has("keepOldWeekPoints") || s.get("keepOldWeekPoints").getAsBoolean();
            return new Loaded(settings, pool, new Timing(day, zone, outposts, onFilled, effortLabel, boardBlocks, sign,
                    keepOld));
        } catch (IOException | RuntimeException e) {
            if (strict) throw new IllegalStateException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
            CharterCurrencyMod.LOG.warn("orders.json could not be read; Kingdom Orders stay off", e);
            return defaults;
        }
    }

    static void write(Path file, Loaded l) {
        Orders.Settings s = l.settings();
        JsonObject settings = new JsonObject();
        settings.addProperty("enabled", s.enabled());
        settings.addProperty("resetDay", l.timing().resetDay().name());
        settings.addProperty("resetZone", l.timing().resetZone().getId());
        settings.addProperty("activeDays", s.activeDays());
        settings.addProperty("minDaysInKingdom", s.minDaysInKingdom());
        settings.addProperty("minActive", s.minActive());
        settings.addProperty("maxActive", s.maxActive());
        settings.addProperty("renownPerOrder", s.renownPerOrder());
        settings.addProperty("renownBoardBonus", s.renownBoardBonus());
        settings.addProperty("valorWeeklyCap", s.valorWeeklyCap());
        settings.addProperty("maxShareOfOrder", s.maxShareOfOrder());
        settings.addProperty("crateMax", s.crateMax());
        settings.addProperty("shoutOut", s.shoutOut());
        settings.addProperty("dungeonDeeds", s.dungeonDeeds());
        settings.addProperty("outpostsFile", l.timing().outpostsFile());
        settings.addProperty("onFilledCommand", l.timing().onFilledCommand());
        settings.addProperty("effortLabel", l.timing().effortLabel());
        JsonArray boardBlocks = new JsonArray();
        for (String b : l.timing().boardBlocks()) boardBlocks.add(b);
        settings.add("boardBlocks", boardBlocks);
        settings.addProperty("signOut", l.timing().sign().out());
        settings.addProperty("signHeight", l.timing().sign().height());
        settings.addProperty("signScale", l.timing().sign().scale());
        JsonArray slots = new JsonArray();
        for (String slot : s.slots()) slots.add(slot);
        settings.add("slots", slots);
        JsonArray pool = new JsonArray();
        for (Orders.PoolEntry e : l.pool()) {
            JsonObject o = new JsonObject();
            o.addProperty("key", e.key());
            o.addProperty("slot", e.slot());
            o.addProperty("kind", e.kind());
            if (e.target() != null) o.addProperty("target", e.target());
            if (e.potion() != null) o.addProperty("potion", e.potion());
            o.addProperty("perMember", e.perMember());
            o.addProperty("share", e.share());
            o.addProperty("points", e.points());
            if (e.minLevel() > 0) o.addProperty("minLevel", e.minLevel());
            o.addProperty("label", e.label());
            if (e.weight() != 1) o.addProperty("weight", e.weight());
            pool.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("settings", settings);
        root.add("pool", pool);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CharterCurrencyMod.LOG.warn("Could not write orders.json", e);
        }
    }

    private static long num(JsonObject o, String key, long fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsLong() : fallback;
    }

    private static double dbl(JsonObject o, String key, double fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : fallback;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }
}
