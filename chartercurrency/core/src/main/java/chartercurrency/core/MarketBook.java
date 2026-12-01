package chartercurrency.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Player shops (owner, 2026-11-30): a plot bought for Sovereigns in the market dimension, chest shops inside it, and
 * one list of everything for sale. This class holds the saved state and the rules that need no game: where each plot
 * stands, what a shop sign says, and how the list is sorted and searched.
 *
 * <p>Plots are one chunk (16 by 16) and {@value #HEIGHT} tall, from a floor at y {@value #FLOOR_Y}, on a grid with a
 * chunk of empty void between each, so no two touch. Shops sell only: the owner stocks a chest, the buyer pays from
 * their bank to the owner's bank.
 */
public final class MarketBook {

    public static final int SIZE = 16;
    public static final int SPACING = 32;
    public static final int PER_ROW = 64;
    public static final int FLOOR_Y = 64;
    public static final int HEIGHT = 32;
    /** The exit pad: a lodestone with a button on it, at the middle of the plot's south edge. */
    public static final int EXIT_DX = 8;
    public static final int EXIT_DZ = 15;
    /** Where a visitor lands: just north of the exit, facing north into the plot. */
    public static final int SPAWN_DX = 8;
    public static final int SPAWN_DZ = 13;
    /** The words on line 1 of a sign that makes it a shop. */
    public static final String SIGN_WORD = "[shop]";

    // ---- saved state ----------------------------------------------------------------------------------------------

    public static final class Plot {
        public String owner;
        public String ownerName;
        public int slot;
        public boolean built;
        /** The how to sell sign stands (or was tried once) on this plot. */
        public boolean helpSign;
    }

    public static final class Shop {
        public String owner;
        public String ownerName;
        /** The sign's position in the market dimension. */
        public int x, y, z;
        /** The item sold, as SNBT for one item (components kept, numbers keep their type). */
        public String item;
        /** The item's real name (never an anvil name), for lists, search and signs. */
        public String itemName;
        /** An anvil name, if it has one: shown in quotes beside the real name, never searched. */
        public String customName;
        public int count;
        public long priceMarks;
        /** Stock at the last look, in items. Updated at every sale and whenever the shop's chunk is loaded. */
        public int stock;
    }

    public static final class Back {
        public String dimension;
        public double x, y, z;
        public float yaw;
        /** They went in crouched, so a spot only crouch high is still a way back. */
        public boolean crouched;
    }

    public static final class State {
        public List<Plot> plots = new ArrayList<>();
        public List<Shop> shops = new ArrayList<>();
        public Map<String, Back> backs = new LinkedHashMap<>();
        /** Players who have been shown the selling steps once. */
        public List<String> shownHelp = new ArrayList<>();
    }

    private final State state;
    private final Runnable dirty;

    public MarketBook(State state, Runnable dirty) {
        this.state = state == null ? new State() : state;
        if (this.state.plots == null) this.state.plots = new ArrayList<>();
        if (this.state.shops == null) this.state.shops = new ArrayList<>();
        if (this.state.backs == null) this.state.backs = new LinkedHashMap<>();
        if (this.state.shownHelp == null) this.state.shownHelp = new ArrayList<>();
        this.dirty = dirty == null ? () -> { } : dirty;
    }

    // ---- plots ----------------------------------------------------------------------------------------------------

    /** The plot's north west floor corner. Chunk aligned. */
    public static int[] origin(int slot) {
        return new int[] {(slot % PER_ROW) * SPACING, FLOOR_Y, (slot / PER_ROW) * SPACING};
    }

    /** The slot whose plot holds this column, or -1 for the gaps between plots and anywhere off the grid. */
    public static int slotAt(int x, int z) {
        if (x < 0 || z < 0) return -1;
        if (x % SPACING >= SIZE || z % SPACING >= SIZE) return -1;
        int col = x / SPACING;
        if (col >= PER_ROW) return -1;
        return (z / SPACING) * PER_ROW + col;
    }

    /** True inside a plot's building space: its 16 by 16 columns, from the floor up to {@link #HEIGHT} blocks. */
    public static boolean inBuildSpace(int slot, int x, int y, int z) {
        return slot >= 0 && slotAt(x, z) == slot && y >= FLOOR_Y && y < FLOOR_Y + HEIGHT;
    }

    /** True for the two exit blocks of any plot, which nobody but staff may break. */
    public static boolean isExit(int x, int y, int z) {
        int slot = slotAt(x, z);
        if (slot < 0) return false;
        int[] o = origin(slot);
        return x == o[0] + EXIT_DX && z == o[2] + EXIT_DZ && (y == FLOOR_Y + 1 || y == FLOOR_Y + 2);
    }

    public synchronized Plot plotOf(UUID owner) {
        String id = owner.toString();
        for (Plot p : state.plots) if (p.owner.equals(id)) return p;
        return null;
    }

    public synchronized Plot plotBySlot(int slot) {
        for (Plot p : state.plots) if (p.slot == slot) return p;
        return null;
    }

    public synchronized Plot plotByName(String name) {
        for (Plot p : state.plots) if (p.ownerName != null && p.ownerName.equalsIgnoreCase(name)) return p;
        return null;
    }

    /** Gives a player a plot in the first free slot; null if they already have one. */
    public synchronized Plot grant(UUID owner, String name) {
        if (plotOf(owner) != null) return null;
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (Plot p : state.plots) taken.add(p.slot);
        int slot = 0;
        while (taken.contains(slot)) slot++;
        Plot plot = new Plot();
        plot.owner = owner.toString();
        plot.ownerName = name;
        plot.slot = slot;
        state.plots.add(plot);
        dirty.run();
        return plot;
    }

    public synchronized void markHelpSign(Plot plot) {
        plot.helpSign = true;
        dirty.run();
    }

    /** True the first time only: this player has not seen the selling steps yet, and now has. */
    public synchronized boolean firstHelp(UUID player) {
        String id = player.toString();
        if (state.shownHelp.contains(id)) return false;
        state.shownHelp.add(id);
        dirty.run();
        return true;
    }

    // ---- how to sell ------------------------------------------------------------------------------------------------

    /** {@code /market help}, and what a new plot owner is told once: plain lines, fine on Bedrock. */
    public static final List<String> HELP = List.of(
            "How to sell in your shop:",
            "1. Put what you sell in a chest or barrel.",
            "2. Put a wall sign on the front of it.",
            "3. Write [shop], then the price in Sovereigns, then how many (blank is 1, up to 64).",
            "4. Right click the sign. Break it to close the shop.",
            "/market  everything for sale",
            "/market find <item>  search",
            "/market home  your plot",
            "/market leave  back where you were",
            "/market help  these steps");

    /** The floor sign on every plot: four lines a sign can hold. */
    public static final String[] HELP_SIGN = {"How to sell", "Item in chest", "Sign: [shop]", "price, how many"};

    public synchronized void markBuilt(Plot plot) {
        plot.built = true;
        dirty.run();
    }

    /** A plot owner's new name, on login, so lists and /market visit use the name they have now. */
    public synchronized void rename(UUID owner, String name) {
        String id = owner.toString();
        boolean changed = false;
        for (Plot p : state.plots) {
            if (p.owner.equals(id) && !name.equals(p.ownerName)) {
                p.ownerName = name;
                changed = true;
            }
        }
        for (Shop s : state.shops) {
            if (s.owner.equals(id) && !name.equals(s.ownerName)) {
                s.ownerName = name;
                changed = true;
            }
        }
        if (changed) dirty.run();
    }

    public synchronized List<Plot> plots() {
        return List.copyOf(state.plots);
    }

    // ---- shop signs -----------------------------------------------------------------------------------------------

    /** What an owner wrote on a fresh sign: a price and a count, or null when it is not a shop sign. */
    public record SignAsk(long priceMarks, int count, String problem) {
        public SignAsk(long priceMarks, int count) {
            this(priceMarks, count, null);
        }
    }

    public static final String BAD_PRICE = "Line 2 must be a price like 25 or 2.5.";
    public static final String BAD_AMOUNT = "Line 3 must be how many, 1 to 64. Blank is 1.";

    /**
     * Line 1 {@code [shop]} (any case, brackets optional), line 2 a price in Sovereigns ({@code 25} or {@code 2.5}),
     * line 3 how many per sale (blank for 1, at most 64). Null when line 1 is not the shop word; a bad price or count
     * gives a price of -1 and a {@code problem} that says which line to fix (owner, 2026-12-01: typo help).
     */
    public static SignAsk readSign(String line1, String line2, String line3) {
        String word = line1 == null ? "" : line1.trim().toLowerCase(Locale.ROOT);
        if (!word.equals(SIGN_WORD) && !word.equals("shop")) return null;
        long price = parsePrice(line2);
        int count = 1;
        String c = line3 == null ? "" : line3.trim().toLowerCase(Locale.ROOT).replace("x", "");
        if (!c.isEmpty()) {
            try {
                count = Integer.parseInt(c);
            } catch (NumberFormatException e) {
                count = -1;
            }
        }
        if (price <= 0) return new SignAsk(-1, 1, BAD_PRICE);
        if (count < 1 || count > 64) return new SignAsk(-1, 1, BAD_AMOUNT);
        return new SignAsk(price, count);
    }

    /** Sovereigns to Marks, two decimal places at most; -1 when unreadable, zero or too big. */
    public static long parsePrice(String text) {
        if (text == null) return -1;
        String t = text.trim().replace(",", "");
        if (t.isEmpty() || !t.matches("\\d{1,9}(\\.\\d{1,2})?")) return -1;
        java.math.BigDecimal marks = new java.math.BigDecimal(t).multiply(java.math.BigDecimal.valueOf(Wallet.MARKS_PER_SOVEREIGN));
        long out = marks.setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        return out <= 0 ? -1 : out;
    }

    /** How a list shows the item: the real name, and an anvil name in quotes after it. */
    public static String shownName(Shop shop) {
        return shop.customName == null || shop.customName.isBlank() ? shop.itemName
                : shop.itemName + " \"" + shop.customName + "\"";
    }

    /** The four lines a working shop sign shows. Short enough for a sign on Java and Bedrock. */
    public static String[] signLines(String itemName, int count, long priceMarks, String ownerName) {
        String item = itemName.length() > 15 ? itemName.substring(0, 14) + "." : itemName;
        return new String[] {"Shop", item, count + " for " + Wallet.sovereigns(priceMarks), ownerName};
    }

    // ---- shops ----------------------------------------------------------------------------------------------------

    public synchronized Shop shopAt(int x, int y, int z) {
        for (Shop s : state.shops) if (s.x == x && s.y == y && s.z == z) return s;
        return null;
    }

    public synchronized void addShop(Shop shop) {
        state.shops.removeIf(s -> s.x == shop.x && s.y == shop.y && s.z == shop.z);
        state.shops.add(shop);
        dirty.run();
    }

    public synchronized boolean removeShop(int x, int y, int z) {
        boolean gone = state.shops.removeIf(s -> s.x == x && s.y == y && s.z == z);
        if (gone) dirty.run();
        return gone;
    }

    public synchronized void stock(Shop shop, int stock) {
        if (shop.stock != stock) {
            shop.stock = stock;
            dirty.run();
        }
    }

    /** Every shop, in stock first, then by item name, then cheapest per item; {@code search} filters by item name. */
    public synchronized List<Shop> listing(String search) {
        String q = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Shop> out = new ArrayList<>();
        for (Shop s : state.shops) {
            if (q.isEmpty() || s.itemName.toLowerCase(Locale.ROOT).contains(q)) out.add(s);
        }
        out.sort(Comparator.comparing((Shop s) -> s.stock < s.count)
                .thenComparing(s -> s.itemName.toLowerCase(Locale.ROOT))
                .thenComparingDouble(s -> (double) s.priceMarks / s.count));
        return out;
    }

    // ---- the way back ---------------------------------------------------------------------------------------------

    public synchronized void rememberBack(UUID player, Back back) {
        state.backs.put(player.toString(), back);
        dirty.run();
    }

    public synchronized Back takeBack(UUID player) {
        Back back = state.backs.remove(player.toString());
        if (back != null) dirty.run();
        return back;
    }

    public synchronized boolean hasBack(UUID player) {
        return state.backs.containsKey(player.toString());
    }

    /** Runs {@code f} on the state, under the lock, for saving. */
    public synchronized <T> T locked(Function<State, T> f) {
        return f.apply(state);
    }
}
