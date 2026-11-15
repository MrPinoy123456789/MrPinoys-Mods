package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopCommand;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.ShopStarter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code config/chartercurrency/shop.json}. Prices live here, never in Java.
 *
 * <p>Section 23 of the shop spec is the reason: {@code 64 Ice = 640 Cobblestone} is a
 * decision the server owner makes, not a number derived from vanilla rarity, and they
 * will retune it repeatedly once real players touch it. Anything that requires a
 * rebuild to change is a price nobody will change.
 *
 * <p>Two price forms are accepted. The flat one matches the spec exactly:
 *
 * <pre>
 *   "ice": { "item": "minecraft:ice", "quantity": 64,
 *            "price": 640, "currency": "cobblestone" }
 * </pre>
 *
 * and the compound one, for when an entry should cost two currencies at once:
 *
 * <pre>
 *   "elytra": { "item": "minecraft:elytra", "quantity": 1,
 *               "price": { "cobblestone": 500, "diamond": 1 } }
 * </pre>
 *
 * <p>Both land in the same {@link ShopEntry}, whose price is always a map. Writing the
 * reader to accept the compound form now costs a dozen lines; adding it later would
 * mean migrating every server owner's file.
 *
 * <p>A listing may run a console command instead of, or as well as, handing over an item:
 *
 * <pre>
 *   "title_delver": { "command": "lp user %uuid% meta setsuffix 10 \" Delver\"",
 *                     "name": "Delver Title", "icon": "minecraft:name_tag",
 *                     "description": "Shows Delver after your name.",
 *                     "price": 40, "currency": "valor",
 *                     "limitPerDay": 1, "limitPerWeek": 3, "enabled": false }
 * </pre>
 *
 * <p>A template that fails {@link ShopCommand#problem} is refused here like any other
 * malformed entry, against the allow list in {@code settings.json}, even when disabled.
 */
public final class ShopConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final CurrencyRegistry currencies;
    private final EconomySettings settings;

    /**
     * Entries from the last load that could not be read, keyed by their shop key, held
     * as the raw JSON that was on disk. Rewritten untouched by {@link #save}, so a
     * listing whose mod is absent survives an admin edit instead of being silently
     * deleted from the file.
     */
    private volatile Map<String, JsonElement> preserved = Map.of();

    /** @param settings read at every load, so a reload checks templates against the current allow list */
    public ShopConfig(Path directory, CurrencyRegistry currencies, EconomySettings settings) {
        this.file = directory.resolve("shop.json");
        this.currencies = currencies;
        this.settings = settings;
    }

    /**
     * Read the catalog, writing a starter file first if none exists.
     *
     * @param registries needed to parse the optional {@code components} block of a
     *                   listing, so a bad one is caught here as a startup warning
     *                   rather than at the moment a player spends money on it
     */
    /**
     * Why shop.json would load as an empty shop, or null when it reads. A live reload checks this before it clears
     * the shop, so a misplaced comma never empties the shop or lets a later edit save the empty shop over the file.
     */
    public String problem() {
        if (!Files.exists(file)) return null;
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(in);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("shop")
                    || !root.getAsJsonObject().get("shop").isJsonObject()) {
                return "there is no \"shop\" block";
            }
            return null;
        } catch (Exception e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            return c.getMessage() == null ? c.toString() : c.getMessage();
        }
    }

    /** Listings the last load skipped as malformed. */
    public int rejected() {
        return rejected;
    }

    private volatile int rejected;

    public ShopCatalog load(HolderLookup.Provider registries) {
        ShopCatalog catalog = new ShopCatalog();
        if (!Files.exists(file)) {
            writeDefaults();
        }
        if (!Files.exists(file)) return catalog;

        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            JsonObject shop = root.getAsJsonObject("shop");
            if (shop == null) return catalog;

            int rejected = 0;
            Map<String, JsonElement> unreadable = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : shop.entrySet()) {
                ShopEntry entry = readEntry(e.getKey(), e.getValue(), registries);
                if (entry == null || !entry.isValid()) {
                    rejected++;
                    unreadable.put(e.getKey(), e.getValue());
                    CharterCurrencyMod.LOG.warn("Shop entry '{}' is malformed and was skipped", e.getKey());
                    continue;
                }
                catalog.put(entry);
            }
            // Held so save() can write them back untouched. See the field's comment: a
            // rejected entry is not in the catalog, and save() writes only the catalog.
            this.preserved = Map.copyOf(unreadable);
            this.rejected = rejected;
            CharterCurrencyMod.LOG.info("Loaded {} shop entries ({} rejected)",
                    catalog.size(), rejected);
        } catch (Exception e) {
            // Unlike accounts.json, a bad shop file costs nobody their money -- the
            // shop simply has nothing in it. Starting with an empty shop beats
            // refusing to start the server over a misplaced comma in a price list.
            CharterCurrencyMod.LOG.error("Could not read shop.json; the shop will be empty", e);
        }
        return catalog;
    }

    private ShopEntry readEntry(String key, JsonElement element,
                                HolderLookup.Provider registries) {
        try {
            JsonObject object = element.getAsJsonObject();
            String itemId;
            boolean isSuiteItem = object.has("suite_item");
            if (object.has("item") && isSuiteItem) {
                CharterCurrencyMod.LOG.warn("Shop entry '{}' has both 'item' and 'suite_item'; pick one", key);
                return null;
            }
            if (isSuiteItem) {
                String suiteId = object.get("suite_item").getAsString();
                itemId = SuiteItems.PREFIX + suiteId;
                if (SuiteItems.baseItem(suiteId).isEmpty()) {
                    CharterCurrencyMod.LOG.warn(
                            "Shop entry '{}' names suite item '{}', but it could not be resolved", key, itemId);
                    return null;
                }
            } else if (object.has("item")) {
                itemId = object.get("item").getAsString();
            } else if (object.has("command")) {
                itemId = "";
            } else {
                CharterCurrencyMod.LOG.warn("Shop entry '{}' has none of 'item', 'suite_item' or 'command'", key);
                return null;
            }
            // A command listing with no item is sold one at a time; it has no stack to size.
            int quantity = itemId.isEmpty() && !object.has("quantity") ? 1 : object.get("quantity").getAsInt();
            String category = object.has("category")
                    ? object.get("category").getAsString() : "Goods";
            boolean enabled = !object.has("enabled") || object.get("enabled").getAsBoolean();

            Map<Currency, Long> price = new LinkedHashMap<>();
            JsonElement priceElement = object.get("price");
            if (priceElement.isJsonObject()) {
                for (Map.Entry<String, JsonElement> line : priceElement.getAsJsonObject().entrySet()) {
                    Currency currency = currencies.byId(line.getKey()).orElse(null);
                    if (currency == null) {
                        CharterCurrencyMod.LOG.warn("Shop entry '{}' names unknown currency '{}'",
                                key, line.getKey());
                        return null;
                    }
                    price.put(currency, line.getValue().getAsLong());
                }
            } else {
                String currencyId = object.has("currency")
                        ? object.get("currency").getAsString() : CurrencyRegistry.COIN.id();
                Currency currency = currencies.byId(currencyId).orElse(null);
                if (currency == null) {
                    CharterCurrencyMod.LOG.warn("Shop entry '{}' names unknown currency '{}'",
                            key, currencyId);
                    return null;
                }
                price.put(currency, priceElement.getAsLong());
            }

            // The item is checked here rather than at purchase time, so a typo shows
            // up as one startup warning instead of a confused player whose money
            // vanished into an item that does not exist.
            //
            // A suite item was already validated via SuiteItems.baseItem() above --
            // itemId here is the internal "suite:<namespace>:<path>" marker, not a
            // registry id or a "wondrous:" id, so it must not be re-checked against
            // either lookup below.
            if (!isSuiteItem && !itemId.isEmpty()) {
                if (ItemBank.resolve(itemId).isEmpty()) {
                    CharterCurrencyMod.LOG.warn("Shop entry '{}' names unknown item '{}'", key, itemId);
                    return null;
                }
            }

            // Optional. Checked here for the same reason the item id is: a listing that
            // sells a component-marked item is worthless if the components are wrong,
            // and one startup warning beats a player paying for a plain echo shard.
            String components = null;
            if (object.has("components")) {
                components = object.get("components").toString();
                if (ItemComponents.parse(components, registries).isEmpty()) {
                    CharterCurrencyMod.LOG.warn(
                            "Shop entry '{}' has a components block that could not be parsed", key);
                    return null;
                }
            }

            ShopEntry.Details details = readDetails(key, object);
            if (details == null) return null;
            return new ShopEntry(key, itemId, quantity, price, category, enabled, components, details);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The optional command, words and limits, or null when one of them is refused. */
    private ShopEntry.Details readDetails(String key, JsonObject object) {
        String command = text(object, "command");
        if (command != null) {
            String problem = ShopCommand.problem(command, settings.shop.commandRoots).orElse(null);
            if (problem != null) {
                CharterCurrencyMod.LOG.warn("Shop entry '{}' has a command that was refused: {}", key, problem);
                return null;
            }
        }
        String icon = text(object, "icon");
        if (icon != null && ItemBank.resolve(icon).isEmpty()) {
            CharterCurrencyMod.LOG.warn("Shop entry '{}' names unknown icon '{}'", key, icon);
            return null;
        }
        int perDay = object.has("limitPerDay") ? object.get("limitPerDay").getAsInt() : 0;
        int perWeek = object.has("limitPerWeek") ? object.get("limitPerWeek").getAsInt() : 0;
        if (perDay < 0 || perWeek < 0) {
            CharterCurrencyMod.LOG.warn("Shop entry '{}' has a negative limit", key);
            return null;
        }
        String ownedNode = text(object, "ownedNode");
        String requiresNode = text(object, "requiresNode");
        for (String node : new String[] {ownedNode, requiresNode}) {
            // Written as Foundry and Charter name it, namespace:path. A node with no namespace
            // would read as minecraft:... and quietly never match, selling a skin twice.
            if (node != null && (node.indexOf(':') < 1 || Identifier.tryParse(node) == null)) {
                CharterCurrencyMod.LOG.warn("Shop entry '{}' has a bad node '{}': write it as namespace:path", key, node);
                return null;
            }
        }
        return new ShopEntry.Details(command, text(object, "description"), text(object, "name"),
                icon, perDay, perWeek, ownedNode, requiresNode);
    }

    private static String text(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsString() : null;
    }

    /**
     * Persist the current catalog, so admin edits survive a restart.
     *
     * <p><b>Entries that failed to load are written back verbatim.</b> save() writes the
     * catalog, and a rejected entry is not in the catalog -- so without {@link #preserved}
     * the first admin edit after a failed load deletes every rejected listing from the
     * file. That is not hypothetical: it is the load-order bug DESIGN.md §3 records, where
     * the shop loaded before wondrous initialised, dropped every {@code wondrous:} entry,
     * and rewrote shop.json without them. A suite listing whose mod is temporarily absent
     * has exactly the same exposure, and SUITE_ITEMS.md §8.1 promises the opposite: hidden
     * and logged, never deleted, because uninstalling a mod for an evening must not
     * destroy an hour of price tuning.
     */
    public synchronized void save(ShopCatalog catalog) {
        JsonObject shop = new JsonObject();
        for (ShopEntry entry : catalog.all()) {
            JsonObject object = new JsonObject();
            if (SuiteItems.isSuiteItemId(entry.itemId())) {
                object.addProperty("suite_item", SuiteItems.idFrom(entry.itemId()));
            } else if (entry.hasItem()) {
                object.addProperty("item", entry.itemId());
            }
            object.addProperty("quantity", entry.quantity());

            if (entry.price().size() == 1) {
                Map.Entry<Currency, Long> only = entry.price().entrySet().iterator().next();
                object.addProperty("price", only.getValue());
                object.addProperty("currency", only.getKey().id());
            } else {
                JsonObject price = new JsonObject();
                for (Map.Entry<Currency, Long> line : entry.price().entrySet()) {
                    price.addProperty(line.getKey().id(), line.getValue());
                }
                object.add("price", price);
            }
            object.addProperty("category", entry.category());
            if (!entry.enabled()) object.addProperty("enabled", false);
            // Must survive a rewrite. Every admin shop command rebuilds the entry and
            // calls save(); without this, one /chartercurrency shop setprice would strip
            // the components off a listing and start selling a plain item.
            if (entry.hasComponents()) {
                object.add("components", JsonParser.parseString(entry.components()));
            }
            // The same promise for everything else a listing can carry.
            ShopEntry.Details details = entry.details();
            if (details.hasCommand()) object.addProperty("command", details.command());
            if (details.name() != null) object.addProperty("name", details.name());
            if (details.icon() != null) object.addProperty("icon", details.icon());
            if (details.description() != null) object.addProperty("description", details.description());
            if (details.limitPerDay() > 0) object.addProperty("limitPerDay", details.limitPerDay());
            if (details.limitPerWeek() > 0) object.addProperty("limitPerWeek", details.limitPerWeek());
            if (details.ownedNode() != null) object.addProperty("ownedNode", details.ownedNode());
            if (details.requiresNode() != null) object.addProperty("requiresNode", details.requiresNode());
            shop.add(entry.key(), object);
        }

        // Verbatim, and only for keys the catalog does not now define -- if an admin has
        // since created a listing under the same key, theirs is the live one and wins.
        for (Map.Entry<String, JsonElement> held : preserved.entrySet()) {
            if (!shop.has(held.getKey())) shop.add(held.getKey(), held.getValue());
        }

        JsonObject root = new JsonObject();
        root.add("shop", shop);

        Path temp = file.resolveSibling("shop.json.tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(root, out);
                out.flush();
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CharterCurrencyMod.LOG.error("Failed to write shop.json", e);
        }
    }

    /**
     * The starter catalog ({@link ShopStarter}), so a fresh server has a shop to look at
     * and a file to copy the shape from. Every one of these prices is a guess and is
     * meant to be changed. An existing shop gets the same stock with
     * {@code /chartercurrency shop restock}.
     */
    private void writeDefaults() {
        ShopCatalog starter = ShopStarter.catalog();
        ShopStarter.addRewardExamples(starter);
        save(starter);
        CharterCurrencyMod.LOG.info("Wrote a starter shop.json; edit it to set your own prices");
    }
}
