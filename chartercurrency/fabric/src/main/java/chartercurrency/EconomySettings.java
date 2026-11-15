package chartercurrency;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code config/chartercurrency/settings.json}: the knobs a server owner turns.
 *
 * <p>Small on purpose. Every setting here is one the spec explicitly asks to be
 * configurable, and nothing else -- a config file full of options nobody changes is
 * just more surface for a typo to break the server on.
 */
public final class EconomySettings {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Whether {@code /baltop} exists at all. */
    public boolean leaderboardsEnabled = true;

    /** Whether joining players get the wealth snapshot. Independent of the above. */
    public boolean showOnLogin = true;

    /** How many rows the login snapshot shows per currency. The spec's default is 3. */
    public int loginTopCount = 3;

    /** Ticks to wait after join before sending it, so it lands after the join spam. */
    public int loginDelayTicks = 40;

    /**
     * Kingdoms whose members never appear on the wealth boards ({@code /baltop}, the {@code /balance} rank, the login
     * snapshot), by kingdom id or name, any case. For a staff kingdom, say. Empty by default.
     */
    public List<String> hideKingdoms = new ArrayList<>();

    /** Whether {@code /balance} includes each currency's rank. */
    public boolean showRankOnBalance = true;

    /** Whether transactions are appended to transactions.log. */
    public boolean transactionLogFile = true;

    public final WelcomeSettings welcome = new WelcomeSettings();

    public final ShopSettings shop = new ShopSettings();

    /**
     * {@code pledge.weeklyCap}: the most Renown one kingdom can take from {@code /valor
     * pledge} in a week, Monday to Sunday in {@link #zone()}. 0 closes pledging.
     */
    public long pledgeWeeklyCap = 500;

    /** Time zone for "today" (Mint allowance, daily caps). Blank means the server's own. */
    public String timezone = "";

    /**
     * {@code coins.models}: coins wear their own look from Foundry's resource pack
     * ({@link CoinStacks#MODELS}). Off by default; turn it on only once the pack with
     * the coin models is live, or clients draw the missing texture.
     */
    public boolean coinModels = false;

    /**
     * Whether analytics lines are written under {@code analytics/} (SPEC section 10). Off:
     * no analytics file is written at all.
     */
    public boolean analyticsEnabled = true;

    /** Mint soft cap and falloff. The tax rate is NOT here: it is fixed in code. */
    public chartercurrency.core.Mint.Rules mint = chartercurrency.core.Mint.Rules.defaults();

    /** The zone "today" is measured in. A bad name falls back to the system zone. */
    public java.time.ZoneId zone() {
        if (timezone != null && !timezone.isBlank()) {
            try {
                return java.time.ZoneId.of(timezone.trim());
            } catch (RuntimeException e) {
                CharterCurrencyMod.LOG.warn("settings.json timezone '{}' is not a zone; using the system zone",
                        timezone);
            }
        }
        return java.time.ZoneId.systemDefault();
    }

    /** Today's day number in {@link #zone()}. */
    public long today() {
        return java.time.LocalDate.now(zone()).toEpochDay();
    }

    /**
     * Settings for the shop's purchase confirmation.
     *
     * <p>Diamonds are the premium currency and there is no way to buy them back, so a
     * misclick on a 20-diamond elytra costs a player something they spent hours
     * earning. A large cobblestone spend is recoverable by mining, but a 12,800
     * cobblestone shift-click is still not something anyone should do by accident.
     */
    public static final class ShopSettings {

        /**
         * Per-currency confirmation thresholds, keyed by currency id. A purchase whose
         * total cost in that currency reaches the threshold asks first. {@code 0}, or a
         * currency that is absent from the map, never asks.
         *
         * <p>The diamond default is 1 on purpose: every diamond purchase confirms,
         * because there is no such thing as a cheap one.
         */
        public Map<String, Long> confirmAt = defaultThresholds();

        /**
         * What a shop listing's command may start with, whole words, so {@code give} does
         * not admit {@code giveaway}. See {@link chartercurrency.core.ShopCommand}. An
         * empty list refuses every command listing.
         */
        public List<String> commandRoots = new ArrayList<>(chartercurrency.core.ShopCommand.DEFAULT_ROOTS);

        /** The threshold for a currency, or 0 if it never needs confirming. */
        public long confirmAt(String currencyId) {
            Long threshold = confirmAt.get(currencyId.toLowerCase(Locale.ROOT));
            return threshold == null ? 0 : threshold;
        }

        private static Map<String, Long> defaultThresholds() {
            // LinkedHashMap rather than Map.of: this is written back out to settings.json
            // and a randomised order would rewrite the file differently every restart.
            Map<String, Long> out = new LinkedHashMap<>();
            out.put("coin", 20_480L);
            out.put("valor", 100L);
            return out;
        }
    }

    /** Settings for the first-join welcome message. */
    public static final class WelcomeSettings {
        public boolean enabled = true;
        public int delayTicks = 40;
        public List<String> lines = List.of(
                "Two things are money here.",
                "  Coin: Gold Sovereigns, struck at the Mint. Bank them with /bank all",
                "  Valor: earned in dungeons and at events. It cannot be traded",
                "Type /shop to see what the server sells.",
                "  [ Open the shop ]");
    }

    /**
     * Loads the operator settings, creates defaults on first boot, and adds newly
     * introduced configuration blocks without replacing existing choices.
     */
    public static EconomySettings load(Path directory) {
        return load(directory, false);
    }

    /** As {@link #load}, but a file that cannot be read throws instead of giving the defaults. For a live reload. */
    static EconomySettings read(Path directory) {
        return load(directory, true);
    }

    private static EconomySettings load(Path directory, boolean strict) {
        Path file = directory.resolve("settings.json");
        EconomySettings settings = new EconomySettings();

        if (!Files.exists(file)) {
            settings.save(file);
            return settings;
        }

        // Set when a block this version knows about was missing from an older file, so
        // the owner gets the new knobs written out with their defaults rather than
        // having to find out from the README that they exist.
        boolean rewrite = false;

        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            JsonObject boards = root.getAsJsonObject("leaderboards");
            if (boards != null) {
                settings.leaderboardsEnabled = bool(boards, "enabled", settings.leaderboardsEnabled);
                settings.showOnLogin = bool(boards, "showOnLogin", settings.showOnLogin);
                settings.loginTopCount = Math.max(1,
                        integer(boards, "loginTopCount", settings.loginTopCount));
                settings.loginDelayTicks = Math.max(0,
                        integer(boards, "loginDelayTicks", settings.loginDelayTicks));
                settings.showRankOnBalance =
                        bool(boards, "showRankOnBalance", settings.showRankOnBalance);
                JsonArray hide = boards.getAsJsonArray("hideKingdoms");
                if (hide != null) {
                    for (JsonElement e : hide) {
                        String k = e.getAsString().trim();
                        if (!k.isEmpty()) settings.hideKingdoms.add(k);
                    }
                }
            }
            JsonObject logging = root.getAsJsonObject("logging");
            if (logging != null) {
                settings.transactionLogFile =
                        bool(logging, "transactionFile", settings.transactionLogFile);
            }
            JsonObject welcome = root.getAsJsonObject("welcome");
            if (welcome != null) {
                settings.welcome.enabled = bool(welcome, "enabled", settings.welcome.enabled);
                settings.welcome.delayTicks = Math.max(0,
                        integer(welcome, "delayTicks", settings.loginDelayTicks));
                JsonArray lines = welcome.getAsJsonArray("lines");
                if (lines != null) {
                    List<String> parsed = new ArrayList<>();
                    for (JsonElement e : lines) {
                        parsed.add(e.getAsString());
                    }
                    if (!parsed.isEmpty()) {
                        settings.welcome.lines = parsed;
                    }
                }
            } else {
                settings.welcome.delayTicks = settings.loginDelayTicks;
            }
            JsonObject shop = root.getAsJsonObject("shop");
            if (shop == null) {
                rewrite = true;
            } else {
                JsonObject confirm = shop.getAsJsonObject("confirmAt");
                if (confirm != null) {
                    // Replaced wholesale rather than merged. An owner who writes
                    // {"diamond": 0} means "stop asking about diamonds", and merging
                    // over the defaults would leave the cobblestone prompt they never
                    // asked for -- and no way at all to turn the whole thing off.
                    Map<String, Long> parsed = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonElement> line : confirm.entrySet()) {
                        parsed.put(line.getKey().toLowerCase(Locale.ROOT),
                                Math.max(0, line.getValue().getAsLong()));
                    }
                    settings.shop.confirmAt = parsed;
                }
                JsonArray roots = shop.getAsJsonArray("commandRoots");
                if (roots == null) {
                    rewrite = true;
                } else {
                    List<String> parsed = new ArrayList<>();
                    for (JsonElement e : roots) parsed.add(e.getAsString());
                    settings.shop.commandRoots = parsed;
                }
            }
            if (root.has("timezone")) settings.timezone = root.get("timezone").getAsString();
            JsonObject mintBlock = root.getAsJsonObject("mint");
            if (mintBlock == null || !mintBlock.has("softCapIngots")) {
                // Missing, or the old band keys (fullBandPerDay, halfBandPerDay, carryOverDays):
                // write the soft cap keys with their defaults.
                rewrite = true;
            } else {
                chartercurrency.core.Mint.Rules d = settings.mint;
                settings.mint = new chartercurrency.core.Mint.Rules(
                        Math.max(0, integer(mintBlock, "softCapIngots", d.softCapIngots())),
                        Math.max(1, integer(mintBlock, "falloffEvery", d.falloffEvery())));
            }
            if (!root.has("timezone")) rewrite = true;
            JsonObject coins = root.getAsJsonObject("coins");
            if (coins == null) {
                rewrite = true;
            } else {
                settings.coinModels = bool(coins, "models", settings.coinModels);
            }
            JsonObject pledge = root.getAsJsonObject("pledge");
            if (pledge == null || !pledge.has("weeklyCap")) {
                rewrite = true;
            } else {
                settings.pledgeWeeklyCap = Math.max(0, pledge.get("weeklyCap").getAsLong());
            }
            JsonObject analytics = root.getAsJsonObject("analytics");
            if (analytics == null) {
                rewrite = true;
            } else {
                settings.analyticsEnabled = bool(analytics, "enabled", settings.analyticsEnabled);
            }
        } catch (Exception e) {
            if (strict) throw new IllegalStateException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
            CharterCurrencyMod.LOG.warn("Could not read settings.json; using defaults", e);
            return settings;
        }

        if (rewrite) settings.save(file);
        return settings;
    }

    /**
     * Copies every setting that can change live from a freshly read file. Readers use this one shared instance at the
     * moment they need a value, so the change reaches them at once. logging.transactionFile needs a restart: the log
     * writer starts with the server.
     */
    void takeLive(EconomySettings f) {
        leaderboardsEnabled = f.leaderboardsEnabled;
        showOnLogin = f.showOnLogin;
        loginTopCount = f.loginTopCount;
        loginDelayTicks = f.loginDelayTicks;
        hideKingdoms = f.hideKingdoms;
        showRankOnBalance = f.showRankOnBalance;
        welcome.enabled = f.welcome.enabled;
        welcome.delayTicks = f.welcome.delayTicks;
        welcome.lines = f.welcome.lines;
        shop.confirmAt = f.shop.confirmAt;
        shop.commandRoots = f.shop.commandRoots;
        pledgeWeeklyCap = f.pledgeWeeklyCap;
        timezone = f.timezone;
        coinModels = f.coinModels;
        analyticsEnabled = f.analyticsEnabled;
        mint = f.mint;
    }

    /** The settings as settings.json holds them. */
    JsonObject toJson() {
        JsonObject boards = new JsonObject();
        boards.addProperty("enabled", leaderboardsEnabled);
        boards.addProperty("showOnLogin", showOnLogin);
        boards.addProperty("loginTopCount", loginTopCount);
        boards.addProperty("loginDelayTicks", loginDelayTicks);
        boards.addProperty("showRankOnBalance", showRankOnBalance);
        JsonArray hideList = new JsonArray();
        for (String k : hideKingdoms) hideList.add(k);
        boards.add("hideKingdoms", hideList);

        JsonObject logging = new JsonObject();
        logging.addProperty("transactionFile", transactionLogFile);

        JsonObject welcome = new JsonObject();
        welcome.addProperty("enabled", this.welcome.enabled);
        welcome.addProperty("delayTicks", this.welcome.delayTicks);
        JsonArray lines = new JsonArray();
        for (String line : this.welcome.lines) {
            lines.add(line);
        }
        welcome.add("lines", lines);

        JsonObject confirmAt = new JsonObject();
        for (Map.Entry<String, Long> line : this.shop.confirmAt.entrySet()) {
            confirmAt.addProperty(line.getKey(), line.getValue());
        }
        JsonObject shop = new JsonObject();
        shop.add("confirmAt", confirmAt);
        JsonArray roots = new JsonArray();
        for (String root : this.shop.commandRoots) roots.add(root);
        shop.add("commandRoots", roots);

        JsonObject root = new JsonObject();
        root.add("leaderboards", boards);
        root.add("logging", logging);
        root.add("welcome", welcome);
        root.add("shop", shop);
        root.addProperty("timezone", timezone);
        JsonObject mintBlock = new JsonObject();
        mintBlock.addProperty("softCapIngots", mint.softCapIngots());
        mintBlock.addProperty("falloffEvery", mint.falloffEvery());
        root.add("mint", mintBlock);
        JsonObject coins = new JsonObject();
        coins.addProperty("models", coinModels);
        root.add("coins", coins);
        JsonObject pledge = new JsonObject();
        pledge.addProperty("weeklyCap", pledgeWeeklyCap);
        root.add("pledge", pledge);
        JsonObject analytics = new JsonObject();
        analytics.addProperty("enabled", analyticsEnabled);
        root.add("analytics", analytics);
        return root;
    }

    private void save(Path file) {
        JsonObject root = toJson();
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(root, out);
            }
        } catch (Exception e) {
            CharterCurrencyMod.LOG.warn("Could not write settings.json", e);
        }
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        return object.has(key) ? object.get(key).getAsBoolean() : fallback;
    }

    private static int integer(JsonObject object, String key, int fallback) {
        return object.has(key) ? object.get(key).getAsInt() : fallback;
    }
}
