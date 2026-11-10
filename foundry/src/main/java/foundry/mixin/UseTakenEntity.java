package foundry.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** Notes when an entity took a player's right click: a trade, a frame turned, a boat boarded (UseGuard). */
@Mixin(Player.class)
abstract class UseTakenEntity {
    @WrapMethod(method = "interactOn")
    private InteractionResult foundry$noteTaken(Entity target, InteractionHand hand, Vec3 location, Operation<InteractionResult> original) {
        InteractionResult result = original.call(target, hand, location);
        if (result.consumesAction() && (Object) this instanceof ServerPlayer player) foundry.mc.UseGuard.interacted(player);
        return result;
    }
}
