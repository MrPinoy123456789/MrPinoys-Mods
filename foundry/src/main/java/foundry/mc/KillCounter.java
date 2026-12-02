package foundry.mc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/**
 * The Kill Counter (owner, 2026-12-02: "make a kill counter enchant (doesn't effect enchantment level) it just counts
 * how many times that weapon kills a player"; picks: buy a counter and apply it, the count stays with the weapon, a line
 * on the item). Sold in the Valor shop.
 *
 * <ul>
 *   <li><b>Applying.</b> A weapon in the anvil's first slot and a Kill Counter in the second: the weapon comes out with
 *   a count of 0 for one level (AnvilKillCounter). The Forge's anvil does the same. Weapons: swords, axes, spears,
 *   maces, tridents, bows, crossbows, and every Foundry weapon (melee numbers or held). One per weapon: a counted
 *   weapon refuses another.</li>
 *   <li><b>The count.</b> In the weapon's custom data, with an id so the bow that fired an arrow can be found. Shown as
 *   one lore line, {@code Player kills: 12}, gold and upright, above a "Made by" line. Not an enchantment: no level,
 *   no glint, no change to the weapon's repair cost; the Enchant Stripper, the grindstone, anvil repairs and renames
 *   all keep it, and a crafting grid repair carries the highest count of its two weapons.</li>
 *   <li><b>Counting.</b> +1 when a player really dies and the killing blow is another player's, with this weapon: held
 *   in the hand, the bow or crossbow that fired the arrow, or the thrown trident itself. A knock out that does not end
 *   in a death never reaches here (Charter's and the Pit's knock outs, Friendly PvP areas, the Juggernaut's arena all
 *   refuse the death), and a death between two fighters in a duel, the Pit or the Juggernaut's fight (their tags) is
 *   not counted either.</li>
 * </ul>
 */
public final class KillCounter {
    public static final String ITEM = "kingdoms:kill_counter";
    static final String COUNT = "foundry_kills";
    static final String ID = "foundry_kills_id";
    static final String PREFIX = "Player kills: ";
    /** Charter and the Pit tag duelling and fighting players; the Juggernaut and the one fighting them. */
    private static final List<String> NO_COUNT_TAGS = List.of("charter.duelling", "charter.fight", Juggernaut.TAG);

    private KillCounter() {}

    static void register() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register(KillCounter::died);
    }

    /** True for a Kill Counter item. */
    public static boolean isCounter(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && ITEM.equals(f.contentId());
    }

    /** True for a weapon that may carry a counter. */
    public static boolean fits(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() != 1) return false;
        var def = Gate.defOf(stack);
        if (def != null) return stack.getMaxStackSize() == 1 && (def.hasMeleeStats() || def.handheld());
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS) || stack.is(Items.MACE)
                || stack.is(Items.TRIDENT) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW);
    }

    /** True when the weapon has a counter. */
    public static boolean has(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(COUNT);
    }

    /** The weapon's count, 0 without a counter. */
    public static int count(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : data.copyTag().getIntOr(COUNT, 0);
    }

    private static long idOf(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : data.copyTag().getLongOr(ID, 0);
    }

    /** The weapon with a fresh counter at 0, or empty when it is no weapon or already has one. */
    public static ItemStack applied(ItemStack weapon) {
        if (!fits(weapon) || has(weapon)) return ItemStack.EMPTY;
        ItemStack out = weapon.copy();
        long id = ThreadLocalRandom.current().nextLong();
        set(out, 0, id == 0 ? 1 : id);
        return out;
    }

    private static void set(ItemStack stack, int count, long id) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putInt(COUNT, count);
            tag.putLong(ID, id);
        });
        stack.set(DataComponents.LORE, lore(stack));
    }

    /** The count's line. */
    static Component line(int count) {
        return Component.literal(PREFIX + count).withStyle(s -> s.withColor(ChatFormatting.GOLD).withItalic(false));
    }

    /** The stack's lore with its count line in place: the old one gone, the new one above a "Made by" line or last. */
    static ItemLore lore(ItemStack stack) {
        ItemLore now = stack.get(DataComponents.LORE);
        List<Component> lines = new ArrayList<>();
        if (now != null) for (Component c : now.lines()) if (!c.getString().startsWith(PREFIX)) lines.add(c);
        if (has(stack)) {
            int at = !lines.isEmpty() && lines.get(lines.size() - 1).getString().startsWith(MadeBy.PREFIX) ? lines.size() - 1 : lines.size();
            lines.add(at, line(count(stack)));
        }
        return new ItemLore(lines);
    }

    /**
     * A crafting grid repair makes a new weapon: it carries the counter of the counted weapon among the ingredients
     * with the highest count, so repairing never loses a count.
     */
    public static ItemStack carry(ItemStack result, Iterable<ItemStack> ingredients) {
        if (result.isEmpty() || has(result) || !fits(result) || ingredients == null) return result;
        ItemStack best = null;
        for (ItemStack in : ingredients) {
            if (in != null && !in.isEmpty() && has(in) && in.is(result.getItem()) && (best == null || count(in) > count(best))) best = in;
        }
        if (best != null) set(result, count(best), idOf(best));
        return result;
    }

    // Counting.

    /** Counts a real player kill on the killer's weapon. Public for tests. */
    public static void died(LivingEntity slain, DamageSource source) {
        if (!(slain instanceof ServerPlayer victim) || !(source.getEntity() instanceof ServerPlayer killer) || killer == victim) return;
        for (String tag : NO_COUNT_TAGS) {
            if (victim.entityTags().contains(tag) || killer.entityTags().contains(tag)) return;
        }
        // a thrown trident carries its own stack, which comes back when it is picked up
        if (source.getDirectEntity() instanceof ThrownTrident trident) {
            ItemStack own = trident.getPickupItemStackOrigin();
            if (has(own)) bump(own);
            return;
        }
        ItemStack weapon = source.getWeaponItem();
        if (weapon == null || !has(weapon)) return;
        // the arrow holds a copy of its bow: find the bow itself by its counter's id
        ItemStack live = find(killer, idOf(weapon));
        if (live != null) bump(live);
    }

    private static ItemStack find(ServerPlayer player, long id) {
        if (id == 0) return null;
        if (idOf(player.getMainHandItem()) == id) return player.getMainHandItem();
        if (idOf(player.getOffhandItem()) == id) return player.getOffhandItem();
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            if (idOf(inv.getItem(slot)) == id) return inv.getItem(slot);
        }
        return null;
    }

    private static void bump(ItemStack weapon) {
        set(weapon, count(weapon) + 1, idOf(weapon));
    }
}
