package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mob's elytra drop outside the End (an Incendium paratrooper's wings, say) comes out as Gold Sovereigns instead
 * ({@link foundry.mc.ElytraPurge#swapMobDrop}). Every spawnAtLocation overload ends in this one.
 */
@Mixin(Entity.class)
public abstract class MobElytraDrop {
    @Inject(method = "spawnAtLocation(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("HEAD"), cancellable = true)
    private void foundry$elytraToCoin(ServerLevel level, ItemStack stack, Vec3 offset, CallbackInfoReturnable<ItemEntity> cir) {
        if (foundry.mc.ElytraPurge.swapMobDrop((Entity) (Object) this, level, stack, offset)) cir.setReturnValue(null);
    }
}
