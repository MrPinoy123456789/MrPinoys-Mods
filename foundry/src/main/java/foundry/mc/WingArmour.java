package foundry.mc;

import com.mojang.serialization.DynamicOps;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Real wings for a race that glides (the Fairies of Everdelle; owner, 2026-11-11: "all the chest pieces they put on
 * instead changes into an elytra with all the chest armour and enchants"). In a gliding race player's chest slot:
 * <ul>
 *   <li>a chestplate becomes a real {@code minecraft:elytra} that keeps its armour, toughness and knockback resistance
 *       (the attribute modifiers), its enchantments, wear, name, look on the body and inventory icon; the chestplate
 *       itself is kept in the elytra's custom data ({@link #ARMOUR});</li>
 *   <li>an empty slot gets free wings: a plain real elytra that never wears out and is drawn as nothing (the race's own
 *       wing display shows), marked {@link #FREE}.</li>
 * </ul>
 * Both are real elytras, so the server, a Java client and Geyser (which lets a Bedrock client start a glide only with
 * an elytra with the glider component in the chest slot) all agree the player can glide.
 *
 * <p>Neither may live anywhere else. Every tick each player's own inventory, cursor, crafting grid and open container
 * are swept: an armoured elytra out of a gliding race player's chest slot turns back into its chestplate (with the
 * elytra's wear), and free wings out of it are gone. A dropped one turns back (or vanishes) as it lands; death and
 * logging out turn the chest slot back first, so the death drop, a body or a save holds the chestplate. A player who
 * stops being of a gliding race has theirs turned back at once. The elytra purge turns back any it meets.
 */
public final class WingArmour {
    /** The chestplate an armoured elytra came from, in its custom data. */
    public static final String ARMOUR = "foundry_wing_armour";
    /** Marks free wings. */
    public static final String FREE = "foundry_free_wings";

    private WingArmour() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(WingArmour::tick);
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) undress(player);
            return true;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> undress(handler.getPlayer()));
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!(entity instanceof ItemEntity item)) return;
            ItemStack stack = item.getItem();
            if (isFree(stack)) item.discard();
            else if (isArmoured(stack)) item.setItem(restore(level.registryAccess(), stack));
        });
    }

    static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) dress(player);
    }

    /** One player's pass: the chest slot made right for their race, and anything that left it turned back. Public for tests. */
    public static void dress(ServerPlayer player) {
        sweep(player);
        boolean winged = Wings.isWinged(player.getUUID()) && player.isAlive() && !player.isSpectator();
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!winged) {
            if (isArmoured(chest)) player.setItemSlot(EquipmentSlot.CHEST, restore(player.registryAccess(), chest));
            else if (isFree(chest)) player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            return;
        }
        if (chest.isEmpty()) {
            player.setItemSlot(EquipmentSlot.CHEST, freeWings());
        } else if (isChestplate(chest)) {
            player.setItemSlot(EquipmentSlot.CHEST, armoured(player.registryAccess(), chest));
        }
    }

    /** Death and logging out: the chest slot turns back, free wings go, before any drop or save. Public for tests. */
    public static void undress(ServerPlayer player) {
        sweep(player);
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (isArmoured(chest)) player.setItemSlot(EquipmentSlot.CHEST, restore(player.registryAccess(), chest));
        else if (isFree(chest)) player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
    }

    /** Turns back every armoured elytra and removes free wings anywhere this player holds them but the chest slot. */
    private static void sweep(ServerPlayer player) {
        var reg = player.registryAccess();
        var items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            ItemStack fixed = fix(reg, items.get(i));
            if (fixed != null) items.set(i, fixed);
        }
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack fixed = fix(reg, player.getItemBySlot(slot));
            if (fixed != null) player.setItemSlot(slot, fixed);
        }
        ItemStack cursor = fix(reg, player.containerMenu.getCarried());
        if (cursor != null) player.containerMenu.setCarried(cursor);
        container(reg, player.inventoryMenu.getCraftSlots());
        if (player.containerMenu != player.inventoryMenu) {
            for (Slot slot : player.containerMenu.slots) {
                if (slot.container == player.getInventory()) continue;
                ItemStack fixed = fix(reg, slot.getItem());
                if (fixed != null) slot.set(fixed);
            }
        }
    }

    private static void container(HolderLookup.Provider reg, Container c) {
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack fixed = fix(reg, c.getItem(i));
            if (fixed != null) c.setItem(i, fixed);
        }
    }

    /** What a stack out of the chest slot becomes: the chestplate, nothing, or null when it is neither kind. */
    private static ItemStack fix(HolderLookup.Provider reg, ItemStack stack) {
        if (isFree(stack)) return ItemStack.EMPTY;
        if (isArmoured(stack)) return restore(reg, stack);
        return null;
    }

    /** True for a chestplate (or any chest armour that is not itself a glider). */
    public static boolean isChestplate(ItemStack stack) {
        if (stack.isEmpty() || stack.has(DataComponents.GLIDER) || isArmoured(stack) || isFree(stack)) return false;
        Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        return eq != null && eq.slot() == EquipmentSlot.CHEST;
    }

    public static boolean isArmoured(ItemStack stack) {
        return mark(stack).contains(ARMOUR);
    }

    public static boolean isFree(ItemStack stack) {
        return mark(stack).getBooleanOr(FREE, false);
    }

    private static CompoundTag mark(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.ELYTRA)) return new CompoundTag();
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    /** The elytra a chestplate becomes in a gliding race player's chest slot. Public for tests. */
    public static ItemStack armoured(HolderLookup.Provider reg, ItemStack chest) {
        ItemStack e = new ItemStack(Items.ELYTRA);
        // the chestplate's own value, or none when it has none (so the elytra's own, such as its membrane repair, never shows)
        mirror(chest, e, DataComponents.ATTRIBUTE_MODIFIERS);
        mirror(chest, e, DataComponents.ENCHANTMENTS);
        // worn on the body as the chestplate is (its armour look), hurt by hits as armour is, and gliding all the same
        mirror(chest, e, DataComponents.EQUIPPABLE);
        mirror(chest, e, DataComponents.ITEM_NAME);
        mirror(chest, e, DataComponents.ITEM_MODEL);
        mirror(chest, e, DataComponents.RARITY);
        mirror(chest, e, DataComponents.REPAIRABLE);
        mirror(chest, e, DataComponents.ENCHANTABLE);
        copy(chest, e, DataComponents.CUSTOM_NAME);
        copy(chest, e, DataComponents.DYED_COLOR);
        copy(chest, e, DataComponents.TRIM);
        if (chest.isDamageableItem()) {
            e.set(DataComponents.MAX_DAMAGE, chest.getMaxDamage());
            e.setDamageValue(chest.getDamageValue());
        } else {
            e.remove(DataComponents.MAX_DAMAGE);
            e.remove(DataComponents.DAMAGE);
            e.set(DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE);
        }
        CompoundTag tag = new CompoundTag();
        tag.put(ARMOUR, encode(reg, chest));
        e.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return e;
    }

    private static <T> void mirror(ItemStack from, ItemStack to, net.minecraft.core.component.DataComponentType<T> type) {
        T value = from.get(type);
        if (value != null) to.set(type, value);
        else to.remove(type);
    }

    private static <T> void copy(ItemStack from, ItemStack to, net.minecraft.core.component.DataComponentType<T> type) {
        T value = from.get(type);
        if (value != null) to.set(type, value);
    }

    /** The chestplate an armoured elytra came from, with the elytra's wear. Public for tests and the purge. */
    public static ItemStack restore(HolderLookup.Provider reg, ItemStack elytra) {
        Tag saved = mark(elytra).get(ARMOUR);
        DynamicOps<Tag> ops = reg.createSerializationContext(NbtOps.INSTANCE);
        ItemStack chest = saved == null ? ItemStack.EMPTY : ItemStack.CODEC.parse(ops, saved).result().orElse(ItemStack.EMPTY);
        if (chest.isEmpty()) {
            FoundryMod.LOG.warn("Foundry: an armoured elytra had no chestplate to turn back into; it is removed.");
            return ItemStack.EMPTY;
        }
        if (chest.isDamageableItem() && elytra.isDamageableItem()) {
            chest.setDamageValue(Math.min(elytra.getDamageValue(), chest.getMaxDamage() - 1));
        }
        return chest;
    }

    private static Tag encode(HolderLookup.Provider reg, ItemStack stack) {
        return ItemStack.CODEC.encodeStart(reg.createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow();
    }

    /** Free wings: a real elytra that never wears out, drawn as nothing (the race's wing display shows). */
    public static ItemStack freeWings() {
        ItemStack e = new ItemStack(Items.ELYTRA);
        e.set(DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE);
        e.remove(DataComponents.MAX_DAMAGE);
        e.remove(DataComponents.DAMAGE);
        e.set(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.CHEST)
                .setEquipSound(net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_ELYTRA).setDamageOnHurt(false).build());
        e.set(DataComponents.ITEM_NAME, Component.literal("Wings"));
        e.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.List.of(
                Component.literal("Your own wings. Put a chestplate on and it glides too."))));
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(FREE, true);
        e.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return e;
    }
}
