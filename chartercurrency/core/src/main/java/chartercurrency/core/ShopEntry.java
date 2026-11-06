package chartercurrency.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One purchasable line in the server shop.
 *
 * <p><b>The price is a map on purpose.</b> Today every entry has exactly one currency
 * in it, and the spec says multi-currency purchases need not ship in the first
 * version. But the difference between {@code long price} plus {@code Currency} and a
 * {@code Map<Currency, Long>} is the difference between a later feature and a later
 * migration -- of the config file, the admin commands, the charge path, and the
 * rollback. The map costs nothing now and buys that outright.
 *
 * @param key        stable lookup key, what a player types after {@code /buy}
 * @param itemId     the item granted, e.g. {@code minecraft:ice}
 * @param quantity   how many are granted per purchase
 * @param price      currency to amount; every entry must be positive
 * @param category   heading it appears under in {@code /shop}
 * @param enabled    disabled entries are hidden and cannot be bought
 * @param components raw JSON for the item's data components, or null for a plain
 *                   registry item. Held as a string because this module is built
 *                   without Minecraft on the classpath and cannot name a
 *                   {@code DataComponentPatch}; the fabric module parses it. This is
 *                   what lets the shop sell an item that is a vanilla item plus a
 *                   marker -- a Spirit Stone is an echo shard with {@code custom_data}
 *                   on it, and naming {@code minecraft:echo_shard} alone would sell a
 *                   useless plain shard.
 * @param details    what a listing does beyond handing over an item; never null
 */
public record ShopEntry(
        String key,
        String itemId,
        int quantity,
        Map<Currency, Long> price,
        String category,
        boolean enabled,
        String components,
        Details details) {

    /**
     * What a listing may carry beyond its item: everything a command listing needs, plus
     * the plain words and the limits an item listing may use too. One component on the
     * record, so a rebuild that names {@code details()} once keeps all of it.
     *
     * @param command      console command template, or null: see {@link ShopCommand}
     * @param description  what the listing does, in plain words, shown in the tooltip
     * @param name         the name shown for the listing, or null for the item's own
     * @param icon         the item drawn for a listing with no item, or null for paper
     * @param limitPerDay  how many one player may buy in a day; 0 is no limit
     * @param limitPerWeek how many one player may buy in a week; 0 is no limit
     * @param ownedNode    a permission node that means the player has this already, so it
     *                     is not sold to them, or null. It is asked of the server, not of
     *                     past sales, so a node an operator gave counts too
     * @param requiresNode a permission node the player must hold to buy this, or null
     */
    public record Details(String command, String description, String name, String icon,
                          int limitPerDay, int limitPerWeek, String ownedNode, String requiresNode) {

        public static final Details NONE = new Details(null, null, null, null, 0, 0, null, null);

        /** Details with no permission gates. */
        public Details(String command, String description, String name, String icon,
                       int limitPerDay, int limitPerWeek) {
            this(command, description, name, icon, limitPerDay, limitPerWeek, null, null);
        }

        public boolean hasCommand() {
            return command != null && !command.isBlank();
        }

        public boolean hasDescription() {
            return description != null && !description.isBlank();
        }

        public boolean limited() {
            return limitPerDay > 0 || limitPerWeek > 0;
        }
    }

    public ShopEntry {
        // NOT Map.copyOf. That returns a map whose iteration order is randomised per
        // JVM run, so a two-currency price would render "500 cobblestone + 1 diamond"
        // on one restart and the reverse on the next -- and the config file would be
        // rewritten in a different order every time an admin touched the shop.
        // LinkedHashMap keeps the order the owner wrote in shop.json.
        price = Collections.unmodifiableMap(new LinkedHashMap<>(price));
        // Blank, never null: a command-only listing has no item, and the many readers of
        // itemId() can all ask the same question of it.
        if (itemId == null) itemId = "";
        if (details == null) details = Details.NONE;
    }

    /** An entry with no extra details, as every entry was before command listings. */
    public ShopEntry(String key, String itemId, int quantity, Map<Currency, Long> price,
                     String category, boolean enabled, String components) {
        this(key, itemId, quantity, price, category, enabled, components, Details.NONE);
    }

    /**
     * A plain entry with no component data, which is what every entry was before
     * components existed. Kept so the many existing call sites -- and the core tests --
     * did not all have to gain a trailing {@code null}.
     */
    public ShopEntry(String key, String itemId, int quantity, Map<Currency, Long> price,
                     String category, boolean enabled) {
        this(key, itemId, quantity, price, category, enabled, null);
    }

    /** A single-currency entry, which is what every real one is today. */
    public static ShopEntry of(String key, String itemId, int quantity,
                               Currency currency, long amount, String category) {
        Map<Currency, Long> price = new LinkedHashMap<>();
        price.put(currency, amount);
        return new ShopEntry(key, itemId, quantity, price, category, true, null);
    }

    /** A single-currency entry that sells a component-stamped item. */
    public static ShopEntry of(String key, String itemId, int quantity,
                               Currency currency, long amount, String category, String components) {
        Map<Currency, Long> price = new LinkedHashMap<>();
        price.put(currency, amount);
        return new ShopEntry(key, itemId, quantity, price, category, true, components);
    }

    /** A listing that runs a console command and hands over no item. Its quantity is 1. */
    public static ShopEntry command(String key, Map<Currency, Long> price, String category,
                                    boolean enabled, Details details) {
        return new ShopEntry(key, "", 1, price, category, enabled, null, details);
    }

    // ShopEntry is a record, so every edit is a new one. These name the field being changed
    // and carry the rest, details included: a rebuild that dropped them would quietly turn
    // a command listing into nothing at the first setprice.

    public ShopEntry withKey(String newKey) {
        return new ShopEntry(newKey, itemId, quantity, price, category, enabled, components, details);
    }

    public ShopEntry withItem(String newItemId, String newComponents) {
        return new ShopEntry(key, newItemId, quantity, price, category, enabled, newComponents, details);
    }

    public ShopEntry withQuantity(int newQuantity) {
        return new ShopEntry(key, itemId, newQuantity, price, category, enabled, components, details);
    }

    public ShopEntry withPrice(Map<Currency, Long> newPrice) {
        return new ShopEntry(key, itemId, quantity, newPrice, category, enabled, components, details);
    }

    public ShopEntry withCategory(String newCategory) {
        return new ShopEntry(key, itemId, quantity, price, newCategory, enabled, components, details);
    }

    public ShopEntry withEnabled(boolean newEnabled) {
        return new ShopEntry(key, itemId, quantity, price, category, newEnabled, components, details);
    }

    public ShopEntry withComponents(String newComponents) {
        return new ShopEntry(key, itemId, quantity, price, category, enabled, newComponents, details);
    }

    /** True if buying this hands over an item. A command listing may do both. */
    public boolean hasItem() {
        return !itemId.isBlank();
    }

    /** True if buying this runs a console command. */
    public boolean hasCommand() {
        return details.hasCommand();
    }

    /** True if this entry carries data components beyond the plain registry item. */
    public boolean hasComponents() {
        return components != null && !components.isBlank();
    }

    /**
     * {@code 10 Sovereigns} or {@code 7 Sovereigns, 6 Crowns, 4 Marks + 1 gem}: coin in the
     * coins a player holds ({@link Currency#inCoins}), with no Marks total.
     */
    public String describePrice() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Currency, Long> line : price.entrySet()) {
            if (!out.isEmpty()) out.append(" + ");
            out.append(line.getKey().inCoins(line.getValue()));
        }
        return out.toString();
    }

    /** True if every price line is a positive amount in a real currency. */
    public boolean isValid() {
        if (key == null || key.isBlank()) return false;
        if (!hasItem() && !hasCommand()) return false;
        if (quantity <= 0 || price.isEmpty()) return false;
        if (details.limitPerDay() < 0 || details.limitPerWeek() < 0) return false;
        for (Map.Entry<Currency, Long> line : price.entrySet()) {
            if (line.getKey() == null || line.getValue() == null || line.getValue() <= 0) return false;
        }
        if (runsValorCommand() && !pricedInValorAlone()) return false;
        return true;
    }

    /**
     * A {@code valor} command credits Renown on the understanding that the price was Valor.
     * Priced in coin it would be coin buying Renown, an exchange rate nothing here may offer
     * (SPEC section 16), and one {@code setprice} away. So it is simply not a valid listing.
     */
    private boolean runsValorCommand() {
        if (!hasCommand()) return false;
        String command = details.command().trim();
        if (command.startsWith("/")) command = command.substring(1);
        return command.split(" +")[0].equalsIgnoreCase(CurrencyRegistry.VALOR.id());
    }

    /** By id: {@code currencies.json} builds its own Valor, not this class's constant. */
    private boolean pricedInValorAlone() {
        for (Currency currency : price.keySet()) {
            if (currency == null || !CurrencyRegistry.VALOR.id().equals(currency.id())) return false;
        }
        return true;
    }
}
