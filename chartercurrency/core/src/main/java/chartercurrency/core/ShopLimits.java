package chartercurrency.core;

import java.util.UUID;

/**
 * Per player limits on a shop listing, counted in {@code players.json}. Days are the
 * server's day numbers; a week runs Monday to Sunday in the same time zone. Only a
 * purchase that stands is counted, so a refund costs a player nothing.
 */
public final class ShopLimits {

    private final PlayerBook book;

    public ShopLimits(PlayerBook book) {
        this.book = book;
    }

    /** The week a day falls in. Day 4 was a Monday, and weeks begin there. */
    public static long week(long day) {
        return Math.floorDiv(day + 3, 7);
    }

    /** How many more the player may buy now. {@link Integer#MAX_VALUE} with no limit. */
    public int left(java.util.UUID player, ShopEntry entry, long today) {
        ShopEntry.Details d = entry.details();
        if (!d.limited()) return Integer.MAX_VALUE;
        synchronized (book.monitor()) {
            PlayerBook.ShopCount count = book.player(player).shop.get(key(entry));
            int dayCount = count != null && count.day == today ? count.dayCount : 0;
            int weekCount = count != null && count.week == week(today) ? count.weekCount : 0;
            int left = Integer.MAX_VALUE;
            if (d.limitPerDay() > 0) left = Math.min(left, d.limitPerDay() - dayCount);
            if (d.limitPerWeek() > 0) left = Math.min(left, d.limitPerWeek() - weekCount);
            return Math.max(0, left);
        }
    }

    /** Count one purchase that stands. */
    public void record(UUID player, ShopEntry entry, long today) {
        if (!entry.details().limited()) return;
        synchronized (book.monitor()) {
            PlayerBook.ShopCount count = book.player(player).shop
                    .computeIfAbsent(key(entry), k -> new PlayerBook.ShopCount());
            if (count.day != today) {
                count.day = today;
                count.dayCount = 0;
            }
            long week = week(today);
            if (count.week != week) {
                count.week = week;
                count.weekCount = 0;
            }
            count.dayCount++;
            count.weekCount++;
        }
        book.changed();
    }

    private static String key(ShopEntry entry) {
        return entry.key().toLowerCase(java.util.Locale.ROOT);
    }
}
