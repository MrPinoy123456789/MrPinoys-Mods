package foundry.mc;

import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Repairable;

/**
 * Keeps Foundry's server-only item tags out of every item a client is sent (live, 2026-11-19: a Fabric API client was
 * kicked two seconds after each join with "Failed to decode packet clientbound/minecraft:set_equipment").
 *
 * <p>Gear of its own material (Runesteel) mends with its own item through a tag Foundry makes,
 * {@code foundry:repairs/<ns>/<item>} (ItemDef.Gear.repairTag), and the REPAIRABLE component names that tag. Polymer
 * copies REPAIRABLE onto the client's copy of the item as it is, and armoured wings copy it from the chestplate they
 * were made from (WingArmour), on a plain elytra Polymer does not touch. A client decodes a named tag by looking it up
 * (ByteBufCodecs holderSet: Registry.get(TagKey).orElseThrow), so a client that does not hold the tag fails to read the
 * packet and is disconnected: anyone near a player in Runesteel armour. A vanilla client happens to get the tag (Polymer
 * sends it, emptied); a Fabric API client did not.
 *
 * <p>The client never needs the component (repairs are the server's: the anvil's result is sent to it), so it is taken off
 * every client copy whose REPAIRABLE names a Foundry tag. The server's own items keep it, so anvils and the Forge still
 * mend Runesteel with its ingot.
 */
public final class ClientSafeStacks {
    private ClientSafeStacks() {}

    static void register() {
        // a vanilla item (armoured wings) with a Foundry repair tag goes through Polymer's copy so the hook below sees it
        PolymerItemUtils.CONTEXT_ITEM_CHECK.register((item, context) -> item instanceof ItemStack stack && serverOnlyRepair(stack));
        PolymerItemUtils.ITEM_MODIFICATION_EVENT.register((original, client, context) -> {
            if (serverOnlyRepair(client)) client.remove(DataComponents.REPAIRABLE);
            return client;
        });
    }

    /** True when this stack's REPAIRABLE names one of Foundry's own tags, which no client has. */
    public static boolean serverOnlyRepair(ItemStack stack) {
        Repairable repairable = stack.get(DataComponents.REPAIRABLE);
        return repairable != null && repairable.items().unwrapKey()
                .map(tag -> tag.location().getNamespace().equals("foundry"))
                .orElse(false);
    }
}
