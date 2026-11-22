package charter.mc.mixin;

import charter.mc.Frontier;
import charter.mc.Text;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No portal works in the Frontier (owner, 2026-11-21): a Nether portal there would open into the shared Nether, and
 * an End portal into the End. With no destination, nobody and nothing travels. Players see why on the action bar.
 */
@Mixin({NetherPortalBlock.class, EndPortalBlock.class})
public abstract class FrontierPortalMixin {

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void charter$noPortalInTheFrontier(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<TeleportTransition> cir) {
        if (!Frontier.is(level)) return;
        cir.setReturnValue(null);
        if (entity instanceof ServerPlayer player) {
            player.sendSystemMessage(Component.literal(Text.get("frontier.no_portal")).withStyle(ChatFormatting.RED), true);
        }
    }
}
