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
 *   all keep it. Whatever makes a new weapon from a counted one (a rank upgrade, the Guardbreaker, a grid repair, in
 *   the crafting table or the Forge) carries the counter and the highest count onto the result; an anvil that joins two
 *   counted weapons keeps the higher count.</li>
 *   <li><b>Counting.</b> +1 when a player really dies and the killing blow is another player's, with this weapon: held
 *   in the hand, the bow or crossbow that fired the arrow, or the thrown trident itself. Thorns never count. A knock
 *   out that does not end in a death never reaches here (Charter's and the Pit's knock outs, Friendly PvP areas, the
 *   Juggernaut's arena all refuse the death), and a death where either player is in a duel, the Pit, or is the
 *   Juggernaut (their tags) is not counted either.</li>
 *   <li><b>Whose weapon.</b> Charter makes some deaths itself, as a player attack by the killer with whatever the killer
 *   holds then (finishing a downed player, a combat log body's debt paid at the next login). A death that goes through
 *   the damage call counts the blow's own weapon. Charter tags the victim {@code charter.finishing} while it finishes a
 *   down (a bleed out, a logout, a full prison), and then the killer's hand does not count: only the counted weapon of
 *   the down blow, from the same killer, however long ago (Charter refuses hits on a downed player, so the last hit is
 *   the down blow), and nothing when there was none. A death made without the damage call counts the counted weapon
 *   that last hit that player in the last {@link #RECENT_TICKS}. Either way the weapon must still be in the killer's
 *   inventory, so a thrown trident that made the down blow and was not picked up counts nothing. A combat log body is
 *   killed by a real blow, so a blow with a counted weapon counts, unless the killer has a no count tag; the debt paid
 *   for it at login (tagged {@code charter.debt}) counts nothing.</li>
 * </ul>
 */
public final class KillCounter {
    public static final String ITEM = "kingdoms:kill_counter";
    static final String COUNT = "foundry_kills";
    static final String ID = "foundry_kills_id";
    static final String PREFIX = "Player kills: ";
    /** How long a hit is remembered as the last one on a player: 30 seconds. */
    static final long RECENT_TICKS = 600;
    /** Charter tags a downed player it is finishing, for that damage call. */
    static final String FINISHING = "charter.finishing";
    /** Charter tags a player whose combat log debt it is paying, for that call. */
    static final String DEBT = "charter.debt";
    /** Charter and the Pit tag duelling and fighting players; Charter tags the Juggernaut title holder. */
    private static final List<String> NO_COUNT_TAGS = List.of("charter.duelling", "charter.fight", Juggernaut.TAG);

    /** A DISCONNECT phase after the default one, where Charter's listeners run. */
    private static final net.minecraft.resources.Identifier AFTER_DEFAULT =
            net.minecraft.resources.Identifier.fromNamespaceAndPath("foundry", "kill_counter_after_default");

    private KillCounter() {}

    /** The last real blow with a counted weapon on a player: who, with which counter id, when. */
    private record Hit(java.util.UUID killer, long weapon, long tick) {}

    private static final java.util.Map<java.util.UUID, Hit> HITS = new java.util.HashMap<>();
    /** Players whose death is coming through the damage call this tick (a blow, or Charter finishing a down). */
    private static final java.util.Map<java.util.UUID, Long> LETHAL = new java.util.HashMap<>();

    static void register() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (!blocked && entity instanceof ServerPlayer victim && source.getEntity() instanceof ServerPlayer killer && killer != victim
                    && !thorns(source)) {
                ItemStack weapon = source.getWeaponItem();
                HITS.put(victim.getUUID(), new Hit(killer.getUUID(), weapon != null && has(weapon) ? idOf(weapon) : 0, victim.level().getGameTime()));
            }
        });
        // Charter's phase vetoes a down first and stops here, so this sees only deaths that go ahead
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer p) LETHAL.put(p.getUUID(), p.level().getGameTime());
            return true;
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register(KillCounter::died);
        // Charter finishes a downed player who logs out from its own DISCONNECT listener; forget them only after that
        var disconnect = net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT;
        disconnect.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, AFTER_DEFAULT);
        disconnect.register(AFTER_DEFAULT, (handler, server) -> forget(handler.getPlayer().getUUID()));
    }

    private static boolean thorns(DamageSource source) {
        return source.is(net.minecraft.world.damagesource.DamageTypes.THORNS);
    }

    /** For tests. */
    static void clear() {
        HITS.clear();
        LETHAL.clear();
    }

    /** Drops what is remembered about a player who left. */
    static void forget(java.util.UUID player) {
        HITS.remove(player);
        LETHAL.remove(player);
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
     * A new weapon made from counted ones (a rank upgrade, the Guardbreaker, a grid repair, an anvil joining two): it
     * carries the counter of the counted ingredient with the highest count, onto any result that can hold one. A result
     * that already has a counter keeps its own id and takes the higher count.
     */
    public static ItemStack carry(ItemStack result, Iterable<ItemStack> ingredients) {
        if (result.isEmpty() || !fits(result) || ingredients == null) return result;
        ItemStack best = null;
        for (ItemStack in : ingredients) {
            if (in != null && !in.isEmpty() && has(in) && (best == null || count(in) > count(best))) best = in;
        }
        if (best == null) return result;
        if (!has(result)) set(result, count(best), idOf(best));
        else if (count(best) > count(result)) set(result, count(best), idOf(result));
        return result;
    }

    // Counting.

    /** Counts a real player kill on the killer's weapon. Public for tests. */
    public static void died(LivingEntity slain, DamageSource source) {
        Long lethal = LETHAL.remove(slain.getUUID());
        Hit hit = HITS.remove(slain.getUUID());
        if (!(source.getEntity() instanceof ServerPlayer killer) || killer == slain || thorns(source)) return;
        for (String tag : NO_COUNT_TAGS) {
            if (slain.entityTags().contains(tag) || killer.entityTags().contains(tag)) return;
        }
        if (slain instanceof ServerPlayer victim) {
            if (victim.entityTags().contains(DEBT)) return;
            boolean finishing = victim.entityTags().contains(FINISHING);
            if (finishing || lethal == null || lethal != victim.level().getGameTime()) {
                // a finished down (the last hit is the down blow, however old), or made without the damage call
                // (only a recent hit): the counted weapon of that hit
                if (hit == null || !hit.killer().equals(killer.getUUID()) || hit.weapon() == 0
                        || !finishing && victim.level().getGameTime() - hit.tick() > RECENT_TICKS) return;
                ItemStack live = find(killer, hit.weapon());
                if (live != null) bump(live);
                return;
            }
        } else if (!(slain instanceof net.minecraft.world.entity.decoration.Mannequin m && m.entityTags().contains("charter.combat_body"))) {
            return;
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
