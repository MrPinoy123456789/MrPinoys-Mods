package charter.mc.mixin;

import charter.mc.land.LandDrops;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No item or orb spawns while {@link LandDrops} holds a break, so nothing pops off with the broken block. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelDropsMixin {

    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void charter$noDrops(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (LandDrops.held() && (entity instanceof ItemEntity || entity instanceof ExperienceOrb)) cir.setReturnValue(false);
    }
}
