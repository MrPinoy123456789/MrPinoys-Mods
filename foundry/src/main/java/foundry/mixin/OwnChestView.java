package foundry.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What a player's own client is told is in their chest slot (foundry.mc.GliderView): an unarmed Fae or Fairy's wings go
 * without the glider, so their client never starts a glide on a jump in the air. Only the packets of the player's own
 * inventory screen pass through here; the server's item and everyone else's view are untouched.
 */
@Mixin(targets = "net.minecraft.server.level.ServerPlayer$1")
abstract class OwnChestView {
    @Shadow
    @Final
    ServerPlayer this$0;

    @WrapOperation(method = "sendSlotChange", at = @At(value = "NEW",
            target = "(IIILnet/minecraft/world/item/ItemStack;)Lnet/minecraft/network/protocol/game/ClientboundContainerSetSlotPacket;"))
    private ClientboundContainerSetSlotPacket foundry$chestSlot(int containerId, int stateId, int slot, ItemStack stack,
                                                                Operation<ClientboundContainerSetSlotPacket> original) {
        if (containerId == this$0.inventoryMenu.containerId && slot == foundry.mc.GliderView.CHEST_SLOT) {
            stack = foundry.mc.GliderView.view(this$0, stack);
        }
        return original.call(containerId, stateId, slot, stack);
    }

    @WrapOperation(method = "sendInitialData", at = @At(value = "NEW",
            target = "(IILjava/util/List;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/network/protocol/game/ClientboundContainerSetContentPacket;"))
    private ClientboundContainerSetContentPacket foundry$chestInAll(int containerId, int stateId, List<ItemStack> items, ItemStack carried,
                                                                    Operation<ClientboundContainerSetContentPacket> original) {
        int slot = foundry.mc.GliderView.CHEST_SLOT;
        if (containerId == this$0.inventoryMenu.containerId && slot < items.size()) {
            ItemStack shown = foundry.mc.GliderView.view(this$0, items.get(slot));
            if (shown != items.get(slot)) {
                items = new ArrayList<>(items);
                items.set(slot, shown);
            }
        }
        return original.call(containerId, stateId, items, carried);
    }
}
