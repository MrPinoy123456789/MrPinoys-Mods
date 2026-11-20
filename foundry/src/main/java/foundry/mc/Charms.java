package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * The sea charms (the Merfolk craft, owner 2026-11-20: "Do Sea charms", then "off hand"): worn in the off hand, so a
 * charm is one at a time and costs a fighter their shield or totem. Each runs while_offhand once a second and wears out
 * slowly ({@code wear}), only while its effect is working, so buyers come back. The Conch Charm wears per catch
 * (on_fish, counted from the fish caught statistic).
 */
public final class Charms {
    /** How many times each player's wear action has run for each item, so "every" can count. */
    private static final Map<String, Integer> RUNS = new HashMap<>();
    /** Each player's fish caught count when last looked at. */
    private static final Map<UUID, Integer> CAUGHT = new HashMap<>();

    private Charms() {}

    /** Wears the item {@code amount} points on every {@code every}th run: the off hand's when it is this item, else the main hand's. */
    static void wear(ServerPlayer player, String contentId, int amount, int every) {
        String key = player.getUUID() + "/" + contentId;
        int runs = RUNS.merge(key, 1, Integer::sum);
        if (runs % Math.max(1, every) != 0) return;
        EquipmentSlot slot = holds(player.getOffhandItem(), contentId) ? EquipmentSlot.OFFHAND
                : holds(player.getMainHandItem(), contentId) ? EquipmentSlot.MAINHAND : null;
        if (slot == null) return;
        player.getItemBySlot(slot).hurtAndBreak(amount, player, slot);
    }

    private static boolean holds(ItemStack stack, String contentId) {
        return stack.getItem() instanceof FoundryItem f && contentId.equals(f.contentId()) && stack.isDamageableItem();
    }

    /** Catches since this was last asked for this player (0 the first time). */
    static int newCatches(ServerPlayer player) {
        int now = player.getStats().getValue(Stats.CUSTOM.get(Stats.FISH_CAUGHT));
        Integer before = CAUGHT.put(player.getUUID(), now);
        return before == null ? 0 : Math.max(0, now - before);
    }

    static void clear() {
        RUNS.clear();
        CAUGHT.clear();
    }
}
