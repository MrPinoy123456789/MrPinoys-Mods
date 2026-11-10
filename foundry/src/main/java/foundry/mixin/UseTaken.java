package foundry.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Notes when a block took a player's right click (UseGuard). The whole method is wrapped, so the answer of a mod's
 * UseBlockCallback (which Fabric runs at its head) counts too. A Java client that saw a plain block sends an item use
 * right after, and that use must not fire a power as well: a Fortune machine or a Charter granary is opened by the
 * server alone.
 */
@Mixin(ServerPlayerGameMode.class)
abstract class UseTaken {
    @WrapMethod(method = "useItemOn")
    private InteractionResult foundry$noteTaken(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                                BlockHitResult hit, Operation<InteractionResult> original) {
        InteractionResult result = original.call(player, level, stack, hand, hit);
        if (result.consumesAction()) foundry.mc.UseGuard.interacted(player);
        return result;
    }
}
